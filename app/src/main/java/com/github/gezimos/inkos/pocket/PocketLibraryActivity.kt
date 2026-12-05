package com.github.gezimos.inkos.pocket

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.github.gezimos.inkos.pocket.data.LibraryBook
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.data.HubStatus
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.findActivity
import com.github.gezimos.inkos.pocket.data.SafScanner
import com.github.gezimos.inkos.pocket.data.SourceState
import com.github.gezimos.inkos.style.InkOSTheme
import com.github.gezimos.inkos.style.Theme
import java.text.DateFormat
import java.util.Date

/**
 * Pocket OS My Library (sprint 2, basic): grid of EPUBs found in the granted book folders,
 * tap to open in the reader. A separate screen so its scrolling never fights Home gestures.
 * Swipe right or Back returns Home. No animation (E-Ink).
 */
class PocketLibraryActivity : AppCompatActivity() {

    companion object {
        fun start(ctx: Context) {
            ctx.startActivity(Intent(ctx, PocketLibraryActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        setContent {
            InkOSTheme {
                ProvidePocketType {
                    LibraryScreen(ink = Theme.colors.text, paper = Theme.colors.background, onClose = { finish() })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PocketStore.refresh(this)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LibraryScreen(ink: Color, paper: Color, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val cfg = rememberPocketConfig()
    val books by PocketStore.library.collectAsState()
    val hub by PocketStore.status.collectAsState()
    val lastRead by PocketStore.lastRead.collectAsState()
    var info by remember { mutableStateOf<LibraryBook?>(null) }

    val pickBooks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.addBookFolder(ctx, uri)
    }
    val allowFiles: () -> Unit = { ctx.findActivity()?.let { PocketAccess.request(it) } }
    val sorted = remember(books, cfg.librarySort) {
        when (cfg.librarySort) {
            PocketPrefs.LibrarySort.TITLE -> books.sortedBy { it.displayTitle.lowercase() }
            PocketPrefs.LibrarySort.AUTHOR -> books.sortedWith(compareBy({ (it.author ?: "\uFFFF").lowercase() }, { it.displayTitle.lowercase() }))
            PocketPrefs.LibrarySort.ADDED -> books.sortedByDescending { it.lastModified }
        }
    }
    val gallery = cfg.libraryView == PocketPrefs.LibraryView.GALLERY

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(paper)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total > 120f) onClose() },
                    onHorizontalDrag = { _, dx -> total += dx }
                )
            }
    ) {
        // Compact header: title, count, refresh, view toggle. No divider.
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("My Library", color = ink, fontSize = type.title, fontWeight = FontWeight.Bold)
            if (books.isNotEmpty()) {
                Text("  ${books.size}", color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            PocketIconButton(Icons.Outlined.Refresh, "Refresh", ink) {
                PocketStore.refresh(ctx, rescanLibrary = true)
                toast(ctx, "Refreshing library…")
            }
            PocketIconButton(
                if (gallery) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                if (gallery) "List view" else "Gallery view", ink
            ) {
                PocketPrefs.put(ctx, "library_view", if (gallery) PocketPrefs.LibraryView.LIST.name else PocketPrefs.LibraryView.GALLERY.name)
            }
        }

        when {
            books.isEmpty() -> EmptyLibrary(hub, ink, onAllowFiles = allowFiles) {
                try { pickBooks.launch(null) } catch (_: Exception) { toast(ctx, "This device has no folder picker. Use Allow file access instead.") }
            }
            gallery -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sorted, key = { it.uri }) { book ->
                    Column(
                        modifier = Modifier.combinedClickable(
                            onClick = { PocketBooks.open(ctx, book) },
                            onLongClick = { info = book }
                        )
                    ) {
                        BookCover(
                            book.coverFile, book.displayTitle, ink, paper,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                            border = 0.dp,
                            titleSize = type.caption
                        )
                        Text(
                            book.displayTitle,
                            color = ink, fontSize = type.caption, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = type.caption * 1.2f,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                    }
                }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sorted, key = { it.uri }) { book ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = { PocketBooks.open(ctx, book) }, onLongClick = { info = book }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BookCover(
                            book.coverFile, book.displayTitle, ink, paper,
                            modifier = Modifier.width(48.dp).aspectRatio(2f / 3f),
                            border = 0.dp,
                            titleSize = 8.sp
                        )
                        Column(Modifier.padding(start = 14.dp).weight(1f)) {
                            Text(
                                book.displayTitle, color = ink, fontSize = type.body, fontWeight = FontWeight.Bold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                            if (cfg.libraryAuthor && !book.author.isNullOrBlank()) {
                                Text(book.author, color = ink, fontSize = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            lastRead[book.uri]?.let { t ->
                                Text("Last opened ${shortDate(t * 1000)}", color = ink, fontSize = type.caption)
                            }
                        }
                    }
                }
            }
        }
    }

    info?.let { b -> BookInfoDialog(b, lastRead[b.uri], ink, paper, onOpen = { info = null; PocketBooks.open(ctx, b) }, onDismiss = { info = null }) }
}

private fun shortDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

/** Long-press: what Pocket OS knows about the book, and where the file is. Nothing is edited. */
@Composable
private fun BookInfoDialog(book: LibraryBook, lastOpened: Long?, ink: Color, paper: Color, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val type = LocalPocketType.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = paper,
        title = { Text(book.displayTitle, color = ink, fontWeight = FontWeight.Bold, fontSize = type.heading) },
        text = {
            Column {
                book.author?.let { Text(it, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold) }
                book.series?.let { Text("Series: $it", color = ink, fontSize = type.label) }
                Spacer(Modifier.height(10.dp))
                Text(book.relPath, color = ink, fontSize = type.caption)
                Text("${"%.1f".format(book.size / 1048576.0)} MB", color = ink, fontSize = type.caption)
                lastOpened?.let { Text("Last opened ${shortDate(it * 1000)}", color = ink, fontSize = type.caption) }
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text("Open", color = ink, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = ink) } }
    )
}

@Composable
private fun EmptyLibrary(hub: HubStatus, ink: Color, onAllowFiles: () -> Unit, onChoose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val scanning = hub.booksState == SourceState.SCANNING
        Text(
            if (scanning) "Looking for books…" else "Your library is empty.",
            color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                scanning -> "Reading titles and covers. This happens once per book."
                hub.fileAccess -> "No EPUB files were found on this device."
                hub.bookFolders.isNotEmpty() -> "No EPUB files were found in your book folders."
                else -> "Allow file access and Pocket OS finds every EPUB on the device. It only reads them."
            },
            color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
        )
        if (!scanning && !hub.fileAccess) {
            Spacer(Modifier.height(20.dp))
            PocketButton("Allow file access", ink, onClick = onAllowFiles)
            Spacer(Modifier.height(14.dp))
            Text(
                "Or choose a folder",
                color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onChoose).padding(8.dp)
            )
        }
        hub.message?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = ink, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

