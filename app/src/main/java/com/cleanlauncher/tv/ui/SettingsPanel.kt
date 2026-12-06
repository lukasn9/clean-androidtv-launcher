package com.cleanlauncher.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.HomeStyle
import com.cleanlauncher.tv.screensaver.DimLevel
import com.cleanlauncher.tv.screensaver.PhotoCollection
import com.cleanlauncher.tv.screensaver.Screensaver
import com.cleanlauncher.tv.Backgrounds
import com.cleanlauncher.tv.HomeData
import com.cleanlauncher.tv.ImageCategory
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.SavedLayout
import com.cleanlauncher.tv.SortMode
import com.cleanlauncher.tv.Wallpaper
import com.cleanlauncher.tv.WallpaperImages
import com.cleanlauncher.tv.system.SystemSettings
import com.cleanlauncher.tv.system.TvSource
import androidx.annotation.DrawableRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

enum class SettingsPage(val title: String, private val parentName: String? = "Root", @DrawableRes val icon: Int? = null) {
    Root("Settings", parentName = null),
    // Launcher
    Appearance("Appearance", icon = R.drawable.ic_appearance),
    Background("Background", parentName = "Appearance"),
    HomeScreen("Home Screen", icon = R.drawable.ic_grid),
    HomeApps("Apps on Home", parentName = "HomeScreen"),
    Sort("Sort Apps", parentName = "HomeScreen"),
    Layouts("Saved Layouts", parentName = "HomeScreen"),
    Screensaver("Screensaver", icon = R.drawable.ic_photo),
    ScreensaverPhoto("Screensaver Photo", parentName = "Screensaver"),
    // TV (Android settings the launcher can show or change itself)
    Inputs("Inputs", icon = R.drawable.ic_input),
    Network("Network", icon = R.drawable.ic_wifi),
    Bluetooth("Bluetooth & Remotes", icon = R.drawable.ic_bluetooth),
    PictureSound("Picture & Sound", icon = R.drawable.ic_display),
    Power("Power & Energy", icon = R.drawable.ic_power),
    DateTime("Date & Time", icon = R.drawable.ic_clock),
    Accessibility("Accessibility", icon = R.drawable.ic_accessibility),
    About("About", icon = R.drawable.ic_info);

    /** The page Back returns to (null for the root). */
    val parent: SettingsPage? get() = parentName?.let(::valueOf)
}

/** What the settings pages can change. Implemented by the home screen. */
interface SettingsActions {
    fun openPage(page: SettingsPage)
    fun back()
    fun androidSettings()
    fun selectWallpaper(wallpaper: Wallpaper)
    fun setShowAll(on: Boolean)
    fun setShown(key: String, shown: Boolean)
    fun setSort(mode: SortMode)
    fun saveLayout()
    fun applyLayout(id: String)
    fun deleteLayout(id: String)
    fun setHomeStyle(style: HomeStyle)
    fun setShowNames(show: Boolean)
    fun setWallpaperDim(level: DimLevel)
    /** Leaves the launcher for another screen (Android's own settings pages). */
    fun startIntent(intent: Intent)
    fun previewScreensaver()
    fun switchInput(source: TvSource)
}

