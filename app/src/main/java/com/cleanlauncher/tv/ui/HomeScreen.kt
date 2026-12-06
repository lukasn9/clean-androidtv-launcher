package com.cleanlauncher.tv.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animateDpAsState
import com.cleanlauncher.tv.HomeStyle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import com.cleanlauncher.tv.screensaver.DimLevel
import com.cleanlauncher.tv.store.StoreManager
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
import com.cleanlauncher.tv.screensaver.Screensaver
import com.cleanlauncher.tv.screensaver.ScreensaverPreviewActivity
import com.cleanlauncher.tv.system.TvSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.Dp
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
enum class OpenTarget { NavBar, Settings, Inputs, Store }
/** [app]: for [OpenTarget.Store], an app page to open straight away. */
data class OpenRequest(val target: OpenTarget, val seq: Int, val app: String? = null)

/** What sits on top of the home grid. Only one at a time. */
sealed interface Overlay {
    data object None : Overlay
    data object Nav : Overlay
    /** [fromNav]: closing goes back to the navbar rather than straight to the grid. */
    data class Search(val fromNav: Boolean) : Overlay
    data class Settings(val page: SettingsPage, val fromNav: Boolean) : Overlay
    /** The source switcher. */
    data class Inputs(val fromNav: Boolean) : Overlay
    /** The App Store: its home page, or [app]'s page ([appFromHome]: Back returns to the store's home page). */
    data class Store(val app: String?, val fromNav: Boolean, val appFromHome: Boolean = false) : Overlay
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
    var showNames by remember { mutableStateOf(repository.showNames()) }
    var wallpaperDim by remember { mutableStateOf(repository.wallpaperDim()) }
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
    var keepPanelsOnStop by remember { mutableStateOf(false) }
    fun dismissPanels() {
        if (overlay == Overlay.None && menuFor == null) return
        overlay = Overlay.None
        menuFor = null
        panelEpoch++
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                when {
                    keepPanelsOnStop -> keepPanelsOnStop = false
                    // The store's install/uninstall confirmation covers the screen; come back to the store after it.
                    overlay is Overlay.Store && StoreManager.awaitingSystem -> {}
                    else -> dismissPanels()
                }
            }
        }
        val screenOff = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { keepPanelsOnStop = false; dismissPanels() }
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
    val focusedEntry = apps.getOrNull(focusedIndex)
    val isRow = data.style == HomeStyle.Row
    val focusedRow = if (isRow) 0 else focusedIndex / Columns

    // tvOS-style scrolling: first row keeps the shelf in view; any lower row slides the shelf away
    // and parks the focused row at a fixed height.
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(focusedRow) {
        val target = if (focusedRow == 0) 0 else with(density) {
            (Dimens.ShelfHeight + Dimens.rowPitch(showNames) * focusedRow - Dimens.ScrolledRowTop).roundToPx()
        }
        scroll.animateScrollTo(target, tween(340, easing = Decelerate))
    }

    // Single-row mode: the focused app sits in the second slot (the first while at the start), so you always
    // see one app behind you and the rest ahead.
    val rowScroll = rememberScrollState()
    LaunchedEffect(focusedIndex, isRow) {
        if (!isRow) return@LaunchedEffect
        val target = with(density) { ((Dimens.TileWidth + Dimens.ColumnGap) * (focusedIndex - 1).coerceAtLeast(0)).roundToPx() }
        rowScroll.animateScrollTo(target, tween(300, easing = Decelerate))
    }

    fun endMove() {
        movingKey = null
        repository.saveOrder(apps.map(AppEntry::key)) // also switches sorting to Custom
        data = data.copy(sort = SortMode.Custom)
    }

    fun closeOverlay() {
        overlay = when (val o = overlay) {
            is Overlay.Search -> if (o.fromNav) Overlay.Nav else Overlay.None
            is Overlay.Inputs -> if (o.fromNav) Overlay.Nav else Overlay.None
            is Overlay.Store -> when {
                o.app != null && o.appFromHome -> o.copy(app = null)
                o.fromNav -> Overlay.Nav
                else -> Overlay.None
            }
            is Overlay.Settings -> when {
                o.page != SettingsPage.Root -> o.copy(page = o.page.parent ?: SettingsPage.Root)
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
            // Decided by focus alone: right after moving back to the first app its scroll is still animating home,
            // and that must not count as "not at the start" (Home would then do nothing visible).
            focusedIndex != 0 -> focus(apps.first().key)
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
            OpenTarget.Inputs -> if (overlay is Overlay.Inputs) Overlay.None else Overlay.Inputs(fromNav = false)
            OpenTarget.Store -> Overlay.Store(app = request.app, fromNav = false)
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
        override fun setHomeStyle(style: HomeStyle) { repository.setHomeStyle(style); reloadNow() }
        override fun setShowNames(show: Boolean) { repository.setShowNames(show); showNames = show }
        override fun setWallpaperDim(level: DimLevel) { repository.setWallpaperDim(level); wallpaperDim = level }
        override fun startIntent(intent: Intent) {
            overlay = Overlay.None
            onStartIntent(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        override fun switchInput(source: TvSource) {
            overlay = Overlay.None
            repository.setLastInput(source.id)
            onStartIntent(Intent(source.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        override fun previewScreensaver() {
            keepPanelsOnStop = true // come back to Settings after the preview
            // The real thing (whichever screensaver is selected) where the TV can start it; else our own preview.
            onStartIntent(Screensaver(context).startNowIntent() ?: Intent(context, ScreensaverPreviewActivity::class.java))
        }
    }

    val backdrop = rememberGraphicsLayer()
    val glass = rememberGraphicsLayer()
    val dimmed = rememberGraphicsLayer()
    // Darkens the home screen behind any panel (drawn by recordInto, see there).
    val dim = animateFloatAsState(if (overlay == Overlay.None) 0f else 0.45f, tween(200), label = "dim")
    val gridFocusable = overlay == Overlay.None

    // No background of its own: the wallpaper covers the screen (the window behind it is black). Every full-screen
    // fill costs a few ms per frame on TV GPUs.
    Box(Modifier.fillMaxSize()) {
        // Everything in here is what the glass panels blur.
        Box(
            Modifier
                .fillMaxSize()
                .recordInto(backdrop, glass, dimmed) { dim.value }
                .onPreviewKeyEvent { ev ->
                    if (!gridFocusable) return@onPreviewKeyEvent false
                    val moving = movingKey
                    if (moving == null) {
                        // Left from the first column opens the navbar.
                        if (ev.key == Key.DirectionLeft && ev.type == KeyEventType.KeyDown &&
                            (if (isRow) focusedIndex == 0 else focusedIndex % Columns == 0) && apps.isNotEmpty()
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
                        Key.DirectionUp -> if (isRow) 0 else -Columns
                        Key.DirectionDown -> if (isRow) 0 else Columns
                        else -> return@onPreviewKeyEvent false
                    }
                    if (ev.type == KeyEventType.KeyDown) {
                        val from = apps.indexOfFirst { it.key == moving }
                        val to = (from + delta).coerceIn(0, apps.lastIndex)
                        if (from >= 0 && delta != 0 && to != from) {
                            data = data.copy(visible = apps.toMutableList().apply { add(to, removeAt(from)) })
                        }
                    }
                    true
                },
        ) {
            WallpaperLayer(wallpaper, wallpaperDim.amount)

            val tile: @Composable (AppEntry) -> Unit = { entry ->
                AppTile(
                    entry = entry,
                    art = rememberArtwork(artwork, entry),
                    focused = entry.key == focusedKey && gridFocusable,
                    moving = entry.key == movingKey,
                    focusRequester = requesterFor(entry.key),
                    focusEnabled = gridFocusable,
                    showName = showNames,
                    onFocused = { focusedKey = entry.key },
                    onSelect = { bounds -> if (movingKey != null) endMove() else onLaunch(entry, bounds) },
                    onLongPress = { if (movingKey == null) menuFor = entry },
                    modifier = Modifier.slideToPlace(),
                )
            }
            CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
                if (isRow) {
                    Column(Modifier.fillMaxSize()) {
                        Shelf(focusedEntry, movingKey != null, start = 36.dp, bottom = 64.dp, Modifier.weight(1f))
                        PageDots(apps.size, focusedIndex, Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(2.dp))
                        Box(Modifier.fillMaxWidth().horizontalScroll(rowScroll)) { AppRow(apps, showNames, tile) }
                        Spacer(Modifier.height(2.dp))
                    }
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                        Shelf(focusedEntry, movingKey != null, start = Dimens.ScreenMargin, bottom = 34.dp)
                        AppGrid(apps, showNames, tile)
                        // Room for the last row to scroll up to the parked position.
                        Spacer(Modifier.height(260.dp))
                    }
                }
            }
        }

        key(panelEpoch) { CompositionLocalProvider(LocalBackdrop provides glass) {
            // Dim the home screen behind any panel.
            // Fades here use [fadeAlpha] rather than fadeIn/fadeOut: those fade through a full offscreen copy of the
            // panel every frame, which TV GPUs can't afford (and navbar -> Settings ran two at once).

            // Going from the navbar to a panel, the navbar just goes: one glass panel animating at a time.
            val navExit = if (overlay == Overlay.None) slideOutHorizontally(tween(160)) { -it / 2 } else ExitTransition.None
            AnimatedVisibility(
                visible = overlay == Overlay.Nav,
                enter = slideInHorizontally(tween(240, easing = Decelerate)) { -it / 2 },
                exit = navExit,
            ) {
                NavBar(
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp).fadeAlpha(this, inMillis = 150, outMillis = 130),
                    pinned = data.pinned,
                    artwork = artwork,
                    onSearch = { overlay = Overlay.Search(fromNav = true) },
                    onInputs = { overlay = Overlay.Inputs(fromNav = true) },
                    onStore = { StoreManager.search(""); overlay = Overlay.Store(app = null, fromNav = true) },
                    onHome = { focusFirstOnClose = true; overlay = Overlay.None },
                    onSettings = { overlay = Overlay.Settings(SettingsPage.Root, fromNav = true) },
                    onLaunch = { overlay = Overlay.None; onLaunch(it, null) },
                    onClose = { overlay = Overlay.None },
                )
            }

            val panelEnter = scaleIn(tween(180, easing = Decelerate), initialScale = 0.94f)
            val panelExit = scaleOut(tween(120), targetScale = 0.96f)
            AnimatedVisibility(
                visible = overlay is Overlay.Search,
                enter = panelEnter,
                exit = panelExit,
                modifier = Modifier.align(Alignment.Center),
            ) {
                SearchPanel(
                    modifier = Modifier.fadeAlpha(this, inMillis = 150, outMillis = 120),
                    apps = data.all,
                    artwork = artwork,
                    onLaunchApp = { overlay = Overlay.None; onLaunch(it, null) },
                    onSetting = { hit ->
                        when (val t = hit.target) {
                            is SettingTarget.Launcher -> overlay = Overlay.Settings(t.page, fromNav = true)
                            is SettingTarget.System -> { overlay = Overlay.None; onStartIntent(t.intent) }
                            SettingTarget.Store -> { StoreManager.search(""); overlay = Overlay.Store(app = null, fromNav = true) }
                        }
                    },
                    onStoreSearch = { q -> StoreManager.search(q); overlay = Overlay.Store(app = null, fromNav = true) },
                )
            }

            AnimatedVisibility(
                visible = overlay is Overlay.Inputs,
                enter = panelEnter,
                exit = panelExit,
                modifier = Modifier.align(Alignment.Center),
            ) {
                InputsPanel(
                    modifier = Modifier.fadeAlpha(this, inMillis = 150, outMillis = 120),
                    lastInput = remember { repository.lastInput() },
                    onSwitch = settingsActions::switchInput,
                    onClose = ::closeOverlay,
                )
            }

            val store = overlay as? Overlay.Store
            AnimatedVisibility(
                visible = store != null,
                enter = panelEnter,
                exit = panelExit,
                modifier = Modifier.align(Alignment.Center),
            ) {
                // Keep showing the last page while the exit animation runs.
                var app by remember { mutableStateOf<String?>(null) }
                store?.let { app = it.app }
                StorePanel(
                    modifier = Modifier.fadeAlpha(this, inMillis = 150, outMillis = 120),
                    app = app,
                    onOpenApp = { pkg -> (overlay as? Overlay.Store)?.let { overlay = it.copy(app = pkg, appFromHome = true) } },
                    onBack = ::closeOverlay,
                    onStartIntent = { overlay = Overlay.None; onStartIntent(it) },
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
                    modifier = Modifier.fadeAlpha(this, inMillis = 150, outMillis = 120),
                    page = page,
                    wallpaper = wallpaper,
                    home = data,
                    showNames = showNames,
                    wallpaperDim = wallpaperDim,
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
private fun WallpaperLayer(wallpaper: Wallpaper, dim: Float) {
    // Darkening is a colour filter on the wallpaper's own draw (no extra full-screen layer for the GPU to fill).
    val dimAmount by animateFloatAsState(dim, tween(250), label = "wallpaperDim")
    val filter = if (dimAmount <= 0.001f) null else (1f - dimAmount).let { ColorFilter.tint(Color(it, it, it), BlendMode.Modulate) }
    // Cross-fade without the full-screen offscreen copies Crossfade would make (see fadeAlpha).
    AnimatedContent(
        targetState = wallpaper,
        transitionSpec = { (EnterTransition.None togetherWith ExitTransition.None).using(null) },
        label = "wallpaper",
    ) { w ->
        Box(
            Modifier
                .fillMaxSize()
                .fadeAlpha(this, inMillis = 500, outMillis = 500),
        ) {
            if (w is Wallpaper.Image) WallpaperImage(w, filter)
            else Box(Modifier.fillMaxSize().drawBehind { drawRect(w.brush(size.width, size.height), colorFilter = filter) })
        }
    }
    // Only the lower half gets the darkening, so the top half isn't filled twice.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.5f)
                .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f))),
        )
    }
}

/** A photo background, decoded for this screen size and centre-cropped if its shape differs from the screen's. */
@Composable
private fun WallpaperImage(image: Wallpaper.Image, filter: ColorFilter?) {
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val bitmap by produceState(WallpaperImages.peekFull(image), image.asset, w, h) {
            if (value == null) value = withContext(Dispatchers.IO) { WallpaperImages.full(context, image, w, h) }
        }
        val loaded = bitmap
        if (loaded != null) {
            Image(loaded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High, colorFilter = filter)
        } else {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(image.brush(size.width, size.height), colorFilter = filter) }) // until it loads
        }
    }
}

/** The area above the first row: the clock, or move-mode instructions. */
@Composable
private fun Shelf(
    focused: AppEntry?,
    moving: Boolean,
    start: Dp,
    bottom: Dp,
    modifier: Modifier = Modifier.height(Dimens.ShelfHeight),
) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = start, end = start, bottom = bottom),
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
private fun AppGrid(apps: List<AppEntry>, names: Boolean, tile: @Composable (AppEntry) -> Unit) {
    Layout(
        content = { apps.forEach { entry -> key(entry.key) { tile(entry) } } },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val cellW = Dimens.TileWidth.roundToPx()
        val cellH = (Dimens.TileHeight + if (names) Dimens.LabelArea else 0.dp).roundToPx()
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

/** All apps on one line, left-aligned to the row margin. Room above and below for the focus lift. */
@Composable
private fun AppRow(apps: List<AppEntry>, names: Boolean, tile: @Composable (AppEntry) -> Unit) {
    Layout(content = { apps.forEach { entry -> key(entry.key) { tile(entry) } } }) { measurables, _ ->
        val cellW = Dimens.TileWidth.roundToPx()
        val cellH = (Dimens.TileHeight + if (names) Dimens.LabelArea else 0.dp).roundToPx()
        val gap = Dimens.ColumnGap.roundToPx()
        val margin = Dimens.RowMargin.roundToPx()
        val pad = 12.dp.roundToPx()
        val placeables = measurables.map { it.measure(Constraints.fixed(cellW, cellH)) }
        val width = margin * 2 + placeables.size * cellW + (placeables.size - 1).coerceAtLeast(0) * gap
        layout(width, cellH + pad * 2) {
            placeables.forEachIndexed { i, p -> p.place(margin + i * (cellW + gap), pad) }
        }
    }
}

/**
 * Where you are in the row: up to [MaxDots] dots in a dark capsule, the current one lit. When there are more apps
 * beyond the window, the dot at that end is smaller, so you can tell the row goes on.
 */
@Composable
private fun PageDots(count: Int, index: Int, modifier: Modifier = Modifier) {
    if (count <= 1) return
    val window = minOf(count, MaxDots)
    val start = (index - window / 2).coerceIn(0, count - window)
    val end = start + window - 1
    Row(
        modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (slot in 0 until window) {
            // Keyed by slot, not app, so the dots stay put and only their state animates as the window moves.
            key(slot) {
                val i = start + slot
                val edge = (slot == 0 && start > 0) || (slot == window - 1 && end < count - 1)
                val size by animateDpAsState(if (edge) 4.5.dp else 7.dp, tween(160), label = "dotSize")
                val lit by animateFloatAsState(if (i == index) 1f else 0f, tween(160), label = "dotLit")
                Box(Modifier.size(7.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(size)
                            .drawBehind { drawCircle(Color.White.copy(alpha = 0.2f + 0.38f * lit)) },
                    )
                }
            }
        }
    }
}

private const val MaxDots = 6

/** The time, ticking over on the minute. */
@Composable
internal fun rememberMinuteClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }
    return now
}

/** Large time with the date under it: the only thing on the shelf. Follows the system 12/24h setting. */
@Composable
private fun Clock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val now = rememberMinuteClock()
    val time = remember(context) { DateFormat.getTimeFormat(context) }
    val date = remember(context) {
        val locale = context.resources.configuration.locales[0]
        java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    }
    Column(modifier) {
        Label(time.format(Date(now)), 60.sp, weight = FontWeight.Medium, shadow = true)
        Label(date.format(Date(now)), 21.sp, color = Color.White.copy(alpha = 0.72f), weight = FontWeight.Medium, shadow = true)
    }
}

/** Starts fast and eases into place: motion begins on the first frame, so focus and panels feel immediate. */
internal val Decelerate = CubicBezierEasing(0.2f, 0f, 0f, 1f)
