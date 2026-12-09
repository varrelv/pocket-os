package com.github.gezimos.inkos.pocket.koreader

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.google.gson.Gson
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sync diagnostics: a small rotating text log in app storage, shown in Settings › KOReader › Diagnostics. */
object KoLog {
    private const val MAX = 96 * 1024
    private var file: File? = null
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    fun init(ctx: Context) { if (file == null) file = File(ctx.filesDir, "koreader_sync.log") }

    @Synchronized
    fun i(msg: String) {
        val f = file ?: return
        try {
            if (f.length() > MAX) {
                val keep = f.readText().takeLast(MAX / 2)
                f.writeText(keep.substringAfter('\n'))
            }
            f.appendText("${fmt.format(Date())}  $msg\n")
        } catch (_: Throwable) {}
    }

    fun text(): String = try { file?.takeIf { it.isFile }?.readText() ?: "" } catch (_: Throwable) { "" }
    fun clear() { try { file?.delete() } catch (_: Throwable) {} }
}

/**
 * Backups of KOReader data before Pocket OS changes it.
 *
 * One snapshot folder per day of writing, at `<storage>/Pocket OS/KOReader backups/<yyyyMMdd-HHmmss>/`, holding a copy of
 * every KOReader file Pocket OS is about to change for the first time that day, plus `manifest.json` (original path,
 * size, sha-256). Copies are verified (hash, and `PRAGMA quick_check` for the statistics database) before any write
 * goes ahead; if a backup cannot be made and verified, the write is refused. The newest [KEEP] snapshots are kept.
 */
