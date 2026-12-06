package com.cleanlauncher.tv.screensaver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import androidx.compose.ui.graphics.toArgb
import com.cleanlauncher.tv.Backgrounds
import java.util.concurrent.Executors

/**
 * Full-screen photo slideshow with a slow pan-and-zoom and a clock, for the screensaver and its preview.
 * Plain Views (no Compose) so the screensaver stays light. With no photos it drifts through the gradient presets.
 */
class SlideshowView(context: Context, photos: List<String>, dim: Float = 0f) : FrameLayout(context) {
    private val queue = photos.shuffled()
    private val layers = arrayOf(ImageView(context), ImageView(context))
    private var front = 0
    private var position = 0
    private val main = Handler(Looper.getMainLooper())
    private val decoder = Executors.newSingleThreadExecutor()
    private var running = false
    private val next = Runnable { showNext() }

    init {
        setBackgroundColor(Color.BLACK)
        layers.forEach {
            it.scaleType = ImageView.ScaleType.CENTER_CROP
            it.outlineProvider = null // Z is only for draw order; no shadows
            it.alpha = 0f
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        // Darken the bottom-left corner so the clock reads on any photo. The dim setting darkens the whole screen
        // through this same layer (no extra full-screen pass): black at the dim's alpha, the corner on top of that.
        val top = (dim * 255).toInt().coerceIn(0, 255)
        val bottom = (255 - (255 - top) * (255 - 0x8C) / 255).coerceIn(0, 255)
        addView(
            View(context).apply {
                translationZ = 2f
                outlineProvider = null
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.argb(top, 0, 0, 0), Color.argb(top, 0, 0, 0), Color.argb(bottom, 0, 0, 0)),
                )
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        // The clock dims too, a little less than the photos so it stays readable.
        addView(clock().apply { translationZ = 2f; alpha = 1f - dim * 0.6f }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            val m = dp(56)
            setMargins(m, 0, m, dp(44))
        })
    }

    fun start() {
        if (running) return
        running = true
        showNext()
    }

    fun stop() {
        running = false
        main.removeCallbacks(next)
        layers.forEach { it.animate().cancel() }
    }

    fun release() {
        stop()
        decoder.shutdownNow()
    }

    private fun showNext() {
        if (!running) return
        if (queue.isEmpty()) {
            val presets = Backgrounds.gradients
            val g = presets[position++ % presets.size]
            reveal(null, GradientDrawable(GradientDrawable.Orientation.TL_BR, g.colors.map { it.toArgb() }.toIntArray()))
            return
        }
        val asset = queue[position++ % queue.size]
        val w = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val h = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        decoder.execute {
            val bitmap = runCatching { decode(asset, w, h) }.getOrNull()
            main.post { if (running) { if (bitmap != null) reveal(bitmap, null) else showNext() } }
        }
    }

    /** Cross-fades the back layer in over the front one, then pans and zooms it slowly until the next photo. */
    private fun reveal(bitmap: Bitmap?, drawable: GradientDrawable?) {
        val incoming = layers[1 - front]
        val outgoing = layers[front]
        if (bitmap != null) incoming.setImageBitmap(bitmap) else incoming.setImageDrawable(drawable)
        incoming.animate().cancel()
        incoming.alpha = 0f
        // Pan and zoom together, and never pan further than the zoom has grown the photo past the screen edge,
        // or the black behind it shows as a strip at the side. At scale s each side has width * (s - 1) / 2 spare.
        val w = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val drift = (if (position % 2 == 0) 1 else -1) * w * DRIFT
        incoming.scaleX = START_SCALE; incoming.scaleY = START_SCALE
        incoming.translationX = -drift / 2
        // Draw order by Z: incoming photo over outgoing; scrim and clock (Z 2) stay on top.
        incoming.translationZ = 1f
        outgoing.translationZ = 0f
        incoming.animate().alpha(1f).setDuration(FADE_MS).withEndAction {
            outgoing.alpha = 0f
            (outgoing.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { outgoing.setImageDrawable(null) }
        }.start()
        incoming.animate().scaleX(END_SCALE).scaleY(END_SCALE).translationX(drift / 2)
            .setInterpolator(LinearInterpolator()).setDuration(SHOW_MS + FADE_MS * 2).start()
        front = 1 - front
        main.postDelayed(next, SHOW_MS)
    }

    private fun decode(asset: String, width: Int, height: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open(asset).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.assets.open(asset).use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun clock(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextClock(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(dp(12).toFloat(), 0f, dp(1).toFloat(), 0x80000000.toInt())
        })
        addView(TextClock(context).apply {
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMM")
            format12Hour = pattern
            format24Hour = pattern
            setTextColor(0xCCFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setShadowLayer(dp(10).toFloat(), 0f, dp(1).toFloat(), 0x80000000.toInt())
        })
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val SHOW_MS = 15_000L
        const val FADE_MS = 1_800L
        const val START_SCALE = 1.04f // 2% of the width spare on each side from the start
        const val END_SCALE = 1.10f
        const val DRIFT = 0.03f // total pan, as a fraction of the width: +-1.5%, inside the 2% spare
    }
}