/** Centred, non-fullscreen settings: back (top-left), title, a small All Settings button (top-right). */
@Composable
fun SettingsPanel(
    page: SettingsPage,
    wallpaper: Wallpaper,
    home: HomeData,
    showNames: Boolean,
    wallpaperDim: DimLevel,
    layouts: List<SavedLayout>,
    artwork: ArtworkLoader,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    // Up from the top row of any page goes to Back (used far more than All Settings).
    val backFocus = remember { FocusRequester() }
    // Coming back to a page, focus the row of the page we came from.
    var shownPage by remember { mutableStateOf(page) }
    var cameFrom by remember { mutableStateOf<SettingsPage?>(null) }
    if (page != shownPage) { cameFrom = shownPage; shownPage = page }

    AcrylicSurface(RoundedCornerShape(28.dp), modifier.size(660.dp, 470.dp)) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Box(Modifier.fillMaxWidth().height(40.dp)) {
                CircleIconButton(R.drawable.ic_back, actions::back, Modifier.align(Alignment.CenterStart).focusRequester(backFocus))
                Label(page.title, 20.sp, Modifier.align(Alignment.Center), weight = FontWeight.SemiBold)
                CapsuleButton(
                    "All Settings",
                    R.drawable.ic_open_external,
                    actions::androidSettings,
                    Modifier.align(Alignment.CenterEnd),
                    compact = true,
                )
            }
            Spacer(Modifier.height(18.dp))
            // A cross-fade that doesn't render each page offscreen (see fadeAlpha).
            AnimatedContent(
                targetState = page,
                transitionSpec = { (EnterTransition.None togetherWith ExitTransition.None).using(null) },
                label = "settingsPage",
            ) {
                Box(Modifier.fadeAlpha(this, inMillis = 150, outMillis = 120)) {
                val up = Modifier.focusProperties { this.up = backFocus }
                when (it) {
                    SettingsPage.Root -> RootPage(home, cameFrom, up, actions)
                    SettingsPage.Appearance -> AppearancePage(home, showNames, wallpaperDim, cameFrom, up, actions)
                    SettingsPage.Background -> BackgroundPage(wallpaper, up, actions::selectWallpaper)
                    SettingsPage.HomeScreen -> HomeScreenPage(home, layouts, cameFrom, up, actions)
                    SettingsPage.HomeApps -> HomeAppsPage(home, artwork, up, actions)
                    SettingsPage.Sort -> SortPage(home.sort, up, actions::setSort)
                    SettingsPage.Layouts -> LayoutsPage(home, layouts, up, actions)
                    SettingsPage.Screensaver -> ScreensaverPage(cameFrom == SettingsPage.ScreensaverPhoto, up, actions)
                    SettingsPage.ScreensaverPhoto -> ScreensaverPhotoPage(up)
                    SettingsPage.Inputs -> InputsSettingsPage(up, actions)
                    SettingsPage.Network -> NetworkPage(up, actions)
                    SettingsPage.Bluetooth -> BluetoothPage(up, actions)
                    SettingsPage.PictureSound -> PictureSoundPage(up, actions)
                    SettingsPage.Power -> PowerPage(up, actions)
                    SettingsPage.DateTime -> DateTimePage(up, actions)
                    SettingsPage.Accessibility -> AccessibilityPage(up, actions)
                    SettingsPage.About -> AboutPage(up, actions)
                }
                }
            }
        }
    }
}

/** Requests focus on [requester] once this page is on screen. */
@Composable
internal fun InitialFocus(requester: FocusRequester) {
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { requester.requestFocus() } }
}

/** Focus requesters for a page's sub-page rows, so coming back from a sub-page can focus its row. */
private class PageRows {
    private val map = HashMap<SettingsPage, FocusRequester>()
    fun req(p: SettingsPage) = map.getOrPut(p) { FocusRequester() }
}

/** A row that opens a sub-page: its icon (root only), title, a short summary and a chevron. */
@Composable
private fun PageRow(
    p: SettingsPage,
    rows: PageRows,
    actions: SettingsActions,
    trailing: String? = null,
    modifier: Modifier = Modifier,
    showIcon: Boolean = false,
) = PillRow(
    p.title,
    { actions.openPage(p) },
    modifier.focusRequester(rows.req(p)),
    icon = if (showIcon) p.icon else null,
    trailingText = trailing,
    trailingIcon = R.drawable.ic_chevron,
)

private var lastSaverSummary = ""
private var lastNetworkSummary = ""

