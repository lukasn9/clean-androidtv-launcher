package com.cleanlauncher.tv.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.FilterQuality
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cleanlauncher.tv.SavedLayout
import com.cleanlauncher.tv.SortMode
import com.cleanlauncher.tv.WallpaperImages
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.AppRepository
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.Backgrounds
import com.cleanlauncher.tv.HomeData
import com.cleanlauncher.tv.Wallpaper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Date

/** Focus changes must not trigger Compose's own scroll-into-view; [HomeScreen] positions rows itself. */
@OptIn(ExperimentalFoundationApi::class)
private val NoAutoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** Something outside the screen (the remote-key service) asked to open a panel. [seq] makes repeats distinct. */
enum class OpenTarget { NavBar, Settings }
data class OpenRequest(val target: OpenTarget, val seq: Int)

/** What sits on top of the home grid. Only one at a time. */
sealed interface Overlay {
    data object None : Overlay
    data object Nav : Overlay
    /** [fromNav]: closing goes back to the navbar rather than straight to the grid. */
    data class Search(val fromNav: Boolean) : Overlay
    data class Settings(val page: SettingsPage, val fromNav: Boolean) : Overlay
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    repository: AppRepository,
    artwork: ArtworkLoader,
    reloadSignal: Int,
    homeSignal: Int,
    openRequest: OpenRequest?,
    onLaunch: (AppEntry, IntRect?) -> Unit,
    onAppInfo: (AppEntry) -> Unit,
    onStartIntent: (Intent) -> Unit,
) {
    var data by remember { mutableStateOf(HomeData.Empty) }
    var layouts by remember { mutableStateOf<List<SavedLayout>>(emptyList()) }
    val apps = data.visible
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var movingKey by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var overlay by remember { mutableStateOf<Overlay>(Overlay.None) }
    var focusFirstOnClose by remember { mutableStateOf(false) }
    var wallpaper by remember { mutableStateOf(Backgrounds.byId(repository.backgroundId())) }
    fun setWallpaper(w: Wallpaper) { wallpaper = w }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun focus(key: String?) { key?.let { runCatching { requesterFor(it).requestFocus() } } }
    fun reloadNow() { data = repository.load() }

    LaunchedEffect(reloadSignal) {
        if (movingKey != null) return@LaunchedEffect // don't yank the grid out from under a move
        data = withContext(Dispatchers.IO) { repository.load() }
        layouts = repository.layouts()
    }

    // Panels never survive the launcher leaving the screen: sleep, power-on, switching source or opening an app.
    // Bumping [panelEpoch] rebuilds the panels hidden, so nothing animates out when the screen comes back.
    var panelEpoch by remember { mutableIntStateOf(0) }
    fun dismissPanels() {
        if (overlay == Overlay.None && menuFor == null) return
        overlay = Overlay.None
        menuFor = null
        panelEpoch++
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) dismissPanels() }
        val screenOff = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = dismissPanels()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(context, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.unregisterReceiver(screenOff)
        }
    }

    // First focus once apps exist (and again if the focused app disappeared).
    LaunchedEffect(apps.isNotEmpty()) {
        if (apps.isEmpty()) return@LaunchedEffect
        withFrameNanos { } // let the tiles attach before asking for focus
        if (focusedKey == null || apps.none { it.key == focusedKey }) focus(apps.first().key)
    }

    val focusedIndex = apps.indexOfFirst { it.key == focusedKey }.coerceAtLeast(0)
    val focusedRow = focusedIndex / Columns
    val focusedEntry = apps.getOrNull(focusedIndex)

    // tvOS-style scrolling: first row keeps the shelf in view; any lower row slides the shelf away
    // and parks the focused row at a fixed height.
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(focusedRow) {
        val target = if (focusedRow == 0) 0 else with(density) {
            (Dimens.ShelfHeight + Dimens.RowPitch * focusedRow - Dimens.ScrolledRowTop).roundToPx()
        }
        scroll.animateScrollTo(target, tween(480, easing = FastOutSlowInEasing))
    }

    fun endMove() {
        movingKey = null
        repository.saveOrder(apps.map(AppEntry::key)) // also switches sorting to Custom
        data = data.copy(sort = SortMode.Custom)
    }

    fun closeOverlay() {
        overlay = when (val o = overlay) {
            is Overlay.Search -> if (o.fromNav) Overlay.Nav else Overlay.None
            is Overlay.Settings -> when {
                o.page != SettingsPage.Root -> o.copy(page = SettingsPage.Root)
                o.fromNav -> Overlay.Nav
                else -> Overlay.None
            }
            else -> Overlay.None
        }
    }

    // Home pressed while the launcher is already on screen: close a panel, else jump to the first app,
    // and from the first app open the navbar.
    LaunchedEffect(homeSignal) {
        if (homeSignal == 0 || apps.isEmpty()) return@LaunchedEffect
        menuFor = null
        if (movingKey != null) endMove()
        when {
            overlay != Overlay.None -> overlay = Overlay.None
            focusedIndex != 0 || scroll.value != 0 -> focus(apps.first().key)
            else -> overlay = Overlay.Nav
        }
    }

    // Hold Home / the Settings key, via the remote-key service.
    LaunchedEffect(openRequest) {
        val request = openRequest ?: return@LaunchedEffect
        menuFor = null
        if (movingKey != null) endMove()
        overlay = when (request.target) {
            OpenTarget.NavBar -> if (overlay == Overlay.Nav) Overlay.None else Overlay.Nav
            OpenTarget.Settings -> Overlay.Settings(SettingsPage.Root, fromNav = false)
        }
    }

    // Give focus back to the grid when the last panel closes.
    LaunchedEffect(overlay == Overlay.None) {
        if (overlay != Overlay.None || apps.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        if (focusFirstOnClose) { focusFirstOnClose = false; focus(apps.first().key) } else focus(focusedKey ?: apps.first().key)
    }

    BackHandler { focus(apps.firstOrNull()?.key) }
    BackHandler(enabled = movingKey != null) { endMove() }
    BackHandler(enabled = overlay != Overlay.None) { closeOverlay() }

    val settingsActions = object : SettingsActions {
        override fun openPage(page: SettingsPage) { (overlay as? Overlay.Settings)?.let { overlay = it.copy(page = page) } }
        override fun back() = closeOverlay()
        override fun androidSettings() {
            overlay = Overlay.None
            onStartIntent(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        override fun selectWallpaper(wallpaper: Wallpaper) { setWallpaper(wallpaper); repository.setBackgroundId(wallpaper.id) }
        override fun setShowAll(on: Boolean) { repository.setShowAll(on); reloadNow() }
        override fun setShown(key: String, shown: Boolean) { repository.setShown(key, shown); reloadNow() }
        override fun setSort(mode: SortMode) { repository.setSortMode(mode); reloadNow() }
        override fun saveLayout() { repository.saveLayout(); layouts = repository.layouts() }
        override fun applyLayout(id: String) {
            repository.applyLayout(id)
            reloadNow()
            setWallpaper(Backgrounds.byId(repository.backgroundId()))
        }
        override fun deleteLayout(id: String) { repository.deleteLayout(id); layouts = repository.layouts() }
    }

    val backdrop = rememberGraphicsLayer()
    val gridFocusable = overlay == Overlay.None

    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        // Everything in here is what the glass panels blur.
        Box(
            Modifier
                .fillMaxSize()
                .recordInto(backdrop)
                .onPreviewKeyEvent { ev ->
                    if (!gridFocusable) return@onPreviewKeyEvent false
                    val moving = movingKey
                    if (moving == null) {
                        // Left from the first column opens the navbar.
                        if (ev.key == Key.DirectionLeft && ev.type == KeyEventType.KeyDown &&
                            focusedIndex % Columns == 0 && apps.isNotEmpty()
                        ) {
                            overlay = Overlay.Nav
                            return@onPreviewKeyEvent true
                        }
                        return@onPreviewKeyEvent false
                    }
                    // In move mode the arrows move the app, not the focus.
                    val delta = when (ev.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        Key.DirectionUp -> -Columns
                        Key.DirectionDown -> Columns
                        else -> return@onPreviewKeyEvent false
                    }
                    if (ev.type == KeyEventType.KeyDown) {
                        val from = apps.indexOfFirst { it.key == moving }
                        val to = (from + delta).coerceIn(0, apps.lastIndex)
                        if (from >= 0 && to != from) {
                            data = data.copy(visible = apps.toMutableList().apply { add(to, removeAt(from)) })
                        }
                    }
                    true
                },
        ) {
            WallpaperLayer(wallpaper)

            CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Shelf(focusedEntry, moving = movingKey != null)
                    AppGrid(apps) { entry ->
                        AppTile(
                            entry = entry,
                            art = rememberArtwork(artwork, entry),
                            focused = entry.key == focusedKey && gridFocusable,
                            moving = entry.key == movingKey,
                            focusRequester = requesterFor(entry.key),
                            focusEnabled = gridFocusable,
                            onFocused = { focusedKey = entry.key },
                            onSelect = { bounds -> if (movingKey != null) endMove() else onLaunch(entry, bounds) },
                            onLongPress = { if (movingKey == null) menuFor = entry },
                            modifier = Modifier.slideToPlace(),
                        )
                    }
                    // Room for the last row to scroll up to the parked position.
                    Spacer(Modifier.height(260.dp))
                }
            }
        }

        key(panelEpoch) { CompositionLocalProvider(LocalBackdrop provides backdrop) {
            // Dim the home screen behind any panel.
            val dim by animateFloatAsState(if (overlay == Overlay.None) 0f else 0.45f, tween(260), label = "dim")
            if (dim > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(Color.Black))

            AnimatedVisibility(
                visible = overlay == Overlay.Nav,
                enter = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 500f)) { -it / 2 } + fadeIn(tween(180)),
                exit = slideOutHorizontally(tween(200)) { -it / 2 } + fadeOut(tween(160)),
            ) {
                NavBar(
                    pinned = data.pinned,
                    artwork = artwork,
                    onSearch = { overlay = Overlay.Search(fromNav = true) },
                    onHome = { focusFirstOnClose = true; overlay = Overlay.None },
                    onSettings = { overlay = Overlay.Settings(SettingsPage.Root, fromNav = true) },
                    onLaunch = { overlay = Overlay.None; onLaunch(it, null) },
                    onClose = { overlay = Overlay.None },
                    modifier = Modifier.padding(16.dp),
                )
            }

            val panelEnter = fadeIn(tween(180)) + scaleIn(tween(220), initialScale = 0.94f)
            val panelExit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.96f)
            AnimatedVisibility(
                visible = overlay is Overlay.Search,
                enter = panelEnter,
                exit = panelExit,
                modifier = Modifier.align(Alignment.Center),
            ) {
                SearchPanel(
                    apps = data.all,
                    artwork = artwork,
                    onLaunchApp = { overlay = Overlay.None; onLaunch(it, null) },
                    onSetting = { hit ->
                        when (val t = hit.target) {
                            is SettingTarget.Launcher -> overlay = Overlay.Settings(t.page, fromNav = true)
                            is SettingTarget.System -> { overlay = Overlay.None; onStartIntent(t.intent) }
                        }
                    },
                )
            }

            val settings = overlay as? Overlay.Settings
            AnimatedVisibility(
                visible = settings != null,
                enter = panelEnter,
                exit = panelExit,
                modifier = Modifier.align(Alignment.Center),
            ) {
                // Keep showing the last page while the exit animation runs.
                var page by remember { mutableStateOf(SettingsPage.Root) }
                settings?.let { page = it.page }
                SettingsPanel(
                    page = page,
                    wallpaper = wallpaper,
                    home = data,
                    layouts = layouts,
                    artwork = artwork,
                    actions = settingsActions,
                )
            }
        } }
    }

    menuFor?.let { entry ->
        val isPinned = data.pinned.any { it.key == entry.key }
        AppMenu(
            entry = entry,
            hiddenCount = data.hiddenCount,
            isPinned = isPinned,
            onDismiss = { menuFor = null },
            onTogglePin = {
                menuFor = null
                if (isPinned) repository.unpin(entry.key) else repository.pin(entry.key)
                reloadNow()
            },
            onMove = { menuFor = null; movingKey = entry.key },
            onHide = {
                menuFor = null
                val index = apps.indexOf(entry)
                repository.hide(entry.key)
                reloadNow()
                focus(data.visible.getOrNull(index.coerceAtMost(data.visible.lastIndex))?.key)
            },
            onInfo = { menuFor = null; onAppInfo(entry) },
            onShowHidden = {
                menuFor = null
                repository.unhideAll()
                reloadNow()
            },
        )
    }
}

