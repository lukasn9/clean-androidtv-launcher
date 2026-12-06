package com.cleanlauncher.tv

import com.cleanlauncher.tv.screensaver.DimLevel
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/** One launchable app on the home grid. [key] is the package name. */
data class AppEntry(
    val key: String,
    val label: String,
    val intent: Intent,
    val activityInfo: ActivityInfo,
    /** Preinstalled, never-updated system app (Xiaomi tools, media player…): sorted after real apps by default. */
    val isUtility: Boolean,
)

/** How the home grid is ordered. [Custom] is the user's own arrangement (Move). */
enum class SortMode(val label: String) {
    Custom("Custom order"),
    NameAsc("Name, A to Z"),
    NameDesc("Name, Z to A"),
    NewestInstalled("Newest installed first"),
    OldestInstalled("Oldest installed first"),
    MostLaunched("Most opened first"),
    LeastLaunched("Least opened first"),
}

/** How apps are laid out on Home: the 5-column [Grid], or a single horizontally scrolling [Row]. */
enum class HomeStyle(val label: String) { Row("Single row"), Grid("Grid") }

/** Everything the home screen needs from one load. */
data class HomeData(
    /** Apps on the grid, in display order. */
    val visible: List<AppEntry>,
    /** Apps the user switched off. Ignored while [showAll] is on. */
    val hidden: Set<String>,
    /** "Show all apps": every app is on the grid, whatever is in [hidden]. */
    val showAll: Boolean,
    val sort: SortMode,
    val style: HomeStyle,
    /** Apps pinned to the navbar, in pin order. May include apps hidden from the grid. */
    val pinned: List<AppEntry>,
    /** Every launchable app, in the user's custom order (search, settings). */
    val all: List<AppEntry>,
) {
    /** Apps currently kept off the grid. */
    val hiddenCount: Int get() = if (showAll) 0 else all.count { it.key in hidden }

    companion object {
        val Empty = HomeData(emptyList(), emptySet(), false, SortMode.Custom, HomeStyle.Row, emptyList(), emptyList())
    }
}

/** A saved home screen: which apps show, their order and sorting, and the background. */
data class SavedLayout(
    val id: String,
    val name: String,
    val created: Long,
    val order: List<String>,
    val hidden: Set<String>,
    val showAll: Boolean,
    val sort: SortMode,
    val style: HomeStyle,
    val background: String?,
)

/**
 * Finds launchable apps and keeps the user's order, visibility, sorting, pins, launch counts, background and
 * saved layouts. No feeds, no recommendations.
 */
class AppRepository(private val context: Context) {
    private val pm = context.packageManager
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val launches = context.getSharedPreferences("launches", Context.MODE_PRIVATE)

