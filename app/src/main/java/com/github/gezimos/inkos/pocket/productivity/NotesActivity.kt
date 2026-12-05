package com.github.gezimos.inkos.pocket.productivity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.EmptyState
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketActivity
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketDivider
import com.github.gezimos.inkos.pocket.PocketIconButton
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.PocketTokens
import com.github.gezimos.inkos.pocket.PocketTopBar
import com.github.gezimos.inkos.pocket.ProvidePocketType
import com.github.gezimos.inkos.pocket.TextInputDialog
import com.github.gezimos.inkos.pocket.db.Note
import com.github.gezimos.inkos.pocket.db.NotesRepo
import com.github.gezimos.inkos.pocket.toast
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * Notes, shaped like Apple Notes for a small E-Ink screen: folders, pinned notes first, search, #tags,
 * Quick Note. Text is stored as plain text with light markers (# heading, **bold**, - list), so it
 * stays readable anywhere and edits well with the on-screen or a Bluetooth keyboard.
 * Every change autosaves; there is no Save button.
 */
class NotesActivity : PocketActivity() {
    companion object {
        fun start(ctx: Context, noteId: Long? = null, quick: Boolean = false) = ctx.startActivity(
            Intent(ctx, NotesActivity::class.java).putExtra("note", noteId ?: -1L).putExtra("quick", quick).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var open = intent.getLongExtra("note", -1L)
        val quick = intent.getBooleanExtra("quick", false)
        if (quick && savedInstanceState == null) open = NotesRepo.create(this, null, quick = true)
        val startEditing = quick
        setContent { InkOSTheme { ProvidePocketType { NotesScreen(Theme.colors.text, Theme.colors.background, open, startEditing) { finish() } } } }
    }
}

@Composable
private fun NotesScreen(ink: Color, paper: Color, initial: Long, startEditing: Boolean, onClose: () -> Unit) {
    var noteId by remember { mutableLongStateOf(initial) }
    var editing by remember { mutableStateOf(startEditing) }
    val openedDirectly = initial > 0
    BackHandler(enabled = noteId > 0 && !openedDirectly) { noteId = -1 }
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        if (noteId > 0) NoteView(noteId, ink, paper, editing, onEdit = { editing = it },
            onBack = { if (openedDirectly) onClose() else noteId = -1 })
        else NotesList(ink, paper, onOpen = { id, edit -> editing = edit; noteId = id }, onBack = onClose)
    }
}

// ------------------------------------------------------------------------------- list

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotesList(ink: Color, paper: Color, onOpen: (Long, Boolean) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val rev by NotesRepo.rev.collectAsState()
    // Filter: null = all notes, -1 = no folder, id = folder.
    var folder by remember { mutableStateOf<Long?>(null) }
    var tag by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<com.github.gezimos.inkos.pocket.db.Folder?>(null) }
    val folders = remember(rev) { NotesRepo.folders(ctx) }
    val tags = remember(rev) { NotesRepo.allTags(ctx) }
    val notes = remember(rev, folder, tag, query) { NotesRepo.notes(ctx, folder, tag, query) }

    PocketTopBar("Notes", ink, onBack) {
        PocketIconButton(Icons.Outlined.Search, "Search", ink) { searching = !searching; if (!searching) query = "" }
        PocketIconButton(Icons.Outlined.Add, "New note", ink) {
            val f = folder?.takeIf { it > 0 }
            onOpen(NotesRepo.create(ctx, f, quick = false), true)
        }
    }
    if (searching) {
        Box(Modifier.padding(horizontal = PocketTokens.screenPad).fillMaxWidth()
            .border(PocketTokens.outline, ink, RoundedCornerShape(PocketTokens.radius)).padding(horizontal = 12.dp, vertical = 10.dp)) {
            val fr = remember { FocusRequester() }
            BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = ink, fontSize = type.body),
                cursorBrush = SolidColor(ink), modifier = Modifier.fillMaxWidth().focusRequester(fr))
            if (query.isEmpty()) Text("Search notes", color = PocketTokens.secondary(ink), fontSize = type.body)
            LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
        }
    }
    // Folder and tag filters: one compact scrolling row.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("All", folder == null && tag == null, ink) { folder = null; tag = null }
        folders.forEach { f -> Chip(f.name, folder == f.id, ink, onLong = { folderMenu = f }) { folder = f.id; tag = null } }
        tags.forEach { t -> Chip("#$t", tag == t, ink) { tag = if (tag == t) null else t; folder = null } }
        Chip("+ Folder", false, ink.copy(alpha = 0.6f)) { newFolder = true }
    }
    PocketDivider(ink)
    if (notes.isEmpty()) {
        EmptyState(if (query.isNotBlank()) "No matches" else "No notes yet",
            if (query.isNotBlank()) "Try another word." else "Tap + for a new note. Write #words to tag a note.", ink)
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = PocketTokens.screenPad)) {
        items(notes, key = { it.id }) { n ->
            Column(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { onOpen(n.id, false) }.padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.pinned) androidx.compose.material3.Icon(Icons.Outlined.PushPin, "Pinned", tint = ink, modifier = Modifier.size(16.dp).padding(end = 2.dp))
                    Text(n.displayTitle, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(shortDate(n.modified), color = PocketTokens.secondary(ink), fontSize = type.caption)
                }
                if (n.preview.isNotBlank()) Text(n.preview, color = PocketTokens.secondary(ink), fontSize = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PocketDivider(ink)
        }
    }
    if (newFolder) TextInputDialog("New folder", "", ink, paper, confirm = "Create", onDismiss = { newFolder = false }) {
        val id = NotesRepo.addFolder(ctx, it); newFolder = false; if (id > 0) folder = id
    }
    folderMenu?.let { f ->
        TextInputDialog("Rename folder", f.name, ink, paper, onDismiss = { folderMenu = null }, extra = {
            PocketButton("Delete folder (keeps notes)", ink) { NotesRepo.deleteFolder(ctx, f.id); if (folder == f.id) folder = null; folderMenu = null }
        }) { NotesRepo.renameFolder(ctx, f.id, it); folderMenu = null }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chip(label: String, selected: Boolean, ink: Color, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Text(
        label, color = ink, fontSize = LocalPocketType.current.label,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .border(if (selected) 2.dp else PocketTokens.hairline, ink, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

private fun shortDate(ms: Long): String {
    val day = 24 * 3600_000L
    val now = System.currentTimeMillis()
    return if (now - ms < day && DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ms)) == DateFormat.getDateInstance(DateFormat.SHORT).format(Date(now)))
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
    else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
}

// ------------------------------------------------------------------------------- note

@Composable
private fun NoteView(id: Long, ink: Color, paper: Color, editing: Boolean, onEdit: (Boolean) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val initial = remember(id) { NotesRepo.note(ctx, id) }
    if (initial == null) { LaunchedEffect(Unit) { onBack() }; return }
    var title by remember(id) { mutableStateOf(initial.title) }
    var body by remember(id) { mutableStateOf(TextFieldValue(initial.body, TextRange(initial.body.length))) }
    var menu by remember { mutableStateOf(false) }
    val rev by NotesRepo.rev.collectAsState()
    val current = remember(rev, id) { NotesRepo.note(ctx, id) } ?: initial

    // Autosave shortly after typing stops, and always when leaving the note.
    LaunchedEffect(title, body.text) { delay(700); NotesRepo.save(ctx, id, title, body.text) }
    DisposableEffect(id) {
        onDispose { NotesRepo.save(ctx, id, title, body.text); NotesRepo.deleteIfEmpty(ctx, id) }
    }
    fun leave() { NotesRepo.save(ctx, id, title, body.text); onBack() }
    BackHandler { if (editing) onEdit(false) else leave() }

    PocketTopBar(if (editing) "Editing" else "", ink, { leave() }) {
        if (editing) PocketButton("Done", ink) { onEdit(false) } else PocketButton("Edit", ink) { onEdit(true) }
        PocketIconButton(Icons.Outlined.MoreVert, "Note options", ink) { menu = true }
    }
    if (editing) {
        // Formatting bar: heading, bold, list. Acts on the current line or selection.
        Row(Modifier.fillMaxWidth().padding(horizontal = PocketTokens.screenPad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketButton("H", ink) { body = toggleLinePrefix(body, "# ") }
            PocketButton("B", ink) { body = wrapSelection(body, "**") }
            PocketButton("•  List", ink) { body = toggleLinePrefix(body, "- ") }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PocketTokens.screenPad)) {
            Box {
                BasicTextField(title, { title = it.replace("\n", " ") }, singleLine = true,
                    textStyle = TextStyle(color = ink, fontSize = type.title, fontWeight = FontWeight.Bold),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    cursorBrush = SolidColor(ink), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                if (title.isEmpty()) Text("Title", color = ink.copy(alpha = 0.45f), fontSize = type.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
            }
            PocketDivider(ink)
            val fr = remember { FocusRequester() }
            Box(Modifier.padding(top = 8.dp)) {
                BasicTextField(body, { body = it },
                    textStyle = TextStyle(color = ink, fontSize = type.body, lineHeight = type.body * 1.4f),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    cursorBrush = SolidColor(ink), modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).focusRequester(fr))
                if (body.text.isEmpty()) Text("Start writing. Use #tags to group notes.", color = ink.copy(alpha = 0.45f), fontSize = type.body)
            }
            LaunchedEffect(Unit) { try { fr.requestFocus() } catch (_: Exception) {} }
            Spacer(Modifier.height(40.dp))
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).clickable { onEdit(true) }.padding(horizontal = PocketTokens.screenPad)) {
            Text(current.displayTitle, color = ink, fontSize = type.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
            Text(meta(current), color = PocketTokens.secondary(ink), fontSize = type.caption)
            PocketDivider(ink, Modifier.padding(vertical = 8.dp))
            val shown = if (current.title.isBlank()) current.body.lineSequence().dropWhile { it.isBlank() }.drop(1).joinToString("\n") else current.body
            Text(renderNote(shown, type.body, type.heading), color = ink, fontSize = type.body, lineHeight = type.body * 1.4f)
            if (shown.isBlank()) Text("Tap to write.", color = PocketTokens.secondary(ink), fontSize = type.body)
            Spacer(Modifier.height(40.dp))
        }
    }

    if (menu) NoteMenu(current, ink, paper, onDismiss = { menu = false }, onDeleted = { menu = false; onBack() })
}

private fun meta(n: Note): String {
    val f = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    return "Edited ${f.format(Date(n.modified))} · Created ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(n.created))}" +
        (if (n.tags.isNotEmpty()) "\n" + n.tags.joinToString("  ") { "#$it" } else "")
}

@Composable
private fun NoteMenu(n: Note, ink: Color, paper: Color, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val folders = remember { NotesRepo.folders(ctx) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = paper,
        title = { Text(n.displayTitle, color = ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketButton(if (n.pinned) "Unpin" else "Pin to top", ink) { NotesRepo.setPinned(ctx, n.id, !n.pinned); onDismiss() }
                PocketButton("Show on dashboard", ink) { PocketPrefs.put(ctx, "dash_note", n.id.toString()); toast(ctx, "This note is now on the dashboard."); onDismiss() }
                Text("Folder", color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("None", n.folderId == null, ink) { NotesRepo.moveToFolder(ctx, n.id, null); onDismiss() }
                    folders.forEach { f -> Chip(f.name, n.folderId == f.id, ink) { NotesRepo.moveToFolder(ctx, n.id, f.id); onDismiss() } }
                }
                Spacer(Modifier.height(4.dp))
                if (!confirmDelete) PocketButton("Delete note", ink) { confirmDelete = true }
                else PocketButton("Tap again to delete", ink) { NotesRepo.delete(ctx, n.id); onDeleted() }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = ink, fontWeight = FontWeight.Bold) } }
    )
}

// ------------------------------------------------------------------------------- formatting

/** Renders the light markers: "# " heading, "## " subheading, "- "/"* " bullet, **bold**. */
fun renderNote(text: String, body: TextUnit, heading: TextUnit): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    lines.forEachIndexed { i, raw ->
        when {
            raw.startsWith("# ") -> withStyle(SpanStyle(fontSize = heading * 1.1f, fontWeight = FontWeight.Bold)) { appendInline(raw.removePrefix("# ")) }
            raw.startsWith("## ") -> withStyle(SpanStyle(fontSize = heading, fontWeight = FontWeight.SemiBold)) { appendInline(raw.removePrefix("## ")) }
            raw.startsWith("- ") || raw.startsWith("* ") -> { append("•  "); appendInline(raw.substring(2)) }
            else -> appendInline(raw)
        }
        if (i < lines.size - 1) append('\n')
    }
}

private fun AnnotatedString.Builder.appendInline(s: String) {
    var rest = s
    while (true) {
        val a = rest.indexOf("**")
        val b = if (a >= 0) rest.indexOf("**", a + 2) else -1
        if (a < 0 || b < 0) { append(rest); return }
        append(rest.substring(0, a))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(rest.substring(a + 2, b)) }
        rest = rest.substring(b + 2)
    }
}

private fun toggleLinePrefix(v: TextFieldValue, prefix: String): TextFieldValue {
    val t = v.text
    val start = t.lastIndexOf('\n', (v.selection.start - 1).coerceAtLeast(0)).let { if (it < 0 || v.selection.start == 0) 0 else it + 1 }
    return if (t.startsWith(prefix, start)) {
        TextFieldValue(t.removeRange(start, start + prefix.length), TextRange((v.selection.start - prefix.length).coerceAtLeast(start)))
    } else {
        // Replace another block marker on the same line instead of stacking them.
        val other = listOf("# ", "## ", "- ").firstOrNull { it != prefix && t.startsWith(it, start) }
        val base = if (other != null) t.removeRange(start, start + other.length) else t
        val shift = prefix.length - (other?.length ?: 0)
        TextFieldValue(base.substring(0, start) + prefix + base.substring(start), TextRange((v.selection.start + shift).coerceAtLeast(start + prefix.length)))
    }
}

private fun wrapSelection(v: TextFieldValue, mark: String): TextFieldValue {
    val s = v.selection.min; val e = v.selection.max
    val t = v.text
    return if (s == e) TextFieldValue(t.substring(0, s) + mark + mark + t.substring(s), TextRange(s + mark.length))
    else TextFieldValue(t.substring(0, s) + mark + t.substring(s, e) + mark + t.substring(e), TextRange(e + mark.length * 2))
}
