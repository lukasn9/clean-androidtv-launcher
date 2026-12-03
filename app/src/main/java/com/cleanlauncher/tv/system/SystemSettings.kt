package com.cleanlauncher.tv.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import java.net.Inet4Address
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Android settings the launcher can show and change itself. Writing needs WRITE_SECURE_SETTINGS
 * (a one-time adb grant, see scripts/install.sh); everything else links to Android's own screens.
 */
class SystemSettings(private val context: Context) {
    private val resolver = context.contentResolver

    val canWrite: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun write(block: () -> Unit): Boolean = canWrite && runCatching { block() }.isSuccess

    // --- Power ---

    /** "Turn off TV after" this long without input; -1 = never. */
    fun sleepTimeoutMs(): Int = Settings.Secure.getInt(resolver, KEY_SLEEP_TIMEOUT, -1)
    fun setSleepTimeoutMs(ms: Int) = write { Settings.Secure.putInt(resolver, KEY_SLEEP_TIMEOUT, ms) }

    // --- Date & time ---

    fun autoTime(): Boolean = Settings.Global.getInt(resolver, Settings.Global.AUTO_TIME, 1) == 1
    fun setAutoTime(on: Boolean) = write { Settings.Global.putInt(resolver, Settings.Global.AUTO_TIME, if (on) 1 else 0) }
    fun autoTimeZone(): Boolean = Settings.Global.getInt(resolver, Settings.Global.AUTO_TIME_ZONE, 1) == 1
    fun setAutoTimeZone(on: Boolean) = write { Settings.Global.putInt(resolver, Settings.Global.AUTO_TIME_ZONE, if (on) 1 else 0) }
    fun use24Hour(): Boolean = DateFormat.is24HourFormat(context)
    fun setUse24Hour(on: Boolean) = write { Settings.System.putString(resolver, Settings.System.TIME_12_24, if (on) "24" else "12") }
    fun timeZoneName(): String = TimeZone.getDefault().let { it.getDisplayName(it.inDaylightTime(java.util.Date()), TimeZone.LONG) }

    // --- Sound ---

    private val audio get() = context.getSystemService(AudioManager::class.java)
    fun volume(): Int = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
    fun maxVolume(): Int = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
    fun setVolume(level: Int) {
        runCatching { audio?.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
    }
    fun systemSounds(): Boolean = Settings.System.getInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 1
    fun setSystemSounds(on: Boolean) = write {
        Settings.System.putInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, if (on) 1 else 0)
        audio?.let { if (on) it.loadSoundEffects() else it.unloadSoundEffects() }
    }

    // --- Accessibility ---

    fun highContrastText(): Boolean = Settings.Secure.getInt(resolver, KEY_HIGH_CONTRAST, 0) == 1
    fun setHighContrastText(on: Boolean) = write { Settings.Secure.putInt(resolver, KEY_HIGH_CONTRAST, if (on) 1 else 0) }
    fun captions(): Boolean = Settings.Secure.getInt(resolver, KEY_CAPTIONS, 0) == 1
    fun setCaptions(on: Boolean) = write { Settings.Secure.putInt(resolver, KEY_CAPTIONS, if (on) 1 else 0) }

    // --- Network ---

    class NetworkStatus(val kind: String, val name: String?, val signal: String?, val ip: String?)

