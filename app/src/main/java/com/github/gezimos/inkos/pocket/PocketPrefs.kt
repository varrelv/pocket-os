package com.github.gezimos.inkos.pocket

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.data.Constants
import com.github.gezimos.inkos.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Pocket OS preferences: one persistent store for every Pocket feature.
 *  - Hardware defaults: [S4] (what the XTEINK S4 needs; never user-editable).
 *  - Product defaults: the `def` value of each key (what Pocket OS ships with).
 *  - User preferences: whatever the user changed; written only on change, so updates keep them.
 * Settings that already exist in inkOS (theme, drawer, E-Ink refresh, status bar) are not duplicated:
 * Pocket Settings edits those through inkOS [Prefs].
 */
object PocketPrefs {
    private const val FILE = "pocketos_prefs"
    private const val DEFAULTS_VERSION = 1

    /** Hardware profile: XTEINK S4 (Android 11, E-Ink, page buttons, no vibration motor). */
    object S4 {
        const val HAS_HAPTICS = false
        const val MIN_TOUCH_DP = 48
        const val DOUBLE_PRESS_MS = 450L
    }

    enum class TextScale(val label: String, val factor: Float) { COMPACT("Compact", 0.9f), STANDARD("Standard", 1f), LARGE("Large", 1.15f) }
    enum class ClockFormat(val label: String) { SYSTEM("Follow system"), H12("12-hour"), H24("24-hour") }
    enum class DateFormat(val label: String, val pattern: String) {
        LONG("Saturday, 6 December", "EEEE, d MMMM"),
        SHORT("Sat, 6 Dec", "EEE, d MMM"),
        NUMERIC("06/12/2026", "dd/MM/yyyy")
    }
    enum class LibraryView { GALLERY, LIST }
    enum class LibrarySort(val label: String) { TITLE("Title"), AUTHOR("Author"), ADDED("Recently added") }

    /** Bumped on every write so Compose screens recompose. */
    val changes = MutableStateFlow(0)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun bool(ctx: Context, key: String, def: Boolean) = sp(ctx).getBoolean(key, def)
    fun int(ctx: Context, key: String, def: Int) = sp(ctx).getInt(key, def)
    fun str(ctx: Context, key: String, def: String) = sp(ctx).getString(key, def) ?: def
    fun put(ctx: Context, key: String, v: Any) {
        sp(ctx).edit().apply {
            when (v) {
                is Boolean -> putBoolean(key, v)
                is Int -> putInt(key, v)
                else -> putString(key, v.toString())
            }
        }.apply()
        changes.value = changes.value + 1
    }

    /** Keys that survive "Reset Pocket OS preferences": progress, world seed, running timers, Hub pairings, setup/tour state. */

    /**
     * Returns Pocket OS's own display and behaviour choices to defaults. Never touches Android settings, files,
     * the productivity database, reading data or the growth world.
     */
    fun resetPreferences(ctx: Context): Int {
        val p = sp(ctx)
        val keys = PrefsReset.keysToReset(p.all.keys)
        p.edit().apply { keys.forEach { remove(it) } }.apply()
        changes.value = changes.value + 1
        return keys.size
    }

    inline fun <reified E : Enum<E>> enum(ctx: Context, key: String, def: E): E =
        try { enumValueOf<E>(str(ctx, key, def.name)) } catch (_: Exception) { def }

    /**
     * Applies Pocket OS product defaults to inkOS settings once per DEFAULTS_VERSION.
     * Only keys the user never set are touched, so existing choices survive updates.
     */
    fun applyDefaultsOnce(ctx: Context) {
        val p = sp(ctx)
        if (p.getInt("defaults_version", 0) >= DEFAULTS_VERSION) return
        try {
            val ink = ctx.applicationContext.getSharedPreferences("com.github.gezimos.inkos", Context.MODE_PRIVATE)
            val prefs = Prefs(ctx)
            fun unset(k: String) = !ink.contains(k)
            if (unset("APP_THEME")) prefs.appTheme = Constants.Theme.Light
            if (unset("DRAWER_SHOW_ICONS")) prefs.drawerShowIcons = false
            if (unset(Constants.PrefKeys.APP_DRAWER_SIZE)) prefs.appDrawerSize = 19
            if (unset(Constants.PrefKeys.APP_DRAWER_GAP)) prefs.appDrawerGap = 12
            if (unset(Constants.PrefKeys.APP_DRAWER_AZ_FILTER)) prefs.appDrawerAzFilter = true
            if (unset(Constants.PrefKeys.APP_DRAWER_SORT_ORDER)) prefs.appDrawerSortOrder = 0
            if (unset("EINK_REFRESH_ENABLED")) prefs.einkRefreshEnabled = true
            // Pocket OS has its own Home: inkOS onboarding is not needed.
            prefs.firstOpen = false
        } catch (_: Exception) {
        }
        p.edit().putInt("defaults_version", DEFAULTS_VERSION).apply()
    }
}

