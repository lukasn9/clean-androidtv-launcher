package com.cleanlauncher.tv.screensaver

import android.service.dreams.DreamService
import com.cleanlauncher.tv.Backgrounds

/** Clean Launcher's screensaver: a slideshow of the photos in `screensavers/` (or the background photos). */
class PhotoDream : DreamService() {
    private var slideshow: SlideshowView? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        Backgrounds.scan(this)
        slideshow = Screensaver(this).let { SlideshowView(this, it.photos(), it.dimAmount()) }.also(::setContentView)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        slideshow?.start()
    }

    override fun onDreamingStopped() {
        slideshow?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        slideshow?.release()
        slideshow = null
        super.onDetachedFromWindow()
    }
}
