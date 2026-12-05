package com.github.gezimos.inkos.pocket.quick

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.AddRow
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.TaskRow
import com.github.gezimos.inkos.pocket.TextInputDialog
import com.github.gezimos.inkos.pocket.db.ChecklistRepo
import com.github.gezimos.inkos.pocket.db.NotesRepo
import com.github.gezimos.inkos.pocket.focus.FocusActivity
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.focus.FocusTimer
import com.github.gezimos.inkos.pocket.focus.minutesLabel
import com.github.gezimos.inkos.pocket.focus.rememberFocusRemaining
import com.github.gezimos.inkos.pocket.productivity.ChecklistActivity
import com.github.gezimos.inkos.pocket.productivity.NotesActivity
import com.github.gezimos.inkos.pocket.productivity.dashboardList
import com.github.gezimos.inkos.pocket.productivity.renderNote
import com.github.gezimos.inkos.pocket.rememberPocketConfig

/** The single productivity module shown on the swipe-down dashboard. Never more than one. */
enum class DashModule(val label: String) { CHECKLIST("Checklist"), NOTES("Notes"), FOCUS("Focus timer");
    companion object {
        fun selected(ctx: Context) = PocketPrefs.enum(ctx, "dash_module", CHECKLIST)
    }
}

@Composable
fun DashboardModule(ink: Color, paper: Color, tick: Int) {
    val ctx = LocalContext.current
    val cfg = rememberPocketConfig()
    val module = remember(cfg) { DashModule.selected(ctx) }
    when (module) {
        DashModule.CHECKLIST -> ChecklistModule(ink, paper, tick)
        DashModule.NOTES -> NoteModule(ink, tick)
        DashModule.FOCUS -> FocusModule(ink)
    }
}

@Composable
private fun ModuleHeader(title: String, action: String, ink: Color, onOpen: () -> Unit) {
    val type = LocalPocketType.current
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ink, fontSize = type.heading, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(action, color = ink, fontSize = type.label, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ChecklistModule(ink: Color, paper: Color, tick: Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val rev by ChecklistRepo.rev.collectAsState()
    val cfg = rememberPocketConfig()
    val list = remember(rev, tick, cfg) { dashboardList(ctx) }
    var adding by remember { mutableStateOf(false) }
    if (list == null) return
    val tasks = remember(rev, tick, list.id) { ChecklistRepo.tasks(ctx, list.id).filter { !it.done } }
    ModuleHeader(list.name, "Open ›", ink) { ChecklistActivity.start(ctx, list.id) }
    tasks.take(8).forEach { t ->
        TaskRow(t.text, false, ink, onToggle = { ChecklistRepo.setDone(ctx, t.id, true) }, onOpen = { ChecklistActivity.start(ctx, list.id) })
    }
    if (tasks.size > 8) Text("+ ${tasks.size - 8} more", color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(start = 48.dp, bottom = 4.dp))
    AddRow("Add task", ink) { adding = true }
    if (tasks.isEmpty()) Text("All done. Nice.", color = PocketTokens.secondary(ink), fontSize = type.label, modifier = Modifier.padding(start = 48.dp, top = 2.dp))
    if (adding) TextInputDialog("New task", "", ink, paper, confirm = "Add", singleLine = false, onDismiss = { adding = false }) {
        ChecklistRepo.addTask(ctx, list.id, it); adding = false
    }
}

@Composable
private fun NoteModule(ink: Color, tick: Int) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val rev by NotesRepo.rev.collectAsState()
    val cfg = rememberPocketConfig()
    // The note chosen with "Show on dashboard", else the latest pinned or edited note.
    val note = remember(rev, tick, cfg) {
        PocketPrefs.str(ctx, "dash_note", "").toLongOrNull()?.let { NotesRepo.note(ctx, it) } ?: NotesRepo.notes(ctx).firstOrNull()
    }
    if (note == null) {
        ModuleHeader("Notes", "Open ›", ink) { NotesActivity.start(ctx) }
        Text("No notes yet.", color = PocketTokens.secondary(ink), fontSize = type.label)
        Spacer(Modifier.height(10.dp))
        PocketButton("Quick note", ink) { NotesActivity.start(ctx, quick = true) }
        return
    }
    ModuleHeader(note.displayTitle, "Open ›", ink) { NotesActivity.start(ctx, note.id) }
    val body = if (note.title.isBlank()) note.body.lineSequence().dropWhile { it.isBlank() }.drop(1).joinToString("\n") else note.body
    Text(renderNote(body.take(900), type.body, type.heading), color = ink, fontSize = type.body, lineHeight = type.body * 1.35f,
        maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { NotesActivity.start(ctx, note.id) })
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PocketButton("Quick note", ink) { NotesActivity.start(ctx, quick = true) }
        PocketButton("All notes", ink) { NotesActivity.start(ctx) }
    }
}

@Composable
private fun FocusModule(ink: Color) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val s by FocusTimer.state.collectAsState()
    val remaining = rememberFocusRemaining()
    ModuleHeader("Focus", "Open ›", ink) { FocusActivity.start(ctx) }
    val shown = if (s.active) remaining else FocusTimer.minutes(ctx, s.phase) * 60_000L
    Row(Modifier.fillMaxWidth().clickable { FocusActivity.start(ctx) }.padding(vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(minutesLabel(shown), color = ink, fontSize = 56.sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp)
        Column(Modifier.padding(start = 10.dp, bottom = 8.dp)) {
            Text("min · ${s.phase.label}", color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
            Text(if (s.running) "Running" else if (s.paused) "Paused" else "Ready", color = PocketTokens.secondary(ink), fontSize = type.label)
        }
    }
    if (s.intention.isNotBlank()) Text(s.intention, color = ink, fontSize = type.body, modifier = Modifier.padding(bottom = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            s.running -> { PocketButton("Pause", ink) { FocusTimer.pause(ctx) }; PocketButton("End", ink) { FocusTimer.end(ctx) } }
            s.paused -> { PocketButton("Resume", ink) { FocusTimer.resume(ctx) }; PocketButton("End", ink) { FocusTimer.end(ctx) } }
            else -> {
                PocketButton("Start ${s.phase.label.lowercase()}", ink) { FocusTimer.start(ctx) }
                if (s.phase != FocusPhase.FOCUS) PocketButton("Skip to focus", ink) { FocusTimer.selectPhase(ctx, FocusPhase.FOCUS) }
            }
        }
    }
}
