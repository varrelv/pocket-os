package com.github.gezimos.inkos.pocket.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

/** A book in the Pocket OS library index (Pocket OS-owned record; the EPUB itself is never changed). */
data class LibraryBook(
    val uri: String,
    val fileName: String,
    val relPath: String,
    val size: Long,
    val lastModified: Long,
    val title: String?,
    val author: String?,
    val series: String?,
    val coverFile: String?
) {
    /** Clean display title: embedded metadata first, then a tidied filename. Never invented. */
    val displayTitle: String
        get() = title ?: fileName.substringBeforeLast('.').replace('_', ' ').trim()
}

/** A recently opened book, from KOReader's history, optionally linked to a library record. */
data class RecentBook(val path: String, val openedAt: Long, val book: LibraryBook?) {
    val displayTitle: String
        get() = book?.displayTitle ?: path.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ')
    val author: String? get() = book?.author
}

enum class SourceState { NOT_CONNECTED, PERMISSION_REQUIRED, SCANNING, CONNECTED, NOT_FOUND }

data class HubStatus(
    val koreaderFolder: String? = null,
    val koreaderState: SourceState = SourceState.NOT_CONNECTED,
    val historyFile: String? = null,
    val bookFolders: List<String> = emptyList(),
    val booksState: SourceState = SourceState.NOT_CONNECTED,
    val bookCount: Int = 0,
    val lastScan: Long = 0,
    val message: String? = null,
    val fileAccess: Boolean = false
)

/**
 * Minimal Pocket OS Data Hub (sprint 2): one place that holds folder grants, discovers
 * KOReader's history and EPUB files, extracts metadata once, caches it, and exposes
 * recent books + library to every screen. Read-only towards KOReader and the books.
 */
object PocketStore {
    private const val PREFS = "pocketos_hub"
    private const val K_KOREADER = "koreader_tree"
    private const val K_BOOKS = "book_trees"
    private const val INDEX_FILE = "pocket_library_index.json"
    private const val RECENT_LIMIT = 7

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private val mutex = Mutex()
    private val gson = Gson()

    private val _library = MutableStateFlow<List<LibraryBook>>(emptyList())
    val library: StateFlow<List<LibraryBook>> = _library.asStateFlow()
    private val _recent = MutableStateFlow<List<RecentBook>>(emptyList())
    val recent: StateFlow<List<RecentBook>> = _recent.asStateFlow()
    private val _lastRead = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Library book uri → last time KOReader opened it (unix seconds), from history.lua. */
    val lastRead: StateFlow<Map<String, Long>> = _lastRead.asStateFlow()
    private val _status = MutableStateFlow(HubStatus())
    val status: StateFlow<HubStatus> = _status.asStateFlow()

    private var loaded = false
    private var historyStamp = -1L
    private var lastFileMode: Boolean? = null
    private var historyEntries: List<Pair<String, Long>> = emptyList()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun koreaderTree(ctx: Context): Uri? = prefs(ctx).getString(K_KOREADER, null)?.let(Uri::parse)
    fun bookTrees(ctx: Context): List<Uri> = prefs(ctx).getStringSet(K_BOOKS, emptySet())!!.sorted().map(Uri::parse)

