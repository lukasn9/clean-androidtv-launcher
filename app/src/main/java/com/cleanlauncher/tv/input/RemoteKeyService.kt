package com.cleanlauncher.tv.input

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.cleanlauncher.tv.MainActivity

/**
 * Remote keys the system would otherwise send to the (disabled) Google TV launcher:
 * holding Home opens our navbar, the Settings key opens our Settings panel, the Input key (where the remote has
 * one) opens our input switcher.
 * Home itself is only observed, never consumed, so a normal press still goes home.
 */
class RemoteKeyService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val openNavbar = Runnable { if (screenOn()) open(MainActivity.OPEN_NAVBAR) }

    override fun onServiceConnected() {
        Log.i(TAG, "connected")
        running = true
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "key ${event.keyCode} action ${event.action} repeat ${event.repeatCount}")
        when (event.keyCode) {
            KeyEvent.KEYCODE_HOME -> {
                lastHomeKey = SystemClock.uptimeMillis()
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    handler.removeCallbacks(openNavbar)
                    handler.postDelayed(openNavbar, HOLD_MS)
                } else if (event.action == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(openNavbar)
                }
                return false
            }
            KeyEvent.KEYCODE_SETTINGS -> {
                if (event.action == KeyEvent.ACTION_UP && screenOn()) open(MainActivity.OPEN_SETTINGS)
                return true
            }
            KeyEvent.KEYCODE_TV_INPUT -> {
                if (event.action == KeyEvent.ACTION_UP && screenOn()) open(MainActivity.OPEN_INPUTS)
                return true
            }
        }
        return false
    }

    private fun screenOn() = getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun open(target: String) {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_OPEN, target)
        runCatching { startActivity(intent) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(openNavbar)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RemoteKeys"
        private const val HOLD_MS = 500L

        /** Whether the service is on. Same process as the launcher, so MainActivity can read these directly. */
        @Volatile var running = false
            private set

        /** When the Home key was last seen (uptime ms), to tell a real Home press from the system going home. */
        @Volatile var lastHomeKey = 0L
            private set
    }
}
