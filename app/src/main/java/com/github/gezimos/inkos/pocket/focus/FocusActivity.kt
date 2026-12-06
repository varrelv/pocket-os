package com.github.gezimos.inkos.pocket.focus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.TextInputDialog
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.growth.GrowthData
import com.github.gezimos.inkos.pocket.PocketProgress
import com.github.gezimos.inkos.pocket.growth.GrowthCache
import com.github.gezimos.inkos.pocket.growth.GrowthNames
import com.github.gezimos.inkos.pocket.growth.GrowthRules
import com.github.gezimos.inkos.pocket.growth.GrowthScene
import com.github.gezimos.inkos.pocket.growth.GrowthTheme
import com.github.gezimos.inkos.pocket.rememberPocketConfig
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * Focus / Pomodoro on a single screen.
 */
class FocusActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, FocusActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusTimer.load(this)
        setContent { InkOSTheme { ProvidePocketType { FocusScreen(Theme.colors.text, Theme.colors.background, tick.intValue) { finish() } } } }
    }

    override fun onResume() {
        super.onResume()
        FocusTimer.load(this)
        tick.intValue += 1
    }
}

/** Remaining time, refreshed at minute boundaries only (and settled when it reaches zero). */
@Composable
fun rememberFocusRemaining(): Long {
    val ctx = LocalContext.current
    val s by FocusTimer.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) {
        now = System.currentTimeMillis()
        while (s.running) {
            val rem = s.remaining()
            if (rem <= 0) { FocusTimer.settle(ctx); break }
            delay((rem % 60_000L).let { if (it < 500) it + 60_000L else it } + 50)
            now = System.currentTimeMillis()
        }
    }
    return s.remaining(now)
}

fun minutesLabel(ms: Long): String = when {
    ms <= 0 -> "0"
    ms < 60_000 -> "<1"
    else -> "${(ms + 59_999) / 60_000}"
}

/** mm:ss, refreshed every second while running (paused/idle values are static). */
@Composable
private fun rememberFocusClock(): Long {
    val ctx = LocalContext.current
    val s by FocusTimer.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) {
        now = System.currentTimeMillis()
        while (s.running) {
            val rem = s.remaining()
            if (rem <= 0) { FocusTimer.settle(ctx); break }
            delay((rem % 1000L).let { if (it < 50) it + 1000L else it } + 5)
            now = System.currentTimeMillis()
        }
    }
    return s.remaining(now)
}

