package com.github.gezimos.inkos.pocket.setup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.data.Constants
import com.github.gezimos.inkos.data.Prefs
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.ReaderApps
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.growth.GrowthTheme
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * First-run Device Setup: Welcome, Wi-Fi, Reader, optional KOReader, Permissions, Essentials, Readiness.
 * Every step is saved as it is left, so closing or restarting resumes in place. Nothing here is a permanent
 * requirement: Wi-Fi, KOReader and every permission can be skipped and revisited from Settings.
 */
class SetupActivity : PocketActivity() {
    companion object {
        const val DONE = "setup_done"
        const val STEP = "setup_step"
        const val READER = "setup_reader" // "native" | "koreader"

        fun needed(ctx: Context) = !PocketPrefs.bool(ctx, DONE, false)

        /** [restart] begins again at Welcome (Settings → Replay). */
        fun start(ctx: Context, restart: Boolean = false) {
            if (restart) { PocketPrefs.put(ctx, STEP, 0); PocketPrefs.put(ctx, DONE, false) }
            ctx.startActivity(Intent(ctx, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { InkOSTheme { ProvidePocketType { SetupScreen(Theme.colors.text, Theme.colors.background, tick.intValue, this) { finish() } } } }
    }

    override fun onResume() { super.onResume(); tick.intValue += 1 }
}

private enum class Step { WELCOME, WIFI, READER, KOREADER, PERMISSIONS, ESSENTIALS, READY }

private fun finishSetup(activity: Activity, tour: Boolean) {
    PocketPrefs.put(activity, SetupActivity.DONE, true)
    // Only an explicit choice made in this wizard sets the default reader.
    val choice = PocketPrefs.str(activity, SetupActivity.READER, "native")
    val pick = ReaderApps.installed(activity).firstOrNull { it.kind == if (choice == "koreader") ReaderApps.Kind.KOREADER else ReaderApps.Kind.NATIVE }
    if (pick != null) ReaderApps.setDefault(activity, pick)
    if (tour) TourActivity.start(activity)
    activity.finish()
}

@Composable
private fun SetupScreen(ink: Color, paper: Color, tick: Int, activity: Activity, close: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(PocketPrefs.int(ctx, SetupActivity.STEP, 0).coerceIn(0, Step.entries.size - 1)) }
    var reader by remember { mutableStateOf(PocketPrefs.str(ctx, SetupActivity.READER, "native")) }
    val koInstalled = remember(tick) { ReaderApps.koReaderInstalled(ctx) }

    // KOReader step only exists when it was chosen and isn't installed yet.
    fun steps(): List<Step> = Step.entries.filter { it != Step.KOREADER || (reader == "koreader" && (koInstalled == null || step == Step.KOREADER.ordinal)) }
    fun go(s: Step) { step = s.ordinal; PocketPrefs.put(ctx, SetupActivity.STEP, s.ordinal) }
    val order = steps()
    val current = Step.entries[step].let { if (it in order) it else order.first { o -> o.ordinal > it.ordinal } }
    val idx = order.indexOf(current)
    fun next() { if (idx < order.lastIndex) go(order[idx + 1]) }
    fun back() { if (idx > 0) go(order[idx - 1]) else finishSetup(activity, false) }
    fun chooseReader(r: String) { reader = r; PocketPrefs.put(ctx, SetupActivity.READER, r) }
    BackHandler { back() }

    val label = "Step ${idx + 1} of ${order.size}"
    val frac = (idx + 1f) / order.size
    val skip = "Skip setup"
    val onSkip = { finishSetup(activity, false) }
    val backBtn: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (idx > 0) SetupButton("Back", ink, paper, false, Modifier.fillMaxWidth()) { back() }
    }

    when (current) {
        Step.WELCOME -> StepFrame(ink, paper, label, frac, "Welcome to Pocket OS", skip, onSkip,
            footer = { SetupButton("Let's get started", ink, paper, true, Modifier.fillMaxWidth()) { next() } }) {
            BodyText("Let's get your XTEINK ready.", ink)
            BodyText("A short setup checks your connection, your reader and the access Pocket OS needs. It takes about two minutes, and everything can be changed later in Settings.", ink)
            SmallText("You can skip any step. Nothing is installed or changed without you choosing it.", ink)
        }

        Step.WIFI -> {
            var tries by remember { mutableIntStateOf(0) }
            val online = remember(tick, tries) { Net.online(ctx) }
            val wifi = remember(tick, tries) { Net.onWifi(ctx) }
            StepFrame(ink, paper, label, frac, "Connect to Wi-Fi", skip, onSkip, footer = {
                SetupButton(if (online) "Continue" else "Continue without Wi-Fi", ink, paper, true, Modifier.fillMaxWidth()) { next() }
                backBtn()
            }) {
                BodyText("Wi-Fi is only needed to download KOReader and to use Pocket Hub. Reading, notes and tasks work offline.", ink)
                StatusRow("Connection",
                    when { online && wifi -> "Connected to Wi-Fi"; online -> "Online (not Wi-Fi)"; else -> "Not connected" },
                    online, ink, null, "Retry") { tries++ }
                SetupButton("Open Wi-Fi settings", ink, paper, false, Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    openSettings(ctx, Settings.ACTION_WIFI_SETTINGS)
                }
                SmallText("When you come back, the connection is checked again.", ink, Modifier.padding(top = 8.dp))
            }
        }

        Step.READER -> StepFrame(ink, paper, label, frac, "Choose your reader", skip, onSkip, footer = {
            SetupButton("Continue", ink, paper, true, Modifier.fillMaxWidth()) { next() }
            backBtn()
        }) {
            BodyText("Pocket OS works with the reader already on your XTEINK. KOReader is optional.", ink)
            ChoiceCard("Use native XTEINK Reader", "No download. Keeps your KoSync and reading setup exactly as it is.", reader == "native", ink) { chooseReader("native") }
            ChoiceCard(
                if (koInstalled != null) "Use KOReader" else "Install KOReader",
                if (koInstalled != null) "KOReader ${ReaderApps.koReaderVersion(ctx) ?: ""} is already installed. Pocket OS will not touch it.".replace("  ", " ")
                else "Downloads the latest stable KOReader for the S4 (32-bit ARM) and installs it with Android's installer. Needs Wi-Fi.",
                reader == "koreader", ink) { chooseReader("koreader") }
            SmallText("Reading statistics and highlights are read from KOReader only when it is installed and has been used.", ink)
        }

        Step.KOREADER -> KoReaderStep(ink, paper, label, frac, tick, activity, skip, onSkip,
            onDone = { next() },
            onSkipKo = { chooseReader("native"); go(Step.PERMISSIONS) },
            onBack = { back() })

        Step.PERMISSIONS -> {
            val files = remember(tick) { PocketAccess.hasAllFiles(ctx) }
            val canInstall = remember(tick) { KoReaderInstaller.canInstall(ctx) }
            StepFrame(ink, paper, label, frac, "Access Pocket OS needs", skip, onSkip, footer = {
                SetupButton(if (files) "Continue" else "Continue anyway", ink, paper, true, Modifier.fillMaxWidth()) { next() }
                backBtn()
            }) {
                SectionLabel("Essential", ink)
                StatusRow("All files access", if (files) "Allowed" else "Not allowed", files, ink,
                    "Lets Pocket OS find your books and read your reading history. It reads only; it never changes your books.",
                    if (files) null else "Allow") { PocketAccess.request(activity) }
                if (!files) SmallText("Without it your Library and Insights stay empty.", ink)
                SectionLabel("Optional", ink)
                if (reader == "koreader" && koInstalled == null) {
                    StatusRow("Install apps", if (canInstall) "Allowed" else "Not allowed", canInstall, ink,
                        "Only needed to install KOReader. You'll confirm the install yourself.",
                        if (canInstall) null else "Allow") { openSettings(ctx, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, true) }
                } else {
                    SmallText("Nothing else is needed on this device. KOReader permissions only matter if you install it.", ink)
                }
            }
        }

        Step.ESSENTIALS -> {
            val cfgTick by PocketPrefs.changes.collectAsState()
            val scale = PocketPrefs.enum(ctx, "text_scale", PocketPrefs.TextScale.STANDARD)
            val prefs = remember(cfgTick) { Prefs(ctx) }
            val gt = GrowthTheme.fromId(PocketPrefs.str(ctx, "growth_theme", GrowthTheme.FOREST.id))
            val carousel = PocketPrefs.bool(ctx, "carousel", true)
            StepFrame(ink, paper, label, frac, "Essentials", skip, onSkip, footer = {
                SetupButton("Continue", ink, paper, true, Modifier.fillMaxWidth()) { next() }
                backBtn()
            }) {
                BodyText("Four choices. The defaults suit the S4.", ink)
                StatusRow("Default reader", if (reader == "koreader") "KOReader" else "Native XTEINK Reader", null, ink, "Chosen in the previous step.")
                StatusRow("Text size", scale.label, null, ink, "Standard is calibrated for the S4 screen.", "Change") {
                    val all = PocketPrefs.TextScale.entries; PocketPrefs.put(ctx, "text_scale", all[(all.indexOf(scale) + 1) % all.size].name)
                }
                StatusRow("Appearance", prefs.appTheme.name, null, ink, "Light is recommended for E-Ink.", "Change") {
                    prefs.appTheme = if (prefs.appTheme == Constants.Theme.Light) Constants.Theme.Dark else Constants.Theme.Light
                    PocketPrefs.put(ctx, "setup_touch", System.currentTimeMillis().toString())
                }
                StatusRow("Home shows recent books", if (carousel) "On" else "Off", null, ink, null, "Change") { PocketPrefs.put(ctx, "carousel", !carousel) }
                StatusRow("Growth theme", gt.label, null, ink, "Progress is shared by every theme.", "Change") {
                    val all = GrowthTheme.entries; PocketPrefs.put(ctx, "growth_theme", all[(all.indexOf(gt) + 1) % all.size].id)
                }
            }
        }

        Step.READY -> {
            val online = remember(tick) { Net.online(ctx) }
            val files = remember(tick) { PocketAccess.hasAllFiles(ctx) }
            val ko = remember(tick) { ReaderApps.koReaderInstalled(ctx) }
            val nativeReader = remember(tick) { ReaderApps.installed(ctx).firstOrNull { it.kind == ReaderApps.Kind.NATIVE } }
            StepFrame(ink, paper, label, frac, "You're ready", null, {}, footer = {
                SetupButton("Take the tour", ink, paper, true, Modifier.fillMaxWidth()) { finishSetup(activity, true) }
                SetupButton("Go to Home", ink, paper, false, Modifier.fillMaxWidth()) { finishSetup(activity, false) }
                backBtn()
            }) {
                StatusRow("Wi-Fi", if (online) "Connected" else "Offline", online, ink, if (online) null else "Optional. Needed for Pocket Hub.")
                StatusRow("Reader",
                    when {
                        reader == "koreader" && ko != null -> "KOReader ${ReaderApps.koReaderVersion(ctx) ?: ""}".trim()
                        reader == "koreader" -> "Native XTEINK Reader (KOReader not installed)"
                        else -> "Native XTEINK Reader selected"
                    }, true, ink,
                    if (nativeReader == null && reader == "native") "The native reader wasn't found by name; Pocket OS will use Android's choice." else null)
                StatusRow("Books and history", if (files) "Access allowed" else "Access needed", files, ink,
                    if (files) null else "Allow \"All files access\" later in Settings → System.")
                StatusRow("Preferences", "Saved", true, ink)
            }
        }
    }
}

private fun openSettings(ctx: Context, action: String, withPackage: Boolean = false) {
    val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (withPackage) i.data = android.net.Uri.parse("package:${ctx.packageName}")
    try { ctx.startActivity(i) } catch (_: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Toast.makeText(ctx, "This screen isn't available on this device.", Toast.LENGTH_LONG).show() }
    }
}

