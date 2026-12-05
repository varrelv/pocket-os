package com.github.gezimos.inkos.pocket.settings

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.gezimos.inkos.pocket.LocalPocketType
import com.github.gezimos.inkos.pocket.PocketButton
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.SectionLabel
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.wallpaper.PocketWallpaper
import com.github.gezimos.inkos.pocket.wallpaper.SleepTarget
import com.github.gezimos.inkos.pocket.rememberPocketConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun Radio(label: String, on: Boolean, ink: Color, detail: String? = null, onClick: () -> Unit) {
    val type = LocalPocketType.current
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(if (on) "●" else "○", color = ink, fontSize = type.body, modifier = Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = ink, fontSize = type.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            detail?.let { Text(it, color = ink, fontSize = type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Wallpaper & sleep screen: mode, auto-update, preview, apply / restore. */
@Composable
fun WallpaperPanel(ink: Color, @Suppress("UNUSED_PARAMETER") paper: Color, resumeTick: Int, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    rememberPocketConfig() // recompose on any Pocket setting change
    val mode = PocketWallpaper.mode(ctx)
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(busy, resumeTick) {
        preview = withContext(Dispatchers.IO) {
            val f = PocketWallpaper.previewFile(ctx)
            if (f.isFile) BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() else null
        }
    }
    suspend fun run(force: Boolean) {
        status = "Working…"
        status = withContext(Dispatchers.IO) { PocketWallpaper.apply(ctx, force) }
        busy++
    }
    var pending by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(pending) { pending?.let { run(it); pending = null } }

    Column(Modifier.fillMaxWidth()) {
        SectionLabel("Source", ink)
        Radio("Last read book", mode == PocketWallpaper.Mode.LAST_READ, ink, "Default. Follows the book you read most recently in KOReader.") {
            // Switching back to Last read resumes automatic updates.
            PocketPrefs.put(ctx, "wall_mode", PocketWallpaper.Mode.LAST_READ.name); PocketPrefs.put(ctx, "wall_auto", true); pending = true
        }
        Radio("Choose a book", mode == PocketWallpaper.Mode.BOOK, ink,
            PocketStore.library.value.firstOrNull { it.uri == PocketPrefs.str(ctx, "wall_book_uri", "") }?.displayTitle ?: "Pick from My Library") { open("wall_book") }
        Radio("Custom image", mode == PocketWallpaper.Mode.CUSTOM, ink,
            PocketPrefs.str(ctx, "wall_custom", "").takeIf { it.isNotBlank() }?.let { File(it).name } ?: "Pick an image from storage") { open("wall_image") }
        Radio("Original device wallpaper", mode == PocketWallpaper.Mode.ORIGINAL, ink, "Puts back the wallpaper the device had before Pocket OS.") {
            PocketPrefs.put(ctx, "wall_mode", PocketWallpaper.Mode.ORIGINAL.name); pending = true
        }
        Spacer(Modifier.height(12.dp))
        Radio("Update automatically when I read another book", PocketWallpaper.autoUpdate(ctx), ink) {
            PocketPrefs.put(ctx, "wall_auto", !PocketWallpaper.autoUpdate(ctx))
        }
        Radio("Also use as Android home wallpaper", PocketWallpaper.alsoHome(ctx), ink, "Off: only the lock / sleep screen changes.") {
            PocketPrefs.put(ctx, "wall_also_home", !PocketWallpaper.alsoHome(ctx)); pending = true
        }
        Spacer(Modifier.height(16.dp))
        SectionLabel("Preview", ink)
        preview?.let {
            Image(it, contentDescription = "Wallpaper preview", contentScale = ContentScale.Fit,
                modifier = Modifier.width(150.dp).height(250.dp).border(1.dp, ink))
        } ?: Text("No Pocket OS wallpaper set.", color = ink, fontSize = type.label)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PocketButton("Apply now", ink) { pending = true }
            PocketButton("Restore default", ink) {
                PocketPrefs.put(ctx, "wall_mode", PocketWallpaper.Mode.LAST_READ.name)
                PocketPrefs.put(ctx, "wall_auto", true)
                pending = true
            }
        }
        status?.let { Text(it, color = ink, fontSize = type.label, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(20.dp))
        SectionLabel("Sleep-screen image file", ink)
        var candidates by remember { mutableStateOf<List<File>?>(null) }
        var finding by remember { mutableStateOf(false) }
        LaunchedEffect(finding) { if (finding) { candidates = withContext(Dispatchers.IO) { SleepTarget.candidates() }; finding = false } }
        val target = SleepTarget.path(ctx)
        Text(if (target.isBlank()) "Not used. Pocket OS only changes Android's lock wallpaper." else "Pocket OS also writes the cover to: $target",
            color = ink, fontSize = type.label)
        Spacer(Modifier.height(8.dp))
        PocketButton(if (finding) "Searching…" else "Find sleep-screen files", ink) { finding = true }
        candidates?.let { list ->
            if (list.isEmpty()) Text("No likely sleep-screen image files found on storage.", color = ink, fontSize = type.caption, modifier = Modifier.padding(top = 6.dp))
            Radio("None", target.isBlank(), ink) { SleepTarget.set(ctx, null); pending = true }
            list.forEach { f -> Radio(f.name, target == f.absolutePath, ink, f.parent) { SleepTarget.set(ctx, f); pending = true } }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "How it works: Pocket OS sets Android's lock-screen wallpaper and saves a copy to “Pocket OS/Sleep screen”. " +
                "If the S4 draws its sleep screen from a file instead, pick that file above: Pocket OS keeps a backup and writes each new cover over it; " +
                "Restore puts the original back. Covers update when KOReader opens another book.",
            color = ink, fontSize = type.caption
        )
    }
}

@Composable
fun WallpaperBookPicker(ink: Color, done: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    val books by PocketStore.library.collectAsState()
    var applying by remember { mutableStateOf(false) }
    LaunchedEffect(applying) { if (applying) { withContext(Dispatchers.IO) { PocketWallpaper.apply(ctx, true) }; applying = false; done() } }
    Column(Modifier.fillMaxWidth()) {
        val withCovers = books.filter { it.coverFile != null }.sortedBy { it.displayTitle.lowercase() }
        if (withCovers.isEmpty()) Text("No books with covers in My Library yet.", color = ink, fontSize = type.body)
        withCovers.forEach { b ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                PocketPrefs.put(ctx, "wall_book_uri", b.uri)
                PocketPrefs.put(ctx, "wall_mode", PocketWallpaper.Mode.BOOK.name)
                applying = true
            }, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(b.displayTitle, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    b.author?.let { Text(it, color = ink, fontSize = type.caption, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
fun WallpaperImagePicker(ink: Color, done: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalPocketType.current
    var images by remember { mutableStateOf<List<File>?>(null) }
    LaunchedEffect(Unit) { images = withContext(Dispatchers.IO) { if (PocketAccess.hasAllFiles(ctx)) PocketWallpaper.findImages() else emptyList() } }
    var applying by remember { mutableStateOf(false) }
    LaunchedEffect(applying) { if (applying) { withContext(Dispatchers.IO) { PocketWallpaper.apply(ctx, true) }; applying = false; done() } }
    Column(Modifier.fillMaxWidth()) {
        when {
            images == null -> Text("Looking for images…", color = ink, fontSize = type.body)
            images!!.isEmpty() -> Text("No images found. Copy a JPG or PNG to the device (for example with wireless transfer), then come back.", color = ink, fontSize = type.body)
            else -> images!!.forEach { f ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                    PocketPrefs.put(ctx, "wall_custom", f.absolutePath)
                    PocketPrefs.put(ctx, "wall_mode", PocketWallpaper.Mode.CUSTOM.name)
                    applying = true
                }, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(f.name, color = ink, fontSize = type.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.parent ?: "", color = ink, fontSize = type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
