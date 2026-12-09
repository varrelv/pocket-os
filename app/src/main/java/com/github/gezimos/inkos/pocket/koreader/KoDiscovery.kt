package com.github.gezimos.inkos.pocket.koreader

import android.content.Context
import com.github.gezimos.inkos.pocket.data.LuaTable
import com.github.gezimos.inkos.pocket.data.PocketAccess
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Everything Pocket OS found about the installed KOReader's own data, discovered on storage (no fixed path is
 * trusted: candidates are checked for the files KOReader really writes).
 *
 * KOReader for Android keeps its data directory in shared storage (`<storage>/koreader`), which "All files access"
 * can read and write. If a future KOReader moves it into app-private storage, [dataDir] is null and every write is
 * refused rather than faked.
 */
data class KoEnv(
    val dataDir: File?,
    val settingsFile: File?,
    val historyFile: File?,
    val statsDb: File?,
    val docSettingsDir: File?,
    val hashDocSettingsDir: File?,
    /** settings.lua `document_metadata_folder`: "doc" (next to the book, default), "dir" or "hash". */
    val metadataFolder: String,
    val hashLocationEnabled: Boolean,
    val writable: Boolean,
    val kosync: KoSyncAccount?,
    val appVersion: String?,
    val notes: List<String>
) {
    val found get() = dataDir != null
}

/** KOSync account as KOReader stores it in settings.lua (`kosync` table). The key is md5(password), never the password. */
data class KoSyncAccount(val server: String?, val username: String?, val userkey: String?, val checksumMethod: Int?)

object KoDiscovery {
    @Volatile private var cached: Pair<Long, KoEnv>? = null

    /** Cheap: reuses the last discovery for 30 s unless [force]. */
    fun env(ctx: Context, force: Boolean = false): KoEnv {
        val c = cached
        if (!force && c != null && System.currentTimeMillis() - c.first < 30_000) return c.second
        return discover(ctx).also { cached = System.currentTimeMillis() to it }
    }

    private fun looksLikeKoreader(dir: File): Boolean = runCatching {
        dir.isDirectory && (File(dir, "settings.lua").isFile || File(dir, "history.lua").isFile ||
            File(dir, "settings/statistics.sqlite3").isFile || File(dir, "docsettings").isDirectory)
    }.getOrDefault(false)

    fun discover(ctx: Context): KoEnv {
        val notes = ArrayList<String>()
        val version = runCatching { com.github.gezimos.inkos.pocket.ReaderApps.koReaderVersion(ctx) }.getOrNull()
        if (!PocketAccess.hasAllFiles(ctx)) {
            notes += "All files access is off: KOReader data cannot be read or written."
            return empty(version, notes)
        }
        val candidates = ArrayList<File>()
        for (root in PocketAccess.roots()) {
            candidates += File(root, "koreader")
            candidates += File(root, ".koreader")
            candidates += File(root, "Android/data/org.koreader.launcher/files/koreader")
            candidates += File(root, "Android/data/org.koreader.launcher.fdroid/files/koreader")
        }
        var dir = candidates.firstOrNull { looksLikeKoreader(it) }
        if (dir == null) {
            // Bounded search one level down (e.g. /storage/xxxx/apps/koreader).
            loop@ for (root in PocketAccess.roots()) {
                val kids = runCatching { root.listFiles() }.getOrNull() ?: continue
                for (k in kids) {
                    if (!k.isDirectory || k.name.startsWith(".")) continue
                    val hit = File(k, "koreader")
                    if (looksLikeKoreader(hit)) { dir = hit; break@loop }
                }
            }
        }
        if (dir == null) {
            notes += "No KOReader data folder was found on storage."
            return empty(version, notes)
        }
        val settings = File(dir, "settings.lua").takeIf { it.isFile }
        var metaFolder = "doc"
        var hashEnabled = false
        var kosync: KoSyncAccount? = null
        if (settings != null) {
            try {
                val t = LuaTable.parse(settings.readText()) as? Map<*, *>
                (t?.get("document_metadata_folder") as? String)?.let { if (it in setOf("doc", "dir", "hash")) metaFolder = it }
                val ks = t?.get("kosync") as? Map<*, *>
                if (ks != null) kosync = KoSyncAccount(
                    server = ks["custom_server"] as? String,
                    username = ks["username"] as? String,
                    userkey = ks["userkey"] as? String,
                    checksumMethod = (ks["checksum_method"] as? Number)?.toInt()
                )
            } catch (t: Throwable) {
                notes += "settings.lua could not be parsed (${t.javaClass.simpleName}); using KOReader defaults."
            }
        } else notes += "settings.lua not found; using KOReader defaults (sidecars next to books)."
        val hashDir = File(dir, "hashdocsettings")
        hashEnabled = metaFolder == "hash" || (hashDir.isDirectory && (hashDir.list()?.isNotEmpty() == true))
        val stats = listOf(File(dir, "settings/statistics.sqlite3"), File(dir, "statistics.sqlite3")).firstOrNull { it.isFile }
        if (stats == null) notes += "statistics.sqlite3 not found: KOReader's Reading statistics plugin has not created it yet."
        val history = File(dir, "history.lua").takeIf { it.isFile }
        val writable = runCatching { dir.canWrite() }.getOrDefault(false)
        if (!writable) notes += "The KOReader folder is read-only for Pocket OS."
        return KoEnv(dir, settings, history, stats, File(dir, "docsettings"), hashDir, metaFolder, hashEnabled,
            writable, kosync, version, notes)
    }

    private fun empty(version: String?, notes: List<String>) =
        KoEnv(null, null, null, null, null, null, "doc", false, false, null, version, notes)
}

/**
 * KOReader's util.partialMD5: md5 over 1 KiB samples at offsets bit.lshift(1024, 2i), i = -1..10. Also the KOSync
 * document id. LuaJIT masks the shift count to 5 bits, so i = -1 is 1024 << 30, which wraps to 0 in 32-bit maths.
 */
object KoDigest {
    private val cache = HashMap<String, Pair<Long, String>>()

    fun partialMd5(file: File): String? {
        val key = file.absolutePath
        val stamp = file.lastModified() xor file.length()
        synchronized(cache) { cache[key]?.let { if (it.first == stamp) return it.second } }
        val md = MessageDigest.getInstance("MD5")
        try {
            FileInputStream(file).channel.use { ch ->
                val buf = java.nio.ByteBuffer.allocate(1024)
                for (i in -1..10) {
                    val off = if (i < 0) 0L else 1024L shl (2 * i)
                    if (off >= ch.size()) break
                    buf.clear()
                    ch.position(off)
                    var n = 0
                    while (buf.hasRemaining()) { val r = ch.read(buf); if (r <= 0) break; n += r }
                    if (n <= 0) break
                    md.update(buf.array(), 0, n)
                }
            }
        } catch (_: Throwable) { return null }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        synchronized(cache) { cache[key] = stamp to hex }
        return hex
    }

    fun md5Hex(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
