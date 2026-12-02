package com.cleanlauncher.tv.input

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.cleanlauncher.tv.MainActivity

/**
 * Remote keys the system would otherwise send to the (disabled) Google TV launcher:
 * holding Home opens our navbar, the Settings key opens our Settings panel.
 * Home itself is only observed, never consumed, so a normal press still goes home.
 */
class RemoteKeyService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val openNavbar = Runnable { open(MainActivity.OPEN_NAVBAR) }

    override fun onServiceConnected() {
        Log.i(TAG, "connected")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "key ${event.keyCode} action ${event.action} repeat ${event.repeatCount}")
        when (event.keyCode) {
            KeyEvent.KEYCODE_HOME -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    handler.removeCallbacks(openNavbar)
                    handler.postDelayed(openNavbar, HOLD_MS)
                } else if (event.action == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(openNavbar)
                }
                return false
            }
            KeyEvent.KEYCODE_SETTINGS -> {
                if (event.action == KeyEvent.ACTION_UP) open(MainActivity.OPEN_SETTINGS)
                return true
            }
        }
        return false
    }

    private fun open(target: String) {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_OPEN, target)
        runCatching { startActivity(intent) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(openNavbar)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "RemoteKeys"
        const val HOLD_MS = 500L
    }
}