@Composable
private fun RootPage(home: HomeData, returningFrom: SettingsPage?, up: Modifier, actions: SettingsActions) {
    val rows = remember { PageRows() }
    val context = LocalContext.current
    // Summaries query the system (package manager, connectivity): off the main thread, starting from the last
    // answer so the rows don't flicker.
    val saverSummary by produceState(lastSaverSummary) {
        value = withContext(Dispatchers.IO) {
            val saver = Screensaver(context)
            if (!saver.photosOn()) "Off"
            else "After ${Screensaver.timeoutLabel(saver.timeoutMs())}"
        }
        lastSaverSummary = value
    }
    val networkSummary by produceState(lastNetworkSummary) {
        value = withContext(Dispatchers.IO) { SystemSettings(context).network().let { it.name ?: it.kind } }
        lastNetworkSummary = value
    }
    val sleep = remember { SystemSettings.sleepLabel(SystemSettings(context).sleepTimeoutMs()) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionLabel("Launcher")
        Spacer(Modifier.height(6.dp))
        PageRow(SettingsPage.Appearance, rows, actions, modifier = up, showIcon = true)
        PageRow(SettingsPage.HomeScreen, rows, actions, home.style.label, showIcon = true)
        PageRow(SettingsPage.Screensaver, rows, actions, saverSummary, showIcon = true)

        Spacer(Modifier.height(16.dp))
        SectionLabel("TV")
        Spacer(Modifier.height(6.dp))
        PageRow(SettingsPage.Inputs, rows, actions, showIcon = true)
        PageRow(SettingsPage.Network, rows, actions, networkSummary, showIcon = true)
        PageRow(SettingsPage.Bluetooth, rows, actions, showIcon = true)
        PageRow(SettingsPage.PictureSound, rows, actions, showIcon = true)
        PageRow(SettingsPage.Power, rows, actions, if (sleep == "Never") "Always on" else "Off after $sleep", showIcon = true)
        PageRow(SettingsPage.DateTime, rows, actions, showIcon = true)
        PageRow(SettingsPage.Accessibility, rows, actions, showIcon = true)
        PageRow(SettingsPage.About, rows, actions, showIcon = true)
    }
    InitialFocus(rows.req(returningFrom?.takeIf { it.parent == SettingsPage.Root } ?: SettingsPage.Appearance))
}

// --- Appearance ---

@Composable
private fun AppearancePage(home: HomeData, showNames: Boolean, dim: DimLevel, returningFrom: SettingsPage?, up: Modifier, actions: SettingsActions) {
    val rows = remember { PageRows() }
    val first = rows.req(SettingsPage.Background)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        PageRow(SettingsPage.Background, rows, actions, modifier = up)
        DropdownRow("Background Dim", DimLevel.entries, dim, { it.label }, actions::setWallpaperDim)
        DropdownRow("App Layout", HomeStyle.entries, home.style, { it.label }, actions::setHomeStyle)
        PillRow("App Names", { actions.setShowNames(!showNames) }, trailing = { ToggleSwitch(showNames, it) })
    }
    InitialFocus(returningFrom?.takeIf { it.parent == SettingsPage.Appearance }?.let(rows::req) ?: first)
}

// --- Home Screen ---

@Composable
private fun HomeScreenPage(home: HomeData, layouts: List<SavedLayout>, returningFrom: SettingsPage?, up: Modifier, actions: SettingsActions) {
    val rows = remember { PageRows() }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        val shown = if (home.showAll) "All" else "${home.all.size - home.hiddenCount} of ${home.all.size}"
        PageRow(SettingsPage.HomeApps, rows, actions, shown, modifier = up)
        PageRow(SettingsPage.Sort, rows, actions, home.sort.label)
        PageRow(SettingsPage.Layouts, rows, actions, if (layouts.isEmpty()) "None" else "${layouts.size} saved")
    }
    InitialFocus(rows.req(returningFrom?.takeIf { it.parent == SettingsPage.HomeScreen } ?: SettingsPage.HomeApps))
}

// --- Background ---

