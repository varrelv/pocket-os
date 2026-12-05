package com.github.gezimos.inkos.pocket.wallpaper

import android.content.Context
import android.graphics.Bitmap
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.data.FileScanner
import com.github.gezimos.inkos.pocket.data.PocketAccess
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Optional "sleep-screen image file" mirror.
 *
 * Some E-Ink devices draw their sleep screen from an image file on storage instead of Android's lock
 * wallpaper. Which file (if any) the S4 uses is not documented, so Pocket OS lists likely candidates and
 * lets the user point it at one. Pocket OS then writes each new cover over that file, in the same format
 * and size, after keeping a one-time backup; Restore puts the original back. Nothing is written unless
 * the user picks a file.
 */
object SleepTarget {
    private const val KEY = "wall_target_file"

    fun path(ctx: Context): String = PocketPrefs.str(ctx, KEY, "")
    private fun backupFile(ctx: Context) = File(ctx.filesDir, "sleep_target_backup")

    fun set(ctx: Context, file: File?) {
        restore(ctx) // undo the previous target first
        PocketPrefs.put(ctx, KEY, file?.absolutePath ?: "")
    }

    private val HINTS = listOf("sleep", "standby", "screensaver", "screen_saver", "poweroff", "power_off", "shutdown", "lockscreen", "lock_screen", "suspend")

    /** Image files whose name or folder suggests a sleep / standby screen. */
    fun candidates(): List<File> {
        val out = ArrayList<File>()
        for (root in PocketAccess.roots()) {
            FileScanner.walk(root, maxDepth = 4, maxFiles = 60) {
                val p = it.absolutePath.lowercase()
                val n = it.name.lowercase()
                (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".bmp")) &&
                    HINTS.any { h -> p.contains(h) } && !p.contains("/pocket os/")
            }.forEach { out += File(it.docId) }
        }
        return out.distinctBy { it.absolutePath }
    }

    fun write(ctx: Context, bmp: Bitmap) {
        val p = path(ctx).ifBlank { return }
        val target = File(p)
        if (!target.isFile || !target.canWrite()) return
        try {
            val backup = backupFile(ctx)
            if (!backup.isFile || PocketPrefs.str(ctx, "wall_target_backup_of", "") != p) {
                target.copyTo(backup, overwrite = true)
                PocketPrefs.put(ctx, "wall_target_backup_of", p)
            }
            val tmp = File(target.parentFile, ".${target.name}.pocket")
            FileOutputStream(tmp).use { out ->
                when (target.extension.lowercase()) {
                    "png" -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    "bmp" -> writeBmp24(bmp, out)
                    else -> bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
            }
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
        } catch (_: Exception) {
        }
    }

    fun restore(ctx: Context) {
        val of = PocketPrefs.str(ctx, "wall_target_backup_of", "")
        val backup = backupFile(ctx)
        if (of.isBlank() || !backup.isFile) return
        try { backup.copyTo(File(of), overwrite = true) } catch (_: Exception) {}
    }

    /** Uncompressed 24-bit BMP (what most E-Ink sleep-screen loaders expect). */
    fun writeBmp24(bmp: Bitmap, os: OutputStream) {
        val w = bmp.width; val h = bmp.height
        val row = (w * 3 + 3) and 3.inv()
        val size = 54 + row * h
        val out = BufferedOutputStream(os)
        fun le32(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun le16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write('B'.code); out.write('M'.code); le32(size); le32(0); le32(54)
        le32(40); le32(w); le32(h); le16(1); le16(24); le32(0); le32(row * h); le32(2835); le32(2835); le32(0); le32(0)
        val px = IntArray(w)
        val pad = row - w * 3
        for (y in h - 1 downTo 0) {
            bmp.getPixels(px, 0, w, 0, y, w, 1)
            for (c in px) { out.write(c and 255); out.write((c shr 8) and 255); out.write((c shr 16) and 255) }
            repeat(pad) { out.write(0) }
        }
        out.flush()
    }
}