    fun load(): HomeData {
        val installed = queryInstalled()
        val byKey = installed.associateBy { it.key }
        val custom = customOrder(installed)
        val hidden = hidden()
        val showAll = showAll()
        val sort = sortMode()
        // Sorts are stable, so ties keep the custom order.
        val sorted = when (sort) {
            SortMode.Custom -> custom
            SortMode.NameAsc -> custom.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            SortMode.NameDesc -> custom.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.label })
            SortMode.NewestInstalled -> custom.sortedByDescending { installTime(it.key) }
            SortMode.OldestInstalled -> custom.sortedBy { installTime(it.key) }
            SortMode.MostLaunched -> custom.sortedByDescending { launchCount(it.key) }
            SortMode.LeastLaunched -> custom.sortedBy { launchCount(it.key) }
        }
        return HomeData(
            visible = if (showAll) sorted else sorted.filter { it.key !in hidden },
            hidden = hidden,
            showAll = showAll,
            sort = sort,
            style = homeStyle(),
            pinned = pinned().mapNotNull { byKey[it] },
            all = custom,
        )
    }

    /** Saved order first, then apps the user hasn't placed yet: real apps before system utilities, each A to Z. */
    private fun customOrder(installed: List<AppEntry>): List<AppEntry> {
        val saved = savedOrder()
        val byKey = installed.associateBy { it.key }
        val savedSet = saved.toSet()
        val rest = installed.filter { it.key !in savedSet }
            .sortedWith(compareBy<AppEntry> { it.isUtility }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return saved.mapNotNull { byKey[it] } + rest
    }

    private fun savedOrder() = prefs.getString(KEY_ORDER, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    /**
     * After a Move: [visibleKeys] is the new grid order. Apps not on the grid keep their place after them.
     * Moving an app means the user wants their own order, so sorting switches to [SortMode.Custom].
     */
    fun saveOrder(visibleKeys: List<String>) {
        val placed = visibleKeys.toSet()
        val order = visibleKeys + savedOrder().filter { it !in placed }
        prefs.edit().putString(KEY_ORDER, order.joinToString(",")).putString(KEY_SORT, SortMode.Custom.name).apply()
    }

    // --- Visibility ---

    fun showAll(): Boolean = prefs.getBoolean(KEY_SHOW_ALL, false)

    fun setShowAll(on: Boolean) = prefs.edit().putBoolean(KEY_SHOW_ALL, on).apply()

    fun setShown(key: String, shown: Boolean) =
        prefs.edit().putStringSet(KEY_HIDDEN, if (shown) hidden() - key else hidden() + key).apply()

    /** "Hide from Home" on a tile. With Show all on, everything else stays as it looks now. */
    fun hide(key: String) {
        if (showAll()) prefs.edit().putBoolean(KEY_SHOW_ALL, false).putStringSet(KEY_HIDDEN, setOf(key)).apply()
        else setShown(key, false)
    }

    fun unhideAll() = prefs.edit().remove(KEY_HIDDEN).apply()

    private fun hidden(): Set<String> = prefs.getStringSet(KEY_HIDDEN, emptySet())!!.toSet()

    // --- Sorting ---

    fun sortMode(): SortMode =
        prefs.getString(KEY_SORT, null)?.let { runCatching { SortMode.valueOf(it) }.getOrNull() } ?: SortMode.Custom

    fun setSortMode(mode: SortMode) = prefs.edit().putString(KEY_SORT, mode.name).apply()

    fun recordLaunch(key: String) = launches.edit().putInt(key, launchCount(key) + 1).apply()

    private fun launchCount(key: String) = launches.getInt(key, 0)

    private fun installTime(key: String): Long =
        runCatching { pm.getPackageInfo(key, 0).firstInstallTime }.getOrDefault(0L)

    // --- Layout style ---

    fun homeStyle(): HomeStyle =
        prefs.getString(KEY_STYLE, null)?.let { runCatching { HomeStyle.valueOf(it) }.getOrNull() } ?: HomeStyle.Row

    fun setHomeStyle(style: HomeStyle) = prefs.edit().putString(KEY_STYLE, style.name).apply()

    /** Whether the focused app's name shows under its tile. Off by default: the banners already say it. */
    fun showNames(): Boolean = prefs.getBoolean(KEY_NAMES, false)

    fun setShowNames(show: Boolean) = prefs.edit().putBoolean(KEY_NAMES, show).apply()

    /** The TV input last switched to from the launcher, so the Inputs panel opens on it. */
    fun lastInput(): String? = prefs.getString(KEY_LAST_INPUT, null)
    fun setLastInput(id: String) = prefs.edit().putString(KEY_LAST_INPUT, id).apply()

    // --- Pins ---

    fun pinned(): List<String> = prefs.getString(KEY_PINNED, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    fun pin(key: String) {
        if (key !in pinned()) prefs.edit().putString(KEY_PINNED, (pinned() + key).joinToString(",")).apply()
    }

    fun unpin(key: String) = prefs.edit().putString(KEY_PINNED, (pinned() - key).joinToString(",")).apply()

    // --- Background ---

    fun backgroundId(): String? = prefs.getString(KEY_BACKGROUND, null)

    fun setBackgroundId(id: String) = prefs.edit().putString(KEY_BACKGROUND, id).apply()

    /** How much the home background is darkened (the same levels as the screensaver's Dim). */
    fun wallpaperDim(): DimLevel =
        prefs.getString(KEY_WALLPAPER_DIM, null)?.let { runCatching { DimLevel.valueOf(it) }.getOrNull() } ?: DimLevel.None

    fun setWallpaperDim(level: DimLevel) = prefs.edit().putString(KEY_WALLPAPER_DIM, level.name).apply()

    // --- Saved layouts ---

    fun layouts(): List<SavedLayout> {
        val json = prefs.getString(KEY_LAYOUTS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { array.getJSONObject(it).toLayout() }
        }.getOrDefault(emptyList())
    }

    /** Saves the current home screen as "Layout N", N being the lowest number no existing layout uses. */
    fun saveLayout(): SavedLayout {
        val existing = layouts()
        val used = existing.mapNotNull { LayoutName.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }.toSet()
        val n = generateSequence(1) { it + 1 }.first { it !in used }
        val layout = SavedLayout(
            id = "l$n-${System.currentTimeMillis()}",
            name = "Layout $n",
            created = System.currentTimeMillis(),
            order = customOrder(queryInstalled()).map { it.key },
            hidden = hidden(),
            showAll = showAll(),
            sort = sortMode(),
            style = homeStyle(),
            background = backgroundId(),
        )
        writeLayouts(existing + layout)
        return layout
    }

    fun applyLayout(id: String) {
        val layout = layouts().firstOrNull { it.id == id } ?: return
        prefs.edit()
            .putString(KEY_ORDER, layout.order.joinToString(","))
            .putStringSet(KEY_HIDDEN, layout.hidden)
            .putBoolean(KEY_SHOW_ALL, layout.showAll)
            .putString(KEY_SORT, layout.sort.name)
            .putString(KEY_STYLE, layout.style.name)
            .apply { layout.background?.let { putString(KEY_BACKGROUND, it) } }
            .apply()
    }

    fun deleteLayout(id: String) = writeLayouts(layouts().filter { it.id != id })

    private fun writeLayouts(list: List<SavedLayout>) {
        val array = JSONArray().apply { list.forEach { put(it.toJson()) } }
        // KEY_LAYOUT_SEQ was the old ever-increasing counter; drop it from older installs.
        prefs.edit().putString(KEY_LAYOUTS, array.toString()).remove(KEY_LAYOUT_SEQ).apply()
    }

    private fun SavedLayout.toJson() = JSONObject()
        .put("id", id).put("name", name).put("created", created)
        .put("order", JSONArray(order)).put("hidden", JSONArray(hidden.toList()))
        .put("showAll", showAll).put("sort", sort.name).put("style", style.name).put("background", background ?: JSONObject.NULL)

    private fun JSONObject.toLayout(): SavedLayout {
        fun strings(name: String) = optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return SavedLayout(
            id = getString("id"),
            name = getString("name"),
            created = optLong("created"),
            order = strings("order"),
            hidden = strings("hidden").toSet(),
            showAll = optBoolean("showAll"),
            sort = runCatching { SortMode.valueOf(optString("sort")) }.getOrDefault(SortMode.Custom),
            style = runCatching { HomeStyle.valueOf(optString("style")) }.getOrDefault(HomeStyle.Row),
            background = if (isNull("background")) null else optString("background"),
        )
    }

    // --- Installed apps ---

    private fun queryInstalled(): List<AppEntry> {
        val result = LinkedHashMap<String, AppEntry>()
        // TV (leanback) entry points win over phone ones for apps that have both.
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            for (ri in pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                val ai = ri.activityInfo
                if (ai.packageName == context.packageName || ai.packageName in result) continue
                // Built-in system apps with only a phone entry point are vendor debug tools on a TV
                // (MediaTek picture tuning, Calman, OTA internals). Sideloaded phone apps still show.
                if (category == Intent.CATEGORY_LAUNCHER && ai.applicationInfo.isUtility()) continue
                val launch = Intent(Intent.ACTION_MAIN).addCategory(category)
                    .setClassName(ai.packageName, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                result[ai.packageName] = AppEntry(ai.packageName, ri.loadLabel(pm).toString(), launch, ai, ai.applicationInfo.isUtility())
            }
        }
        // TV settings usually has no launcher entry; give it a tile like tvOS does.
        pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.let { ai ->
            if (ai.packageName !in result) {
                val launch = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                result[ai.packageName] = AppEntry(ai.packageName, "Settings", launch, ai, isUtility = true)
            }
        }
        return result.values.toList()
    }

    private fun ApplicationInfo.isUtility() =
        flags and ApplicationInfo.FLAG_SYSTEM != 0 && flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0

    private companion object {
        const val KEY_ORDER = "order"
        const val KEY_HIDDEN = "hidden"
        const val KEY_SHOW_ALL = "showAll"
        const val KEY_SORT = "sort"
        const val KEY_STYLE = "style"
        const val KEY_NAMES = "names"
        const val KEY_LAST_INPUT = "lastInput"
        const val KEY_PINNED = "pinned"
        const val KEY_BACKGROUND = "background"
        const val KEY_WALLPAPER_DIM = "wallpaperDim"
        const val KEY_LAYOUTS = "layouts"
        const val KEY_LAYOUT_SEQ = "layoutSeq"
        private val LayoutName = Regex("""Layout (\d+)""")
    }
}
