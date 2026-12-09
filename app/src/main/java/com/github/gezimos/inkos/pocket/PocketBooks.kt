package com.github.gezimos.inkos.pocket

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import com.github.gezimos.inkos.pocket.data.RecentBook
import com.github.gezimos.inkos.pocket.data.LibraryBook

/**
 * Opens a book in the existing reader (the app assigned to the Reader shortcut).
 * Uses the standard Android ACTION_VIEW intent with the book's SAF content URI and read permission.
 * Whether the reader accepts it, and keeps its progress for that file, must be checked on the S4.
 * Fallback: launch the reader app and tell the user.
 */
object PocketBooks {
    private const val EPUB = "application/epub+zip"

    fun open(ctx: Context, book: LibraryBook) {
        // Pocket Reader (the default unless another reader was chosen) opens the file directly.
        if (ReaderApps.defaultPkg(ctx) == ReaderApps.POCKET_READER && ReaderApps.open(ctx, ReaderApps.POCKET_READER, book) == null) return
        val uri = try {
            val u = Uri.parse(book.uri)
            if (u.scheme == "file") FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(u.path!!)) else u
        } catch (_: Exception) {
            null
        }
        if (uri == null) fallback(ctx, book.displayTitle, notInLibrary = false) else openUri(ctx, uri, book.displayTitle)
    }

    fun open(ctx: Context, recent: RecentBook) {
        val b = recent.book
        if (b != null) open(ctx, b) else fallback(ctx, recent.displayTitle, notInLibrary = true)
    }

    /**
     * Opens the book with the device's default reader for EPUB files (no package is forced), exactly like
     * opening it from the native file manager. If no default is set, Android shows its own app chooser.
     * KOReader stays the data source for history and statistics.
     */
    private fun openUri(ctx: Context, uri: Uri, title: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, EPUB)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        // The reader the user explicitly chose in Settings; if it is gone or refuses, fall back to Android's own choice.
        ReaderApps.defaultPkg(ctx)?.takeIf { it != ReaderApps.POCKET_READER }?.let { pkg ->
            try { ctx.startActivity(Intent(intent).setPackage(pkg)); return } catch (_: Exception) {}
        }
        try {
            ctx.startActivity(intent)
        } catch (_: Exception) {
            fallback(ctx, title, notInLibrary = false)
        }
    }

    private fun fallback(ctx: Context, title: String, notInLibrary: Boolean) {
        val launched = PocketDock.launch(ctx, PocketDock.Slot.READER) !is PocketDock.LaunchResult.NeedsChoice
        val why = if (notInLibrary) "Add its folder in My Library to open it directly." else "No app on this device opens EPUB files directly."
        Toast.makeText(
            ctx,
            if (launched) "Opened your reader. Find “$title” there. $why" else "Set the Reader shortcut first (long-press Reader).",
            Toast.LENGTH_LONG
        ).show()
    }
}
