package com.cleanlauncher.tv.ui

import androidx.compose.animation.Crossfade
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
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.Backgrounds
import com.cleanlauncher.tv.HomeData
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.SavedLayout
import com.cleanlauncher.tv.SortMode
import com.cleanlauncher.tv.Wallpaper
import com.cleanlauncher.tv.WallpaperImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SettingsPage(val title: String) {
    Root("Settings"),
    Background("Background"),
    HomeApps("Apps on Home"),
    Sort("Sort Apps"),
    Layouts("Saved Layouts"),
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
}

/** Centred, non-fullscreen launcher settings: back (top-left), title, Android Settings (top-right). */
@Composable
fun SettingsPanel(
    page: SettingsPage,
    wallpaper: Wallpaper,
    home: HomeData,
    layouts: List<SavedLayout>,
    artwork: ArtworkLoader,
    actions: SettingsActions,
    modifier: Modifier = Modifier,
) {
    // Up from the top row of any page goes to Back (used far more than Android Settings).
    val backFocus = remember { FocusRequester() }
    // Coming back to the root page, focus the row of the page we came from.
    var lastSubpage by remember { mutableStateOf<SettingsPage?>(null) }
    if (page != SettingsPage.Root) lastSubpage = page

    AcrylicSurface(RoundedCornerShape(28.dp), modifier.size(660.dp, 470.dp)) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Box(Modifier.fillMaxWidth().height(40.dp)) {
                CircleIconButton(R.drawable.ic_back, actions::back, Modifier.align(Alignment.CenterStart).focusRequester(backFocus))
                Label(page.title, 20.sp, Modifier.align(Alignment.Center), weight = FontWeight.SemiBold)
                CapsuleButton(
                    "Android Settings",
                    R.drawable.ic_open_external,
                    actions::androidSettings,
                    Modifier.align(Alignment.CenterEnd),
                )
            }
            Spacer(Modifier.height(18.dp))
            Crossfade(targetState = page, animationSpec = tween(200), label = "settingsPage") {
                val up = Modifier.focusProperties { this.up = backFocus }
                when (it) {
                    SettingsPage.Root -> RootPage(wallpaper, home, layouts, lastSubpage, up, actions)
                    SettingsPage.Background -> BackgroundPage(wallpaper, up, actions::selectWallpaper)
                    SettingsPage.HomeApps -> HomeAppsPage(home, artwork, up, actions)
                    SettingsPage.Sort -> SortPage(home.sort, up, actions::setSort)
                    SettingsPage.Layouts -> LayoutsPage(home, layouts, up, actions)
                }
            }
        }
    }
}

/** Requests focus on [requester] once this page is on screen. */
@Composable
private fun InitialFocus(requester: FocusRequester) {
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { requester.requestFocus() } }
}

@Composable
private fun RootPage(
    wallpaper: Wallpaper,
    home: HomeData,
    layouts: List<SavedLayout>,
    returningFrom: SettingsPage?,
    up: Modifier,
    actions: SettingsActions,
) {
    val requesters = remember { HashMap<SettingsPage, FocusRequester>() }
    fun req(p: SettingsPage) = requesters.getOrPut(p) { FocusRequester() }
    @Composable
    fun PageRow(p: SettingsPage, trailing: String, modifier: Modifier = Modifier) = PillRow(
        p.title,
        { actions.openPage(p) },
        modifier.focusRequester(req(p)),
        trailingText = trailing,
        trailingIcon = R.drawable.ic_chevron,
    )

    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionLabel("Appearance")
        Spacer(Modifier.height(6.dp))
        PageRow(SettingsPage.Background, wallpaper.name, up)

        Spacer(Modifier.height(16.dp))
        SectionLabel("Home Screen")
        Spacer(Modifier.height(6.dp))
        val shown = if (home.showAll) "All" else "${home.all.size - home.hiddenCount} of ${home.all.size}"
        PageRow(SettingsPage.HomeApps, shown)
        PageRow(SettingsPage.Sort, home.sort.label)
        PageRow(SettingsPage.Layouts, if (layouts.isEmpty()) "None" else "${layouts.size} saved")
    }
    InitialFocus(req(returningFrom ?: SettingsPage.Background))
}

// --- Background ---

@Composable
private fun BackgroundPage(selected: Wallpaper, up: Modifier, onSelect: (Wallpaper) -> Unit) {
    // Focus starts on the current background, wherever it is.
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SwatchSection("Gradients", Backgrounds.gradients, selected, onSelect, ::requesterFor, up)
        SwatchSection("Colors", Backgrounds.colors, selected, onSelect, ::requesterFor)
        Backgrounds.imageCategories.forEach { category ->
            SwatchSection(category.name, category.images, selected, onSelect, ::requesterFor)
        }
    }
    InitialFocus(requesterFor(selected.id))
}

@Composable
private fun SwatchSection(
    title: String,
    presets: List<Wallpaper>,
    selected: Wallpaper,
    onSelect: (Wallpaper) -> Unit,
    requesterFor: (String) -> FocusRequester,
    up: Modifier = Modifier,
) {
    var focusedName by remember { mutableStateOf<String?>(null) }
    Column {
        SectionLabel(title)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            presets.forEach { preset ->
                key(preset.id) {
                    Swatch(
                        preset,
                        isSelected = preset.id == selected.id,
                        onFocusChange = { focused ->
                            if (focused) focusedName = preset.name else if (focusedName == preset.name) focusedName = null
                        },
                        onSelect = { onSelect(preset) },
                        modifier = up.focusRequester(requesterFor(preset.id)),
                    )
                }
            }
        }
        // Name of the focused swatch; the label keeps its height so rows don't jump.
        Label(focusedName ?: " ", 13.sp, Modifier.padding(start = 14.dp, top = 6.dp, bottom = 12.dp), color = Palette.TextSecondary)
    }
}

@Composable
private fun Swatch(
    preset: Wallpaper,
    isSelected: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, tween(160), label = "swatchScale")
    val shape = RoundedCornerShape(10.dp)
    val width = if (preset is Wallpaper.Image) 68.dp else 58.dp
    Box(
        modifier
            .size(width, 38.dp)
            .onFocusChanged { focused = it.isFocused; onFocusChange(it.isFocused) }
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

@Composable
private fun ImageThumb(image: Wallpaper.Image) {
    val context = LocalContext.current
    val thumb by produceState(WallpaperImages.peekThumb(image), image.asset) {
        if (value == null) value = withContext(Dispatchers.IO) { WallpaperImages.thumb(context, image) }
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
                        trailingText = "$apps · ${Backgrounds.byId(layout.background).name} · ${dateFormat.format(layout.created)}",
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
