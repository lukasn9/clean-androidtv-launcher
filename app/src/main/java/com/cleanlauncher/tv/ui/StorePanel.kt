package com.cleanlauncher.tv.ui

import android.content.Intent
import android.text.Html
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.store.Installer
import com.cleanlauncher.tv.store.StoreApp
import com.cleanlauncher.tv.store.StoreManager
import com.cleanlauncher.tv.store.StoreTask

/**
 * The App Store: search Google Play for TV apps, install, update and uninstall them.
 *
 * [app] null shows the home page (search, updates, installed apps); a package name shows that app's page.
 * Every install, update and uninstall goes through Android's own confirmation popup.
 */
@Composable
fun StorePanel(
    app: String?,
    onOpenApp: (String) -> Unit,
    onBack: () -> Unit,
    onStartIntent: (Intent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        StoreManager.panelOpen = true
        onDispose { StoreManager.panelOpen = false }
    }
    LaunchedEffect(Unit) { if (StoreManager.updates == null) StoreManager.checkUpdates(context) }

    // Install and update need the one-time "Install unknown apps" permission; without it, go grant it.
    fun guarded(action: () -> Unit) {
        if (Installer.canInstall(context)) action() else onStartIntent(Installer.allowInstallsIntent(context))
    }

    // The home page's focus, restored when coming back from an app page.
    val homeFocus = remember { HashMap<String, FocusRequester>() }
    var lastHomeFocus by remember { mutableStateOf<String?>(null) }

    AcrylicSurface(RoundedCornerShape(28.dp), modifier.size(820.dp, 500.dp)) {
        if (app == null) {
            StoreHome(
                requester = { homeFocus.getOrPut(it) { FocusRequester() } },
                restoreFocus = lastHomeFocus,
                onOpen = { key, pkg -> lastHomeFocus = key; onOpenApp(pkg) },
                onUpdateAll = { guarded(StoreManager::updateAll) },
            )
        } else {
            key(app) {
                AppPage(
                    pkg = app,
                    onBack = onBack,
                    onInstall = { a -> guarded { StoreManager.install(a) } },
                    onStartIntent = onStartIntent,
                )
            }
        }
    }
}

// --- Home page ---

