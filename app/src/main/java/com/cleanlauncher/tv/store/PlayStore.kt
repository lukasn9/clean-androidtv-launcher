package com.cleanlauncher.tv.store

import android.content.Context
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.model.CompressionFormat
import com.aurora.gplayapi.model.Restriction
import com.aurora.gplayapi.session.DefaultPlaySessions
import com.aurora.gplayapi.web.PlayFormFactor
import com.aurora.gplayapi.web.WebPlayClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit

/** One app as the store shows it. [versionCode] is the version Play would deliver to this TV. */
class StoreApp(
    val packageName: String,
    val name: String,
    val developer: String,
    val iconUrl: String,
    val rating: Float,
    val downloads: String,
    val size: Long,
    val versionCode: Long,
    val versionName: String,
    val offerType: Int,
    val isFree: Boolean,
    val compatible: Boolean,
    val shortDescription: String,
    val description: String,
    val screenshots: List<String>,
    val updatedOn: String,
    /**
     * Checks its Play license on start (it declares CHECK_LICENSE): installed by anyone but the Play Store, it
     * refuses to run and sends you to Play. So the store hands these to the Play Store instead.
     */
    val playOnly: Boolean,
)

/**
 * A file to download for an install, with the cookies Play wants sent along. [packed] is the smaller compressed
 * copy Play offers of it, if any (what the Play Store itself downloads).
 */
class StoreFile(
    val name: String,
    val url: String,
    val size: Long,
    val sha256: String,
    val type: AppFile.Type,
    val cookies: String,
    val packed: Packed?,
)

/** A compressed copy of a [StoreFile]: one stream, or chunks each compressed on its own, decoded in order. */
class Packed(val brotli: Boolean, val urls: List<String>, val size: Long)

/**
 * The Google Play catalog without a Google account.
 *
 * Search goes through play.google.com's account-free web lane; details and downloads go through an anonymous
 * session registered as this TV (its real Build, features incl. leanback, screen and GL), so Play answers with
 * the TV build of each app and says which ones this TV can't run. Created on first use and dropped when the
 * store is idle, so the launcher carries none of it otherwise.
 */
class PlayStore private constructor(context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val engine = OkHttpEngine(http)
    private val locale = Locale.getDefault()
    private val device = DeviceRegistry.parse("native", deviceProperties(context))
    private val play = PlayClient(engine, DefaultPlaySessions(engine, device, locale))
    private val web = WebPlayClient(engine, locale, PlayFormFactor.TV)

    /** Matches for [query] that this TV can install, best first. */
    suspend fun search(query: String): List<StoreApp> = withContext(Dispatchers.IO) {
        val webApps = web.search.results(query).clusters.flatMap { it.apps }.distinctBy { it.packageName }.take(30)
        val found = webApps.map { it.packageName }
        details(found, webApps.associate { it.packageName to it.developerName }).filter { it.compatible }
            .sortedBy { found.indexOf(it.packageName) }
    }

    /**
     * Details as Play serves them to this TV, for any number of packages (unknown ones are left out).
     * The anonymous TV session names the seller ("Google Commerce Ltd") as every app's developer, so the real
     * name comes from the web lane: [developers] if the caller has them, else fetched alongside.
     */
    suspend fun details(packages: List<String>, developers: Map<String, String>? = null): List<StoreApp> = coroutineScope {
        if (packages.isEmpty()) return@coroutineScope emptyList()
        val names = async(Dispatchers.IO) {
            developers ?: runCatching { web.apps.details(packages).associate { it.packageName to it.developerName } }
                .getOrDefault(emptyMap())
        }
        val apps = withContext(Dispatchers.IO) { packages.chunked(50).flatMap { play.apps.details(it) } }
        val devs = names.await()
        apps.map { toStoreApp(it, devs[it.packageName]) }
    }

    /** The files to install [app] at the version Play serves (base and split APKs, any OBBs). */
    suspend fun files(app: StoreApp): List<StoreFile> = withContext(Dispatchers.IO) {
        val delivery = play.delivery.resolveDelivery(app.packageName, app.versionCode, app.offerType)
        val cookies = delivery.downloadAuthCookies.joinToString("; ") { "${it.name}=${it.value}" }
        delivery.files.filter { it.type != AppFile.Type.PATCH || it.url.isNotEmpty() }.map {
            StoreFile(it.name, it.url, it.size, it.sha256, it.type, cookies, packedOf(it))
        }
    }

    /** The smallest compressed copy of [f] in a format we can decode, if it's smaller than the file. */
    private fun packedOf(f: AppFile): Packed? =
        listOfNotNull(f.compression, f.alternateCompression).mapNotNull { c ->
            val format = CompressionFormat.fromValue(c.format) ?: return@mapNotNull null
            val chunked = format == CompressionFormat.CHUNKED_GZIP || format == CompressionFormat.CHUNKED_BROTLI
            val urls = if (chunked) c.chunks.map { it.url } else listOf(c.url)
            val size = c.size.takeIf { it > 0 } ?: c.chunks.sumOf { it.size }
            if (urls.isEmpty() || urls.any { it.isEmpty() } || size <= 0) return@mapNotNull null
            Packed(brotli = format == CompressionFormat.BROTLI || format == CompressionFormat.CHUNKED_BROTLI, urls, size)
        }.minByOrNull { it.size }?.takeIf { f.size <= 0 || it.size < f.size }

    /** The shared HTTP client, for downloading files and icons with the same connection pool. */
    val httpClient: OkHttpClient get() = http

    private fun toStoreApp(a: App, developer: String?) = StoreApp(
        packageName = a.packageName,
        name = a.displayName,
        developer = developer?.ifEmpty { null } ?: a.developerName.takeUnless { it == SELLER }.orEmpty(),
        iconUrl = a.iconArtwork.url,
        rating = a.rating.average,
        downloads = a.downloadString,
        size = a.size,
        versionCode = a.versionCode,
        versionName = a.versionName,
        offerType = a.offerType,
        isFree = a.isFree,
        compatible = a.restriction == Restriction.AVAILABLE && a.versionCode > 0,
        shortDescription = a.shortDescription,
        description = a.description,
        screenshots = a.screenshots.map { it.url }.filter { it.isNotEmpty() },
        updatedOn = a.updatedOn,
        playOnly = "com.android.vending.CHECK_LICENSE" in a.permissions,
    )

    companion object {
        private const val SELLER = "Google Commerce Ltd"

        @Volatile private var instance: PlayStore? = null

        fun get(context: Context): PlayStore =
            instance ?: synchronized(this) { instance ?: PlayStore(context.applicationContext).also { instance = it } }

        /** Drops the client (and its session) so an idle launcher holds none of it. */
        fun release() = synchronized(this) {
            instance?.http?.let { it.dispatcher.executorService.shutdown(); it.connectionPool.evictAll() }
            instance = null
        }

        /**
         * This TV's properties, read once and kept in a file: reading them creates throwaway GL contexts, and a
         * stable set keeps Play's view of the device the same between runs.
         */
        private fun deviceProperties(context: Context): Properties {
            val file = File(context.filesDir, "store-device.properties")
            val props = Properties()
            if (file.exists()) runCatching { file.inputStream().use(props::load) }
            if (props.isEmpty || props.getProperty("Build.FINGERPRINT") != android.os.Build.FINGERPRINT) {
                props.clear()
                props.putAll(NativeDeviceProperties.read(context))
                runCatching { file.outputStream().use { props.store(it, null) } }
            }
            return props
        }
    }
}
