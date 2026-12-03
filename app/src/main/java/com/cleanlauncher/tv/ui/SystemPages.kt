package com.cleanlauncher.tv.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.cleanlauncher.tv.R
import com.cleanlauncher.tv.system.SystemSettings
import com.cleanlauncher.tv.system.SystemSettings.Companion.Links
import com.cleanlauncher.tv.system.TvInputs
import com.cleanlauncher.tv.system.TvSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The TV pages of Settings: what Android lets the launcher read and change itself, each page ending with a link to
// Android's own screen for the rest.

/**
 * The page's first focusable row: takes initial focus and goes Up to the Back button. Made fresh on every
 * composition (only the requester is remembered), so the same row gets the hooks each time.
 */
private class First(val up: Modifier, val requester: FocusRequester) {
    private var used = false
    /** The modifier for the next row; only the first caller gets the focus hooks. */
    fun next(): Modifier = if (used) Modifier else { used = true; up.focusRequester(requester) }
}

@Composable
private fun rememberFirst(up: Modifier): First = First(up, remember { FocusRequester() })

/** A row leading to one of Android's settings screens; hidden if this TV doesn't have it. */
@Composable
private fun LinkRow(title: String, action: String, actions: SettingsActions, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    val context = LocalContext.current
    val intent = remember(action) { SystemSettings.link(context, action) } ?: return
    PillRow(title, { actions.startIntent(intent) }, modifier, icon = icon, trailingIcon = R.drawable.ic_open_external)
}

/** A read-only line (title and value). Focusable, so the remote can scroll through long pages. */
@Composable
private fun InfoRow(title: String, value: String, modifier: Modifier = Modifier) =
    PillRow(title, {}, modifier, trailingText = value)

@Composable
private fun ToggleRow(title: String, on: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onToggle: (Boolean) -> Unit) =
    PillRow(title, { onToggle(!on) }, modifier, trailing = { ToggleSwitch(on, it) }, enabled = enabled)

@Composable
private fun Note(text: String) =
    Label(text, 13.sp, Modifier.padding(start = 14.dp, top = 4.dp, bottom = 10.dp), color = Palette.TextSecondary)

/** Without the one-time grant, switches can't change anything: say how to allow it. */
@Composable
private fun GrantNote(settings: SystemSettings) {
    if (!settings.canWrite) Note("To change these here, allow it once from your computer: scripts/install.sh --grant-settings")
}

@Composable
private fun Gap() = Spacer(Modifier.height(14.dp))

// --- Inputs ---

@Composable
internal fun InputsSettingsPage(up: Modifier, actions: SettingsActions) {
    val first = rememberFirst(up)
    val sources = rememberTvSources()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        when {
            sources == null -> Unit
            sources.isEmpty() -> InfoRow("Inputs", "None found", first.next())
            else -> {
                SectionLabel("Switch To")
                Spacer(Modifier.height(6.dp))
                sources.forEach { source ->
                    key(source.id) {
                        PillRow(
                            source.name,
                            { actions.switchInput(source) },
                            first.next(),
                            icon = if (source.kind == TvSource.Kind.Tuner) R.drawable.ic_tv else R.drawable.ic_hdmi,
                            trailingText = listOfNotNull(
                                source.port,
                                if (source.kind == TvSource.Kind.Tuner) null else TvInputs.stateLabel(source.state),
                            ).joinToString(" · ").ifEmpty { null },
                        )
                    }
                }
                Note("Rename inputs or turn HDMI control (CEC) on and off in Android's settings.")
            }
        }
    }
    InitialFocusWhen(sources != null, first.requester)
}

/** [InitialFocus], but only once the page's content has loaded. */
@Composable
private fun InitialFocusWhen(ready: Boolean, requester: FocusRequester) {
    if (ready) InitialFocus(requester)
}

// --- Network ---

@Composable
internal fun NetworkPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var version by remember { mutableIntStateOf(0) }
    val status by produceState<SystemSettings.NetworkStatus?>(null, version) {
        value = withContext(Dispatchers.IO) { settings.network() }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { version++ }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        val s = status
        if (s != null) {
            InfoRow("Connection", s.kind, first.next())
            when {
                s.name != null -> InfoRow("Network", s.name)
                s.kind == "Wi-Fi" && !settings.canSeeNetworkName ->
                    PillRow("Show Network Name", { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) }, trailingText = "Needs location access")
            }
            s.signal?.let { InfoRow("Signal", it) }
            s.ip?.let { InfoRow("IP Address", it) }
        }
        Gap()
        LinkRow("Wi-Fi Networks", Links.WIFI, actions)
    }
    InitialFocusWhen(status != null, first.requester)
}

// --- Bluetooth ---

