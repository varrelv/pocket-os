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

    private fun openUri(ctx: Context, uri: Uri, title: String) {
        val reader = PocketDock.assigned(ctx, PocketDock.Slot.READER)
            ?: PocketDock.autoDetect(ctx, PocketDock.Slot.READER)?.component?.also {
                PocketDock.assign(ctx, PocketDock.Slot.READER, it)
            }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, EPUB)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (reader != null) intent.setPackage(reader.packageName)
        try {
            ctx.startActivity(intent)
        } catch (_: Exception) {
            fallback(ctx, title, notInLibrary = false)
        }
    }

    private fun fallback(ctx: Context, title: String, notInLibrary: Boolean) {
        val launched = PocketDock.launch(ctx, PocketDock.Slot.READER) !is PocketDock.LaunchResult.NeedsChoice
        val why = if (notInLibrary) "Add its folder in My Library to open it directly." else "The reader did not accept the file."
        Toast.makeText(
            ctx,
            if (launched) "Opened your reader. Find “$title” there. $why" else "Set the Reader shortcut first (long-press Reader).",
            Toast.LENGTH_LONG
        ).show()
    }
}