fun clockLabel(ms: Long): String {
    val total = ((ms + 999) / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}

/**
 * Single-screen Focus: growth scene, clock, phase label, progress and controls in one viewport.
 * Landing, running, paused and completion are states of the same layout. History is a sub-view.
 */
@Composable
private fun FocusScreen(ink: Color, paper: Color, tick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val s by FocusTimer.state.collectAsState()
    val remaining = rememberFocusClock()
    var editIntention by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    val cfg = rememberPocketConfig() // recompose on duration / theme changes
    val sRev by FocusSessions.rev.collectAsState()
    val theme = com.github.gezimos.inkos.pocket.growth.rememberGrowthTheme()
    val growth = remember(sRev, tick) { GrowthCache.focus(ctx) }

    if (history) {
        Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
            PocketTopBar("Focus history", ink, { history = false })
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
                FocusHistory(ink, sRev)
                Spacer(Modifier.height(16.dp))
            }
        }
        return
    }

    val completed = !s.active && s.completedAt != 0L
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Focus", ink, onClose) {
            Text("History", color = ink, fontSize = type.label, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { history = true }.padding(horizontal = 10.dp, vertical = 12.dp))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = PocketTokens.screenPad, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            // Growth: the focus world is always visible at the top.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                com.github.gezimos.inkos.pocket.growth.WorldOrScene(growth, theme, ink, paper, Modifier.height(132.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text(GrowthNames.stage(theme, growth.stage), color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
                    if (growth.stage < GrowthRules.STAGE_POINTS.size - 1) Text("  ·  ${growth.pointsToNext} pts to next",
                        color = PocketTokens.secondary(ink), fontSize = type.caption)
                }
                if (growth.stage < GrowthRules.STAGE_POINTS.size - 1)
                    PocketProgress(growth.stageProgress, ink, Modifier.fillMaxWidth(0.5f).padding(top = 4.dp))
            }

            if (completed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Session complete", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold)
                    Text("${s.completedMin} min focused · ${growth.totalSessions} sessions total",
                        color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 4.dp))
                    growth.nextMilestone?.let {
                        Text("Next: ${it.title}", color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PocketButton("Start ${s.phase.label.lowercase()}", ink) { FocusTimer.start(ctx) }
                    PocketButton("Done", ink) { FocusTimer.dismissCompletion(ctx) }
                }
            } else {
                val planned = if (s.active) s.plannedMs else FocusTimer.minutes(ctx, s.phase) * 60_000L
                val shown = if (s.active) remaining else planned
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(clockLabel(shown), color = ink, fontSize = 64.sp, fontWeight = FontWeight.Bold, lineHeight = 66.sp)
                    Text(
                        (if (s.phase == FocusPhase.FOCUS) "Focus session" else s.phase.label) + if (s.paused) " · paused" else "",
                        color = ink, fontSize = type.label, fontWeight = FontWeight.Medium
                    )
                    PocketProgress(if (planned > 0) 1f - shown.toFloat() / planned else 0f, ink, Modifier.fillMaxWidth(0.78f).padding(top = 10.dp))
                    if (s.phase == FocusPhase.FOCUS) Text(
                        s.intention.ifBlank { if (s.active) "" else "+ Intention" },
                        color = if (s.intention.isBlank()) ink.copy(alpha = 0.55f) else ink, fontSize = type.label,
                        textAlign = TextAlign.Center, maxLines = 1,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !s.active) { editIntention = true }.padding(top = 8.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!s.active) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                        FocusPhase.entries.forEach { p ->
                            val sel = s.phase == p
                            Text(p.label, color = ink, fontSize = type.caption, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                textDecoration = if (sel) TextDecoration.Underline else null,
                                modifier = Modifier.clickable { FocusTimer.selectPhase(ctx, p) }.padding(horizontal = 8.dp, vertical = 8.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when {
                            s.running -> { PocketButton("Pause", ink) { FocusTimer.pause(ctx) }; PocketButton("Reset", ink) { FocusTimer.end(ctx) } }
                            s.paused -> { PocketButton("Resume", ink) { FocusTimer.resume(ctx) }; PocketButton("Reset", ink) { FocusTimer.end(ctx) } }
                            else -> PocketButton("Start", ink) { FocusTimer.start(ctx) }
                        }
                    }
                }
            }
        }
    }
    if (editIntention) TextInputDialog("Intention", s.intention, ink, paper, onDismiss = { editIntention = false }) {
        FocusTimer.setIntention(ctx, it); editIntention = false
    }
}

@Composable
private fun FocusHistory(ink: Color, rev: Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val sessions = remember(rev) { FocusSessions.all(ctx, FocusPhase.FOCUS.key) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val done = sessions.filter { it.completed }
    val todayDone = done.filter { day(it.started) == today }
    val weekStart = today.minusDays(6)
    val weekDone = done.filter { !day(it.started).isBefore(weekStart) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Stat("${todayDone.size}", "today", ink)
        Stat("${todayDone.sumOf { it.actualS } / 60}m", "focused today", ink)
        Stat("${weekDone.size}", "last 7 days", ink)
        Stat("${done.sumOf { it.actualS } / 3600}h", "all time", ink)
    }
    if (sessions.isEmpty()) Text("No sessions yet.", color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 12.dp))
    val f = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    sessions.take(30).forEach { s ->
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.intention ?: "Focus", color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
                Text(f.format(Date(s.started)), color = PocketTokens.secondary(ink), fontSize = type.caption)
            }
            Text("${s.actualS / 60} min" + if (s.completed) "" else " · ended early", color = ink, fontSize = type.label,
                fontWeight = if (s.completed) FontWeight.Bold else FontWeight.Normal)
        }
        PocketDivider(ink)
    }
}

@Composable
private fun Stat(value: String, label: String, ink: Color) {
    val type = LocalPocketType.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
        Text(label, color = PocketTokens.secondary(ink), fontSize = type.caption)
    }
}
