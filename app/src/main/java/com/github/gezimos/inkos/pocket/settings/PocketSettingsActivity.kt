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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    }

    val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        setContent {
            InkOSTheme {
                ProvidePocketType {
                    SettingsScreen(Theme.colors.text, Theme.colors.background, resumeTick.intValue) { finish() }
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

private val SECTIONS = listOf(
    "Display & Typography", "Home Screen", "Book Carousel", "My Library", "Reading Insights",
    "App Drawer", "Gestures & Navigation", "Device & Connectivity", "Data & Diagnostics", "About & Recovery"
)

@Composable
private fun SettingsScreen(ink: Color, paper: Color, resumeTick: Int, onClose: () -> Unit) {
    val type = LocalPocketType.current
    var section by remember { mutableIntStateOf(-1) }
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
                section < 0 -> SECTIONS.forEachIndexed { i, s -> NavRow(s, ink) { section = i } }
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

    when (section) {
        0 -> { // Display & Typography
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
            Note("Pocket OS styles only its own screens. It never changes Android's display size (DPI), resolution or font scale, so other apps look exactly as they do with the stock launcher.", ink)
        }
        1 -> { // Home Screen
            Toggle("Clock", cfg.showClock, ink) { put("home_clock", it) }
            Choice("Clock format", cfg.clockFormat, PocketPrefs.ClockFormat.entries.toList(), { it.label }, ink) { put("clock_format", it.name) }
            Toggle("Date", cfg.showDate, ink) { put("home_date", it) }
            Choice("Date format", cfg.dateFormat, PocketPrefs.DateFormat.entries.toList(), { it.label }, ink) { put("date_format", it.name) }
            Toggle("Battery", cfg.showBattery, ink) { put("home_battery", it) }
            Toggle("Book carousel", cfg.carouselEnabled, ink) { put("carousel", it) }
            ValueRow("Wallpaper & sleep screen", "›", ink, com.github.gezimos.inkos.pocket.wallpaper.PocketWallpaper.mode(ctx).label) { openSub("wallpaper") }
            Header("Shortcuts", ink)
            Note("Reader opens My Library. Long-press a shortcut to change its app.", ink)
            var pick by remember { mutableStateOf<PocketDock.Slot?>(null) }
            var dockRev by remember { mutableIntStateOf(0) }
            PocketDock.Slot.entries.forEach { slot ->
                val label = remember(dockRev, slot) { slotLabel(ctx, slot) }
                ValueRow(slot.label, label, ink) { pick = slot }
            }
            pick?.let { s -> AppPickerDialog(s, ink, paper, onDismiss = { pick = null; dockRev++ }) }
        }
        2 -> { // Book Carousel
            Toggle("Show carousel", cfg.carouselEnabled, ink) { put("carousel", it) }
            Choice("Books shown", cfg.carouselCount, listOf(3, 5, 7), { "$it" }, ink, "Fewer appear if fewer books are available.") { put("carousel_count", it) }
            Choice("Cover size", cfg.carouselLarge, listOf(false, true), { if (it) "Large" else "Standard" }, ink) { put("carousel_large", it) }
            Toggle("Title", cfg.carouselTitle, ink) { put("carousel_title", it) }
            Toggle("Author", cfg.carouselAuthor, ink) { put("carousel_author", it) }
            Note("Order: the book you're reading, other recent books, then recently added books.", ink)
        }
        3 -> { // My Library
            Choice("Default view", cfg.libraryView, PocketPrefs.LibraryView.entries.toList(), { if (it == PocketPrefs.LibraryView.GALLERY) "Gallery" else "List" }, ink) { put("library_view", it.name) }
            Choice("Sort by", cfg.librarySort, PocketPrefs.LibrarySort.entries.toList(), { it.label }, ink) { put("library_sort", it.name) }
            Toggle("Author in list view", cfg.libraryAuthor, ink) { put("library_author", it) }
            ValueRow("Manage Sources", "›", ink, "File access, KOReader folder, book folders, rescan", onClick = openSources)
        }
        4 -> { // Reading Insights
            Choice("Daily goal", cfg.goalMinutes, listOf(0, 15, 30, 45, 60), { if (it == 0) "Off" else "$it min" }, ink) { put("goal_minutes", it) }
            Choice("Week starts on", cfg.weekStartsMonday, listOf(true, false), { if (it) "Monday" else "Sunday" }, ink) { put("week_monday", it) }
            val db = remember(resumeTick) { if (PocketAccess.hasAllFiles(ctx)) KoStats.findDatabase()?.absolutePath else null }
            ValueRow("Data source", null, ink, db ?: "KOReader Reading statistics not found (needs file access and the KOReader statistics plugin).")
            ValueRow("Refresh reading data", "›", ink, "Reads KOReader's latest statistics and history") {
                PocketStore.refresh(ctx); toast(ctx, "Reading data refreshed. Open Insights to see it.")
            }
            Note("Insights only shows what KOReader recorded. Missing values are shown as unavailable.", ink)
        }
        5 -> { // App Drawer
            Toggle("Search bar", prefs.appDrawerSearchEnabled, ink) { v -> edit { appDrawerSearchEnabled = v } }
            Toggle("Open keyboard automatically", prefs.appDrawerAutoShowKeyboard, ink) { v -> edit { appDrawerAutoShowKeyboard = v } }
            Toggle("A–Z index", prefs.appDrawerAzFilter, ink) { v -> edit { appDrawerAzFilter = v } }
            Choice("Sort", prefs.appDrawerSortOrder, listOf(0, 1, 2), { listOf("A–Z", "Most used", "Last used")[it] }, ink) { v -> edit { appDrawerSortOrder = v } }
            Choice("Text size", prefs.appDrawerSize, listOf(16, 18, 19, 21, 24), { "$it" }, ink) { v -> edit { appDrawerSize = v } }
            Toggle("App icons", prefs.drawerShowIcons, ink, "Off by default: a clean text list.") { v -> edit { drawerShowIcons = v } }
            Toggle("Include hidden apps in search", prefs.appDrawerSearchHiddenAppsEnabled, ink) { v -> edit { appDrawerSearchHiddenAppsEnabled = v } }
            Note("Long-press an app in the drawer for App info, hide and rename.", ink)
        }
        6 -> { // Gestures & Navigation
            ValueRow("Swipe left on Home", "My Library", ink)
            ValueRow("Swipe right on Home", "Reading Insights", ink)
            ValueRow("Swipe up on Home", "App Drawer", ink)
            ValueRow("Swipe down on Home", "Quick Controls", ink)
            ValueRow("Long-press Home background", "Settings", ink)
            ValueRow("Home button (short press)", "Back", ink)
            ValueRow("Home button (long press)", "App Drawer", ink, "Works on Pocket OS screens; other apps keep Android's own behaviour.")
            ValueRow("Volume buttons in Reading Insights", "Next / previous", ink)
            Toggle("Page buttons move the carousel", cfg.pageKeysCarousel, ink) { put("page_keys_carousel", it) }
            Toggle("E-Ink refresh on screen change", prefs.einkRefreshEnabled, ink, "Clears ghosting when screens change.") { v -> edit { einkRefreshEnabled = v } }
            Toggle("Volume keys turn pages", prefs.useVolumeKeysForPages, ink, "In lists such as the App Drawer.") { v -> edit { useVolumeKeysForPages = v } }
            Note("The S4 has no vibration motor, so there are no haptic options.", ink)
        }
        7 -> { // Device & Connectivity
            Brightness(ink, resumeTick)
            ValueRow("Wi-Fi", "›", ink) { open(ctx, if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIFI_SETTINGS)) }
            ValueRow("Bluetooth", "›", ink) { open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            val battery = remember(resumeTick) { batteryText(ctx) }
            ValueRow("Battery", battery, ink) { open(ctx, Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
            Header("Quick Controls & To-Do", ink)
            ValueRow("Open Quick Controls", "›", ink, "Also: swipe down on Home.") { com.github.gezimos.inkos.pocket.quick.PocketQuickActivity.start(ctx) }
            Toggle("Show light controls expanded", cfg.quickExpanded, ink, "Minimized by default; the last choice is remembered.") { put("quick_expanded", it) }
            ValueRow("Clear completed tasks", "›", ink, "Tasks are stored only on this device.") {
                com.github.gezimos.inkos.pocket.quick.PocketTodo.load(ctx)
                com.github.gezimos.inkos.pocket.quick.PocketTodo.clearDone(ctx)
                toast(ctx, "Completed tasks cleared.")
            }
            Header("System", ink)
            ValueRow("Device settings", "›", ink) {
                val native = PocketDock.nativeSettings(ctx)
                if (native == null || !PocketDock.start(ctx, native.component)) open(ctx, Intent(Settings.ACTION_SETTINGS))
            }
        }
        8 -> { // Data & Diagnostics
            val files = remember(resumeTick) { PocketAccess.hasAllFiles(ctx) }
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
        9 -> { // About & Recovery
            ValueRow("Version", BuildConfig.VERSION_NAME, ink)
            Note("Pocket OS Reader Edition is built on inkOS by gezimos and is licensed under GPL-3.0. Source: github.com/varrelv/pocket-s", ink)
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
