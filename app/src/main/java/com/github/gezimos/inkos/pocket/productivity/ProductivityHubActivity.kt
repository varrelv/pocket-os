package com.github.gezimos.inkos.pocket.productivity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketCard
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.db.ChecklistRepo
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.db.NotesRepo
import com.github.gezimos.inkos.pocket.focus.FocusActivity
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.focus.FocusTimer
import com.github.gezimos.inkos.pocket.focus.minutesLabel
import com.github.gezimos.inkos.pocket.focus.rememberFocusRemaining
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Productivity Hub: a navigation layer to three independent apps (Checklist, Notes, Focus). */
class ProductivityHubActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, ProductivityHubActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val tick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusTimer.load(this)
        setContent { InkOSTheme { ProvidePocketType { HubScreen(Theme.colors.text, Theme.colors.background, tick.intValue) { finish() } } } }
    }

    override fun onResume() { super.onResume(); FocusTimer.load(this); tick.intValue += 1 }
}

@Composable
private fun HubScreen(ink: Color, paper: Color, tick: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val cRev by ChecklistRepo.rev.collectAsState()
    val nRev by NotesRepo.rev.collectAsState()
    val fRev by FocusSessions.rev.collectAsState()
    val focus by FocusTimer.state.collectAsState()
    val remaining = rememberFocusRemaining()
    val open = remember(cRev, tick) { ChecklistRepo.openCount(ctx) }
    val notes = remember(nRev, tick) { NotesRepo.count(ctx) }
    val today = remember(fRev, tick) {
        val zone = ZoneId.systemDefault(); val d = LocalDate.now()
        FocusSessions.all(ctx, FocusPhase.FOCUS.key).filter { it.completed && Instant.ofEpochMilli(it.started).atZone(zone).toLocalDate() == d }
    }

    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PocketTopBar("Productivity", ink, onClose)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HubCard(Icons.Outlined.CheckCircle, "Checklist", if (open == 0) "Nothing open" else "$open open task" + if (open == 1) "" else "s", ink) { ChecklistActivity.start(ctx) }
            HubCard(Icons.Outlined.Description, "Notes", if (notes == 0) "No notes yet" else "$notes note" + if (notes == 1) "" else "s", ink) { NotesActivity.start(ctx) }
            HubCard(Icons.Outlined.Timer, "Focus",
                when {
                    focus.running -> "${focus.phase.label}: ${minutesLabel(remaining)} min left"
                    focus.paused -> "${focus.phase.label} paused"
                    today.isEmpty() -> "No sessions today"
                    else -> "${today.size} session" + (if (today.size == 1) "" else "s") + " today · ${today.sumOf { it.actualS } / 60} min"
                }, ink) { FocusActivity.start(ctx) }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PocketButton("Quick note", ink) { NotesActivity.start(ctx, quick = true) }
                if (!focus.active) PocketButton("Start focus", ink) { FocusTimer.selectPhase(ctx, FocusPhase.FOCUS); FocusTimer.start(ctx); FocusActivity.start(ctx) }
            }
            Text("Everything here stays on this device.", color = PocketTokens.secondary(ink), fontSize = type.caption, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun HubCard(icon: ImageVector, title: String, status: String, ink: Color, onClick: () -> Unit) {
    val type = LocalPocketType.current
    PocketCard(ink, Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(30.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold)
                Text(status, color = PocketTokens.secondary(ink), fontSize = type.label)
            }
            Text("›", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold)
        }
    }
}