@Composable
private fun StoreHome(
    requester: (String) -> FocusRequester,
    restoreFocus: String?,
    onOpen: (focusKey: String, pkg: String) -> Unit,
    onUpdateAll: () -> Unit,
) {
    val context = LocalContext.current
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var text by remember { mutableStateOf(StoreManager.query) }
    var focusResults by remember { mutableStateOf(false) }
    // Which row has focus, and the one focus was put on automatically (moved again if the updates arrive later).
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var autoFocusKey by remember { mutableStateOf<String?>(null) }
    fun Modifier.tracked(key: String) = focusRequester(requester(key)).onFocusChanged { if (it.isFocused) focusedKey = key }

    val results = StoreManager.results
    val updates = StoreManager.updates.orEmpty()
    val installed = remember(StoreManager.installed) { StoreManager.installed.values.sortedBy { it.label.lowercase() } }
    val showResults = StoreManager.query.isNotBlank()

    fun submit() {
        if (text.isBlank()) {
            if (StoreManager.query.isNotEmpty()) StoreManager.search("")
            focusManager.moveFocus(FocusDirection.Down)
            return
        }
        keyboard?.hide()
        if (text.trim() != StoreManager.query.trim() || results == null) {
            focusResults = true
            StoreManager.search(text)
        } else {
            focusManager.moveFocus(FocusDirection.Down)
        }
    }

    Column(Modifier.fillMaxSize().padding(22.dp)) {
        SearchField(
            text,
            { text = it; if (it.isBlank() && StoreManager.query.isNotEmpty()) StoreManager.search("") },
            field,
            onDone = ::submit,
            placeholder = "Search Google Play for TV apps",
        )
        Spacer(Modifier.height(16.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StoreManager.error?.let {
                Label(it, 14.sp, Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = ErrorColor)
                Spacer(Modifier.height(8.dp))
            }
            if (showResults) {
                when {
                    StoreManager.searching -> Hint("Searching Google Play…")
                    results.isNullOrEmpty() -> if (StoreManager.error == null) Hint("No TV apps found for “${StoreManager.query}”")
                    else -> {
                        SectionLabel("Results")
                        Spacer(Modifier.height(6.dp))
                        results.forEachIndexed { i, a ->
                            key(a.packageName) {
                                val focusKey = "r:${a.packageName}"
                                ResultRow(
                                    a,
                                    { onOpen(focusKey, a.packageName) },
                                    Modifier.tracked(if (i == 0) "r:first" else focusKey),
                                )
                            }
                        }
                    }
                }
            } else {
                // Updates
                Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(if (updates.isEmpty()) "Updates" else "Updates (${updates.size})", Modifier.weight(1f))
                    if (updates.size > 1 && updates.any { StoreManager.tasks[it.packageName] == null }) {
                        CapsuleButton("Update all", R.drawable.ic_download, onUpdateAll, Modifier.tracked("updateAll"), compact = true)
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    StoreManager.checking && updates.isEmpty() -> Hint("Checking for updates…")
                    updates.isEmpty() -> Hint(if (StoreManager.updates == null) "Couldn't check for updates." else "All apps are up to date.")
                    else -> updates.forEach { a ->
                        key(a.packageName) {
                            val focusKey = "u:${a.packageName}"
                            val from = StoreManager.installed[a.packageName]?.versionName.orEmpty()
                            AppRow(
                                title = a.name,
                                subtitle = listOf(from, a.versionName).filter { it.isNotEmpty() }.joinToString("  →  ").ifEmpty { "New version" },
                                status = rowStatus(a.packageName, a.versionCode, context),
                                icon = { StoreIcon(a.iconUrl, a.packageName, 34.dp) },
                                onClick = { onOpen(focusKey, a.packageName) },
                                modifier = Modifier.tracked(focusKey),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SectionLabel("Installed (${installed.size})")
                Spacer(Modifier.height(6.dp))
                installed.forEach { a ->
                    key(a.packageName) {
                        val focusKey = "i:${a.packageName}"
                        AppRow(
                            title = a.label,
                            subtitle = listOf(a.versionName, formatSize(context, a.size)).filter { it.isNotEmpty() }.joinToString("  ·  "),
                            status = StoreManager.tasks[a.packageName]?.let(::taskStatus),
                            icon = { StoreIcon(null, a.packageName, 34.dp) },
                            onClick = { onOpen(focusKey, a.packageName) },
                            modifier = Modifier.tracked(focusKey),
                        )
                    }
                }
            }
        }
    }

    // First focus: back where you were, else the first thing worth pressing (not the field: that raises the keyboard).
    fun firstKey() = when {
        showResults -> "r:first"
        updates.size > 1 -> "updateAll"
        updates.isNotEmpty() -> "u:${updates.first().packageName}"
        installed.isNotEmpty() -> "i:${installed.first().packageName}"
        else -> null
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (restoreFocus != null && runCatching { requester(restoreFocus).requestFocus() }.isSuccess) return@LaunchedEffect
        val key = firstKey()
        if (key != null && runCatching { requester(key).requestFocus() }.isSuccess) autoFocusKey = key
        else runCatching { field.requestFocus() }
    }
    // Updates found after the panel opened: they go above the installed apps, so move the untouched focus up to them.
    LaunchedEffect(updates.isNotEmpty()) {
        if (updates.isEmpty() || autoFocusKey == null || focusedKey != autoFocusKey) return@LaunchedEffect
        withFrameNanos { }
        val key = firstKey() ?: return@LaunchedEffect
        if (runCatching { requester(key).requestFocus() }.isSuccess) autoFocusKey = key
    }
    // After a search, jump to its results.
    LaunchedEffect(StoreManager.searching, results) {
        if (!focusResults || StoreManager.searching) return@LaunchedEffect
        focusResults = false
        withFrameNanos { }
        if (!results.isNullOrEmpty()) runCatching { requester("r:first").requestFocus() }
    }
}

@Composable
private fun ResultRow(a: StoreApp, onClick: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    AppRow(
        title = a.name,
        subtitle = listOfNotNull(
            a.developer.takeIf { it.isNotEmpty() },
            a.rating.takeIf { it > 0f }?.let { "★ %.1f".format(it) },
            a.downloads.takeIf { it.isNotEmpty() },
            a.size.takeIf { it > 0 }?.let { formatSize(context, it) },
        ).joinToString("  ·  "),
        status = rowStatus(a.packageName, a.versionCode, context),
        icon = { StoreIcon(a.iconUrl, a.packageName, 34.dp) },
        onClick = onClick,
        modifier = modifier,
    )
}

/** What a row shows on its right: an action word or the task's progress. */
private fun rowStatus(pkg: String, playVersion: Long, context: android.content.Context): String {
    StoreManager.tasks[pkg]?.let { return taskStatus(it) }
    val installed = StoreManager.installed[pkg]?.versionCode ?: StoreManager.installedVersion(context, pkg)
    return when {
        installed == null -> "Get"
        installed < playVersion -> "Update"
        else -> "Installed"
    }
}

private fun taskStatus(task: StoreTask): String = when (task) {
    StoreTask.Queued -> "Waiting"
    is StoreTask.Downloading -> "${(task.fraction * 100).toInt()}%"
    StoreTask.Installing -> "Installing"
    StoreTask.Uninstalling -> "Removing"
    is StoreTask.Failed -> "Failed"
}

/** A list row: icon, name and a detail line, with a status word on the right. White pill when focused. */
@Composable
private fun AppRow(
    title: String,
    subtitle: String,
    status: String?,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val content = if (focused) Color.Black else Palette.TextPrimary
    val secondary = if (focused) Color.Black.copy(alpha = 0.55f) else Palette.TextSecondary
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Label(title, 16.sp, color = content, weight = FontWeight.Medium)
            if (subtitle.isNotEmpty()) Label(subtitle, 12.sp, Modifier.padding(top = 2.dp), color = secondary)
        }
        status?.let {
            Box(
                Modifier
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (focused) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Label(it, 12.sp, color = content, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Label(text, 14.sp, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = Palette.TextSecondary)
}

// --- App page ---

@Composable
private fun AppPage(
    pkg: String,
    onBack: () -> Unit,
    onInstall: (StoreApp) -> Unit,
    onStartIntent: (Intent) -> Unit,
) {
    val context = LocalContext.current
    var app by remember { mutableStateOf(StoreManager.cached(pkg)) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(pkg) {
        app = StoreManager.details(pkg) ?: app
        loading = false
    }
    val installedApp = StoreManager.installed[pkg]
    val installedVersion = installedApp?.versionCode ?: StoreManager.installedVersion(context, pkg)
    val task = StoreManager.tasks[pkg]
    val a = app
    val primary = remember { FocusRequester() }
    val back = remember { FocusRequester() }

    Column(Modifier.fillMaxSize().padding(22.dp)) {
        // Header: back, icon, name and details.
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(R.drawable.ic_back, onBack, Modifier.focusRequester(back))
            Spacer(Modifier.width(18.dp))
            StoreIcon(a?.iconUrl, pkg, 72.dp, local = a == null)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Label(a?.name ?: installedApp?.label ?: pkg, 24.sp, weight = FontWeight.SemiBold)
                Label(a?.developer?.ifEmpty { null } ?: pkg, 14.sp, Modifier.padding(top = 2.dp), color = Palette.TextSecondary)
                val facts = listOfNotNull(
                    a?.rating?.takeIf { it > 0f }?.let { "★ %.1f".format(it) },
                    a?.downloads?.takeIf { it.isNotEmpty() }?.let { "$it downloads" },
                    a?.size?.takeIf { it > 0 }?.let { formatSize(context, it) },
                    a?.versionName?.takeIf { it.isNotEmpty() }?.let { "Version $it" },
                )
                if (facts.isNotEmpty()) Label(facts.joinToString("  ·  "), 13.sp, Modifier.padding(top = 4.dp), color = Palette.TextSecondary)
            }
        }
        Spacer(Modifier.height(18.dp))

        // Actions.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val canGet = a != null && a.compatible && a.isFree
            val launch = remember(installedVersion) { StoreManager.launchIntent(context, pkg) }
            when (task) {
                StoreTask.Queued, is StoreTask.Downloading -> ProgressCapsule(task, { StoreManager.cancel(pkg) }, Modifier.focusRequester(primary))
                StoreTask.Installing -> {
                    // Android's confirmation is up, or got left behind another screen: bring it back, or give up.
                    ActionButton("Show prompt", R.drawable.ic_download, { Installer.showPrompt(context, pkg) }, Modifier.focusRequester(primary))
                    ActionButton("Cancel", R.drawable.ic_close, { StoreManager.cancel(pkg) }, filled = false)
                    StatusText("Waiting for you to confirm the install…")
                }
                StoreTask.Uninstalling -> StatusText("Removing…")
                is StoreTask.Failed -> {
                    if (canGet) ActionButton("Try again", R.drawable.ic_refresh, { StoreManager.dismissError(pkg); onInstall(a!!) }, Modifier.focusRequester(primary))
                    StatusText(task.message, ErrorColor)
                }
                null -> {
                    val update = installedVersion != null && a != null && a.versionCode > installedVersion
                    // Apps that check their Play license must come from the Play Store itself.
                    val viaPlay = a?.playOnly == true
                    val get: () -> Unit = { if (viaPlay) onStartIntent(StoreManager.playIntent(pkg)) else onInstall(a!!) }
                    when {
                        installedVersion == null && canGet ->
                            ActionButton(if (viaPlay) "Install in Play Store" else "Install", R.drawable.ic_download, get, Modifier.focusRequester(primary))
                        update && canGet ->
                            ActionButton(if (viaPlay) "Update in Play Store" else "Update", R.drawable.ic_download, get, Modifier.focusRequester(primary))
                    }
                    if (installedVersion != null && launch != null) {
                        ActionButton(
                            "Open", R.drawable.ic_play, { onStartIntent(launch) },
                            if (!(update && canGet)) Modifier.focusRequester(primary) else Modifier,
                            filled = !(update && canGet),
                        )
                    }
                    if (installedApp != null && !installedApp.system) {
                        ActionButton("Uninstall", R.drawable.ic_trash, { StoreManager.uninstall(pkg) }, filled = false)
                    }
                    when {
                        loading && a == null -> StatusText("Loading…")
                        a == null && installedVersion == null -> StatusText(StoreManager.error ?: "Not available on Google Play for this TV.")
                        a == null -> {}
                        !a.isFree && installedVersion == null -> StatusText("Paid apps aren't supported.")
                        !a.compatible && installedVersion == null -> StatusText("Not available for this TV.")
                        viaPlay && canGet && (installedVersion == null || update) -> StatusText("This app only runs if Google Play installs it.")
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))

        // About.
        val description = remember(a?.description, a?.shortDescription) {
            val raw = a?.description?.ifEmpty { null } ?: a?.shortDescription.orEmpty()
            Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString().trim().replace(Regex("\n{2,}"), "\n")
        }
        if (description.isNotEmpty()) {
            BasicText(
                description,
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                style = TextStyle(color = Palette.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        val shots = a?.screenshots.orEmpty().take(3)
        if (shots.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                shots.forEach { Screenshot(it, 130.dp) }
            }
        }
    }

    // Focus the main action once it exists (details may still be loading), else Back.
    // Keyed on the kind of task, not its progress, so it refocuses when the buttons change (e.g. download -> confirm).
    LaunchedEffect(task?.let { it::class }, a != null, installedVersion) {
        withFrameNanos { }
        if (runCatching { primary.requestFocus() }.isFailure) runCatching { back.requestFocus() }
    }
}

@Composable
private fun ActionButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .height(44.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onClick)
            .focusable()
            .clip(RoundedCornerShape(22.dp))
            .background(
                when {
                    focused -> Color.White
                    filled -> Color.White.copy(alpha = 0.22f)
                    else -> Color.White.copy(alpha = 0.10f)
                },
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val c = if (focused) Color.Black else Color.White
        Image(painterResource(icon), null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(c))
        Label(text, 15.sp, color = c, weight = FontWeight.SemiBold)
    }
}

/** Download progress as a filling capsule; pressing it cancels. */
@Composable
private fun ProgressCapsule(task: StoreTask, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val fraction = (task as? StoreTask.Downloading)?.fraction ?: 0f
    Box(
        modifier
            .size(220.dp, 44.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onCancel)
            .focusable()
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = if (focused) 0.22f else 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(Color.White.copy(alpha = if (focused) 0.9f else 0.3f)),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val c = if (focused && fraction > 0.5f) Color.Black else Color.White
            if (focused) Image(painterResource(R.drawable.ic_close), null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(c))
            Label(
                when {
                    focused -> "Cancel"
                    task is StoreTask.Downloading -> "Downloading ${(fraction * 100).toInt()}%"
                    else -> "Waiting…"
                },
                15.sp, color = c, weight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun StatusText(text: String, color: Color = Palette.TextSecondary) {
    Label(text, 14.sp, Modifier.padding(horizontal = 6.dp), color = color)
}

// --- Images ---

/** A Play icon (or, for [local] or a missing URL, the installed app's own icon), with a placeholder while loading. */
@Composable
private fun StoreIcon(url: String?, pkg: String, size: Dp, local: Boolean = url.isNullOrEmpty()) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val useLocal = local || url.isNullOrEmpty()
    var image by remember(url, pkg, useLocal) {
        mutableStateOf(if (useLocal) StoreManager.peekLocalIcon(pkg) else StoreManager.peekImage(url!!, px))
    }
    LaunchedEffect(url, pkg, useLocal) {
        if (image == null) image = if (useLocal) StoreManager.localIcon(context, pkg, px) else StoreManager.image(url!!, px)
    }
    RoundedImage(image, Modifier.size(size), RoundedCornerShape(size * 0.22f))
}

@Composable
private fun Screenshot(url: String, height: Dp) {
    val px = with(LocalDensity.current) { height.roundToPx() }
    var image by remember(url) { mutableStateOf(StoreManager.peekImage(url, px, height = true)) }
    LaunchedEffect(url) { if (image == null) image = StoreManager.image(url, px, height = true) }
    val width = image?.let { height * (it.width.toFloat() / it.height) } ?: (height * 16f / 9f)
    RoundedImage(image, Modifier.size(width.coerceAtMost(260.dp), height), RoundedCornerShape(10.dp), ContentScale.Crop)
}

@Composable
private fun RoundedImage(image: ImageBitmap?, modifier: Modifier, shape: RoundedCornerShape, scale: ContentScale = ContentScale.Fit) {
    Box(modifier.clip(shape).background(if (image == null) Palette.TileFallback else Color.Transparent)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = scale, filterQuality = FilterQuality.Medium) }
    }
}

private val ErrorColor = Color(0xFFFF8A80)

private fun formatSize(context: android.content.Context, bytes: Long) =
    if (bytes <= 0) "" else Formatter.formatShortFileSize(context, bytes)
