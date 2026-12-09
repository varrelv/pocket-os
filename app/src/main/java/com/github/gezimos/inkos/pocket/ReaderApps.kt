package com.github.gezimos.inkos.pocket

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.github.gezimos.inkos.pocket.data.LibraryBook
import com.github.gezimos.inkos.pocket.data.PocketStore
import java.io.File

/**
 * Reading apps installed on this device and the user's explicit default reader.
 * Nothing here assumes KOReader exists: the native XTEINK reader, KOReader and any other app that opens EPUB or PDF
 * files are listed only when actually installed. Trying a reader never changes the default; only [setDefault] does.
 */
object ReaderApps {
    enum class Kind { POCKET, NATIVE, KOREADER, OTHER }

    /** Pocket OS's own reader (not a separate package). */
    const val POCKET_READER = "pocket.reader"

    data class Reader(val label: String, val pkg: String, val launch: ComponentName?, val kind: Kind)

    private const val KEY_PKG = "reader_pkg"
    private const val EPUB = "application/epub+zip"
    private const val PDF = "application/pdf"

    fun isKoReader(pkg: String) = pkg.startsWith("org.koreader")

    fun koReaderInstalled(ctx: Context): Reader? = installed(ctx).firstOrNull { it.kind == Kind.KOREADER }

    fun koReaderVersion(ctx: Context): String? = koReaderInstalled(ctx)?.let {
        try { ctx.packageManager.getPackageInfo(it.pkg, 0).versionName } catch (_: Exception) { null }
    }

    /** Every installed reader: launcher apps that look like readers plus every app that handles EPUB/PDF views. */
    fun installed(ctx: Context): List<Reader> {
        val pm = ctx.packageManager
        val out = LinkedHashMap<String, Reader>()
        out[POCKET_READER] = Reader("Pocket Reader", POCKET_READER, null, Kind.POCKET)
        val launchers = PocketDock.launchableApps(ctx)
        fun kindOf(pkg: String, label: String) = when {
            isKoReader(pkg) || label.contains("koreader", true) -> Kind.KOREADER
            label.trim().equals("books", true) || label.trim().equals("reader", true) -> Kind.NATIVE
            else -> Kind.OTHER
        }
        // Launcher entries that are clearly readers (native Books app, KOReader).
        launchers.forEach { a ->
            val k = kindOf(a.component.packageName, a.label)
            if (k != Kind.OTHER) out.putIfAbsent(a.component.packageName, Reader(a.label, a.component.packageName, a.component, k))
        }
        // Anything else that can open a book file.
        for (mime in listOf(EPUB, PDF)) {
            val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://pocket.probe/book"), mime)
            pm.queryIntentActivities(probe, 0).forEach { ri ->
                val pkg = ri.activityInfo.packageName
                if (pkg == ctx.packageName || pkg == "android" || out.containsKey(pkg)) return@forEach
                val label = ri.loadLabel(pm).toString()
                val launch = launchers.firstOrNull { it.component.packageName == pkg }?.component
                out[pkg] = Reader(label, pkg, launch, kindOf(pkg, label))
            }
        }
        return out.values.sortedWith(compareBy({ it.kind.ordinal }, { it.label.lowercase() }))
    }

    /** The chosen reader; Pocket Reader when nothing was ever chosen. */
    fun defaultPkg(ctx: Context): String? = PocketPrefs.str(ctx, KEY_PKG, "").ifBlank { POCKET_READER }

    /** The chosen default if it is still installed. */
    fun default(ctx: Context): Reader? = defaultPkg(ctx)?.let { p -> installed(ctx).firstOrNull { it.pkg == p } }

    /** Explicit choice only. Also points the Reader shortcut at the same app. */
    fun setDefault(ctx: Context, r: Reader) {
        PocketPrefs.put(ctx, KEY_PKG, r.pkg)
        if (r.kind != Kind.POCKET) PocketDock.assign(ctx, PocketDock.Slot.READER, r.launch)
    }

    fun uriFor(ctx: Context, book: LibraryBook): Uri? = try {
        val u = Uri.parse(book.uri)
        if (u.scheme == "file") FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(u.path!!)) else u
    } catch (_: Exception) { null }

    /** A real book from the library to try a reader with: the first EPUB, else the first book. Never a made-up record. */
    fun sampleBook(): LibraryBook? {
        val all = PocketStore.library.value
        return all.firstOrNull { it.fileName.endsWith(".epub", true) } ?: all.firstOrNull()
    }

    private fun mimeOf(b: LibraryBook) = if (b.fileName.endsWith(".pdf", true)) PDF else EPUB

    /** Opens [book] in [pkg] only. Returns a user-facing problem, or null when the reader was launched. */
    fun open(ctx: Context, pkg: String, book: LibraryBook): String? {
        if (pkg == POCKET_READER) {
            val u = Uri.parse(book.uri)
            if (u.scheme != "file" || u.path == null) return "Pocket Reader opens books found with All files access. Allow file access in My Library."
            com.github.gezimos.inkos.pocket.reader.ReaderActivity.start(ctx, u.path!!)
            return null
        }
        val uri = uriFor(ctx, book) ?: return "That book can't be shared with another app."
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(book)).setPackage(pkg)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); null } catch (_: Exception) {
            "This app can't open ${book.fileName.substringAfterLast('.', "this").uppercase()} files. Try another reader."
        }
    }

    fun tryDefaultOrToast(ctx: Context, book: LibraryBook): Boolean {
        val pkg = defaultPkg(ctx) ?: return false
        val problem = open(ctx, pkg, book)
        if (problem != null) Toast.makeText(ctx, problem, Toast.LENGTH_LONG).show()
        return problem == null
    }
}
