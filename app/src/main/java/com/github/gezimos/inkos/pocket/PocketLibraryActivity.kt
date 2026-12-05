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
                LibraryScreen(ink = Theme.colors.text, paper = Theme.colors.background, onClose = { finish() })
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

@Composable
private fun LibraryScreen(ink: Color, paper: Color, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val books by PocketStore.library.collectAsState()
    val hub by PocketStore.status.collectAsState()
    var showSources by remember { mutableStateOf(false) }

    val pickBooks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.addBookFolder(ctx, uri)
    }
    val pickKoreader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.setKoreaderFolder(ctx, uri)
    }

    fun safe(launch: () -> Unit) {
        try {
            launch()
        } catch (_: Exception) {
            android.widget.Toast.makeText(ctx, "This device has no folder picker. Use Allow file access instead.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val allowFiles: () -> Unit = { ctx.findActivity()?.let { PocketAccess.request(it) } }

    BackHandler(enabled = showSources) { showSources = false }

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
        // Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (showSources) "Sources" else "My Library",
                color = ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (!showSources && books.isNotEmpty()) {
                Text("${books.size}", color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 12.dp))
            }
            HeaderButton(if (showSources) "Done" else "Sources", ink) { showSources = !showSources }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(ink))

        when {
            showSources -> SourcesPanel(
                hub, ink,
                onAllowFiles = allowFiles,
                onAddBooks = { safe { pickBooks.launch(null) } },
                onRemoveBooks = { PocketStore.removeBookFolder(ctx, it) },
                onChooseKoreader = { safe { pickKoreader.launch(null) } },
                onRescan = { PocketStore.refresh(ctx, rescanLibrary = true) }
            )
            books.isEmpty() -> EmptyLibrary(hub, ink, onAllowFiles = allowFiles) { safe { pickBooks.launch(null) } }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(books, key = { it.uri }) { book ->
                    Column(modifier = Modifier.clickable { PocketBooks.open(ctx, book) }) {
                        BookCover(
                            book.coverFile, book.displayTitle, ink, paper,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                            titleSize = 12.sp
                        )
                        Text(
                            book.displayTitle,
                            color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderButton(label: String, ink: Color, onClick: () -> Unit) {
    Text(
        label,
        color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clickable(onClick = onClick)
            .border(2.dp, ink, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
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
            HeaderButton("Allow file access", ink, onAllowFiles)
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

@Composable
private fun SourcesPanel(
    hub: HubStatus,
    ink: Color,
    onAllowFiles: () -> Unit,
    onAddBooks: () -> Unit,
    onRemoveBooks: (Uri) -> Unit,
    onChooseKoreader: () -> Unit,
    onRescan: () -> Unit
) {
    val ctx = LocalContext.current
    val trees = remember(hub.bookFolders) { PocketStore.bookTrees(ctx) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        Section("File access", ink)
        Text(
            if (hub.fileAccess) "Allowed. Pocket OS finds KOReader's history and all EPUBs by itself."
            else "Not allowed. Allow it so Pocket OS can find your books and reading history.",
            color = ink, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp)
        )
        if (!hub.fileAccess) HeaderButton("Allow file access", ink, onAllowFiles)
        hub.message?.let { Text(it, color = ink, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }

        Spacer(Modifier.height(28.dp))
        Section("KOReader", ink)
        Text(hub.koreaderFolder ?: "Not connected", color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when (hub.koreaderState) {
                SourceState.CONNECTED -> "Reading history: ${hub.historyFile ?: "history.lua"}"
                SourceState.NOT_FOUND -> "No history.lua here. Choose the koreader folder itself."
                SourceState.PERMISSION_REQUIRED -> "Access was lost. Choose the folder again."
                SourceState.SCANNING -> "Checking…"
                SourceState.NOT_CONNECTED -> "Used for recent books on Home."
            },
            color = ink, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
        )
        HeaderButton(if (hub.koreaderFolder == null) "Choose KOReader folder" else "Change folder", ink, onChooseKoreader)

        Spacer(Modifier.height(28.dp))
        Section("Book folders", ink)
        if (trees.isEmpty()) {
            Text("None yet.", color = ink, fontSize = 16.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        trees.forEach { t ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(SafScanner.displayName(t), color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                HeaderButton("Remove", ink) { onRemoveBooks(t) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HeaderButton("Add folder", ink, onAddBooks)
            if (trees.isNotEmpty() || hub.fileAccess) HeaderButton("Rescan", ink, onRescan)
        }
        Text(
            when (hub.booksState) {
                SourceState.SCANNING -> "Scanning… new books appear as they are found."
                SourceState.PERMISSION_REQUIRED -> "Access to a folder was lost. Remove it and add it again."
                else -> buildString {
                    append("${hub.bookCount} books")
                    if (hub.lastScan > 0) append(" · last scan ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(hub.lastScan))}")
                }
            },
            color = ink, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)
        )

        Spacer(Modifier.height(28.dp))
        Text(
            "Pocket OS only reads these folders. It never changes your books or KOReader's files.",
            color = ink, fontSize = 13.sp
        )
    }
}

@Composable
private fun Section(title: String, ink: Color) {
    Text(title.uppercase(), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp, modifier = Modifier.padding(bottom = 6.dp))
}