object KoBackup {
    const val KEEP = 6
    private val gson = Gson()
    private val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
    private val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT)

    data class Entry(val original: String, val stored: String, val size: Long, val sha256: String, val savedAt: Long)
    data class Manifest(val created: Long, val entries: MutableList<Entry> = ArrayList())
    data class Snapshot(val dir: File, val manifest: Manifest)

    fun root(): File? = com.github.gezimos.inkos.pocket.data.PocketAccess.roots().firstOrNull()?.let { File(it, "Pocket OS/KOReader backups") }

    fun list(): List<Snapshot> {
        val r = root() ?: return emptyList()
        return (r.listFiles() ?: emptyArray()).filter { it.isDirectory }.sortedByDescending { it.name }.mapNotNull { d ->
            val m = File(d, "manifest.json")
            try { Snapshot(d, gson.fromJson(m.readText(), Manifest::class.java)) } catch (_: Throwable) { null }
        }
    }

    private fun todaySnapshot(): Snapshot? {
        val r = root() ?: return null
        val today = day.format(Date())
        list().firstOrNull { it.dir.name.startsWith(today) }?.let { return it }
        val d = File(r, stamp.format(Date()))
        if (!d.mkdirs() && !d.isDirectory) return null
        val s = Snapshot(d, Manifest(System.currentTimeMillis()))
        save(s)
        rotate()
        return s
    }

    private fun save(s: Snapshot) { File(s.dir, "manifest.json").writeText(gson.toJson(s.manifest)) }

    private fun rotate() {
        list().drop(KEEP).forEach { it.dir.deleteRecursively() }
    }

    /**
     * Makes sure [files] are in today's snapshot (first change of the day). Returns false when a backup could not be
     * made and verified; callers must not write then.
     */
    @Synchronized
    fun ensure(files: List<File>): Boolean {
        val existing = files.filter { it.isFile }
        if (existing.isEmpty()) return true
        val s = todaySnapshot() ?: return false.also { KoLog.i("Backup: no writable backup folder") }
        var changed = false
        for (f in existing) {
            val path = f.absolutePath
            if (s.manifest.entries.any { it.original == path }) continue
            val name = "%03d_%s".format(s.manifest.entries.size + 1, f.name)
            val dst = File(s.dir, name)
            try {
                if (f.name.endsWith(".sqlite3")) copySqlite(f, dst) else f.copyTo(dst, overwrite = true)
                val h = sha256(dst)
                if (!f.name.endsWith(".sqlite3") && h != sha256(f)) throw IllegalStateException("hash mismatch")
                if (f.name.endsWith(".sqlite3") && !quickCheck(dst)) throw IllegalStateException("backup failed quick_check")
                s.manifest.entries += Entry(path, name, dst.length(), h, System.currentTimeMillis())
                changed = true
            } catch (t: Throwable) {
                dst.delete()
                KoLog.i("Backup FAILED for $path: ${t.message}")
                if (changed) save(s)
                return false
            }
        }
        if (changed) { save(s); KoLog.i("Backup: ${s.dir.name} now holds ${s.manifest.entries.size} file(s)") }
        return true
    }

    /** A consistent copy of a WAL database: SQLite's own VACUUM INTO from a read-only connection. */
    private fun copySqlite(src: File, dst: File) {
        dst.delete()
        try {
            SQLiteDatabase.openDatabase(src.absolutePath, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                db.execSQL("VACUUM INTO ?", arrayOf(dst.absolutePath))
            }
        } catch (t: Throwable) {
            // Older SQLite without VACUUM INTO: copy the files (the -wal holds committed pages not yet checkpointed).
            dst.delete()
            src.copyTo(dst, overwrite = true)
            val wal = File(src.path + "-wal")
            if (wal.isFile && wal.length() > 0) wal.copyTo(File(dst.path + "-wal"), overwrite = true)
        }
    }

    fun quickCheck(db: File): Boolean = try {
        SQLiteDatabase.openDatabase(db.absolutePath, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { d ->
            d.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
        }
    } catch (_: Throwable) { false }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ins -> val b = ByteArray(64 * 1024); while (true) { val n = ins.read(b); if (n <= 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Takes a full manual snapshot now (Settings › KOReader › Back up now). */
    @Synchronized
    fun backupNow(env: KoEnv): String {
        val r = root() ?: return "No storage for backups."
        val d = File(r, stamp.format(Date()) + "-manual")
        d.mkdirs()
        val s = Snapshot(d, Manifest(System.currentTimeMillis()))
        val files = listOfNotNull(env.settingsFile, env.historyFile, env.statsDb)
        for (f in files) {
            val name = "%03d_%s".format(s.manifest.entries.size + 1, f.name)
            val dst = File(d, name)
            try {
                if (f.name.endsWith(".sqlite3")) copySqlite(f, dst) else f.copyTo(dst, overwrite = true)
                s.manifest.entries += Entry(f.absolutePath, name, dst.length(), sha256(dst), System.currentTimeMillis())
            } catch (t: Throwable) { return "Backup failed for ${f.name}: ${t.message}" }
        }
        save(s)
        rotate()
        KoLog.i("Manual backup ${d.name}: ${s.manifest.entries.size} file(s)")
        return "Backed up ${s.manifest.entries.size} file(s) to ${d.name}."
    }

    /**
     * Restores every file of [snap] to its original path. The current files are first saved into a new snapshot, so a
     * restore can itself be undone. KOReader must be closed; its in-memory state would otherwise overwrite the files.
     */
    @Synchronized
    fun restore(snap: Snapshot): String {
        val originals = snap.manifest.entries.map { File(it.original) }
        val r = root() ?: return "No storage for backups."
        val pre = File(r, stamp.format(Date()) + "-before-restore").apply { mkdirs() }
        val preSnap = Snapshot(pre, Manifest(System.currentTimeMillis()))
        for (f in originals.filter { it.isFile }) {
            val name = "%03d_%s".format(preSnap.manifest.entries.size + 1, f.name)
            try {
                val dst = File(pre, name)
                if (f.name.endsWith(".sqlite3")) copySqlite(f, dst) else f.copyTo(dst, overwrite = true)
                preSnap.manifest.entries += Entry(f.absolutePath, name, dst.length(), sha256(dst), System.currentTimeMillis())
            } catch (t: Throwable) { return "Could not save the current files first (${t.message}). Nothing was restored." }
        }
        save(preSnap)
        var n = 0
        for (e in snap.manifest.entries) {
            val src = File(snap.dir, e.stored)
            if (!src.isFile || sha256(src) != e.sha256) return "Backup file ${e.stored} is damaged. Restored $n file(s)."
            val dst = File(e.original)
            dst.parentFile?.mkdirs()
            val tmp = File(dst.path + ".pocket-tmp")
            src.copyTo(tmp, overwrite = true)
            if (dst.name.endsWith(".sqlite3")) {
                // The restored database is complete on its own: stale WAL/SHM files must not be replayed on top.
                File(dst.path + "-wal").delete(); File(dst.path + "-shm").delete()
                File(src.path + "-wal").takeIf { it.isFile }?.copyTo(File(dst.path + "-wal"), overwrite = true)
            }
            if (!tmp.renameTo(dst)) { tmp.copyTo(dst, overwrite = true); tmp.delete() }
            n++
        }
        rotate()
        KoLog.i("Restored ${snap.dir.name}: $n file(s); previous state saved as ${pre.name}")
        return "Restored $n file(s). Your previous files were saved as ${pre.name}."
    }
}

/** Atomic text writes for KOReader files: temp file in the same folder, fsync, rename. */
object KoFiles {
    fun writeAtomic(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "." + target.name + ".pocket-tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            // Some FUSE layers refuse rename-over: fall back to copy, then remove the temp file.
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /** Leftover temp files from an interrupted write are removed; the original was never touched. */
    fun cleanupTemp(dir: File?) {
        dir ?: return
        try { dir.listFiles()?.filter { it.name.endsWith(".pocket-tmp") }?.forEach { it.delete() } } catch (_: Throwable) {}
    }
}
