package com.github.gezimos.inkos.pocket.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import com.github.gezimos.inkos.pocket.PocketTokens
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Settings as SettingsIcon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.BuildConfig
import com.github.gezimos.inkos.MainActivity
import com.github.gezimos.inkos.data.Constants
import com.github.gezimos.inkos.data.Prefs
import com.github.gezimos.inkos.pocket.AppPickerDialog
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketDock
import com.github.gezimos.inkos.pocket.PocketIconButton
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.SourcesPanel
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.findActivity
import com.github.gezimos.inkos.pocket.insights.KoStats
import com.github.gezimos.inkos.pocket.rememberPocketConfig
import com.github.gezimos.inkos.pocket.toast
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import java.io.File

/**
 * Pocket OS Settings: organised around Pocket features (10 sections).
 * Pocket values live in [PocketPrefs]; inkOS infrastructure values (drawer, E-Ink refresh, status bar)
 * are edited in place through inkOS [Prefs], so nothing is duplicated.
 * The full inkOS settings remain reachable under About & Recovery › Advanced.
 */
class PocketSettingsActivity : com.github.gezimos.inkos.pocket.PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, PocketSettingsActivity::class.java))
        /** Opens one section directly (e.g. "Growth Theme"). */
        fun start(ctx: Context, section: String) = ctx.startActivity(Intent(ctx, PocketSettingsActivity::class.java)
            .putExtra("section", section).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        setContent {
            InkOSTheme {
                ProvidePocketType {
                    SettingsScreen(Theme.colors.text, Theme.colors.background, resumeTick.intValue, intent.getStringExtra("section")) { finish() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue += 1
        PocketStore.refresh(this)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/** Settings theme previews: a flourishing, fully grown world per theme. Never the user's own progress. */
private const val SHOWCASE_POINTS = 8000
private const val SHOWCASE_SEED = 12345L

private val SECTIONS = listOf(
    "Display & Typography", "Home Screen", "Book Carousel", "My Library", "Reading Insights",
    "Productivity", "Growth Theme", "App Drawer", "Gestures & Navigation", "System Interface",
    "Device & Connectivity", "Pocket Hub", "Data & Diagnostics", "About & Recovery"
)

@Composable
private fun SettingsScreen(ink: Color, paper: Color, resumeTick: Int, initial: String? = null, onClose: () -> Unit) {
    val type = LocalPocketType.current
    var section by remember { mutableIntStateOf(SECTIONS.indexOf(initial)) }
    var sub by remember { mutableStateOf<String?>(null) }
    fun back() {
        when {
            sub == "wall_book" || sub == "wall_image" -> sub = "wallpaper"
            sub != null -> sub = null
            else -> section = -1
        }
    }
    BackHandler(enabled = section >= 0) { back() }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PocketIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", ink) {
                if (section >= 0) back() else onClose()
            }
            Text(
                when (sub) {
                    "sources" -> "Manage Sources"
                    "wallpaper" -> "Wallpaper"
                    "wall_book" -> "Choose a book"
                    "wall_image" -> "Custom image"
                    "reader" -> "Default reader"
                    else -> if (section >= 0) SECTIONS[section] else "Settings"
                },
                color = ink, fontSize = type.title, fontWeight = FontWeight.Bold
            )
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp)) {
            when {
                sub == "sources" -> SourcesPanel(ink)
                sub == "wallpaper" -> WallpaperPanel(ink, paper, resumeTick) { sub = it }
                sub == "wall_book" -> WallpaperBookPicker(ink) { sub = "wallpaper" }
                sub == "wall_image" -> WallpaperImagePicker(ink) { sub = "wallpaper" }
                sub == "reader" -> DefaultReaderPanel(ink, resumeTick)
                section < 0 -> CategoryList(ink, resumeTick, { section = it }, { sub = it })
                else -> SectionBody(section, ink, paper, resumeTick, openSub = { sub = it })
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- row primitives ----------

@Composable
private fun NavRow(label: String, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = ink, fontSize = LocalPocketType.current.heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("›", color = ink, fontSize = LocalPocketType.current.title, fontWeight = FontWeight.Bold)
    }
}

/** Label on the left, current value (bold) on the right; tap acts. Large single-tap targets for E-Ink. */
@Composable
private fun ValueRow(label: String, value: String?, ink: Color, detail: String? = null, onClick: (() -> Unit)? = null) {
    val type = LocalPocketType.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = ink, fontSize = type.body, fontWeight = FontWeight.Medium)
            detail?.let { Text(it, color = ink, fontSize = type.caption) }
        }
        value?.let { Text(it, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp)) }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, ink: Color, detail: String? = null, set: (Boolean) -> Unit) =
    ValueRow(label, if (on) "On" else "Off", ink, detail) { set(!on) }

@Composable
private fun <T> Choice(label: String, current: T, options: List<T>, name: (T) -> String, ink: Color, detail: String? = null, set: (T) -> Unit) =
    ValueRow(label, name(current), ink, detail) { set(options[(options.indexOf(current) + 1) % options.size]) }

@Composable
private fun Header(text: String, ink: Color) {
    Text(text.uppercase(), color = ink, fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp,
        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
}

@Composable
private fun Note(text: String, ink: Color) =
    Text(text, color = ink, fontSize = LocalPocketType.current.caption, modifier = Modifier.padding(top = 6.dp))

// ---------- sections ----------

@Composable
private fun SectionBody(section: Int, ink: Color, paper: Color, resumeTick: Int, openSub: (String) -> Unit) {
    val openSources = { openSub("sources") }
    val ctx = LocalContext.current
    val cfg = rememberPocketConfig()
    var inkRev by remember { mutableIntStateOf(0) }
    val prefs = remember(inkRev, resumeTick) { Prefs(ctx) }
    fun edit(change: Prefs.() -> Unit) { prefs.change(); inkRev++ }
    fun put(k: String, v: Any) = PocketPrefs.put(ctx, k, v)

    when (SECTIONS[section]) {
        "Display & Typography" -> {
            Choice("Text size", cfg.textScale, PocketPrefs.TextScale.entries.toList(), { it.label }, ink,
                "Standard is calibrated for the S4 screen.") { put("text_scale", it.name) }
            Choice("Theme", prefs.appTheme, listOf(Constants.Theme.Light, Constants.Theme.Dark), { it.name }, ink,
                "Light is recommended for E-Ink.") { t -> edit { appTheme = t } }
            Toggle("Android status bar on Home", prefs.showStatusBar, ink,
                "Off: Home shows only its own battery and clock. Other Pocket screens always keep the native status bar. Applies when you return Home.") { v -> edit { showStatusBar = v } }
            Choice("Cover rendering", com.github.gezimos.inkos.pocket.image.EinkImages.preset(ctx),
                com.github.gezimos.inkos.pocket.image.EinkImages.Preset.entries.toList(), { it.label }, ink,
                "E-Ink tuning for every book cover and the wallpaper. Standard is balanced; Light lifts dark covers; High Detail sharpens artwork.") {
                put("image_preset", it.name)
            }
        }
        "Home Screen" -> {
            Toggle("Clock", cfg.showClock, ink) { put("home_clock", it) }
            Choice("Clock format", cfg.clockFormat, PocketPrefs.ClockFormat.entries.toList(), { it.label }, ink) { put("clock_format", it.name) }
            Toggle("Date", cfg.showDate, ink) { put("home_date", it) }
            Choice("Date format", cfg.dateFormat, PocketPrefs.DateFormat.entries.toList(), { it.label }, ink) { put("date_format", it.name) }
            Toggle("Battery", cfg.showBattery, ink) { put("home_battery", it) }
            Toggle("Book carousel", cfg.carouselEnabled, ink) { put("carousel", it) }
            ValueRow("Wallpaper & sleep screen", "›", ink, com.github.gezimos.inkos.pocket.wallpaper.PocketWallpaper.mode(ctx).label) { openSub("wallpaper") }
            Header("Shortcuts", ink)
            var pick by remember { mutableStateOf<PocketDock.Slot?>(null) }
            var dockRev by remember { mutableIntStateOf(0) }
            PocketDock.Slot.entries.forEach { slot ->
                val label = remember(dockRev, slot) { slotLabel(ctx, slot) }
                ValueRow(slot.label, label, ink) { pick = slot }
            }
            pick?.let { s -> AppPickerDialog(s, ink, paper, onDismiss = { pick = null; dockRev++ }) }
        }
        "Book Carousel" -> {
            Toggle("Show carousel", cfg.carouselEnabled, ink) { put("carousel", it) }
            Choice("Books shown", cfg.carouselCount, listOf(3, 5, 7), { "$it" }, ink, "Fewer appear if fewer books are available.") { put("carousel_count", it) }
            Choice("Cover size", cfg.carouselLarge, listOf(false, true), { if (it) "Large" else "Standard" }, ink) { put("carousel_large", it) }
            Toggle("Title", cfg.carouselTitle, ink) { put("carousel_title", it) }
            Toggle("Author", cfg.carouselAuthor, ink) { put("carousel_author", it) }
        }
        "My Library" -> {
            Choice("Default view", cfg.libraryView, PocketPrefs.LibraryView.entries.toList(), { if (it == PocketPrefs.LibraryView.GALLERY) "Gallery" else "List" }, ink) { put("library_view", it.name) }
            Choice("Sort by", cfg.librarySort, PocketPrefs.LibrarySort.entries.toList(), { it.label }, ink) { put("library_sort", it.name) }
            Toggle("Author in list view", cfg.libraryAuthor, ink) { put("library_author", it) }
            ValueRow("Manage Sources", "›", ink, "File access, KOReader folder, book folders, rescan", onClick = openSources)
        }
        "Reading Insights" -> {
            Choice("Daily goal", cfg.goalMinutes, listOf(0, 15, 30, 45, 60), { if (it == 0) "Off" else "$it min" }, ink) { put("goal_minutes", it) }
            Choice("Week starts on", cfg.weekStartsMonday, listOf(true, false), { if (it) "Monday" else "Sunday" }, ink) { put("week_monday", it) }
            val db = remember(resumeTick) { if (PocketAccess.hasAllFiles(ctx)) KoStats.findDatabase()?.absolutePath else null }
            ValueRow("Data source", null, ink, db ?: "KOReader Reading statistics not found (needs file access and the KOReader statistics plugin).")
            ValueRow("Refresh reading data", "›", ink, "Reads KOReader's latest statistics and history") {
                PocketStore.refresh(ctx); toast(ctx, "Reading data refreshed. Open Insights to see it.")
            }
        }
        "Productivity" -> {
            val module = remember(cfg) { com.github.gezimos.inkos.pocket.quick.DashModule.selected(ctx) }
            Choice("Swipe-down module", module, com.github.gezimos.inkos.pocket.quick.DashModule.entries.toList(), { it.label }, ink,
                "The dashboard shows Quick Controls and exactly one of these.") { put("dash_module", it.name) }
            val cRev by com.github.gezimos.inkos.pocket.db.ChecklistRepo.rev.collectAsState()
            val dashList = remember(cRev, cfg) { com.github.gezimos.inkos.pocket.productivity.dashboardList(ctx) }
            val lists = remember(cRev) { com.github.gezimos.inkos.pocket.db.ChecklistRepo.lists(ctx) }
            if (dashList != null) Choice("Checklist on dashboard", dashList, lists, { it.name }, ink) { put("dash_list", it.id.toString()) }
            ValueRow("Note on dashboard", null, ink, "Open a note › ⋮ › Show on dashboard. Default: the latest pinned or edited note.")
            Header("Focus timer", ink)
            Choice("Focus", PocketPrefs.int(ctx, "focus_min", 25), listOf(15, 20, 25, 30, 45, 50, 60, 90), { "$it min" }, ink) { put("focus_min", it) }
            Choice("Short break", PocketPrefs.int(ctx, "short_break_min", 5), listOf(3, 5, 10), { "$it min" }, ink) { put("short_break_min", it) }
            Choice("Long break", PocketPrefs.int(ctx, "long_break_min", 15), listOf(10, 15, 20, 30), { "$it min" }, ink,
                "Comes after every fourth completed focus session.") { put("long_break_min", it) }
            Header("Apps", ink)
            ValueRow("Productivity Hub", "›", ink) { com.github.gezimos.inkos.pocket.productivity.ProductivityHubActivity.start(ctx) }
            ValueRow("Clear completed tasks", "›", ink, "In every list.") {
                com.github.gezimos.inkos.pocket.db.ChecklistRepo.clearDone(ctx); toast(ctx, "Completed tasks cleared.")
            }
        }
        "Growth Theme" -> {
            // One authoritative selection (GrowthThemeState): the card, its preview and every other screen update at once.
            val current = com.github.gezimos.inkos.pocket.growth.rememberGrowthTheme()
            Text("Previews show each theme fully grown. Your own progress is shared by every theme, and switching never resets it.", color = ink,
                fontSize = LocalPocketType.current.caption, modifier = Modifier.padding(bottom = 4.dp))
            com.github.gezimos.inkos.pocket.growth.GrowthTheme.entries.forEach { t ->
                // Showcase only: a fixed, fully grown world (not the user's progress), always in summer.
                val preview = remember(t) { com.github.gezimos.inkos.pocket.growth.GrowthWorld.build(t, SHOWCASE_POINTS, SHOWCASE_SEED, "summer") }
                ThemeOption(t, preview, t == current, ink, paper) { com.github.gezimos.inkos.pocket.growth.GrowthTheme.select(ctx, t) }
            }
        }
        "App Drawer" -> {
            Toggle("Search bar", prefs.appDrawerSearchEnabled, ink) { v -> edit { appDrawerSearchEnabled = v } }
            Toggle("Open keyboard automatically", prefs.appDrawerAutoShowKeyboard, ink) { v -> edit { appDrawerAutoShowKeyboard = v } }
            Toggle("A–Z index", prefs.appDrawerAzFilter, ink) { v -> edit { appDrawerAzFilter = v } }
            Choice("Sort", prefs.appDrawerSortOrder, listOf(0, 1, 2), { listOf("A–Z", "Most used", "Last used")[it] }, ink) { v -> edit { appDrawerSortOrder = v } }
            Choice("Text size", prefs.appDrawerSize, listOf(16, 18, 19, 21, 24), { "$it" }, ink) { v -> edit { appDrawerSize = v } }
            Toggle("App icons", prefs.drawerShowIcons, ink, "Off by default: a clean text list.") { v -> edit { drawerShowIcons = v } }
            Toggle("Include hidden apps in search", prefs.appDrawerSearchHiddenAppsEnabled, ink) { v -> edit { appDrawerSearchHiddenAppsEnabled = v } }
        }
        "Gestures & Navigation" -> {
            ValueRow("Swipe left on Home", "My Library", ink)
            ValueRow("Swipe right on Home", "Reading Insights", ink)
            ValueRow("Swipe up on Home", "App Drawer", ink)
            ValueRow("Swipe down on Home", "Dashboard", ink, "Quick Controls + your productivity module.")
            ValueRow("Long-press Home background", "Settings", ink)
            ValueRow("Home button (short press)", "Back", ink)
            ValueRow("Home button (long press)", "App Drawer", ink, "Works on Pocket OS screens; other apps keep Android's own behaviour.")
            ValueRow("Volume buttons in Reading Insights", "Next / previous", ink, "Volume Up: next view. Volume Down: previous. Elsewhere they keep their normal role.")
            Toggle("Page buttons move the carousel", cfg.pageKeysCarousel, ink) { put("page_keys_carousel", it) }
            Toggle("E-Ink refresh on screen change", prefs.einkRefreshEnabled, ink, "Clears ghosting when screens change.") { v -> edit { einkRefreshEnabled = v } }
            Toggle("Volume keys turn pages", prefs.useVolumeKeysForPages, ink, "In lists such as the App Drawer.") { v -> edit { useVolumeKeysForPages = v } }
        }
        "System Interface" -> {
            val enabled = remember(resumeTick) { com.github.gezimos.inkos.pocket.system.SystemGuard.serviceEnabled(ctx) }
            ValueRow("Home swipe down", "Pocket dashboard only", ink,
                "Swipes that start on the top edge are left to Android, so one gesture never opens both.")
            Header("Optional restrictions", ink)
            ValueRow("Accessibility service", if (enabled) "On" else "Off", ink,
                "Needed for the two options below. Android › Accessibility › inkOS.") { com.github.gezimos.inkos.pocket.system.SystemGuard.openAccessibilitySettings(ctx) }
            Toggle("Close Android's shade over Pocket OS", com.github.gezimos.inkos.pocket.system.SystemGuard.shadeGuard(ctx), ink,
                if (enabled) "When the notification shade or Quick Settings opens on a Pocket screen, it closes again. Other apps are not affected."
                else "Turn on the accessibility service first.") { put("guard_shade", it) }
            Toggle("Restrict Android Settings", com.github.gezimos.inkos.pocket.system.SystemGuard.settingsGuard(ctx), ink,
                if (enabled) "Settings opened outside Pocket OS returns Home. Pocket's own links and Accessibility always work."
                else "Turn on the accessibility service first.") { put("guard_settings", it) }
            Header("Recovery", ink)
            ValueRow("Open Android Settings", "›", ink, "Always allowed from here (5-minute pass).") {
                com.github.gezimos.inkos.pocket.system.SystemGuard.grantPass(ctx)
                val native = PocketDock.nativeSettings(ctx)
                if (native == null || !PocketDock.start(ctx, native.component)) open(ctx, Intent(Settings.ACTION_SETTINGS))
            }
            ValueRow("Turn all restrictions off", "›", ink) { put("guard_shade", false); put("guard_settings", false); toast(ctx, "Restrictions off.") }
            ValueRow("Open original launcher", "›", ink, "XTEINK ELauncher, without changing the default.") { openOriginalLauncher(ctx) }
        }
        "Device & Connectivity" -> {
            Brightness(ink, resumeTick)
            ValueRow("Wi-Fi", "›", ink) { open(ctx, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS)) }
            ValueRow("Bluetooth", "›", ink) { open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            val battery = remember(resumeTick) { batteryText(ctx) }
            ValueRow("Battery", battery, ink) { open(ctx, Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
            // Direct links to single Android screens. The vendor's main Settings page draws too wide when started from Pocket OS,
            // so the screens people need are one tap away without opening it.
            ValueRow("Storage", "›", ink) { open(ctx, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
            ValueRow("Date & time", "›", ink) { open(ctx, Intent(Settings.ACTION_DATE_SETTINGS)) }
            ValueRow("Display", "›", ink) { open(ctx, Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            ValueRow("Apps", "›", ink) { open(ctx, Intent(Settings.ACTION_APPLICATION_SETTINGS)) }
            Header("Quick Controls", ink)
            ValueRow("Open dashboard", "›", ink, "Also: swipe down on Home.") { com.github.gezimos.inkos.pocket.quick.PocketQuickActivity.start(ctx) }
            Toggle("Show light controls expanded", cfg.quickExpanded, ink, "Minimized by default; the last choice is remembered.") { put("quick_expanded", it) }
            Header("System", ink)
            ValueRow("Device settings", "›", ink) {
                val native = PocketDock.nativeSettings(ctx)
                if (native == null || !PocketDock.start(ctx, native.component)) open(ctx, Intent(Settings.ACTION_SETTINGS))
            }
        }
        "Pocket Hub" -> {
            val hub by com.github.gezimos.inkos.pocket.hub.PocketHub.state.collectAsState()
            val paired by com.github.gezimos.inkos.pocket.hub.HubAuth.sessions.collectAsState()
            LaunchedEffect(Unit) { com.github.gezimos.inkos.pocket.hub.HubAuth.init(ctx) }
            ValueRow("Pocket Hub", if (hub.running) "On" else "›", ink, hub.address ?: "Starts when you open it, stops when you leave.") {
                com.github.gezimos.inkos.pocket.hub.PocketHubActivity.start(ctx)
            }
            ValueRow("Paired browsers", "${paired.size}", ink)
            if (paired.isNotEmpty()) ValueRow("Revoke all browsers", "›", ink) {
                com.github.gezimos.inkos.pocket.hub.HubAuth.revokeAll(ctx)
            }
        }
        "Data & Diagnostics" -> {
            val files = remember(resumeTick) { PocketAccess.hasAllFiles(ctx) }
            // Read-only display facts. Pocket OS never writes resolution, density, font scale or overscan; if native
            // Settings looks clipped, these values (and the component it opens) show whether the display itself differs.
            val displayInfo = remember(resumeTick) {
                val c = ctx.resources.configuration
                val dm = ctx.resources.displayMetrics
                val forced = runCatching { Settings.Global.getString(ctx.contentResolver, "display_size_forced") }.getOrNull()
                val native = PocketDock.nativeSettings(ctx)?.component?.flattenToShortString() ?: "none (system Settings)"
                "${dm.widthPixels}x${dm.heightPixels}px · ${dm.densityDpi}dpi · sw${c.smallestScreenWidthDp}dp · font ${c.fontScale}x · " +
                    "size override: ${forced ?: "none"} · Settings opens: $native"
            }
            ValueRow("Display check", null, ink, displayInfo)
            // Settings launch test: every Settings-like screen on this device, opened with the chosen flags, to find the one that
            // renders unclipped (and which launch mode keeps it that way). Nothing is saved unless "Use this" is tapped.
            var clearTask by remember { mutableStateOf(false) }
            val candidates = remember(resumeTick) { settingsCandidates(ctx) }
            ValueRow("Launch mode", if (clearTask) "Fresh task" else "Standard", ink, "Tap to switch how the screens below are opened.") { clearTask = !clearTask }
            candidates.forEach { c ->
                ValueRow(c.first, "Open", ink, c.second.flattenToShortString()) {
                    try {
                        com.github.gezimos.inkos.pocket.system.SystemGuard.grantPass(ctx)
                        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c.second)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or (if (clearTask) Intent.FLAG_ACTIVITY_CLEAR_TASK else Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                        ctx.startActivity(i)
                    } catch (_: Exception) {
                        try { ctx.startActivity(Intent().setComponent(c.second).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                    }
                }
                ValueRow("   Use this for the Settings shortcut", "Save", ink) { PocketDock.assign(ctx, PocketDock.Slot.SETTINGS, c.second) }
            }
            ValueRow("File access", if (files) "Allowed" else "Not allowed", ink, "Needed to find books, history and statistics.") {
                ctx.findActivity()?.let { PocketAccess.request(it) }
            }
            ValueRow("Manage Sources", "›", ink, onClick = openSources)
            ValueRow("Rebuild library and covers", "›", ink, "Clears the cover cache and rescans all sources.") {
                File(ctx.filesDir, "pocket_covers").deleteRecursively()
                com.github.gezimos.inkos.pocket.image.EinkImages.clearCache(ctx)
                File(ctx.filesDir, "pocket_library_index.json").delete()
                PocketStore.refresh(ctx, rescanLibrary = true)
                toast(ctx, "Rebuilding library…")
            }
            val crash = remember(resumeTick) { lastCrash(ctx) }
            ValueRow("Last crash", if (crash == null) "None" else null, ink, crash)
        }
        "About & Recovery" -> {
            ValueRow("Version", BuildConfig.VERSION_NAME, ink)
            Note("Pocket OS Reader Edition is built on inkOS by gezimos and is licensed under GPL-3.0. Source: github.com/varrelv/pocket-os", ink)
            Header("Recovery", ink)
            ValueRow("Open original launcher", "›", ink, "Starts the XTEINK launcher (ELauncher) without changing the default.") { openOriginalLauncher(ctx) }
            ValueRow("Choose default Home app", "›", ink, "Switch back to ELauncher permanently, or to Pocket OS.") {
                open(ctx, Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
            ValueRow("Advanced (inkOS settings)", "›", ink, "Original launcher options kept for troubleshooting.") {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).setAction(Constants.ACTION_OPEN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

@Composable
private fun Brightness(ink: Color, resumeTick: Int) {
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    val canWrite = remember(resumeTick, rev) { Settings.System.canWrite(ctx) }
    val level = remember(resumeTick, rev) {
        try { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { -1 }
    }
    if (!canWrite) {
        ValueRow("Front light", "Allow ›", ink, "Pocket OS needs permission to change brightness.") {
            open(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }
        return
    }
    val pct = if (level >= 0) (level * 100 / 255) else -1
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Front light", color = ink, fontSize = LocalPocketType.current.body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        com.github.gezimos.inkos.pocket.PocketButton("–", ink) { setBrightness(ctx, level - 26); rev++ }
        Text(if (pct >= 0) "$pct%" else "–", color = ink, fontSize = LocalPocketType.current.body, fontWeight = FontWeight.Bold)
        com.github.gezimos.inkos.pocket.PocketButton("+", ink) { setBrightness(ctx, level + 26); rev++ }
    }
}

private fun setBrightness(ctx: Context, value: Int) {
    try {
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(1, 255))
    } catch (_: Exception) {
        toast(ctx, "Brightness could not be changed on this device.")
    }
}

private fun open(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
    }
    toast(ctx, "This screen isn't available on this device.")
}

private fun openAssistSettings(ctx: Context) =
    open(ctx, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))

private fun slotLabel(ctx: Context, slot: PocketDock.Slot): String {
    val cn = PocketDock.assigned(ctx, slot) ?: return if (slot == PocketDock.Slot.SETTINGS) "Android settings" else "Not set"
    return try { ctx.packageManager.getActivityInfo(cn, 0).loadLabel(ctx.packageManager).toString() } catch (_: Exception) { cn.packageName }
}

private fun batteryText(ctx: Context): String {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "–"
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return if (level < 0) "–" else "${level * 100 / scale}%" + if (charging) " · charging" else ""
}

private fun lastCrash(ctx: Context): String? = try {
    val f = File(File(ctx.filesDir, "crash_logs"), "${ctx.packageName}-crash-report.txt")
    if (!f.exists()) null else {
        val lines = f.readLines()
        val i = lines.indexOfFirst { it.contains("Crash Stack Trace") }
        val first = lines.firstOrNull()?.removePrefix("Crash Report - ") ?: ""
        "$first\n" + (if (i >= 0) lines.drop(i + 1) else lines).filter { it.isNotBlank() }.take(4).joinToString("\n") { it.trim().take(120) }
    }
} catch (_: Exception) { null }

/** Launches the device's original Home app (e.g. XTEINK ELauncher) explicitly, without changing the default. */
private fun openOriginalLauncher(ctx: Context) {
    val pm = ctx.packageManager
    val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .filter { it.activityInfo.packageName != ctx.packageName && it.activityInfo.packageName != "com.android.settings" }
    val pick = homes.firstOrNull { it.activityInfo.packageName.contains("launcher", true) || it.loadLabel(pm).toString().contains("launcher", true) }
        ?: homes.firstOrNull()
    if (pick == null) { toast(ctx, "No other launcher found."); return }
    try {
        ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setComponent(ComponentName(pick.activityInfo.packageName, pick.activityInfo.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        toast(ctx, "Could not open ${pick.loadLabel(pm)}.")
    }
}

/** Growth theme choice: showcase preview of the theme, name, short description, selection state. */
@Composable
private fun ThemeOption(t: com.github.gezimos.inkos.pocket.growth.GrowthTheme, preview: com.github.gezimos.inkos.pocket.growth.GrowthWorld.State,
                        selected: Boolean, ink: Color, paper: Color, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp)
            .border(if (selected) 3.dp else com.github.gezimos.inkos.pocket.PocketTokens.hairline, ink,
                androidx.compose.foundation.shape.RoundedCornerShape(com.github.gezimos.inkos.pocket.PocketTokens.radius))
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.github.gezimos.inkos.pocket.growth.WorldImage(preview, ink, paper, Modifier.width(128.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.label, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold)
            Text(t.description, color = ink, fontSize = type.caption)
            if (selected) Text("Selected", color = ink, fontSize = type.caption, fontWeight = FontWeight.Bold)
        }
        Text(if (selected) "●" else "○", color = ink, fontSize = type.body, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Launcher entries labelled like Settings, every launcher activity of com.android.settings, and what ACTION_SETTINGS resolves to. */
private fun settingsCandidates(ctx: Context): List<Pair<String, android.content.ComponentName>> {
    val pm = ctx.packageManager
    val out = LinkedHashMap<android.content.ComponentName, String>()
    PocketDock.launchableApps(ctx).filter { it.label.contains("setting", true) || it.component.packageName == "com.android.settings" }
        .forEach { out[it.component] = it.label }
    pm.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), 0).forEach {
        out.putIfAbsent(android.content.ComponentName(it.activityInfo.packageName, it.activityInfo.name), "ACTION_SETTINGS: " + it.loadLabel(pm))
    }
    return out.map { it.value to it.key }
}


// ---------- four categories ----------

private class Entry(val label: String, val icon: ImageVector, val value: String? = null, val act: () -> Unit)

@Composable
private fun EntryRow(e: Entry, ink: Color) {
    val type = LocalPocketType.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = e.act),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(e.icon, contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
        Text(e.label, color = ink, fontSize = type.body, fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 14.dp))
        e.value?.let { Text(it, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp)) }
        Text("›", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
    }
}

/** Settings home: Device, Applications, Pocket OS, System. Every row opens a real screen; nothing is a placeholder. */
@Composable
private fun CategoryList(ink: Color, resumeTick: Int, openSection: (Int) -> Unit, openSub: (String) -> Unit) {
    val ctx = LocalContext.current
    val hub by com.github.gezimos.inkos.pocket.hub.PocketHub.state.collectAsState()
    val readerName = remember(resumeTick) { com.github.gezimos.inkos.pocket.ReaderApps.default(ctx)?.label ?: "Not set" }
    var confirmReset by remember { mutableStateOf(false) }
    fun sec(name: String): () -> Unit = { openSection(SECTIONS.indexOf(name)) }

    val device = listOf(
        Entry("About device", Icons.Outlined.PhoneAndroid) { open(ctx, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
        Entry("Wi-Fi", Icons.Outlined.Wifi) { open(ctx, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS)) },
        Entry("Connected devices", Icons.Outlined.Bluetooth) { open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
        Entry("Storage", Icons.Outlined.Storage) { open(ctx, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
        Entry("Power management", Icons.Outlined.BatteryChargingFull, remember(resumeTick) { batteryText(ctx) }) {
            open(ctx, Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }
    )
    val apps = listOf(
        Entry("App info", Icons.Outlined.Info) {
            open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")), Intent(Settings.ACTION_APPLICATION_SETTINGS))
        },
        Entry("Default reader", Icons.Outlined.MenuBook, readerName) { openSub("reader") },
        Entry("Pocket Reader & KOReader sync", Icons.Outlined.LocalLibrary) {
            ctx.startActivity(Intent(ctx, com.github.gezimos.inkos.pocket.reader.ReaderSettingsActivity::class.java))
        },
        Entry("Manage installed apps", Icons.Outlined.Widgets) {
            open(ctx, Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS), Intent(Settings.ACTION_APPLICATION_SETTINGS))
        }
    )
    val pocket = listOf(
        Entry("Appearance", Icons.Outlined.Palette, null, sec("Display & Typography")),
        Entry("Home screen", Icons.Outlined.Home, null, sec("Home Screen")),
        Entry("Reading", Icons.Outlined.LocalLibrary, null, sec("My Library")),
        Entry("Productivity", Icons.Outlined.CheckCircle, null, sec("Productivity")),
        Entry("Growth", Icons.Outlined.Spa, null, sec("Growth Theme")),
        Entry("Pocket Hub", Icons.Outlined.Sync, if (hub.running) "On" else null, sec("Pocket Hub"))
    )
    val system = listOf(
        Entry("Android System Settings", Icons.Outlined.SettingsIcon) {
            val native = PocketDock.nativeSettings(ctx)
            if (native == null || !PocketDock.start(ctx, native.component)) open(ctx, Intent(Settings.ACTION_SETTINGS))
        },
        Entry("Reset Pocket OS preferences", Icons.Outlined.RestartAlt) { confirmReset = true },
        Entry("Replay first-run walkthrough", Icons.Outlined.PlayCircleOutline) {
            com.github.gezimos.inkos.pocket.setup.TourActivity.start(ctx)
        },
        Entry("Run device setup again", Icons.Outlined.Replay) {
            com.github.gezimos.inkos.pocket.setup.SetupActivity.start(ctx, restart = true)
        }
    )
    val more = listOf(
        Entry("Book carousel", Icons.Outlined.ViewCarousel, null, sec("Book Carousel")),
        Entry("Reading Insights", Icons.Outlined.BarChart, null, sec("Reading Insights")),
        Entry("App drawer", Icons.Outlined.Apps, null, sec("App Drawer")),
        Entry("Gestures & navigation", Icons.Outlined.TouchApp, null, sec("Gestures & Navigation")),
        Entry("System interface", Icons.Outlined.Tune, null, sec("System Interface")),
        Entry("Brightness & quick controls", Icons.Outlined.Wifi, null, sec("Device & Connectivity")),
        Entry("Data & diagnostics", Icons.Outlined.Storage, null, sec("Data & Diagnostics")),
        Entry("About & recovery", Icons.Outlined.Info, null, sec("About & Recovery"))
    )
    Column {
        Header("Device", ink); device.forEach { EntryRow(it, ink) }
        Header("Applications", ink); apps.forEach { EntryRow(it, ink) }
        Header("Pocket OS", ink); pocket.forEach { EntryRow(it, ink) }
        Header("System", ink); system.forEach { EntryRow(it, ink) }
        Header("More", ink); more.forEach { EntryRow(it, ink) }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = Theme.colors.background,
            title = { Text("Reset Pocket OS preferences?", color = ink, fontWeight = FontWeight.Bold) },
            text = { Text("Pocket OS display, Home, reader and shortcut choices return to their defaults.\n\nNot affected: Android settings, your books and files, reading history and statistics, notes, tasks, your growth progress and paired browsers.", color = ink) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    PocketPrefs.resetPreferences(ctx)
                    PocketDock.assign(ctx, PocketDock.Slot.READER, null)
                    com.github.gezimos.inkos.pocket.growth.GrowthTheme.select(ctx, com.github.gezimos.inkos.pocket.growth.GrowthTheme.FOREST)
                    toast(ctx, "Pocket OS preferences were reset.")
                }) { Text("Reset", color = ink, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel", color = ink) } }
        )
    }
}

/** Lists the reading apps that are really installed. Trying one never changes the default; only "Use as default" does. */
@Composable
private fun DefaultReaderPanel(ink: Color, resumeTick: Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var rev by remember { mutableIntStateOf(0) }
    val readers = remember(resumeTick, rev) { com.github.gezimos.inkos.pocket.ReaderApps.installed(ctx) }
    val current = remember(resumeTick, rev) { com.github.gezimos.inkos.pocket.ReaderApps.default(ctx)?.pkg }
    var picked by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val sel = picked ?: current
    val selected = readers.firstOrNull { it.pkg == sel }
    val hasKo = readers.any { it.kind == com.github.gezimos.inkos.pocket.ReaderApps.Kind.KOREADER }

    Note("Books you open from Pocket OS use the default reader. Choose an app, try it with one of your books, then confirm.", ink)
    if (readers.isEmpty()) Note("No reading apps were found on this device.", ink)
    readers.forEach { r ->
        val kind = when (r.kind) {
            com.github.gezimos.inkos.pocket.ReaderApps.Kind.POCKET -> "Built into Pocket OS, syncs with KOReader"
            com.github.gezimos.inkos.pocket.ReaderApps.Kind.NATIVE -> "Native XTEINK reader"
            com.github.gezimos.inkos.pocket.ReaderApps.Kind.KOREADER -> "KOReader"
            else -> "Compatible app"
        }
        val state = when { r.pkg == current -> "Default"; r.pkg == picked -> "Chosen"; else -> "" }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { picked = r.pkg; message = null }, verticalAlignment = Alignment.CenterVertically) {
            Text(if (r.pkg == sel) "●" else "○", color = ink, fontSize = type.heading, modifier = Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(r.label, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
                Text(kind, color = ink, fontSize = type.caption)
            }
            if (state.isNotEmpty()) Text(state, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
        }
    }
    if (!hasKo) ValueRow("Install KOReader", "›", ink, "Optional. Opens the setup step that downloads and verifies it.") {
        PocketPrefs.put(ctx, com.github.gezimos.inkos.pocket.setup.SetupActivity.READER, "koreader")
        PocketPrefs.put(ctx, com.github.gezimos.inkos.pocket.setup.SetupActivity.STEP, 3)
        PocketPrefs.put(ctx, com.github.gezimos.inkos.pocket.setup.SetupActivity.DONE, false)
        com.github.gezimos.inkos.pocket.setup.SetupActivity.start(ctx)
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        com.github.gezimos.inkos.pocket.PocketButton("Try reading app", ink, Modifier.weight(1f)) {
            val r = selected
            val book = com.github.gezimos.inkos.pocket.ReaderApps.sampleBook()
            message = when {
                r == null -> "Choose a reader first."
                book == null -> "There are no books in your library to try yet."
                else -> com.github.gezimos.inkos.pocket.ReaderApps.open(ctx, r.pkg, book) ?: "Opened \"${book.title}\" in ${r.label}. Your default hasn't changed."
            }
        }
        if (picked != null && picked != current) com.github.gezimos.inkos.pocket.PocketButton("Use as default", ink, Modifier.weight(1f)) { confirm = true }
    }
    message?.let { Note(it, ink) }
    Note("Trying a reader opens a real book from your library and changes nothing. Reading data is never copied or edited.", ink)
    if (confirm && selected != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Theme.colors.background,
            title = { Text("Use ${selected.label}?", color = ink, fontWeight = FontWeight.Bold) },
            text = { Text("Books you open from Pocket OS will open in ${selected.label}.", color = ink) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    com.github.gezimos.inkos.pocket.ReaderApps.setDefault(ctx, selected)
                    picked = null; rev++; message = "${selected.label} is now your default reader."
                }) { Text("Use as default", color = ink, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = ink) } }
        )
    }
}