@Composable
private fun BackgroundPage(selected: Wallpaper, up: Modifier, onSelect: (Wallpaper) -> Unit) {
    // Focus starts on the current background, wherever it is.
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SwatchSection("Gradients", Backgrounds.gradients, selected.id, onSelect, ::requesterFor, up)
        SwatchSection("Colors", Backgrounds.colors, selected.id, onSelect, ::requesterFor)
        Backgrounds.imageCategories.forEach { category ->
            SwatchSection(category.name, category.images, selected.id, onSelect, ::requesterFor)
        }
    }
    InitialFocus(requesterFor(selected.id))
}

@Composable
private fun SwatchSection(
    title: String,
    presets: List<Wallpaper>,
    selectedId: String?,
    onSelect: (Wallpaper) -> Unit,
    requesterFor: (String) -> FocusRequester,
    up: Modifier = Modifier,
) {
    Column {
        SectionLabel(title)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            presets.forEachIndexed { i, preset ->
                key(preset.id) {
                    Swatch(
                        preset,
                        isSelected = preset.id == selectedId,
                        onSelect = { onSelect(preset) },
                        // Left/Right stop at the row's ends instead of jumping to the header buttons.
                        modifier = up
                            .focusProperties {
                                if (i == 0) left = FocusRequester.Cancel
                                if (i == presets.lastIndex) right = FocusRequester.Cancel
                            }
                            .focusRequester(requesterFor(preset.id)),
                    )
                }
            }
        }
        // No names: the swatches speak for themselves.
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun Swatch(
    preset: Wallpaper,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, tween(120, easing = Decelerate), label = "swatchScale")
    val shape = RoundedCornerShape(10.dp)
    val width = if (preset is Wallpaper.Image) 68.dp else 58.dp
    Box(
        modifier
            .size(width, 38.dp)
            .onFocusChanged { focused = it.isFocused }
            .onSelect(onSelect)
            .focusable()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .drawBehind { drawRect(preset.brush(size.width, size.height)) }
            .border(
                width = if (focused || isSelected) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    isSelected -> Color.White.copy(alpha = 0.85f)
                    else -> Color.White.copy(alpha = 0.18f)
                },
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (preset is Wallpaper.Image) ImageThumb(preset)
        if (isSelected) {
            Image(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(Color.White))
        }
    }
}

/** Two decodes at a time, so filling the Background page doesn't starve the UI of CPU. */
@OptIn(ExperimentalCoroutinesApi::class)
private val ThumbDecoder = Dispatchers.IO.limitedParallelism(2)

@Composable
private fun ImageThumb(image: Wallpaper.Image) {
    val context = LocalContext.current
    val thumb by produceState(WallpaperImages.peekThumb(image), image.asset) {
        if (value == null) value = withContext(ThumbDecoder) { WallpaperImages.thumb(context, image) }
    }
    thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium) }
}

// --- Apps on Home ---

@Composable
private fun HomeAppsPage(home: HomeData, artwork: ArtworkLoader, up: Modifier, actions: SettingsActions) {
    val first = remember { FocusRequester() }
    val apps = remember(home.all) { home.all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label }) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        PillRow(
            "Show all apps",
            { actions.setShowAll(!home.showAll) },
            up.focusRequester(first),
            trailing = { ToggleSwitch(home.showAll, it) },
        )
        Label(
            if (home.showAll) "Every installed app is on Home. Turn this off to choose."
            else "Only apps switched on appear on Home.",
            13.sp,
            Modifier.padding(start = 14.dp, top = 4.dp, bottom = 14.dp),
            color = Palette.TextSecondary,
        )
        SectionLabel("Apps")
        Spacer(Modifier.height(6.dp))
        apps.forEach { app ->
            key(app.key) {
                val shown = home.showAll || app.key !in home.hidden
                PillRow(
                    app.label,
                    { actions.setShown(app.key, !shown) },
                    leading = { AppThumb(app, artwork) },
                    trailing = { ToggleSwitch(shown, it) },
                    enabled = !home.showAll,
                )
            }
        }
    }
    InitialFocus(first)
}

