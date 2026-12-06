package com.cleanlauncher.tv.store

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.model.AppFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import android.os.SystemClock
import org.brotli.dec.BrotliInputStream
import java.io.FilterInputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import okhttp3.Request
import java.io.File
import java.io.IOException

/** An app installed on the TV that the store can update or remove. */
class InstalledApp(
    val packageName: String,
    val label: String,
    val versionCode: Long,
    val versionName: String,
    val size: Long,
    /** Came with the TV (perhaps updated since): the store updates it but doesn't offer to uninstall it. */
    val system: Boolean,
)

/** Where one app's install or uninstall is. */
sealed interface StoreTask {
    data object Queued : StoreTask
    data class Downloading(val done: Long, val total: Long) : StoreTask {
        val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
    /** Handed to Android's installer; its confirmation popup is up or the install is running. */
    data object Installing : StoreTask
    data object Uninstalling : StoreTask
    data class Failed(val message: String) : StoreTask
}

/**
 * The App Store's state and work, shared by the panel, the background service and the update check:
 * what's installed, what has updates, the last search, and the download/install queue (one download at a time).
 * Everything the UI reads is Compose state, so the panel and the navbar badge follow along.
 */
object StoreManager {
    private const val TAG = "Store"
    private const val PREFS = "store"
    private const val KEY_UPDATE_COUNT = "updateCount"

    /** Google Play's own apps update themselves, and must not be replaced by a download. */
    private val SelfUpdating = setOf("com.android.vending", "com.google.android.gms")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloads = Mutex()
    private val jobs: MutableMap<String, Job> = java.util.Collections.synchronizedMap(HashMap())

    /** Install/uninstall progress per package; absent = nothing going on. */
    val tasks = mutableStateMapOf<String, StoreTask>()

    /** Installed apps with a launcher entry, by package (refreshed on package changes): ones you installed, and
     *  built-in ones that have been updated from Play. */
    var installed by mutableStateOf<Map<String, InstalledApp>>(emptyMap())
        private set

    /** Installed apps with a newer version on Play, from the last check (null = not checked this session). */
    var updates by mutableStateOf<List<StoreApp>?>(null)
        private set

    /** For the navbar badge: the last known number of updates, remembered between runs. */
    var updateCount by mutableStateOf(0)
        private set

    /** An update check is running. */
    var checking by mutableStateOf(false)
        private set

    var query by mutableStateOf("")
    var results by mutableStateOf<List<StoreApp>?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Whether the store panel is on screen; the Play client is released when it isn't and nothing is running. */
    var panelOpen = false
        set(value) { field = value; if (!value) releaseIfIdle() }

    private val details = HashMap<String, StoreApp>()
    private var searchJob: Job? = null
    private lateinit var appContext: Context

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        updateCount = prefs().getInt(KEY_UPDATE_COUNT, 0)
        Installer.listener = Installer.Listener { pkg, uninstall, ok, message -> onInstallerResult(pkg, uninstall, ok, message) }
        refreshInstalled()
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // --- Installed apps ---

    /** Re-reads installed apps (call on package changes). */
    fun refreshInstalled() {
        if (!::appContext.isInitialized) return
        scope.launch {
            installed = readInstalled(appContext)
            // An update that got installed elsewhere (the Play Store) drops off the list.
            updates = updates?.filter { u -> (installed[u.packageName]?.versionCode ?: Long.MAX_VALUE) < u.versionCode }
            updates?.let { saveUpdateCount(it.size) }
        }
    }