@Composable
internal fun BluetoothPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var version by remember { mutableIntStateOf(0) }
    val devices by produceState<List<SystemSettings.BtDevice>?>(null, version) { value = settings.bluetoothDevices() }
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { version++ }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        LinkRow("Pair Remote or Accessory", Links.PAIR_ACCESSORY, actions, first.next(), icon = R.drawable.ic_plus)
        Gap()
        SectionLabel("Paired")
        Spacer(Modifier.height(6.dp))
        val list = devices
        when {
            !settings.canSeeBluetooth && Build.VERSION.SDK_INT >= 31 -> PillRow(
                "Show Paired Devices",
                { askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                first.next(),
                trailingText = "Needs Bluetooth access",
            )
            list == null -> Unit
            list.isEmpty() -> Note("Nothing paired yet.")
            else -> list.forEach { d ->
                key(d.address) {
                    val state = if (d.connected) "Connected" else "Not connected"
                    InfoRow(d.name, listOfNotNull(state, d.battery?.let { "$it%" }).joinToString(" · "), first.next())
                }
            }
        }
    }
    InitialFocus(first.requester)
}

// --- Picture & Sound ---

@Composable
internal fun PictureSoundPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var volume by remember { mutableIntStateOf(settings.volume()) }
    val max = remember { settings.maxVolume() }
    var sounds by remember { mutableStateOf(settings.systemSounds()) }
    // Follow volume changes made with the remote while the page is open.
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { volume = settings.volume() }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(VolumeChanged), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (max > 0) SliderRow("Volume", volume, max, { settings.setVolume(it); volume = settings.volume() }, first.next())
        ToggleRow("System Sounds", sounds, settings.canWrite, first.next()) { if (settings.setSystemSounds(it)) sounds = it }
        GrantNote(settings)
        Gap()
        SectionLabel("More")
        Spacer(Modifier.height(6.dp))
        LinkRow("Picture", Links.PICTURE, actions)
        LinkRow("Sound", Links.SOUND, actions)
        LinkRow("Resolution & HDR", Links.DISPLAY, actions)
    }
    InitialFocus(first.requester)
}

private const val VolumeChanged = "android.media.VOLUME_CHANGED_ACTION"

// --- Power ---

@Composable
internal fun PowerPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var sleep by remember { mutableIntStateOf(settings.sleepTimeoutMs()) }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        DropdownRow(
            "Turn Off TV After",
            (SystemSettings.SleepTimeouts + sleep).distinct().sortedBy { if (it < 0) Int.MAX_VALUE else it },
            sleep,
            SystemSettings::sleepLabel,
            { if (settings.setSleepTimeoutMs(it)) sleep = it },
            first.next(),
            enabled = settings.canWrite,
        )
        Note("Counts from the last remote press. Apps that are playing keep the TV on.")
        GrantNote(settings)
        Gap()
        LinkRow("Energy Modes", Links.ENERGY, actions)
    }
    InitialFocus(first.requester)
}

// --- Date & Time ---

@Composable
internal fun DateTimePage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var autoTime by remember { mutableStateOf(settings.autoTime()) }
    var autoZone by remember { mutableStateOf(settings.autoTimeZone()) }
    var use24 by remember { mutableStateOf(settings.use24Hour()) }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        ToggleRow("24-Hour Time", use24, settings.canWrite, first.next()) { if (settings.setUse24Hour(it)) use24 = it }
        ToggleRow("Set Time Automatically", autoTime, settings.canWrite) { if (settings.setAutoTime(it)) autoTime = it }
        ToggleRow("Set Time Zone Automatically", autoZone, settings.canWrite) { if (settings.setAutoTimeZone(it)) autoZone = it }
        InfoRow("Time Zone", remember { settings.timeZoneName() })
        GrantNote(settings)
        Gap()
        LinkRow("Date, Time & Time Zone", Links.DATE, actions)
        LinkRow("Language", Links.LANGUAGE, actions)
    }
    InitialFocus(first.requester)
}

// --- Accessibility ---

@Composable
internal fun AccessibilityPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val settings = remember { SystemSettings(context) }
    var contrast by remember { mutableStateOf(settings.highContrastText()) }
    var captions by remember { mutableStateOf(settings.captions()) }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        ToggleRow("Captions", captions, settings.canWrite, first.next()) { if (settings.setCaptions(it)) captions = it }
        ToggleRow("High-Contrast Text", contrast, settings.canWrite) { if (settings.setHighContrastText(it)) contrast = it }
        GrantNote(settings)
        Gap()
        LinkRow("Caption Style", Links.CAPTIONS, actions)
        LinkRow("All Accessibility Settings", Links.ACCESSIBILITY, actions)
    }
    InitialFocus(first.requester)
}

// --- About ---

@Composable
internal fun AboutPage(up: Modifier, actions: SettingsActions) {
    val context = LocalContext.current
    val info by produceState<List<SystemSettings.Info>?>(null) {
        value = withContext(Dispatchers.IO) { SystemSettings(context).about() }
    }
    val first = rememberFirst(up)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        info?.forEach { key(it.title) { InfoRow(it.title, it.value, first.next()) } }
        Gap()
        LinkRow("Apps & Storage", Links.APPS, actions)
        LinkRow("System Update, Reset & More", Links.DEVICE_INFO, actions)
    }
    InitialFocusWhen(info != null, first.requester)
}