/** Snapshot of Pocket settings for one composition pass. */
data class PocketConfig(
    val textScale: PocketPrefs.TextScale,
    val showClock: Boolean,
    val clockFormat: PocketPrefs.ClockFormat,
    val showDate: Boolean,
    val dateFormat: PocketPrefs.DateFormat,
    val showBattery: Boolean,
    val carouselEnabled: Boolean,
    val carouselCount: Int,
    val carouselLarge: Boolean,
    val carouselTitle: Boolean,
    val carouselAuthor: Boolean,
    val libraryView: PocketPrefs.LibraryView,
    val librarySort: PocketPrefs.LibrarySort,
    val libraryAuthor: Boolean,
    val goalMinutes: Int,
    val weekStartsMonday: Boolean,
    val pageKeysCarousel: Boolean,
    val homeDoublePressDrawer: Boolean,
    val quickExpanded: Boolean
) {
    companion object {
        fun load(ctx: Context) = PocketConfig(
            textScale = PocketPrefs.enum(ctx, "text_scale", PocketPrefs.TextScale.STANDARD),
            showClock = PocketPrefs.bool(ctx, "home_clock", true),
            clockFormat = PocketPrefs.enum(ctx, "clock_format", PocketPrefs.ClockFormat.SYSTEM),
            showDate = PocketPrefs.bool(ctx, "home_date", true),
            dateFormat = PocketPrefs.enum(ctx, "date_format", PocketPrefs.DateFormat.LONG),
            showBattery = PocketPrefs.bool(ctx, "home_battery", true),
            carouselEnabled = PocketPrefs.bool(ctx, "carousel", true),
            carouselCount = PocketPrefs.int(ctx, "carousel_count", 5).let { if (it in setOf(3, 5, 7)) it else 5 },
            carouselLarge = PocketPrefs.bool(ctx, "carousel_large", false),
            carouselTitle = PocketPrefs.bool(ctx, "carousel_title", true),
            carouselAuthor = PocketPrefs.bool(ctx, "carousel_author", true),
            libraryView = PocketPrefs.enum(ctx, "library_view", PocketPrefs.LibraryView.GALLERY),
            librarySort = PocketPrefs.enum(ctx, "library_sort", PocketPrefs.LibrarySort.TITLE),
            libraryAuthor = PocketPrefs.bool(ctx, "library_author", true),
            goalMinutes = PocketPrefs.int(ctx, "goal_minutes", 0),
            weekStartsMonday = PocketPrefs.bool(ctx, "week_monday", true),
            pageKeysCarousel = PocketPrefs.bool(ctx, "page_keys_carousel", true),
            homeDoublePressDrawer = PocketPrefs.bool(ctx, "home_double_drawer", true),
            // Quick Controls start minimized; the last choice is remembered.
            quickExpanded = PocketPrefs.bool(ctx, "quick_expanded", false)
        )
    }
}

/** Live config: recomposes whenever a Pocket setting changes. */
@Composable
fun rememberPocketConfig(): PocketConfig {
    val ctx = LocalContext.current
    val rev by PocketPrefs.changes.collectAsState()
    return remember(rev) { PocketConfig.load(ctx) }
}

/**
 * Pocket OS type scale, calibrated for the S4's small E-Ink panel at its native density
 * (global DPI is never changed). Bold weights carry hierarchy because E-Ink has no colour.
 */
data class PocketType(val f: Float) {
    val display: TextUnit get() = (56 * f).sp
    val title: TextUnit get() = (24 * f).sp
    val heading: TextUnit get() = (19 * f).sp
    val body: TextUnit get() = (16 * f).sp
    val label: TextUnit get() = (14 * f).sp
    val caption: TextUnit get() = (12.5f * f).sp
    val touch = PocketPrefs.S4.MIN_TOUCH_DP.dp
}

val LocalPocketType = staticCompositionLocalOf { PocketType(1f) }

@Composable
fun ProvidePocketType(content: @Composable () -> Unit) {
    val cfg = rememberPocketConfig()
    CompositionLocalProvider(LocalPocketType provides PocketType(cfg.textScale.factor), content = content)
}

/** Pure rule for "Reset Pocket OS preferences": progress, world seed, running timers, Hub pairings and setup/tour state survive. */
object PrefsReset {
    private val KEEP_PREFIXES = listOf("defaults_version", "world_seed", "recap_seen", "focus_state", "hub_", "setup_", "tour_")
    fun keysToReset(all: Set<String>): List<String> = all.filter { k -> KEEP_PREFIXES.none { k.startsWith(it) } }
}
