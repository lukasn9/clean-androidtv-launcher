package com.cleanlauncher.tv

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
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

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let(artwork::evict)
            reloadSignal++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AppRepository(this)
        artwork = ArtworkLoader(this)
        Backgrounds.scan(this)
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
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        reloadSignal++ // catch anything that changed while another app was in front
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
        if (wasVisible && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) homeSignal++
    }

    private fun handleOpenExtra(intent: Intent?): Boolean {
        val target = when (intent?.getStringExtra(EXTRA_OPEN)) {
            OPEN_NAVBAR -> OpenTarget.NavBar
            OPEN_SETTINGS -> OpenTarget.Settings
            else -> return false
        }
        intent.removeExtra(EXTRA_OPEN) // don't replay it after a configuration change
        openRequest = OpenRequest(target, ++openSeq)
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
        const val OPEN_NAVBAR = "navbar"
        const val OPEN_SETTINGS = "settings"
    }
}
