package com.github.gezimos.inkos.pocket.productivity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.AddRow
import com.github.gezimos.inkos.pocket.EmptyState
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.TaskRow
import com.github.gezimos.inkos.pocket.TextInputDialog
import com.github.gezimos.inkos.pocket.db.ChecklistRepo
import com.github.gezimos.inkos.pocket.db.Task
import com.github.gezimos.inkos.pocket.db.TaskList
import com.github.gezimos.inkos.pocket.toast
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme

/** Checklist: lists → tasks. Local only (Pocket OS database). The dashboard shows the same records. */
class ChecklistActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context, listId: Long? = null) = ctx.startActivity(
            Intent(ctx, ChecklistActivity::class.java).putExtra("list", listId ?: -1L).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = intent.getLongExtra("list", -1L)
        setContent { InkOSTheme { ProvidePocketType { ChecklistScreen(Theme.colors.text, Theme.colors.background, initial) { finish() } } } }
    }
}

/** The list the dashboard shows: the user's choice, else the first list. */
fun dashboardList(ctx: Context): TaskList? {
    val lists = ChecklistRepo.lists(ctx)
    val id = PocketPrefs.str(ctx, "dash_list", "").toLongOrNull()
    return lists.firstOrNull { it.id == id } ?: lists.firstOrNull()
}

@Composable
private fun ChecklistScreen(ink: Color, paper: Color, initial: Long, onClose: () -> Unit) {
    var listId by remember { mutableLongStateOf(initial) }
    BackHandler(enabled = listId > 0) { listId = -1 }
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (listId > 0) TasksView(listId, ink, paper, onBack = { listId = -1 })
        else ListsView(ink, paper, onOpen = { listId = it }, onBack = onClose)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListsView(ink: Color, paper: Color, onOpen: (Long) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val rev by ChecklistRepo.rev.collectAsState()
    val lists = remember(rev) { ChecklistRepo.lists(ctx) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TaskList?>(null) }

    PocketTopBar("Checklist", ink, onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
        lists.forEach { l ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp)
                    .combinedClickable(onClick = { onOpen(l.id) }, onLongClick = { editing = l }),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(l.name, color = ink, fontSize = type.heading, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            l.total == 0 -> "Empty"
                            l.open == 0 -> "All ${l.total} done"
                            else -> "${l.open} open · ${l.total - l.open} done"
                        },
                        color = PocketTokens.secondary(ink), fontSize = type.label
                    )
                }
                Text("›", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold)
            }
            PocketDivider(ink)
        }
        AddRow("New list", ink) { adding = true }
        Text("Long-press a list to rename or delete it.", color = PocketTokens.secondary(ink), fontSize = type.caption,
            modifier = Modifier.padding(top = 12.dp))
    }
    if (adding) TextInputDialog("New list", "", ink, paper, confirm = "Create", onDismiss = { adding = false }) {
        val id = ChecklistRepo.addList(ctx, it); adding = false; if (id > 0) onOpen(id)
    }
    editing?.let { l ->
        TextInputDialog("Rename list", l.name, ink, paper, onDismiss = { editing = null }, extra = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton("Show on dashboard", ink) { PocketPrefs.put(ctx, "dash_list", l.id.toString()); toast(ctx, "${l.name} is now on the dashboard."); editing = null }
                PocketButton("Delete", ink) {
                    if (!ChecklistRepo.deleteList(ctx, l.id)) toast(ctx, "Keep at least one list.")
                    editing = null
                }
            }
        }) { ChecklistRepo.renameList(ctx, l.id, it); editing = null }
    }
}

@Composable
private fun TasksView(listId: Long, ink: Color, paper: Color, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val rev by ChecklistRepo.rev.collectAsState()
    val list = remember(rev, listId) { ChecklistRepo.list(ctx, listId) }
    val tasks = remember(rev, listId) { ChecklistRepo.tasks(ctx, listId) }
    val open = tasks.filter { !it.done }
    val done = tasks.filter { it.done }
    var showDone by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Task?>(null) }

    if (list == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }; return }
    PocketTopBar(list.name, ink, onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
        Text(if (tasks.isEmpty()) "No tasks yet" else "${done.size} of ${tasks.size} done", color = PocketTokens.secondary(ink),
            fontSize = type.label, modifier = Modifier.padding(bottom = 6.dp))
        open.forEach { t -> TaskRow(t.text, false, ink, onToggle = { ChecklistRepo.setDone(ctx, t.id, true) }, onOpen = { editing = t }) }
        AddRow("Add task", ink) { adding = true }
        if (tasks.isEmpty()) EmptyState("A clear list", "Add the first task. Tap a task's circle to complete it.", ink)
        if (done.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            PocketDivider(ink)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Completed (${done.size})", color = ink, fontSize = type.label, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp).then(Modifier))
                PocketButton(if (showDone) "Hide" else "Show", ink) { showDone = !showDone }
            }
            if (showDone) {
                done.forEach { t -> TaskRow(t.text, true, ink, onToggle = { ChecklistRepo.setDone(ctx, t.id, false) }, onOpen = { editing = t }) }
                Spacer(Modifier.height(8.dp))
                PocketButton("Clear completed", ink) { ChecklistRepo.clearDone(ctx, listId) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (adding) TextInputDialog("New task", "", ink, paper, confirm = "Add", singleLine = false, onDismiss = { adding = false }) {
        ChecklistRepo.addTask(ctx, listId, it); adding = false
    }
    editing?.let { t ->
        val lists = remember(rev) { ChecklistRepo.lists(ctx) }
        TextInputDialog("Edit task", t.text, ink, paper, singleLine = false, onDismiss = { editing = null }, extra = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!t.done) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketButton("Up", ink) { ChecklistRepo.moveTask(ctx, t.id, -1) }
                    PocketButton("Down", ink) { ChecklistRepo.moveTask(ctx, t.id, 1) }
                }
                lists.filter { it.id != listId }.take(3).forEach { target ->
                    PocketButton("Move to ${target.name}", ink) {
                        ChecklistRepo.moveTaskToList(ctx, t.id, target.id); toast(ctx, "Moved to ${target.name}."); editing = null
                    }
                }
                PocketButton("Delete", ink) { ChecklistRepo.deleteTask(ctx, t.id); editing = null }
            }
        }) { ChecklistRepo.updateTask(ctx, t.id, it); editing = null }
    }
}
