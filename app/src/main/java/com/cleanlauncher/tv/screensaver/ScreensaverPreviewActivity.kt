package com.cleanlauncher.tv.screensaver

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import com.cleanlauncher.tv.Backgrounds

/** Shows the photo screensaver right away, from Settings. Any key ends it. */
class ScreensaverPreviewActivity : Activity() {
    private lateinit var slideshow: SlideshowView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Backgrounds.scan(this)
        slideshow = Screensaver(this).let { SlideshowView(this, it.photos(), it.dimAmount()) }
        setContentView(slideshow)
    }

    override fun onStart() { super.onStart(); slideshow.start() }
    override fun onStop() { slideshow.stop(); super.onStop() }
    override fun onDestroy() { slideshow.release(); super.onDestroy() }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) finish()
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { finish(); return true }
}