    private fun persist(ctx: Context, uri: Uri) {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    fun setKoreaderFolder(ctx: Context, uri: Uri) {
        persist(ctx, uri)
        prefs(ctx).edit().putString(K_KOREADER, uri.toString()).apply()
        historyStamp = -1
        refresh(ctx, rescanLibrary = false)
    }

    fun addBookFolder(ctx: Context, uri: Uri) {
        persist(ctx, uri)
        val set = prefs(ctx).getStringSet(K_BOOKS, emptySet())!!.toMutableSet().apply { add(uri.toString()) }
        prefs(ctx).edit().putStringSet(K_BOOKS, set).apply()
        refresh(ctx, rescanLibrary = true)
    }

    fun removeBookFolder(ctx: Context, uri: Uri) {
        try { ctx.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        val set = prefs(ctx).getStringSet(K_BOOKS, emptySet())!!.toMutableSet().apply { remove(uri.toString()) }
        prefs(ctx).edit().putStringSet(K_BOOKS, set).apply()
        refresh(ctx, rescanLibrary = true)
    }

    /**
     * Cheap on resume: reloads the cached index once, re-reads history only if it changed.
     * Library rescans only when asked, when the index is empty, or when history names a book we don't know.
     */
    fun refresh(ctx: Context, rescanLibrary: Boolean = false) {
        val app = ctx.applicationContext
        scope.launch {
            mutex.withLock {
                try {
                    if (!loaded) { loadIndex(app); loaded = true }
                    val files = PocketAccess.hasAllFiles(app)
                    val modeChanged = lastFileMode != null && lastFileMode != files
                    val firstFileRun = files && lastFileMode != true && _library.value.none { it.uri.startsWith("file:") }
                    lastFileMode = files
                    _status.value = _status.value.copy(fileAccess = files)
                    val booksTrees = bookTrees(app)
                    val hasSource = files || booksTrees.isNotEmpty()
                    // Covers from before the E-Ink pipeline (grayscale .png) are re-extracted once as colour sources.
                    val oldCovers = _library.value.any { it.coverFile != null && !it.coverFile.endsWith(".src.jpg") }
                    val needScan = rescanLibrary || modeChanged || firstFileRun || oldCovers || (_library.value.isEmpty() && hasSource)
                    if (modeChanged) historyStamp = -1
                    if (needScan) scanLibrary(app, files, booksTrees)
                    readHistory(app, files)
                    val unknown = historyEntries.take(RECENT_LIMIT).any { (p, _) -> match(p) == null }
                    // The book being read now must be known (its cover drives the wallpaper): rescan sooner for it.
                    val topUnknown = historyEntries.firstOrNull()?.let { match(it.first) == null } == true
                    val since = System.currentTimeMillis() - _status.value.lastScan
                    if (!needScan && hasSource && ((unknown && since > 60_000) || (topUnknown && since > 10_000))) {
                        scanLibrary(app, files, booksTrees)
                    }
                    publishRecent()
                    // Pocket Reader → KOReader: write anything still queued (positions, statistics, KOSync).
                    try { com.github.gezimos.inkos.pocket.koreader.KoreaderSync.syncIfDue(app) } catch (_: Throwable) {}
                    try { com.github.gezimos.inkos.pocket.wallpaper.PocketWallpaper.sync(app) } catch (_: Throwable) {}
                    try { com.github.gezimos.inkos.pocket.wallpaper.PocketWatch.ensure(app, _status.value.historyFile) } catch (_: Throwable) {}
                } catch (t: Throwable) {
                    // Never take Home down: report the problem in Sources instead.
                    val st = _status.value
                    _status.value = st.copy(
                        message = "Could not read books: ${t.javaClass.simpleName} ${t.message ?: ""}".trim(),
                        booksState = if (st.booksState == SourceState.SCANNING) SourceState.CONNECTED else st.booksState
                    )
                }
            }
        }
    }

    // ---------- KOReader history ----------

    private fun readHistory(ctx: Context, files: Boolean) {
        if (files) {
            if (readHistoryFromFiles() || koreaderTree(ctx) == null) return
        }
        val tree = koreaderTree(ctx)
        if (tree == null) {
            historyEntries = emptyList()
            _status.value = _status.value.copy(koreaderFolder = null, koreaderState = SourceState.NOT_CONNECTED, historyFile = null)
            return
        }
        val name = SafScanner.displayName(tree)
        if (!SafScanner.hasPermission(ctx, tree)) {
            _status.value = _status.value.copy(koreaderFolder = name, koreaderState = SourceState.PERMISSION_REQUIRED)
            return
        }
        // Discover history.lua anywhere in the granted tree (no fixed path).
        val found = SafScanner.walk(ctx, tree, maxDepth = 3, maxFiles = 50) { it.name.equals("history.lua", true) }
            .minByOrNull { it.relPath.count { c -> c == '/' } }
        if (found == null) {
            historyEntries = emptyList()
            _status.value = _status.value.copy(koreaderFolder = name, koreaderState = SourceState.NOT_FOUND, historyFile = null,
                message = "No history.lua found in this folder.")
            return
        }
        if (found.lastModified != historyStamp || historyStamp <= 0) {
            val text = SafScanner.readText(ctx, found.uri)
            historyEntries = try { parseHistory(text ?: "") } catch (_: Exception) { emptyList() }
            historyStamp = found.lastModified
        }
        _status.value = _status.value.copy(koreaderFolder = name, koreaderState = SourceState.CONNECTED,
            historyFile = found.relPath, message = null)
    }

    /** Finds KOReader's history.lua directly on storage. Returns false if not found (caller may try SAF). */
    private fun readHistoryFromFiles(): Boolean {
        val candidates = ArrayList<File>()
        for (root in PocketAccess.roots()) {
            candidates += File(root, "koreader/history.lua")
            candidates += File(root, "koreader/settings/history.lua")
        }
        var found = candidates.firstOrNull { runCatching { it.isFile && it.canRead() }.getOrDefault(false) }
        if (found == null) {
            // Bounded search: any history.lua inside a folder whose path mentions koreader.
            for (root in PocketAccess.roots()) {
                val hit = FileScanner.walk(root, maxDepth = 4, maxFiles = 3) {
                    it.name.equals("history.lua", true) && it.absolutePath.contains("koreader", true)
                }.firstOrNull()
                if (hit != null) { found = File(hit.docId); break }
            }
        }
        val f = found ?: run {
            _status.value = _status.value.copy(koreaderFolder = "Searched all storage", koreaderState = SourceState.NOT_FOUND,
                historyFile = null, message = "KOReader history (history.lua) was not found.")
            historyEntries = emptyList()
            return false
        }
        val stamp = f.lastModified()
        if (stamp != historyStamp || historyStamp <= 0) {
            val text = try { if (f.length() <= 5L * 1024 * 1024) f.readText() else "" } catch (_: Throwable) { "" }
            historyEntries = parseHistory(text)
            historyStamp = stamp
        }
        _status.value = _status.value.copy(koreaderFolder = f.parentFile?.absolutePath ?: f.absolutePath,
            koreaderState = SourceState.CONNECTED, historyFile = f.absolutePath, message = null)
        return true
    }

    /** history.lua: a list of { file = "/path/book.epub", time = <unix seconds> } entries. */
    fun parseHistory(text: String): List<Pair<String, Long>> {
        val root = (try { LuaTable.parse(text) } catch (_: LuaParseException) { null }) as? Map<*, *> ?: return emptyList()
        return root.values.mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            val file = m["file"] as? String ?: return@mapNotNull null
            val time = (m["time"] as? Number)?.toLong() ?: 0L
            file to time
        }.sortedByDescending { it.second }.distinctBy { it.first }
    }

    // ---------- Library ----------

    private fun scanLibrary(ctx: Context, files: Boolean, trees: List<Uri>) {
        val roots = if (files) PocketAccess.roots() else emptyList()
        val folderNames = roots.map { if (it.absolutePath.contains("emulated")) "Internal storage (all files)" else "${it.name} (all files)" } +
            trees.map(SafScanner::displayName)
        _status.value = _status.value.copy(booksState = SourceState.SCANNING, bookFolders = folderNames)
        val old = _library.value.associateBy { it.uri }
        val found = ArrayList<LibraryBook>()
        var anyAccessible = roots.isNotEmpty()
        val entries = ArrayList<DocEntry>()
        for (r in roots) entries += FileScanner.walk(r, maxDepth = 7) { it.name.endsWith(".epub", true) }
        val unavailablePrefixes = ArrayList<String>()
        for (t in trees) {
            if (!SafScanner.hasPermission(ctx, t)) { unavailablePrefixes += t.toString(); continue }
            anyAccessible = true
            entries += SafScanner.walk(ctx, t, maxDepth = 6) { it.name.endsWith(".epub", true) }
        }
        if (!anyAccessible && old.isNotEmpty()) {
            // No source reachable right now: keep the cached library instead of emptying it.
            _status.value = _status.value.copy(booksState = SourceState.PERMISSION_REQUIRED)
            return
        }
        // Same book reachable twice (all-files + a picked folder): keep the first (direct file) copy.
        val unique = entries.distinctBy { it.uri }.distinctBy { it.name.lowercase() + "|" + it.size }
        run {
            for (e in unique) {
                val prev = old[e.uri]
                val pc = prev?.coverFile
                val prevCoverOk = pc == null || pc.endsWith(".src.jpg")
                if (prev != null && prev.size == e.size && prev.lastModified == e.lastModified && prevCoverOk) {
                    found += prev.copy(relPath = e.relPath, fileName = e.name)
                } else {
                    // Metadata extraction is best-effort: a single malformed EPUB must
                    // never abort the library scan. The filename remains a usable title fallback.
                    val info = try {
                        EpubMeta.read(ctx, e.uri, hash(e.uri))
                    } catch (_: Exception) {
                        EpubInfo(null, null, null, null)
                    } catch (_: OutOfMemoryError) {
                        EpubInfo(null, null, null, null)
                    }
                    found += LibraryBook(e.uri, e.name, e.relPath, e.size, e.lastModified,
                        info.title, info.author, info.series, info.coverFile)
                }
                // Publish progressively so a first scan shows books as they are found.
                if (found.size % 10 == 0) _library.value = found.sortedBy { it.displayTitle.lowercase() }
            }
        }
        // Keep cached books from a source that is temporarily unavailable.
        if (unavailablePrefixes.isNotEmpty()) {
            val have = found.mapTo(HashSet()) { it.uri }
            old.values.filter { b -> b.uri !in have && unavailablePrefixes.any { b.uri.startsWith(it) } }.forEach { found += it }
        }
        // Remove covers of books that disappeared.
        val keep = found.mapNotNull { it.coverFile }.toSet()
        old.values.mapNotNull { it.coverFile }.filter { it !in keep }.forEach { runCatching { File(it).delete() } }

        _library.value = found.sortedBy { it.displayTitle.lowercase() }
        _status.value = _status.value.copy(
            booksState = when {
                !files && trees.isEmpty() -> SourceState.NOT_CONNECTED
                !anyAccessible -> SourceState.PERMISSION_REQUIRED
                else -> SourceState.CONNECTED
            },
            bookCount = found.size,
            lastScan = System.currentTimeMillis()
        )
        saveIndex(ctx)
    }

    private fun match(path: String): LibraryBook? {
        val lib = _library.value
        val norm = path.replace('\\', '/')
        // Prefer the longest relative-path suffix match, then a unique file-name match.
        lib.filter { norm.endsWith("/" + it.relPath) || norm == it.relPath }.maxByOrNull { it.relPath.length }?.let { return it }
        val name = norm.substringAfterLast('/')
        val byName = lib.filter { it.fileName.equals(name, true) }
        return if (byName.size == 1) byName[0] else null
    }

    private fun publishRecent() {
        _recent.value = historyEntries.take(RECENT_LIMIT).map { (p, t) -> RecentBook(p, t, match(p)) }
        val lr = LinkedHashMap<String, Long>()
        for ((p, t) in historyEntries.take(500)) match(p)?.let { lr.putIfAbsent(it.uri, t) }
        _lastRead.value = lr
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private class IndexFile(val books: List<LibraryBook> = emptyList(), val lastScan: Long = 0)

    private fun loadIndex(ctx: Context) {
        try {
            val f = File(ctx.filesDir, INDEX_FILE)
            if (!f.exists()) return
            val idx = gson.fromJson(f.readText(), IndexFile::class.java) ?: return
            _library.value = idx.books.orEmpty()
            _status.value = _status.value.copy(bookCount = idx.books.orEmpty().size, lastScan = idx.lastScan,
                bookFolders = bookTrees(ctx).map(SafScanner::displayName),
                booksState = if (bookTrees(ctx).isEmpty()) SourceState.NOT_CONNECTED else SourceState.CONNECTED)
        } catch (_: Exception) {
        }
    }

    private fun saveIndex(ctx: Context) {
        try {
            File(ctx.filesDir, INDEX_FILE).writeText(gson.toJson(IndexFile(_library.value, _status.value.lastScan)))
        } catch (_: Exception) {
        }
    }
}
