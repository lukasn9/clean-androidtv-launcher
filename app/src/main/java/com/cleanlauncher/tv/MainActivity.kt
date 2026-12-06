package com.cleanlauncher.tv

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntRect
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.cleanlauncher.tv.input.RemoteKeyService
import com.cleanlauncher.tv.store.Installer
import com.cleanlauncher.tv.store.StoreManager
import com.cleanlauncher.tv.store.UpdateCheck
import com.cleanlauncher.tv.ui.HomeScreen
import com.cleanlauncher.tv.ui.OpenRequest
import com.cleanlauncher.tv.ui.OpenTarget

class MainActivity : ComponentActivity() {
    private lateinit var repository: AppRepository
    private lateinit var artwork: ArtworkLoader

    /** Bumped to make the home screen re-read installed apps. */
    private var reloadSignal by mutableIntStateOf(0)
    /** Bumped when Home is pressed while already home: jump back to the first app. */
    private var homeSignal by mutableIntStateOf(0)
    /** Set when the remote-key service asks for the navbar or Settings. */
    private var openRequest by mutableStateOf<OpenRequest?>(null)
    private var openSeq = 0
    /** Uptime when the launcher last came on screen (start, or screen on). */
    private var shownAt = 0L

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { shownAt = SystemClock.uptimeMillis() }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let(artwork::evict)
            reloadSignal++
            StoreManager.refreshInstalled()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AppRepository(this)
        artwork = ArtworkLoader(this)
        Backgrounds.scan(this)
        StoreManager.init(this)
        UpdateCheck.schedule(this)
        setContent {
            HomeScreen(
                repository = repository,
                artwork = artwork,
                reloadSignal = reloadSignal,
                homeSignal = homeSignal,
                openRequest = openRequest,
                onLaunch = ::launch,
                onAppInfo = ::openAppInfo,
                onStartIntent = { runCatching { startActivity(it) } },
            )
        }
        handleOpenExtra(intent)
        ContextCompat.registerReceiver(this, screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        unregisterReceiver(screenOnReceiver)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        shownAt = SystemClock.uptimeMillis()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        reloadSignal++ // catch anything that changed while another app was in front
        StoreManager.refreshInstalled()
    }

    override fun onResume() {
        super.onResume()
        Installer.appVisible = true
        Installer.showWaiting(this) // App Store installs that finished downloading while you were away
    }

    override fun onPause() {
        Installer.appVisible = false
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(packageReceiver)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        // Only a Home press while we're already on screen counts; coming back from another app is just "go home".
        val wasVisible = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) // paused, not stopped, during onNewIntent
        super.onNewIntent(intent)
        if (handleOpenExtra(intent)) return
        if (wasVisible && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME) && isHomePress()) homeSignal++
    }

    /**
     * Whether a Home intent came from the user pressing Home. The TV also sends Home intents itself, e.g. while
     * booting or waking up, and those must not jump focus or open the navbar.
     */
    private fun isHomePress(): Boolean {
        val now = SystemClock.uptimeMillis()
        // The remote-key service saw the key just now: certainly a press. (It doesn't see Home on every TV.)
        if (RemoteKeyService.running && now - RemoteKeyService.lastHomeKey < HOME_KEY_WINDOW_MS) return true
        // Otherwise only Home intents that arrive right after the launcher came on screen are the system's own.
        return now - shownAt > SETTLE_MS
    }

    private fun handleOpenExtra(intent: Intent?): Boolean {
        val target = when (intent?.getStringExtra(EXTRA_OPEN)) {
            OPEN_NAVBAR -> OpenTarget.NavBar
            OPEN_SETTINGS -> OpenTarget.Settings
            OPEN_INPUTS -> OpenTarget.Inputs
            OPEN_STORE -> OpenTarget.Store
            else -> return false
        }
        intent.removeExtra(EXTRA_OPEN) // don't replay it after a configuration change
        val app = intent.getStringExtra(EXTRA_STORE_APP)?.takeIf { target == OpenTarget.Store }
        intent.removeExtra(EXTRA_STORE_APP)
        openRequest = OpenRequest(target, ++openSeq, app)
        return true
    }

    private fun launch(entry: AppEntry, from: IntRect?) {
        // Grow the app out of its tile, like tvOS.
        val options = from?.let {
            ActivityOptions.makeScaleUpAnimation(window.decorView, it.left, it.top, it.width, it.height).toBundle()
        }
        try {
            startActivity(entry.intent, options)
            repository.recordLaunch(entry.key)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Can't open ${entry.label}", Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Can't open ${entry.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAppInfo(entry: AppEntry) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", entry.key, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
    }

    companion object {
        const val EXTRA_OPEN = "com.cleanlauncher.tv.OPEN"
        /** With OPEN=store: the package whose App Store page to show. */
        const val EXTRA_STORE_APP = "com.cleanlauncher.tv.STORE_APP"
        private const val HOME_KEY_WINDOW_MS = 2_000L
        private const val SETTLE_MS = 5_000L
        const val OPEN_NAVBAR = "navbar"
        const val OPEN_SETTINGS = "settings"
        const val OPEN_INPUTS = "inputs"
        const val OPEN_STORE = "store"
    }
}
