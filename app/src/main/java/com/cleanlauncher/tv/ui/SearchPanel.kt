package com.cleanlauncher.tv.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cleanlauncher.tv.AppEntry
import com.cleanlauncher.tv.ArtworkLoader
import com.cleanlauncher.tv.R
import java.text.Normalizer

/** Where a settings search result leads: one of our own pages, or a system settings screen. */
sealed interface SettingTarget {
    data class Launcher(val page: SettingsPage) : SettingTarget
    class System(val intent: Intent) : SettingTarget
    data object Store : SettingTarget
}

class SettingHit(val title: String, val keywords: String, val target: SettingTarget)

/** Launcher settings first, then the Android settings screens this device actually has. */
fun buildSettingHits(context: Context): List<SettingHit> {
    val pm = context.packageManager
    val system = listOf(
        Triple("Apps", "apps applications storage permissions uninstall", Settings.ACTION_APPLICATION_SETTINGS),
        Triple("Language", "language locale region keyboard", Settings.ACTION_LOCALE_SETTINGS),
        Triple("Android Settings", "settings system android all", Settings.ACTION_SETTINGS),
    ).mapNotNull { (title, keywords, action) ->
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(pm) == null) null else SettingHit(title, keywords, SettingTarget.System(intent))
    }
    fun page(title: String, keywords: String, page: SettingsPage) = SettingHit(title, keywords, SettingTarget.Launcher(page))
    val launcher = listOf(
        page("Appearance", "appearance look style theme", SettingsPage.Appearance),
        page("Background", "background wallpaper gradient color colour theme dim darken darker brightness", SettingsPage.Background),
        page("App Names", "app names labels titles text show hide", SettingsPage.Appearance),
        page("App Layout", "layout grid row single horizontal table style view", SettingsPage.Appearance),
        page("Apps on Home", "apps home show hide hidden visible toggle all", SettingsPage.HomeApps),
        page("Sort Apps", "sort order arrange name alphabetical installed recent most used launched", SettingsPage.Sort),
        page("Saved Layouts", "layouts save load profile preset home screen", SettingsPage.Layouts),
        page("Screensaver", "screensaver screen saver dream idle timeout photos slideshow dim dark brightness", SettingsPage.Screensaver),
        page("Screensaver Photo", "screensaver photo picture image single one choose pick", SettingsPage.ScreensaverPhoto),
        page("Inputs", "inputs source hdmi switch tv antenna cable console", SettingsPage.Inputs),
        page("Network & Internet", "wifi wi-fi ethernet internet network lan ip", SettingsPage.Network),
        page("Bluetooth & Remotes", "bluetooth remote controller accessories pair headphones gamepad", SettingsPage.Bluetooth),
        page("Picture & Sound", "picture sound audio volume display resolution hdr speakers", SettingsPage.PictureSound),
        page("Power & Energy", "power energy sleep turn off timer standby", SettingsPage.Power),
        page("Date & Time", "date time clock timezone 24 hour", SettingsPage.DateTime),
        page("Accessibility", "accessibility captions subtitles contrast", SettingsPage.Accessibility),
        page("About", "about device info model version storage memory ip", SettingsPage.About),
    )
    val store = SettingHit("App Store", "app store play install update download get new apps uninstall", SettingTarget.Store)
    return launcher + store + system
}

private fun normalize(s: String) =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

private val WordSplit = Regex("[\\s\\-_&+.:/]+")

/** Lower is better: whole-label prefix, word prefix, substring, then keyword prefix. Null = no match. */
private fun score(label: String, query: String, keywords: String = ""): Int? {
    val l = normalize(label)
    return when {
        l.startsWith(query) -> 0
        l.split(WordSplit).any { it.startsWith(query) } -> 1
        l.contains(query) -> 2
        normalize(keywords).split(WordSplit).any { it.startsWith(query) } -> 3
        else -> null
    }
}

