package com.cleanlauncher.tv.screensaver

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.dreams.DreamService
import com.cleanlauncher.tv.Backgrounds
import com.cleanlauncher.tv.ImageCategory
import com.cleanlauncher.tv.Wallpaper

/** How strongly the photo screensaver is dimmed. */
enum class DimLevel(val label: String, val amount: Float) { None("None", 0f), Low("Low", 0.3f), Medium("Medium", 0.5f), High("High", 0.7f) }

/** A folder of screensaver photos in `assets/screensavers/`. [folder] null means every folder. */
data class PhotoCollection(val folder: String?, val name: String)

/**
 * The TV's screensaver settings, plus the photo collection our own screensaver shows.
 * Changing the system ones needs WRITE_SECURE_SETTINGS, granted once over adb (scripts/install.sh --grant-settings).
 */
class Screensaver(private val context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    val canChangeSystem: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun enabled(): Boolean = Settings.Secure.getInt(resolver, KEY_ENABLED, 1) == 1

    fun setEnabled(on: Boolean) = write { Settings.Secure.putInt(resolver, KEY_ENABLED, if (on) 1 else 0) }

    /** Idle time before the screensaver starts (or, with it off, before the screen turns off). */
    fun timeoutMs(): Int = Settings.System.getInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, 600_000)

    fun setTimeoutMs(ms: Int) = write { Settings.System.putInt(resolver, Settings.System.SCREEN_OFF_TIMEOUT, ms) }

    fun current(): ComponentName? =
        Settings.Secure.getString(resolver, KEY_COMPONENTS)?.split(',')?.firstOrNull()?.let(ComponentName::unflattenFromString)

    val photoDream: ComponentName get() = ComponentName(context, PhotoDream::class.java)

    /** Whether our Photos screensaver is the one the TV runs. It's the only one the launcher offers. */
    fun photosOn(): Boolean = enabled() && current() == photoDream

    /** On: makes Photos the TV's screensaver and switches screensavers on. Off: switches them off. */
    fun setPhotosOn(on: Boolean) = write {
        if (on) Settings.Secure.putString(resolver, KEY_COMPONENTS, photoDream.flattenToString())
        Settings.Secure.putInt(resolver, KEY_ENABLED, if (on) 1 else 0)
    }

    // --- Our photo screensaver ---

    fun collections(): List<PhotoCollection> =
        listOf(PhotoCollection(null, "All photos")) +
            context.assets.list(ASSET_DIR).orEmpty().sorted()
                .filter { context.assets.list("$ASSET_DIR/$it").orEmpty().any(::isImage) }
                .map { PhotoCollection(it, Backgrounds.displayName(it)) }

    fun collection(): PhotoCollection {
        val folder = prefs.getString(KEY_COLLECTION, null)
        return collections().firstOrNull { it.folder == folder } ?: collections().first()
    }

    /** Picking a collection means shuffling it, so it also clears a single chosen photo. */
    fun setCollection(collection: PhotoCollection) =
        prefs.edit().putString(KEY_COLLECTION, collection.folder).remove(KEY_PHOTO).apply()

    /** The one photo to show instead of shuffling a collection (an asset path), or null. */
    fun photo(): String? = prefs.getString(KEY_PHOTO, null)?.takeIf { it in photoChoices().flatMap { c -> c.images.map { i -> i.asset } } }

    fun setPhoto(asset: String?) = prefs.edit().putString(KEY_PHOTO, asset).apply()

    /** How much to darken the photos (and clock), e.g. for a dark room. */
    fun dimLevel(): DimLevel = prefs.getString(KEY_DIM_LEVEL, null)?.let { runCatching { DimLevel.valueOf(it) }.getOrNull() } ?: DimLevel.None
    fun setDimLevel(level: DimLevel) = prefs.edit().putString(KEY_DIM_LEVEL, level.name).apply()
    /** 0 (not at all) to 1 (black). */
    fun dimAmount(): Float = dimLevel().amount

    /**
     * Every photo the screensaver can show, by collection, with thumbnails: the screensaver photos, or the
     * background photos while there are none.
     */
    fun photoChoices(): List<ImageCategory> {
        val assets = context.assets
        val folders = assets.list(ASSET_DIR).orEmpty().sorted()
        val screensaver = folders.mapNotNull { folder ->
            val dir = "$ASSET_DIR/$folder"
            val thumbs = assets.list("$dir/thumbs").orEmpty().toSet()
            val images = assets.list(dir).orEmpty().sorted().filter(::isImage).map { file ->
                val thumb = "${file.substringBeforeLast('.')}.jpg".takeIf { it in thumbs }?.let { "$dir/thumbs/$it" }
                Wallpaper.Image("$dir/$file", "$dir/$file", thumb)
            }
            if (images.isEmpty()) null else ImageCategory(Backgrounds.displayName(folder), images)
        }
        // Ids are the asset paths, which is what [setPhoto] stores.
        return screensaver.ifEmpty {
            Backgrounds.imageCategories.map { c -> ImageCategory(c.name, c.images.map { Wallpaper.Image(it.asset, it.asset, it.thumb) }) }
        }
    }

    /**
     * Asset paths for the slideshow: the single chosen photo, else the chosen collection, else every screensaver
     * photo, else the background photos. Empty means the slideshow falls back to the gradient presets.
     */
    fun photos(): List<String> {
        photo()?.let { return listOf(it) }
        val assets = context.assets
        fun images(dir: String) = assets.list(dir).orEmpty().filter(::isImage).map { "$dir/$it" }
        val folders = assets.list(ASSET_DIR).orEmpty().sorted()
        val chosen = collection().folder
        val screensaver = (if (chosen != null && chosen in folders) listOf(chosen) else folders).flatMap { images("$ASSET_DIR/$it") }
        if (screensaver.isNotEmpty()) return screensaver
        return Backgrounds.imageCategories.flatMap { c -> c.images.map { it.asset } }
    }

    /**
     * Starts the Photos screensaver for real, through the TV's own "start screensaver" action. Null where the TV
     * has no such action, or Photos isn't the active screensaver (the action would start another one, or sleep).
     */
    fun startNowIntent(): Intent? =
        Intent(ACTION_START_DREAM).takeIf { photosOn() && it.resolveActivity(context.packageManager) != null }

    private inline fun write(block: () -> Unit): Boolean =
        canChangeSystem && runCatching { block() }.isSuccess

    private fun isImage(name: String) = name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp")

    companion object {
        const val ASSET_DIR = "screensavers"
        private const val KEY_ENABLED = "screensaver_enabled"
        private const val KEY_COMPONENTS = "screensaver_components"
        private const val KEY_COLLECTION = "screensaverCollection"
        private const val KEY_PHOTO = "screensaverPhoto"
        private const val KEY_DIM_LEVEL = "screensaverDimLevel"
        /** Android TV Settings' voice action for "start the screensaver" (DaydreamVoiceAction). */
        private const val ACTION_START_DREAM = "com.google.android.pano.action.SLEEP"

        /** "Start after" choices. Never still ends at the TV's own sleep timer. */
        val Timeouts = listOf(60_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000, 7_200_000, Int.MAX_VALUE)

        fun timeoutLabel(ms: Int): String = when {
            ms == Int.MAX_VALUE -> "Never"
            ms >= 3_600_000 -> "${ms / 3_600_000} hour${if (ms >= 7_200_000) "s" else ""}"
            ms >= 60_000 -> "${ms / 60_000} min"
            else -> "${ms / 1000} s"
        }
    }
}
