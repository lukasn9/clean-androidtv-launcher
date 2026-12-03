package com.cleanlauncher.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap

/** A home-screen background. Every preset is dark enough for white text and tiles to read on it. */
sealed class Wallpaper(val id: String, val name: String) {
    class Solid(id: String, name: String, val color: Color) : Wallpaper(id, name)

    /** Diagonal gradient from top-left to bottom-right. */
    class Gradient(id: String, name: String, val colors: List<Color>) : Wallpaper(id, name)

    /**
     * A photo from `assets/backgrounds/<category>/`. Drawn centre-cropped to fill the screen, whatever its shape.
     * Photos have no name: they're picked by their thumbnail.
     * [thumb] is its small pre-made copy in `<category>/thumbs/` (made by scripts/images.sh), if there is one.
     */
    class Image(id: String, val asset: String, val thumb: String? = null) : Wallpaper(id, "")

    /** Brush sized to [width]×[height] px. For an image, the dark fill shown until it has loaded. */
    fun brush(width: Float, height: Float): Brush = when (this) {
        is Solid -> SolidColor(color)
        is Gradient -> Brush.linearGradient(colors, start = Offset.Zero, end = Offset(width, height))
        is Image -> SolidColor(Color(0xFF0E0E10))
    }
}

/** One folder of photos, shown as its own section in Settings > Background. */
class ImageCategory(val name: String, val images: List<Wallpaper.Image>)

object Backgrounds {
    private const val ASSET_DIR = "backgrounds"
    private val ImageExtensions = setOf("jpg", "jpeg", "png", "webp")

    val gradients = listOf(
        Wallpaper.Gradient("g-graphite", "Graphite", listOf(Color(0xFF2E2E33), Color(0xFF151517), Color(0xFF050506))),
        Wallpaper.Gradient("g-midnight", "Midnight", listOf(Color(0xFF1B2A4A), Color(0xFF0B1020), Color(0xFF040509))),
        Wallpaper.Gradient("g-aurora", "Aurora", listOf(Color(0xFF0E4A4F), Color(0xFF14284A), Color(0xFF2A1240))),
        Wallpaper.Gradient("g-dusk", "Dusk", listOf(Color(0xFF4A2350), Color(0xFF2A1638), Color(0xFF0E0A18))),
        Wallpaper.Gradient("g-ocean", "Ocean", listOf(Color(0xFF0B4F6C), Color(0xFF0A2C45), Color(0xFF04121E))),
        Wallpaper.Gradient("g-forest", "Forest", listOf(Color(0xFF1F4A33), Color(0xFF10291D), Color(0xFF05100B))),
        Wallpaper.Gradient("g-ember", "Ember", listOf(Color(0xFF5A2418), Color(0xFF331410), Color(0xFF100605))),
        Wallpaper.Gradient("g-lavender", "Lavender", listOf(Color(0xFF4B4372), Color(0xFF2A2647), Color(0xFF0F0E1C))),
    )

    val colors = listOf(
        Wallpaper.Solid("c-black", "Black", Color(0xFF000000)),
        Wallpaper.Solid("c-graphite", "Graphite", Color(0xFF1C1C1E)),
        Wallpaper.Solid("c-slate", "Slate", Color(0xFF26303A)),
        Wallpaper.Solid("c-navy", "Navy", Color(0xFF14203A)),
        Wallpaper.Solid("c-pine", "Pine", Color(0xFF15302A)),
        Wallpaper.Solid("c-plum", "Plum", Color(0xFF2E1A33)),
        Wallpaper.Solid("c-wine", "Wine", Color(0xFF3A1620)),
        Wallpaper.Solid("c-cocoa", "Cocoa", Color(0xFF2E2420)),
    )

    val default: Wallpaper = gradients.first()

    /** Photo categories bundled in the APK. Filled by [scan]. */
    var imageCategories: List<ImageCategory> = emptyList()
        private set

    /** Lists `assets/backgrounds/<category>/<image>`. Cheap (no decoding); call once at startup. */
    fun scan(context: Context) {
        val assets = context.assets
        imageCategories = assets.list(ASSET_DIR).orEmpty().sorted().mapNotNull { folder ->
            val files = assets.list("$ASSET_DIR/$folder").orEmpty().sorted()
                .filter { it.substringAfterLast('.').lowercase() in ImageExtensions }
            val thumbs = assets.list("$ASSET_DIR/$folder/thumbs").orEmpty().toSet()
            val images = files.map { file ->
                val thumb = "${file.substringBeforeLast('.')}.jpg".takeIf { it in thumbs }?.let { "$ASSET_DIR/$folder/thumbs/$it" }
                Wallpaper.Image("img:$folder/$file", "$ASSET_DIR/$folder/$file", thumb)
            }
            if (images.isEmpty()) null else ImageCategory(displayName(folder), images)
        }
    }

    fun byId(id: String?): Wallpaper =
        (gradients + colors + imageCategories.flatMap { it.images }).firstOrNull { it.id == id } ?: default

    /** "02_deep-space" → "Deep Space": drops an ordering prefix, turns separators into spaces, capitalises words. */
    fun displayName(raw: String): String =
        raw.replace(Regex("^\\d+[\\s._-]+"), "")
            .split(Regex("[\\s._-]+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
            .ifEmpty { raw }
}

/** Decodes background photos: the full one for the screen, and small thumbnails for the settings swatches. */
object WallpaperImages {
    private val thumbs = LruCache<String, ImageBitmap>(64)
    private var full: Pair<String, ImageBitmap>? = null

    /** Blocking: call off the main thread. Only the current background is kept in memory. */
    @Synchronized
    fun full(context: Context, image: Wallpaper.Image, width: Int, height: Int): ImageBitmap? {
        full?.let { (asset, bitmap) -> if (asset == image.asset) return bitmap }
        val bitmap = decode(context, image.asset, width, height) ?: return null
        full = image.asset to bitmap
        return bitmap
    }

    fun peekFull(image: Wallpaper.Image): ImageBitmap? = full?.takeIf { it.first == image.asset }?.second

    fun peekThumb(image: Wallpaper.Image): ImageBitmap? = thumbs.get(image.asset)

    /** Blocking: call off the main thread. Uses the pre-made thumbnail; decoding the full photo is the fallback. */
    fun thumb(context: Context, image: Wallpaper.Image): ImageBitmap? {
        thumbs.get(image.asset)?.let { return it }
        val bitmap = image.thumb?.let { decode(context, it, ThumbWidth, ThumbHeight) }
            ?: decode(context, image.asset, ThumbWidth, ThumbHeight)
        return bitmap?.also { thumbs.put(image.asset, it) }
    }

    private const val ThumbWidth = 160
    private const val ThumbHeight = 90

    /** Decodes at the smallest power-of-two size that still covers [width]×[height]; cropping happens when drawn. */
    private fun decode(context: Context, asset: String, width: Int, height: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.assets.open(asset).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.assets.open(asset).use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
    }.getOrNull()
}
