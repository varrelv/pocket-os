package com.github.gezimos.inkos.pocket.data

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import java.io.File

/**
 * "All files access" for the Data Hub. With it, Pocket OS finds KOReader's history and every EPUB
 * on the device by itself (no folder picker, which some E-Ink builds don't ship).
 * Pocket OS still only READS: it never writes to books or KOReader files.
 */
object PocketAccess {
    const val LEGACY_REQUEST = 4711

    fun hasAllFiles(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /** Opens the system screen for All files access, trying each known entry point in turn. Never throws. */
    fun request(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            try {
                activity.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), LEGACY_REQUEST)
            } catch (_: Throwable) {
            }
            return
        }
        val pkg = Uri.parse("package:${activity.packageName}")
        val attempts = listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        )
        for ((i, intent) in attempts.withIndex()) {
            try {
                activity.startActivity(intent)
                val hint = when (i) {
                    0 -> "Turn on “Allow access to manage all files”, then press Back."
                    1 -> "Find Pocket OS, allow all files access, then press Back."
                    else -> "Open Permissions › Files and allow all files, then press Back."
                }
                Toast.makeText(activity, hint, Toast.LENGTH_LONG).show()
                return
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(activity, "This device has no screen to grant file access.", Toast.LENGTH_LONG).show()
    }

    /** Readable storage roots: internal shared storage first, then SD cards / USB volumes. */
    fun roots(): List<File> {
        val out = LinkedHashSet<File>()
        try { Environment.getExternalStorageDirectory()?.let { if (it.canRead()) out += it } } catch (_: Throwable) {}
        try {
            File("/storage").listFiles()?.forEach { v ->
                if (v.name != "emulated" && v.name != "self" && v.isDirectory && v.canRead()) out += v
            }
        } catch (_: Throwable) {}
        return out.toList()
    }
}

/** Read-only walker over plain files (used when All files access is granted). */
object FileScanner {
    private val SKIP_DIRS = setOf("android", "lost+found", "lost.dir", "cache", ".thumbnails", "thumbnails", "temp", "tmp", "dcim")

    fun walk(root: File, maxDepth: Int, maxFiles: Int = 5000, skipDir: (File) -> Boolean = { false }, accept: (File) -> Boolean): List<DocEntry> {
        val out = ArrayList<DocEntry>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)
        val rootPath = root.absolutePath.trimEnd('/')
        while (queue.isNotEmpty() && out.size < maxFiles) {
            val (dir, depth) = queue.removeFirst()
            val kids = try { dir.listFiles() } catch (_: Throwable) { null } ?: continue
            for (f in kids) {
                val name = f.name
                if (name.startsWith(".")) continue
                if (f.isDirectory) {
                    if (depth < maxDepth && name.lowercase() !in SKIP_DIRS && !name.endsWith(".sdr", true) && !skipDir(f)) {
                        queue.add(f to depth + 1)
                    }
                } else if (accept(f)) {
                    out += DocEntry(
                        docId = f.absolutePath,
                        uri = Uri.fromFile(f).toString(),
                        name = name,
                        relPath = f.absolutePath.removePrefix("$rootPath/"),
                        size = f.length(),
                        lastModified = f.lastModified(),
                        isDir = false
                    )
                    if (out.size >= maxFiles) break
                }
            }
        }
        return out
    }
}

/** Unwraps a Compose/Fragment context to its Activity. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
