package com.github.gezimos.inkos.pocket

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.data.SafScanner
import com.github.gezimos.inkos.pocket.data.SourceState
import com.github.gezimos.inkos.pocket.data.findActivity
import java.text.DateFormat
import java.util.Date

/** Outlined text button: the one button style used across Pocket OS screens. */
@Composable
fun PocketButton(label: String, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        label,
        color = ink, fontSize = LocalPocketType.current.label, fontWeight = FontWeight.Bold,
        modifier = modifier
            .clickable(onClick = onClick)
            .border(2.dp, ink, RoundedCornerShape(6.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

/** 48dp icon target (S4 touch size) with a plain monochrome icon. */
@Composable
fun PocketIconButton(icon: ImageVector, description: String, ink: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(LocalPocketType.current.touch).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = ink, modifier = Modifier.size(26.dp))
    }
}

@Composable
fun SectionLabel(title: String, ink: Color, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(), color = ink, fontSize = LocalPocketType.current.caption, fontWeight = FontWeight.Bold,
        letterSpacing = 1.5.sp, modifier = modifier.padding(bottom = 6.dp)
    )
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

/** Manage Sources (Settings › My Library): file access, KOReader folder, book folders, rescan. */
@Composable
fun SourcesPanel(ink: Color) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val hub by PocketStore.status.collectAsState()
    val pickBooks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.addBookFolder(ctx, uri)
    }
    val pickKoreader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) PocketStore.setKoreaderFolder(ctx, uri)
    }
    fun safe(launch: () -> Unit) {
        try { launch() } catch (_: Exception) { toast(ctx, "This device has no folder picker. Use Allow file access instead.") }
    }
    val trees = remember(hub.bookFolders) { PocketStore.bookTrees(ctx) }

    Column(Modifier.fillMaxWidth()) {
        SectionLabel("File access", ink)
        Text(
            if (hub.fileAccess) "Allowed. Pocket OS finds KOReader's history and all EPUBs by itself."
            else "Not allowed. Allow it so Pocket OS can find your books and reading history.",
            color = ink, fontSize = type.body, modifier = Modifier.padding(bottom = 10.dp)
        )
        if (!hub.fileAccess) PocketButton("Allow file access", ink) { ctx.findActivity()?.let { PocketAccess.request(it) } }
        hub.message?.let { Text(it, color = ink, fontSize = type.caption, modifier = Modifier.padding(top = 8.dp)) }

        Spacer(Modifier.height(24.dp))
        SectionLabel("KOReader", ink)
        Text(hub.koreaderFolder ?: "Not connected", color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold)
        Text(
            when (hub.koreaderState) {
                SourceState.CONNECTED -> "Reading history: ${hub.historyFile ?: "history.lua"}"
                SourceState.NOT_FOUND -> "No history.lua found yet. Open a book in KOReader once."
                SourceState.PERMISSION_REQUIRED -> "Access was lost. Choose the folder again."
                SourceState.SCANNING -> "Checking…"
                SourceState.NOT_CONNECTED -> "Used for recent books and Reading Insights."
            },
            color = ink, fontSize = type.label, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
        )
        if (!hub.fileAccess) {
            PocketButton(if (hub.koreaderFolder == null) "Choose KOReader folder" else "Change folder", ink) { safe { pickKoreader.launch(null) } }
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel("Book folders", ink)
        hub.bookFolders.filter { it.contains("(all files)") }.forEach {
            Text(it, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 6.dp))
        }
        if (trees.isEmpty() && !hub.fileAccess) {
            Text("None yet.", color = ink, fontSize = type.body, modifier = Modifier.padding(bottom = 10.dp))
        }
        trees.forEach { t ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(SafScanner.displayName(t), color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                PocketButton("Remove", ink) { PocketStore.removeBookFolder(ctx, t) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PocketButton("Add folder", ink) { safe { pickBooks.launch(null) } }
            if (trees.isNotEmpty() || hub.fileAccess) PocketButton("Rescan", ink) { PocketStore.refresh(ctx, rescanLibrary = true) }
        }
        Text(
            when (hub.booksState) {
                SourceState.SCANNING -> "Scanning… new books appear as they are found."
                SourceState.PERMISSION_REQUIRED -> "A source is unavailable. Its books stay listed from the last scan."
                else -> buildString {
                    append("${hub.bookCount} books")
                    if (hub.lastScan > 0) append(" · last scan ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(hub.lastScan))}")
                }
            },
            color = ink, fontSize = type.label, modifier = Modifier.padding(top = 12.dp)
        )
        Spacer(Modifier.height(20.dp))
        Text("Pocket OS only reads these folders. It never changes your books or KOReader's files.", color = ink, fontSize = type.caption)
    }
}

/** Thin-stroke view icons (1.5dp), lighter than Material's filled glyphs; used by My Library's toggle. */
@Composable
fun ThinViewIcon(list: Boolean, description: String, ink: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(LocalPocketType.current.touch).clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(22.dp)) {
            val st = 1.5.dp.toPx()
            val s = size.width
            if (list) {
                for (i in 0..2) {
                    val y = s * (0.2f + 0.3f * i)
                    drawCircle(ink, radius = st, center = Offset(s * 0.1f, y))
                    drawLine(ink, Offset(s * 0.28f, y), Offset(s * 0.95f, y), strokeWidth = st)
                }
            } else {
                val g = s * 0.12f
                val c = (s - g) / 2
                for (r in 0..1) for (col in 0..1) {
                    drawRect(ink, topLeft = Offset(col * (c + g) + st / 2, r * (c + g) + st / 2),
                        size = Size(c - st, c - st), style = Stroke(width = st))
                }
            }
        }
    }
}
