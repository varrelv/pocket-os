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
import com.github.gezimos.inkos.pocket.growth.GrowthPanel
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
 * Focus / Pomodoro. The timer is the screen; growth and history sit below it.
 * The display changes once a minute (E-Ink friendly), with the exact end time shown.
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

@Composable
private fun FocusScreen(ink: Color, paper: Color, tick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val s by FocusTimer.state.collectAsState()
    val remaining = rememberFocusRemaining()
    var editIntention by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val cfg = rememberPocketConfig() // recompose on duration changes

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Focus", ink, onClose)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // Phase selector (only while idle).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                FocusPhase.entries.forEach { p ->
                    val sel = s.phase == p
                    Text(p.label, color = ink, fontSize = type.label, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        textDecoration = if (sel) TextDecoration.Underline else null,
                        modifier = Modifier.clickable(enabled = !s.active) { FocusTimer.selectPhase(ctx, p) }.padding(horizontal = 8.dp, vertical = 10.dp))
                }
            }
            // Timer.
            val shownMs = if (s.active) remaining else FocusTimer.minutes(ctx, s.phase) * 60_000L
            Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.78f).border(if (s.phase == FocusPhase.FOCUS) 2.dp else PocketTokens.hairline, ink, RoundedCornerShape(16.dp))
                .padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(minutesLabel(shownMs), color = ink, fontSize = 88.sp, fontWeight = FontWeight.Bold, lineHeight = 88.sp)
                    Text(if (s.phase == FocusPhase.FOCUS) "minutes of focus" else "minutes of rest", color = ink, fontSize = type.label, fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            s.running -> "Ends at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.endAt))
                            s.paused -> "Paused"
                            else -> "Ready"
                        },
                        color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            // Intention.
            Text(
                s.intention.ifBlank { if (s.phase == FocusPhase.FOCUS) "+ Add an intention" else "" },
                color = if (s.intention.isBlank()) ink.copy(alpha = 0.55f) else ink, fontSize = type.body, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = s.phase == FocusPhase.FOCUS) { editIntention = true }.padding(top = 12.dp)
            )
            // Controls.
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    s.running -> { PocketButton("Pause", ink) { FocusTimer.pause(ctx) }; PocketButton("End", ink) { FocusTimer.end(ctx) } }
                    s.paused -> { PocketButton("Resume", ink) { FocusTimer.resume(ctx) }; PocketButton("End", ink) { FocusTimer.end(ctx) } }
                    else -> PocketButton("Start ${s.phase.label.lowercase()}", ink) { FocusTimer.start(ctx) }
                }
            }
            if (s.active && s.phase == FocusPhase.FOCUS) Text("Ending early keeps the time in history but doesn't grow your world.",
                color = PocketTokens.secondary(ink), fontSize = type.caption, textAlign = TextAlign.Center)

            Spacer(Modifier.height(14.dp))
            PocketDivider(ink)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf("Growth", "History").forEachIndexed { i, l ->
                    Text(l, color = ink, fontSize = type.label, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                        textDecoration = if (tab == i) TextDecoration.Underline else null,
                        modifier = Modifier.clickable { tab = i }.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
            val sRev by FocusSessions.rev.collectAsState()
            if (tab == 0) {
                val theme = remember(cfg) { GrowthTheme.selected(ctx) }
                val growth = remember(sRev, tick) { GrowthData.focusState(ctx) }
                GrowthPanel(growth, theme, ink, paper)
            } else FocusHistory(ink, sRev)
            Spacer(Modifier.height(24.dp))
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
    if (sessions.isEmpty()) Text("No sessions yet. Completed sessions appear here.", color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(top = 12.dp))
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