    private fun readInstalled(context: Context): Map<String, InstalledApp> {
        val pm = context.packageManager
        val launchable = buildSet {
            for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).forEach { add(it.activityInfo.packageName) }
            }
        }
        return launchable.mapNotNull { pkg ->
            if (pkg == context.packageName || pkg in SelfUpdating) return@mapNotNull null
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val ai = info.applicationInfo ?: return@mapNotNull null
            val system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
            // Built-in apps that were never updated are the TV maker's own tools (not on Play); leave them out.
            if (system && ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0) return@mapNotNull null
            val size = (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).sumOf { File(it).length() }
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            InstalledApp(pkg, ai.loadLabel(pm).toString(), code, info.versionName.orEmpty(), size, system)
        }.associateBy { it.packageName }
    }

    // --- Catalog ---

    /** Searches Play for [text] (TV-compatible, free apps). */
    fun search(text: String) {
        query = text
        searchJob?.cancel()
        if (text.isBlank()) { results = null; searching = false; return }
        searchJob = scope.launch {
            searching = true
            error = null
            runCatching { store().search(text.trim()) }
                .onSuccess { found -> found.forEach { details[it.packageName] = it }; results = found }
                .onFailure { if (it !is CancellationException) { error = describe(it); results = emptyList() } }
            searching = false
        }
    }

    /** Cached details for [pkg], if the store has seen it. */
    fun cached(pkg: String): StoreApp? = details[pkg] ?: updates?.firstOrNull { it.packageName == pkg }

    /** Details for [pkg] (cached or fetched); null if Play doesn't have it for this TV. */
    suspend fun details(pkg: String): StoreApp? {
        cached(pkg)?.takeIf { it.description.isNotEmpty() }?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { store().details(listOf(pkg)).firstOrNull() }
                .onFailure { error = describe(it) }
                .getOrNull()
                ?.also { details[pkg] = merge(details[pkg], it) }
                ?.let { details[pkg] }
        }
    }

    /** The web lane names the real developer; the TV lane names the seller ("Google Commerce Ltd"). Keep the better of both. */
    private fun merge(old: StoreApp?, new: StoreApp): StoreApp =
        if (old == null || old.developer.isEmpty() || old.developer == new.developer) new
        else StoreApp(
            new.packageName, new.name, old.developer, new.iconUrl.ifEmpty { old.iconUrl }, new.rating, new.downloads, new.size,
            new.versionCode, new.versionName, new.offerType, new.isFree, new.compatible, new.shortDescription,
            new.description, new.screenshots, new.updatedOn, new.playOnly,
        )

    /** Looks for updates to installed apps. Safe to call often: one request for all apps. */
    suspend fun checkUpdates(context: Context): Boolean {
        init(context)
        checking = true
        try { return checkUpdatesNow() } finally { checking = false }
    }

    private suspend fun checkUpdatesNow(): Boolean {
        val apps = withContext(Dispatchers.IO) { readInstalled(appContext) }.also { installed = it }
        return runCatching {
            val found = store().details(apps.keys.toList())
                .filter { it.compatible && it.isFree && it.versionCode > (apps[it.packageName]?.versionCode ?: Long.MAX_VALUE) }
            found.forEach { details[it.packageName] = merge(details[it.packageName], it) }
            updates = found.sortedBy { apps[it.packageName]?.label?.lowercase() }
            saveUpdateCount(found.size)
            true
        }.onFailure { Log.w(TAG, "update check failed", it) }.getOrDefault(false).also { releaseIfIdle() }
    }

    private fun saveUpdateCount(n: Int) {
        updateCount = n
        prefs().edit().putInt(KEY_UPDATE_COUNT, n).apply()
    }

    // --- Install / update / uninstall ---

    /** Downloads [app] and hands it to Android's installer (which asks the user to confirm). */
    fun install(app: StoreApp) {
        val pkg = app.packageName
        if (app.playOnly) return
        if (tasks[pkg].let { it != null && it !is StoreTask.Failed }) return
        tasks[pkg] = StoreTask.Queued
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                downloads.withLock { downloadAndInstall(app) }
            } catch (e: CancellationException) {
                if (tasks[pkg] !is StoreTask.Installing) tasks.remove(pkg)
            } catch (e: Exception) {
                Log.w(TAG, "install $pkg failed", e)
                tasks[pkg] = StoreTask.Failed(describe(e))
            } finally {
                jobs.remove(pkg, coroutineContext[Job])
                StoreService.stopIfIdle(appContext)
            }
        }
        jobs[pkg] = job
        StoreService.start(appContext)
        job.start()
    }

    /** Updates everything the store can (apps that only run when the Play Store installed them are left to it). */
    fun updateAll() = updates.orEmpty().filterNot { it.playOnly }.forEach(::install)

    /** [pkg]'s page in the Play Store app. */
    fun playIntent(pkg: String): Intent =
        Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$pkg"))
            .setPackage("com.android.vending")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Stops a queued or running download, or gives up on an install still waiting for its confirmation. */
    fun cancel(pkg: String) {
        jobs.remove(pkg)?.cancel()
        if (tasks[pkg] is StoreTask.Installing) Installer.abandon(appContext, pkg)
        tasks.remove(pkg)
    }

    fun dismissError(pkg: String) { if (tasks[pkg] is StoreTask.Failed) tasks.remove(pkg) }

    fun uninstall(pkg: String) {
        tasks[pkg] = StoreTask.Uninstalling
        runCatching { Installer.uninstall(appContext, pkg) }.onFailure { tasks[pkg] = StoreTask.Failed(describe(it)) }
    }

    private suspend fun downloadAndInstall(app: StoreApp) = withContext(Dispatchers.IO) {
        val pkg = app.packageName
        if (!Installer.canInstall(appContext)) error("Allow Clean Launcher to install apps first")
        val started = SystemClock.uptimeMillis()
        val files = store().files(app)
        val resolved = SystemClock.uptimeMillis()
        val packed = try {
            transfer(pkg, files, packed = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A compressed copy that won't download or decode: fall back to the plain files.
            if (files.none { it.packed != null }) throw e
            Log.w(TAG, "compressed download of $pkg failed, retrying uncompressed", e)
            transfer(pkg, files, packed = false)
        }
        Log.i(TAG, "timing $pkg bytes=$packed raw=${files.sumOf { it.size }} files=${files.size} " +
            "resolve=${resolved - started}ms download=${SystemClock.uptimeMillis() - resolved}ms " +
            "total=${SystemClock.uptimeMillis() - started}ms")
    }

    /**
     * Downloads [files] all at once (as the Play Store does), each decoded on the fly (using its compressed copy
     * if [packed]) and streamed straight into an install session, then commits it. Expansion files (some games)
     * go where the app looks for them. Returns the bytes downloaded.
     */
    private suspend fun transfer(pkg: String, files: List<StoreFile>, packed: Boolean): Long = coroutineScope {
        val apks = files.filter { it.type == AppFile.Type.BASE || it.type == AppFile.Type.SPLIT }
        if (apks.isEmpty()) error("Google Play sent no app files")
        val total = files.sumOf { f -> f.packed?.takeIf { packed }?.size ?: f.size }
        val done = AtomicLong()
        var shown = 0L
        tasks[pkg] = StoreTask.Downloading(0, total)
        fun progress(n: Int) {
            val now = done.addAndGet(n.toLong())
            // Update the UI about every 1%, not per buffer.
            synchronized(done) {
                if (now - shown > total / 100) { shown = now; tasks[pkg] = StoreTask.Downloading(now, total) }
            }
        }
        val session = Installer.begin(appContext, pkg, apks.sumOf { it.size })
        try {
            val lanes = Semaphore(4)
            files.mapIndexed { i, f ->
                async {
                    lanes.withPermit {
                        if (f.type == AppFile.Type.OBB || f.type == AppFile.Type.PATCH) {
                            val obbDir = File(Environment.getExternalStorageDirectory(), "Android/obb/$pkg").apply { mkdirs() }
                            File(obbDir, f.name).outputStream().use { fetch(f, packed, it, ::progress) }
                        } else {
                            session.openWrite("$i-${f.name.ifEmpty { "${f.type}.apk" }}", 0, f.size.takeIf { it > 0 } ?: -1).use {
                                fetch(f, packed, it, ::progress)
                                session.fsync(it)
                            }
                        }
                    }
                }
            }.awaitAll()
            tasks[pkg] = StoreTask.Installing
            Installer.commit(appContext, pkg, session)
        } catch (e: Throwable) {
            Installer.abandon(appContext, pkg)
            throw e
        } finally {
            session.close()
        }
        done.get()
    }

    /** Downloads [f] (from its compressed copy if [packed]) into [out], checking its size and hash. */
    private suspend fun fetch(f: StoreFile, packed: Boolean, out: OutputStream, onRead: (Int) -> Unit) {
        val copy = f.packed?.takeIf { packed }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var written = 0L
        for (url in copy?.urls ?: listOf(f.url)) {
            val request = Request.Builder().url(url)
                // The bytes as stored: OkHttp would otherwise ask for gzip and quietly decode it before we do.
                .header("Accept-Encoding", "identity")
                .apply { if (f.cookies.isNotEmpty()) header("Cookie", f.cookies) }
                .build()
            store().httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed (HTTP ${response.code})")
                val raw = object : FilterInputStream(response.body.byteStream()) {
                    override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (it > 0) onRead(it) }
                }
                val input = when {
                    copy == null -> raw
                    copy.brotli -> BrotliInputStream(raw, 1 shl 16)
                    else -> GZIPInputStream(raw, 1 shl 16)
                }
                input.use {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = it.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                        written += n
                    }
                }
            }
        }
        if (f.size > 0 && written != f.size) throw IOException("Download was incomplete")
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (f.sha256.isNotEmpty() && !hash.equals(f.sha256, ignoreCase = true)) throw IOException("Download was damaged")
    }

    private fun onInstallerResult(pkg: String, uninstall: Boolean, ok: Boolean, message: String?) {
        when {
            ok -> tasks.remove(pkg)
            // Declined in the system popup: not an error.
            message == null || message.contains("abort", ignoreCase = true) -> tasks.remove(pkg)
            else -> tasks[pkg] = StoreTask.Failed(if (uninstall) "Couldn't uninstall" else "Couldn't install: $message")
        }
        refreshInstalled()
        StoreService.stopIfIdle(appContext)
    }

    /** Downloads are queued or running (what the foreground service waits for). */
    val downloading get() = jobs.isNotEmpty()

    // --- Client lifecycle ---

    private fun store() = PlayStore.get(appContext)

    private fun releaseIfIdle() {
        // Off the main thread: closing the client's TLS connections writes to the network.
        fun idle() = !panelOpen && jobs.isEmpty() && searchJob?.isActive != true
        if (idle()) scope.launch { if (idle()) PlayStore.release() }
    }

    /** An install or uninstall is waiting on Android's own confirmation screen (which covers the launcher). */
    val awaitingSystem get() = tasks.values.any { it is StoreTask.Installing || it is StoreTask.Uninstalling }

    private fun describe(t: Throwable): String = when (t) {
        is PlayException.RateLimited, is PlayException.ServerError -> "Google Play is busy. Try again in a minute."
        is PlayException.AppNotSupported -> "This app isn't available for this TV."
        is PlayException.AppNotPurchased, is PlayException.RequiresAccount -> "This app needs a Google account (paid or restricted)."
        is PlayException.NotFound, is PlayException.AppRemoved -> "This app is no longer on Google Play."
        is PlayException -> "Google Play didn't answer as expected. Try again later."
        is IOException -> if (t.message?.startsWith("Download") == true) t.message!! else "Can't reach Google Play. Check the internet connection."
        else -> t.message ?: "Something went wrong."
    }

    // --- Icons ---

    private val icons = object : LruCache<String, ImageBitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    private fun sized(url: String, px: Int, height: Boolean) = url.substringBefore('=') + if (height) "=h$px" else "=s$px"

    /** An already loaded image (see [image]), for drawing without a flash on recomposition. */
    fun peekImage(url: String, px: Int, height: Boolean = false): ImageBitmap? =
        if (url.isEmpty()) null else icons.get(sized(url, px, height))

    fun peekLocalIcon(pkg: String): ImageBitmap? = icons.get("pkg:$pkg")

    /**
     * An icon or screenshot at about [px] (Google's image server scales it, so only that much is downloaded and
     * decoded).
     */
    suspend fun image(url: String, px: Int, height: Boolean = false): ImageBitmap? {
        if (url.isEmpty()) return null
        val sized = sized(url, px, height)
        icons.get(sized)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                store().httpClient.newCall(Request.Builder().url(sized).build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    BitmapFactory.decodeStream(r.body.byteStream())?.asImageBitmap()
                }
            }.getOrNull()?.also { icons.put(sized, it) }
        }
    }

    /** An installed app's own icon at [px] (no network). */
    suspend fun localIcon(context: Context, pkg: String, px: Int): ImageBitmap? {
        val key = "pkg:$pkg"
        icons.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap() }.getOrNull()
                ?.also { icons.put(key, it) }
        }
    }

    /** The version of [pkg] installed on the TV, launchable or not; null if it isn't installed. */
    fun installedVersion(context: Context, pkg: String): Long? = runCatching {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }.getOrNull()

    /** Launches an installed app. */
    fun launchIntent(context: Context, pkg: String): Intent? {
        val pm: PackageManager = context.packageManager
        return (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
