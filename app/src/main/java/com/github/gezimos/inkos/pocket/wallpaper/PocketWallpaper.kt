package com.github.gezimos.inkos.pocket.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import com.github.gezimos.inkos.pocket.PocketPrefs
import com.github.gezimos.inkos.pocket.data.PocketAccess
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.image.EinkImages
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Book-cover wallpaper for the lock / sleep screen.
 *
 * Integration (safest supported path): Android's public WallpaperManager with FLAG_LOCK, using the
 * SET_WALLPAPER permission Pocket OS already holds. Whether the S4 shows the Android lock wallpaper as its
 * sleep image must be checked on the device. A copy is also written to /Pocket OS/Sleep screen/ on storage,
 * so it can be chosen in a device sleep-image setting if the S4 has one. Nothing privileged is used.
 *
 * The original lock wallpaper is backed up once before Pocket OS first changes it, and "Original device
 * wallpaper" restores that backup (or clears Pocket OS's lock image so Android falls back to the system one).
 */
object PocketWallpaper {
    enum class Mode(val label: String) { LAST_READ("Last read book"), BOOK("Chosen book"), CUSTOM("Custom image"), ORIGINAL("Original device wallpaper") }

    fun mode(ctx: Context) = PocketPrefs.enum(ctx, "wall_mode", Mode.LAST_READ)
    fun autoUpdate(ctx: Context) = PocketPrefs.bool(ctx, "wall_auto", true)
    fun alsoHome(ctx: Context) = PocketPrefs.bool(ctx, "wall_also_home", false)

    private const val K_APPLIED = "wall_applied_key"
    private val lock = Any()

    fun previewFile(ctx: Context) = File(ctx.filesDir, "pocket_wallpaper.png")
    private fun backupFile(ctx: Context) = File(ctx.filesDir, "wallpaper_backup_lock.img")

    /** Source cover/image for the current mode, or null (no history, nothing chosen). */
    fun sourceFor(ctx: Context): String? = when (mode(ctx)) {
        // Only the book KOReader opened most recently. If its cover isn't available, return null so the
        // previous (valid) wallpaper stays: never an older book's cover, never a blank image.
        Mode.LAST_READ -> PocketStore.recent.value.firstOrNull()?.book?.coverFile?.takeIf { File(it).isFile }
        Mode.BOOK -> PocketPrefs.str(ctx, "wall_book_uri", "").let { u -> PocketStore.library.value.firstOrNull { it.uri == u }?.coverFile }
        Mode.CUSTOM -> PocketPrefs.str(ctx, "wall_custom", "").takeIf { it.isNotBlank() && File(it).isFile }
        Mode.ORIGINAL -> null
    }

    /**
     * Called after each Data Hub refresh (i.e. when the user returns from reading). Cheap when nothing
     * changed: the applied key (source + its timestamp + preset + mode) is compared before any work.
     */
    fun sync(ctx: Context) {
        val m = mode(ctx)
        if (m == Mode.ORIGINAL) return
        if (m == Mode.LAST_READ && !autoUpdate(ctx)) return
        apply(ctx, force = false)
    }

    /** Builds and sets the wallpaper for the current mode. Returns a short status for the UI. */
    fun apply(ctx: Context, force: Boolean): String {
        synchronized(lock) { return applyLocked(ctx, force) }
    }

    private fun applyLocked(ctx: Context, force: Boolean): String {
        val m = mode(ctx)
        if (m == Mode.ORIGINAL) return restoreOriginal(ctx)
        val src = sourceFor(ctx) ?: return when (m) {
            Mode.LAST_READ -> if (PocketStore.recent.value.isEmpty()) "No KOReader history yet. The current wallpaper is kept."
                else "The book you're reading has no cover Pocket OS can read. The current wallpaper is kept."
            Mode.BOOK -> "The chosen book has no cover."
            else -> "Choose an image first."
        }
        val preset = EinkImages.preset(ctx)
        val f = File(src)
        val key = "$m|$src|${f.lastModified()}|${preset.name}|${alsoHome(ctx)}|${SleepTarget.path(ctx)}"
        if (!force && PocketPrefs.str(ctx, K_APPLIED, "") == key) return "Up to date."
        val bmp = EinkImages.wallpaper(ctx, src, preset) ?: return "Could not read the image. The current wallpaper is kept."
        return try {
            FileOutputStream(previewFile(ctx)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            exportForSleepScreen(ctx, bmp)
            SleepTarget.write(ctx, bmp)
            val wm = WallpaperManager.getInstance(ctx)
            backupOnce(ctx, wm)
            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
            if (alsoHome(ctx)) wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
            PocketPrefs.put(ctx, K_APPLIED, key)
            "Wallpaper updated."
        } catch (t: Throwable) {
            "Android refused the wallpaper (${t.javaClass.simpleName})."
        } finally {
            bmp.recycle()
        }
    }

    private fun backupOnce(ctx: Context, wm: WallpaperManager) {
        if (PocketPrefs.bool(ctx, "wall_backup_done", false)) return
        try {
            val pfd = wm.getWallpaperFile(WallpaperManager.FLAG_LOCK)
            if (pfd != null) {
                pfd.use { FileInputStream(it.fileDescriptor).use { inp -> FileOutputStream(backupFile(ctx)).use { inp.copyTo(it) } } }
            }
        } catch (_: Throwable) {
            // Not readable without extra permission: restore will fall back to clearing the lock image.
        }
        PocketPrefs.put(ctx, "wall_backup_done", true)
    }

    fun restoreOriginal(ctx: Context): String = try {
        val wm = WallpaperManager.getInstance(ctx)
        val b = backupFile(ctx)
        if (b.isFile && b.length() > 0) {
            FileInputStream(b).use { wm.setStream(it, null, true, WallpaperManager.FLAG_LOCK) }
        } else {
            wm.clear(WallpaperManager.FLAG_LOCK) // lock screen follows the device's system wallpaper again
        }
        if (alsoHome(ctx)) wm.clear(WallpaperManager.FLAG_SYSTEM)
        SleepTarget.restore(ctx)
        PocketPrefs.put(ctx, K_APPLIED, "")
        previewFile(ctx).delete()
        "Original device wallpaper restored."
    } catch (t: Throwable) {
        "Could not restore (${t.javaClass.simpleName})."
    }

    private fun exportForSleepScreen(ctx: Context, bmp: Bitmap) {
        if (!PocketAccess.hasAllFiles(ctx)) return
        try {
            val dir = File(Environment.getExternalStorageDirectory(), "Pocket OS/Sleep screen").apply { mkdirs() }
            FileOutputStream(File(dir, "sleep_cover.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Throwable) {
        }
    }

    /** Images on storage for "Custom image" (own list, because the S4 may not ship a system picker). */
    fun findImages(): List<File> {
        val out = ArrayList<File>()
        for (root in PocketAccess.roots()) {
            com.github.gezimos.inkos.pocket.data.FileScanner.walk(root, maxDepth = 4, maxFiles = 300) {
                val n = it.name.lowercase()
                (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) && it.length() > 20_000
            }.forEach { out += File(it.docId) }
        }
        return out.sortedByDescending { it.lastModified() }
    }
}