@Composable
fun SearchPanel(
    apps: List<AppEntry>,
    artwork: ArtworkLoader,
    onLaunchApp: (AppEntry) -> Unit,
    onSetting: (SettingHit) -> Unit,
    onStoreSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val settings = remember { buildSettingHits(context) }
    var query by remember { mutableStateOf("") }
    val q = normalize(query)
    val appHits = remember(q, apps) {
        if (q.isEmpty()) emptyList()
        else apps.mapNotNull { a -> score(a.label, q)?.let { it to a } }
            .sortedWith(compareBy({ it.first }, { it.second.label.lowercase() }))
            .map { it.second }
            .take(10)
    }
    val settingHits = remember(q, settings) {
        if (q.isEmpty()) emptyList()
        else settings.mapNotNull { s -> score(s.title, q, s.keywords)?.let { it to s } }
            .sortedBy { it.first }
            .map { it.second }
            .take(4)
    }

    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun toResults() {
        if (q.isEmpty()) return
        keyboard?.hide()
        runCatching { firstResult.requestFocus() }
    }

    AcrylicSurface(RoundedCornerShape(28.dp), modifier.size(760.dp, 460.dp)) {
        Column(Modifier.fillMaxSize().padding(22.dp)) {
            SearchField(query, { query = it }, field, onDone = ::toResults)
            Spacer(Modifier.height(20.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                when {
                    q.isEmpty() -> Label("Type to search your apps and settings.", 15.sp, Modifier.padding(horizontal = 14.dp), color = Palette.TextSecondary)
                    appHits.isEmpty() && settingHits.isEmpty() -> {
                        Label("No results for “$query”", 15.sp, Modifier.padding(horizontal = 14.dp), color = Palette.TextSecondary)
                        Spacer(Modifier.height(14.dp))
                        StoreSearchRow(query, onStoreSearch, Modifier.focusRequester(firstResult))
                    }
                    else -> {
                        if (appHits.isNotEmpty()) {
                            SectionLabel("Apps")
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                appHits.forEachIndexed { i, app ->
                                    key(app.key) {
                                        SearchTile(
                                            app, artwork, { onLaunchApp(app) },
                                            if (i == 0) Modifier.focusRequester(firstResult) else Modifier,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                        if (settingHits.isNotEmpty()) {
                            SectionLabel("Settings")
                            Spacer(Modifier.height(6.dp))
                            settingHits.forEachIndexed { i, hit ->
                                PillRow(
                                    hit.title,
                                    { onSetting(hit) },
                                    if (i == 0 && appHits.isEmpty()) Modifier.focusRequester(firstResult) else Modifier,
                                    icon = R.drawable.ic_settings,
                                    trailingIcon = if (hit.target is SettingTarget.System) R.drawable.ic_open_external else R.drawable.ic_chevron,
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                        StoreSearchRow(query, onStoreSearch)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
}

/** Hands the query to the App Store (Google Play). */
@Composable
private fun StoreSearchRow(query: String, onStoreSearch: (String) -> Unit, modifier: Modifier = Modifier) {
    SectionLabel("App Store")
    Spacer(Modifier.height(6.dp))
    PillRow("Search Google Play for “${query.trim()}”", { onStoreSearch(query.trim()) }, modifier, icon = R.drawable.ic_store, trailingIcon = R.drawable.ic_chevron)
}

@Composable
internal fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    focus: FocusRequester,
    onDone: () -> Unit,
    placeholder: String = "Search apps and settings",
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = if (focused) 0.18f else 0.10f))
            .border(1.5.dp, if (focused) Color.White.copy(alpha = 0.7f) else Color.Transparent, shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(Palette.TextSecondary))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Label(placeholder, 18.sp, color = Palette.TextSecondary)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent {
                        // Down leaves the field for the results instead of moving the caret.
                        if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) { onDone(); true } else false
                    },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onDone() }),
            )
        }
    }
}

@Composable
private fun SearchTile(app: AppEntry, artwork: ArtworkLoader, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val art = rememberArtwork(artwork, app)
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, tween(120, easing = Decelerate), label = "searchTileScale")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(112.dp)) {
        Box(
            modifier
                .size(112.dp, 63.dp)
                .onFocusChanged { focused = it.isFocused }
                .onSelect(onClick)
                .focusable()
                .graphicsLayer { scaleX = scale; scaleY = scale; shadowElevation = if (focused) 12.dp.toPx() else 0f; shape = RoundedCornerShape(10.dp); clip = true }
                .background(art?.tint ?: Palette.TileFallback),
            contentAlignment = Alignment.Center,
        ) {
            when {
                art?.banner != null -> Image(art.banner, app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
                art?.icon != null -> Image(art.icon, app.label, Modifier.size(36.dp), filterQuality = FilterQuality.High)
            }
        }
        Label(app.label, 12.sp, Modifier.padding(top = 10.dp), color = if (focused) Color.White else Palette.TextSecondary)
    }
}
