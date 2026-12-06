package com.cleanlauncher.tv

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * Tile art for one app.
 * [banner] is the app's 16:9 TV banner, or null if it only has an icon (then [icon] is set).
 * [tint] is the art's average colour, used behind icon-only tiles.
 */
class Artwork(val banner: ImageBitmap?, val icon: ImageBitmap?, val tint: Color)

class ArtworkLoader(context: Context) {
    private val pm = context.packageManager

    /** A focused tile's size in pixels: banners are kept at about this size, so they're scaled only once on screen. */
    private val tileW: Int
    private val tileH: Int
    init {
        val px = context.resources.displayMetrics.density * 1.13f
        tileW = (158 * px).toInt()
        tileH = (88 * px).toInt()
    }
    private val cache = HashMap<String, Artwork>()

    fun peek(key: String): Artwork? = synchronized(cache) { cache[key] }

    fun evict(key: String) = synchronized(cache) { cache.remove(key) }

    /** Blocking: call off the main thread. */
    fun load(entry: AppEntry): Artwork {
        peek(entry.key)?.let { return it }
        val info = entry.activityInfo
        val banner = loadBanner(info)?.let(::bannerBitmap)
        val icon = if (banner == null) render(loadIcon(info), 192, 192) else null
        val source = banner ?: icon!!

        val tint = averageColor(Bitmap.createScaledBitmap(source, 40, 22, true))
        val art = Artwork(banner?.asImageBitmap(), icon?.asImageBitmap(), tint)
        synchronized(cache) { cache[entry.key] = art }
        return art
    }

    /** The banner at the highest density the app ships (most ship only xhdpi, 320x180). */
    private fun loadBanner(info: ActivityInfo): Drawable? {
        val res = info.bannerResource.takeIf { it != 0 } ?: info.applicationInfo.banner
        if (res != 0) {
            runCatching {
                pm.getResourcesForApplication(info.applicationInfo)
                    .getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null)
            }.getOrNull()?.let { return it }
        }
        return runCatching { info.loadBanner(pm) ?: info.applicationInfo.loadBanner(pm) }.getOrNull()
    }

    /**
     * The banner's own pixels when they're about tile-sized: re-rendering them at another size first and then
     * scaling again on screen (as before) blurred them twice. Larger ones are shrunk once to the focused tile size;
     * vectors and other drawables are drawn at that size.
     */
    private fun bannerBitmap(d: Drawable): Bitmap {
        val bmp = (d as? BitmapDrawable)?.bitmap ?: return render(d, tileW, tileH)
        return if (bmp.width <= tileW * 1.3f) bmp else Bitmap.createScaledBitmap(bmp, tileW, tileH, true)
    }

    /** Prefer the highest-density icon the app ships; the default one is often 48dp-sized and blurry on 4K. */
    private fun loadIcon(info: ActivityInfo): Drawable {
        val res = info.iconResource.takeIf { it != 0 } ?: info.applicationInfo.icon
        if (res != 0) {
            runCatching {
                pm.getResourcesForApplication(info.applicationInfo)
                    .getDrawableForDensity(res, DisplayMetrics.DENSITY_XXXHIGH, null)
            }.getOrNull()?.let { return it }
        }
        return info.loadIcon(pm)
    }

    private fun render(d: Drawable, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        return bmp
    }

    private fun averageColor(bmp: Bitmap): Color {
        var r = 0L; var g = 0L; var b = 0L; var n = 0L
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
            val p = bmp.getPixel(x, y)
            val a = p ushr 24
            if (a < 128) continue
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
        }
        if (n == 0L) return Color(0xFF2C2C2E)
        // Darken a little so white icons and labels stay readable on top of it.
        fun c(v: Long) = (v / n * 0.8f) / 255f
        return Color(c(r), c(g), c(b))
    }

}