// --- Sort ---

@Composable
private fun SortPage(current: SortMode, up: Modifier, onSelect: (SortMode) -> Unit) {
    val requesters = remember { SortMode.entries.associateWith { FocusRequester() } }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SortMode.entries.forEachIndexed { i, mode ->
            PillRow(
                mode.label,
                { onSelect(mode) },
                (if (i == 0) up else Modifier).focusRequester(requesters.getValue(mode)),
                trailingIcon = if (mode == current) R.drawable.ic_check else null,
            )
            if (mode == SortMode.Custom) {
                Label(
                    "Your own arrangement. Moving an app switches back to this.",
                    13.sp,
                    Modifier.padding(start = 14.dp, top = 2.dp, bottom = 10.dp),
                    color = Palette.TextSecondary,
                )
            }
        }
    }
    InitialFocus(requesters.getValue(current))
}

// --- Saved layouts ---

@Composable
private fun LayoutsPage(home: HomeData, layouts: List<SavedLayout>, up: Modifier, actions: SettingsActions) {
    val save = remember { FocusRequester() }
    var applied by remember { mutableStateOf<String?>(null) }
    val dateFormat = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        PillRow("Save Current Layout", actions::saveLayout, up.focusRequester(save), icon = R.drawable.ic_plus)
        Label(
            "Keeps which apps are shown, their order and sorting, and the background.",
            13.sp,
            Modifier.padding(start = 14.dp, top = 4.dp, bottom = 14.dp),
            color = Palette.TextSecondary,
        )
        SectionLabel("Saved")
        Spacer(Modifier.height(6.dp))
        if (layouts.isEmpty()) {
            Label("No saved layouts yet.", 14.sp, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = Palette.TextSecondary)
        }
        layouts.asReversed().forEach { layout ->
            key(layout.id) {
                val apps = if (layout.showAll) "All apps" else "${home.all.count { it.key !in layout.hidden }} apps"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillRow(
                        layout.name,
                        { actions.applyLayout(layout.id); applied = layout.id },
                        Modifier.weight(1f),
                        trailingText = "$apps · ${dateFormat.format(layout.created)}",
                        trailingIcon = if (applied == layout.id) R.drawable.ic_check else null,
                    )
                    Spacer(Modifier.width(8.dp))
                    DeleteButton({
                        actions.deleteLayout(layout.id)
                        runCatching { save.requestFocus() }
                    })
                }
            }
        }
    }
    InitialFocus(save)
}

// --- Screensaver ---