// ---------------------------------------------------------------- KOReader step

private sealed interface Ko {
    object Checking : Ko
    data class Ready(val rel: KoReaderInstaller.Release) : Ko
    data class Downloading(val rel: KoReaderInstaller.Release, val done: Long, val total: Long) : Ko
    data class Downloaded(val rel: KoReaderInstaller.Release, val file: File) : Ko
    data class Installing(val file: File) : Ko
    data class Failed(val message: String) : Ko
    object Installed : Ko
}

@Composable
private fun KoReaderStep(
    ink: Color, paper: Color, label: String, frac: Float, tick: Int, activity: Activity, skip: String, onSkip: () -> Unit,
    onDone: () -> Unit, onSkipKo: () -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<Ko>(Ko.Checking) }
    val cancel = remember { AtomicBoolean(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val online = remember(tick, attempt) { Net.online(ctx) }
    val installedNow = remember(tick) { ReaderApps.koReaderInstalled(ctx) }

    // Coming back from Android's installer: it either finished or it didn't.
    LaunchedEffect(tick) {
        val s = st
        if (s is Ko.Installing) {
            st = if (ReaderApps.koReaderInstalled(ctx) != null) Ko.Installed else Ko.Failed(
                "KOReader wasn't installed. The install may have been cancelled, or a KOReader from a different source is already on the device " +
                    "(Android refuses to replace it). Pocket OS never uninstalls anything.")
        }
    }
    if (installedNow != null && st !is Ko.Installed && st !is Ko.Installing) st = Ko.Installed

    LaunchedEffect(attempt) {
        if (st is Ko.Installed || st is Ko.Installing) return@LaunchedEffect
        st = Ko.Checking
        if (!Net.online(ctx)) { st = Ko.Failed("No internet connection. Connect to Wi-Fi and retry, or continue with the native reader."); return@LaunchedEffect }
        st = try { Ko.Ready(withContext(Dispatchers.IO) { KoReaderInstaller.fetchLatest() }) }
        catch (e: KoReaderInstaller.InstallProblem) { Ko.Failed(e.userMessage) }
        catch (e: Exception) { Ko.Failed("Couldn't reach GitHub. Try again in a moment.") }
    }

    fun download(rel: KoReaderInstaller.Release) {
        cancel.set(false)
        st = Ko.Downloading(rel, 0, rel.asset.size)
        scope.launch {
            st = try {
                val f = withContext(Dispatchers.IO) { KoReaderInstaller.download(ctx, rel, { cancel.get() }) { d, t -> st = Ko.Downloading(rel, d, t) } }
                Ko.Downloaded(rel, f)
            } catch (e: KoReaderInstaller.InstallProblem) { Ko.Failed(e.userMessage) }
            catch (e: Exception) { Ko.Failed("The download failed. Try again.") }
        }
    }

    fun install(f: File) {
        if (!KoReaderInstaller.canInstall(ctx)) {
            try { ctx.startActivity(KoReaderInstaller.unknownSourcesIntent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            Toast.makeText(ctx, "Allow Pocket OS to install apps, then come back and tap Install.", Toast.LENGTH_LONG).show()
            return
        }
        try { ctx.startActivity(KoReaderInstaller.installIntent(ctx, f)); st = Ko.Installing(f) }
        catch (e: Exception) { st = Ko.Failed("Android's installer couldn't be opened.") }
    }

    val type = LocalPocketType.current
    StepFrame(ink, paper, label, frac, "Install KOReader", skip, onSkip, footer = {
        when (val s = st) {
            is Ko.Ready -> SetupButton("Download", ink, paper, true, Modifier.fillMaxWidth()) { download(s.rel) }
            is Ko.Downloading -> SetupButton("Cancel download", ink, paper, false, Modifier.fillMaxWidth()) { cancel.set(true) }
            is Ko.Downloaded -> SetupButton("Install", ink, paper, true, Modifier.fillMaxWidth()) { install(s.file) }
            is Ko.Installing -> SetupButton("Install", ink, paper, true, Modifier.fillMaxWidth()) { install(s.file) }
            is Ko.Failed -> SetupButton("Try again", ink, paper, true, Modifier.fillMaxWidth()) { attempt++ }
            Ko.Installed -> SetupButton("Continue", ink, paper, true, Modifier.fillMaxWidth()) {
                File(ctx.cacheDir, "koreader").deleteRecursively(); onDone()
            }
            Ko.Checking -> {}
        }
        if (st !is Ko.Installed) SetupButton("Skip — use the native reader", ink, paper, false, Modifier.fillMaxWidth()) { onSkipKo() }
        SetupButton("Back", ink, paper, false, Modifier.fillMaxWidth()) { onBack() }
    }) {
        BodyText("KOReader is an optional reader with extra tools. Pocket OS downloads it from the official KOReader releases and hands it to Android's installer.", ink)
        when (val s = st) {
            Ko.Checking -> StatusRow("Latest release", "Checking…", null, ink)
            is Ko.Ready -> {
                StatusRow("Latest stable", s.rel.tag, true, ink, s.rel.asset.name)
                StatusRow("Size", mb(s.rel.asset.size), null, ink, "Verified with SHA-256 before install.")
                if (!online) SmallText("You appear to be offline. The download may fail.", ink)
            }
            is Ko.Downloading -> {
                StatusRow("Downloading", "${mb(s.done)} of ${mb(s.total)}", null, ink)
                com.github.gezimos.inkos.pocket.PocketProgress(if (s.total > 0) s.done.toFloat() / s.total else 0f, ink, Modifier.fillMaxWidth().padding(vertical = 6.dp))
            }
            is Ko.Downloaded -> {
                StatusRow("Downloaded", "Checksum verified", true, ink, s.rel.tag)
                if (!KoReaderInstaller.canInstall(ctx)) SmallText("Android will first ask you to allow Pocket OS to install apps. Allow it, come back and tap Install again.", ink)
            }
            is Ko.Installing -> StatusRow("Waiting for Android's installer", "Confirm the install, then return here.", null, ink)
            is Ko.Failed -> StatusRow("Couldn't continue", s.message, false, ink)
            Ko.Installed -> StatusRow("KOReader", "Installed ${ReaderApps.koReaderVersion(ctx) ?: ""}".trim(), true, ink, "Your KOReader settings and KoSync are untouched.")
        }
        SmallText("You can skip this and use the native XTEINK reader. You can install KOReader later from Settings.", ink)
    }
}

private fun mb(b: Long): String = if (b <= 0) "–" else "%.1f MB".format(b / 1048576.0)