/** The chosen background, cross-faded on change, with a soft darkening toward the bottom rows. */
@Composable
private fun WallpaperLayer(wallpaper: Wallpaper) {
    Crossfade(targetState = wallpaper, animationSpec = tween(500), label = "wallpaper") { w ->
        Box(Modifier.fillMaxSize().drawBehind { drawRect(w.brush(size.width, size.height)) }) {
            if (w is Wallpaper.Image) WallpaperImage(w)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f))),
    )
}

/** A photo background, decoded for this screen size and centre-cropped if its shape differs from the screen's. */
@Composable
private fun WallpaperImage(image: Wallpaper.Image) {
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val bitmap by produceState(WallpaperImages.peekFull(image), image.asset, w, h) {
            if (value == null) value = withContext(Dispatchers.IO) { WallpaperImages.full(context, image, w, h) }
        }
        bitmap?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        }
    }
}

/** The area above the first row: the clock, or move-mode instructions. */
@Composable
private fun Shelf(focused: AppEntry?, moving: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(Dimens.ShelfHeight)
            .padding(start = Dimens.ScreenMargin, end = Dimens.ScreenMargin, bottom = 30.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        if (moving && focused != null) {
            Column {
                Label("Moving ${focused.label}", 30.sp, weight = FontWeight.SemiBold, shadow = true)
                Label(
                    "Use the arrows to place it, then press OK.",
                    15.sp,
                    color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            Clock()
        }
    }
}

/** Fixed 5-column grid, centred. One parent for all tiles so a tile keeps focus while it moves rows. */
@Composable
private fun AppGrid(apps: List<AppEntry>, tile: @Composable (AppEntry) -> Unit) {
    Layout(
        content = { apps.forEach { entry -> key(entry.key) { tile(entry) } } },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val cellW = Dimens.TileWidth.roundToPx()
        val cellH = (Dimens.TileHeight + Dimens.LabelArea).roundToPx()
        val gap = Dimens.ColumnGap.roundToPx()
        val rowGap = Dimens.RowGap.roundToPx()
        val gridW = Columns * cellW + (Columns - 1) * gap
        val left = ((constraints.maxWidth - gridW) / 2).coerceAtLeast(0)
        val placeables = measurables.map { it.measure(Constraints.fixed(cellW, cellH)) }
        val rows = (placeables.size + Columns - 1) / Columns
        val height = if (rows == 0) 0 else rows * cellH + (rows - 1) * rowGap
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { i, p ->
                p.place(left + (i % Columns) * (cellW + gap), (i / Columns) * (cellH + rowGap))
            }
        }
    }
}

/** Large time with the date under it: the only thing on the shelf. Follows the system 12/24h setting. */
@Composable
private fun Clock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }
    val time = remember(context) { DateFormat.getTimeFormat(context) }
    val date = remember(context) {
        val locale = context.resources.configuration.locales[0]
        java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    }
    Column(modifier) {
        Label(time.format(Date(now)), 64.sp, weight = FontWeight.Light, shadow = true)
        Label(date.format(Date(now)), 17.sp, color = Color.White.copy(alpha = 0.72f), weight = FontWeight.Medium, shadow = true)
    }
}