@Composable
private fun ScreensaverPage(returningFromPhoto: Boolean, up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val saver = remember { Screensaver(context) }
    var version by remember { mutableIntStateOf(0) } // bumped after each write so the rows re-read the system
    val canWrite = remember { saver.canChangeSystem }
    val enabled = remember(version) { saver.enabled() }
    val timeout = remember(version) { saver.timeoutMs() }
    val on = remember(version) { saver.photosOn() }
    // Asset queries: off the main thread so the page opens without a hitch.
    val collections by produceState<List<PhotoCollection>?>(null) { value = withContext(Dispatchers.IO) { saver.collections() } }
    var collection by remember { mutableStateOf(saver.collection()) }
    var photoChosen by remember { mutableStateOf(false) }
    var dimLevel by remember { mutableStateOf(saver.dimLevel()) }
    LaunchedEffect(collection) { photoChosen = withContext(Dispatchers.IO) { saver.photo() != null } }
    val dreamSettings = remember {
        Intent(Settings.ACTION_DREAM_SETTINGS).takeIf { it.resolveActivity(context.packageManager) != null }
    }
    val first = remember { FocusRequester() }
    val photoRow = remember { FocusRequester() }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (!canWrite) {
            Label(
                "Allow once from your computer to change these here: scripts/install.sh --grant-settings",
                13.sp,
                Modifier.padding(start = 14.dp, bottom = 8.dp),
                color = Palette.TextSecondary,
            )
            if (dreamSettings != null) {
                PillRow(
                    "Open Android Screensaver Settings",
                    { actions.startIntent(dreamSettings) },
                    up.focusRequester(first),
                    trailingIcon = R.drawable.ic_open_external,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        PillRow(
            "Screensaver",
            { if (saver.setPhotosOn(!on)) version++ },
            if (canWrite || dreamSettings == null) up.focusRequester(first) else Modifier,
            trailing = { ToggleSwitch(on, it) },
            enabled = canWrite,
        )
        if (enabled && !on) {
            Label(
                "Android is set to another screensaver. Turn this on to use Photos instead.",
                13.sp,
                Modifier.padding(start = 14.dp, top = 4.dp, bottom = 6.dp),
                color = Palette.TextSecondary,
            )
        }
        DropdownRow(
            if (enabled) "Start after" else "Turn screen off after",
            (Screensaver.Timeouts + timeout).distinct().sorted(),
            timeout,
            Screensaver::timeoutLabel,
            { if (saver.setTimeoutMs(it)) version++ },
            enabled = canWrite,
        )
        Spacer(Modifier.height(14.dp))
        // Photo options only matter while the screensaver is on.
        if (on) {
            SectionLabel("Photos")
            Spacer(Modifier.height(6.dp))
            val found = collections
            if (found != null && found.size > 1) {
                DropdownRow("Collection", found, collection, { it.name }, { saver.setCollection(it); collection = it })
            }
            PillRow(
                "Photo",
                { actions.openPage(SettingsPage.ScreensaverPhoto) },
                Modifier.focusRequester(photoRow),
                trailingText = if (photoChosen) "Single photo" else "Shuffle",
                trailingIcon = R.drawable.ic_chevron,
            )
            // Darkens the photos and the clock.
            DropdownRow("Dim", DimLevel.entries, dimLevel, { it.label }, { saver.setDimLevel(it); dimLevel = it })
        }
        // The real screensaver where the TV can start it on demand, else the launcher's own preview of it.
        PillRow("Preview", actions::previewScreensaver, icon = R.drawable.ic_play)
    }
    InitialFocus(if (returningFromPhoto && on) photoRow else first)
}

/** Pick one photo for the screensaver, or go back to shuffling the chosen collection. */
@Composable
private fun ScreensaverPhotoPage(up: Modifier) {
    val context = LocalContext.current
    val saver = remember { Screensaver(context) }
    val choices by produceState<List<ImageCategory>?>(null) { value = withContext(Dispatchers.IO) { saver.photoChoices() } }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { chosen = withContext(Dispatchers.IO) { saver.photo() } }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    val shuffle = remember { FocusRequester() }
    val firstPhoto = choices?.firstOrNull()?.images?.firstOrNull()?.id

    Column(Modifier.verticalScroll(rememberScrollState())) {
        PillRow(
            remember { saver.collection().let { if (it.folder == null) "Shuffle all photos" else "Shuffle ${it.name}" } },
            { saver.setPhoto(null); chosen = null },
            up
                .focusProperties { firstPhoto?.let { down = requesterFor(it) } }
                .focusRequester(shuffle),
            trailingIcon = if (chosen == null) R.drawable.ic_check else null,
        )
        Spacer(Modifier.height(14.dp))
        choices?.forEach { category ->
            SwatchSection(category.name, category.images, chosen, { saver.setPhoto(it.id); chosen = it.id }, ::requesterFor)
        }
    }
    val loaded = choices != null
    LaunchedEffect(loaded) {
        if (!loaded) return@LaunchedEffect
        withFrameNanos { }
        runCatching { (chosen?.let(::requesterFor) ?: shuffle).requestFocus() }
    }
}