    fun network(): NetworkStatus {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val active = cm?.activeNetwork
        val caps = active?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        val ip = active?.let { runCatching { cm.getLinkProperties(it) }.getOrNull() }
            ?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
        return when {
            caps == null -> NetworkStatus("Not connected", null, null, null)
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkStatus("Ethernet", null, null, ip)
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val info = wifiInfo(caps)
                val ssid = info?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }
                val signal = info?.rssi?.takeIf { it > -127 }?.let(::signalLabel)
                NetworkStatus("Wi-Fi", ssid, signal, ip)
            }
            else -> NetworkStatus("Connected", null, null, ip)
        }
    }

    @Suppress("DEPRECATION")
    private fun wifiInfo(caps: NetworkCapabilities): WifiInfo? =
        (if (Build.VERSION.SDK_INT >= 29) caps.transportInfo as? WifiInfo else null)
            ?: runCatching { context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo }.getOrNull()

    private fun signalLabel(rssi: Int) = when {
        rssi >= -55 -> "Excellent"
        rssi >= -67 -> "Good"
        rssi >= -75 -> "Fair"
        else -> "Weak"
    }

    /** The Wi-Fi name is location data to Android: it needs the location permission (asked for on the page). */
    val canSeeNetworkName: Boolean
        get() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    // --- Bluetooth ---

    class BtDevice(val address: String, val name: String, val kind: String, val connected: Boolean, val battery: Int?)

    val canSeeBluetooth: Boolean
        get() = Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Paired devices, connected ones first. Asks each Bluetooth profile which devices are connected. */
    @SuppressLint("MissingPermission")
    suspend fun bluetoothDevices(): List<BtDevice> {
        if (!canSeeBluetooth) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        val connected = HashSet<String>()
        for (profile in Profiles) connected += connectedOn(adapter, profile)
        return bonded.map { d ->
            BtDevice(
                address = d.address,
                name = runCatching { (if (Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name }.getOrNull() ?: d.address,
                kind = deviceKind(d),
                connected = d.address in connected,
                battery = batteryLevel(d),
            )
        }.sortedWith(compareBy({ !it.connected }, { it.name.lowercase() }))
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectedOn(adapter: BluetoothAdapter, profile: Int): List<String> = withTimeoutOrNull(1_500) {
        suspendCancellableCoroutine { cont ->
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    val list = runCatching { proxy.connectedDevices.map { it.address } }.getOrDefault(emptyList())
                    runCatching { adapter.closeProfileProxy(p, proxy) }
                    if (cont.isActive) cont.resume(list)
                }
                override fun onServiceDisconnected(p: Int) = Unit
            }
            if (runCatching { adapter.getProfileProxy(context, listener, profile) }.getOrDefault(false) != true) {
                if (cont.isActive) cont.resume(emptyList())
            }
        }
    } ?: emptyList()

    @SuppressLint("MissingPermission")
    private fun deviceKind(d: BluetoothDevice): String {
        val cls = runCatching { d.bluetoothClass }.getOrNull() ?: return "Accessory"
        return when (cls.majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
            BluetoothClass.Device.Major.PERIPHERAL -> "Remote or keyboard"
            BluetoothClass.Device.Major.PHONE -> "Phone"
            BluetoothClass.Device.Major.COMPUTER -> "Computer"
            else -> "Accessory"
        }
    }

    /** Hidden API; works on many TVs, returns null where it's blocked. */
    private fun batteryLevel(d: BluetoothDevice): Int? = runCatching {
        (BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(d) as Int).takeIf { it in 0..100 }
    }.getOrNull()

    // --- About ---

    class Info(val title: String, val value: String)

    fun about(): List<Info> {
        val storage = runCatching {
            val fs = StatFs(Environment.getDataDirectory().path)
            "${Formatter.formatShortFileSize(context, fs.totalBytes - fs.availableBytes)} of ${Formatter.formatShortFileSize(context, fs.totalBytes)} used"
        }.getOrNull()
        val memory = runCatching {
            val mi = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            "${Formatter.formatShortFileSize(context, mi.availMem)} free of ${Formatter.formatShortFileSize(context, mi.totalMem)}"
        }.getOrNull()
        val name = Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val up = SystemClock.elapsedRealtime() / 60_000
        return listOfNotNull(
            name?.let { Info("Name", it) },
            Info("Model", "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"),
            Info("Android", "${Build.VERSION.RELEASE} · patch ${Build.VERSION.SECURITY_PATCH}"),
            Info("Build", Build.DISPLAY),
            storage?.let { Info("Storage", it) },
            memory?.let { Info("Memory", it) },
            network().ip?.let { Info("IP Address", it) },
            Info("Up Time", if (up >= 60 * 24) "${up / (60 * 24)} d ${up / 60 % 24} h" else "${up / 60} h ${up % 60} min"),
            version?.let { Info("Clean Launcher", it) },
        )
    }

    companion object {
        private const val KEY_SLEEP_TIMEOUT = "sleep_timeout"
        private const val KEY_HIGH_CONTRAST = "high_text_contrast_enabled"
        private const val KEY_CAPTIONS = "accessibility_captioning_enabled"
        /** Headset, A2DP, HID host (hidden constant 4), LE audio. */
        private val Profiles = listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP, 4, 22)

        val SleepTimeouts = listOf(15, 30, 60, 120, 240, 480, 720).map { it * 60_000 } + -1

        fun sleepLabel(ms: Int) = when {
            ms < 0 -> "Never"
            ms < 3_600_000 -> "${ms / 60_000} minutes"
            ms == 3_600_000 -> "1 hour"
            else -> "${ms / 3_600_000} hours"
        }

        /** Android screens linked from the pages, for whatever the launcher can't change itself. */
        object Links {
            const val WIFI = Settings.ACTION_WIFI_SETTINGS
            const val PAIR_ACCESSORY = "com.google.android.intent.action.CONNECT_INPUT"
            const val PICTURE = "com.mitv.settings.PICTURE_SETTINGS"
            const val SOUND = Settings.ACTION_SOUND_SETTINGS
            const val DISPLAY = Settings.ACTION_DISPLAY_SETTINGS
            const val ENERGY = "com.google.android.tv.settings.energymodes"
            const val DATE = Settings.ACTION_DATE_SETTINGS
            const val ACCESSIBILITY = Settings.ACTION_ACCESSIBILITY_SETTINGS
            const val CAPTIONS = Settings.ACTION_CAPTIONING_SETTINGS
            const val DEVICE_INFO = Settings.ACTION_DEVICE_INFO_SETTINGS
            const val APPS = Settings.ACTION_APPLICATION_SETTINGS
            const val LANGUAGE = Settings.ACTION_LOCALE_SETTINGS
        }

        /** An intent for [action], or null if this TV has no such screen. */
        fun link(context: Context, action: String): Intent? =
            Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).takeIf { it.resolveActivity(context.packageManager) != null }
    }
}
