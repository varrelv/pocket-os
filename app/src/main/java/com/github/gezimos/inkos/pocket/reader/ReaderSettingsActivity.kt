package com.github.gezimos.inkos.pocket.reader

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.gezimos.inkos.pocket.koreader.KoBackup
import com.github.gezimos.inkos.pocket.koreader.KoDiscovery
import com.github.gezimos.inkos.pocket.koreader.KoLog
import com.github.gezimos.inkos.pocket.koreader.KoSyncClient
import com.github.gezimos.inkos.pocket.koreader.KoreaderSync
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * Pocket Reader settings: Reader defaults, KOReader data (access, sync switches, conflicts, backup/restore,
 * diagnostics), KOSync account, dictionaries and statistics tracking. Opened from Pocket OS Settings.
 */
class ReaderSettingsActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private var sheet: ReaderUi.Sheet? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        KoLog.init(this)
        root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        setContentView(root)
        home()
    }

    override fun finish() { super.finish(); overridePendingTransition(0, 0) }

    private fun show(s: ReaderUi.Sheet) { sheet?.let { root.removeView(it.view) }; sheet = s; s.attach(root) }

    private fun when_(t: Long) = if (t <= 0) "never" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(t))

    private fun home() {
        val s = ReaderUi.Sheet(this, "Pocket Reader") { finish() }
        val b = s.body
        b.addView(ReaderUi.listItem(this, "Reader defaults", "Font, layout, reading aids, status bars and controls for all books", onClick = { readerDefaults() }))
        b.addView(ReaderUi.listItem(this, "KOReader data", "Access, two-way sync, conflicts, backup and diagnostics", onClick = { koreader() }))
        b.addView(ReaderUi.listItem(this, "KOReader Sync (KOSync)", "Progress sync with a KOSync server", onClick = { kosync() }))
        b.addView(ReaderUi.listItem(this, "Dictionaries", "Offline StarDict dictionaries", onClick = { dictionaries() }))
        b.addView(ReaderUi.listItem(this, "Clippings", "All highlights and notes", onClick = { startActivity(android.content.Intent(this, ClippingsActivity::class.java)) }))
        b.addView(ReaderUi.listItem(this, "Statistics", "Tracking and export", onClick = { statistics() }))
        b.addView(ReaderUi.listItem(this, "Reader guide", "How to turn pages, change text, highlight and sync", onClick = { guide() }))
        show(s)
    }

    private fun guide() {
        val s = ReaderUi.Sheet(this, "Reader guide") { home() }
        for ((h, t) in ReaderTour.GUIDE) {
            s.body.addView(ReaderUi.label(this, h))
            s.body.addView(ReaderUi.text(this, t, 15f).apply { setLineSpacing(0f, 1.25f) })
        }
        s.body.addView(ReaderUi.button(this, "Show the tap guide in the next book") {
            getSharedPreferences("pocket_reader", MODE_PRIVATE).edit().putBoolean("tour_done", false).apply()
            android.widget.Toast.makeText(this, "The tap guide will appear when you next open a book.", android.widget.Toast.LENGTH_SHORT).show()
        }.apply { layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = ReaderUi.dp(this@ReaderSettingsActivity, 12) } })
        show(s)
    }

    private fun readerDefaults() {
        var g = ReaderSettings.global(this)
        fun set(f: (ReaderSettings) -> ReaderSettings) { g = f(g); ReaderSettings.saveGlobal(this, g) }
        val s = ReaderUi.Sheet(this, "Reader defaults") { home() }
        val b = s.body
        b.addView(ReaderUi.text(this, "Books you set “This book” for keep their own layout. Change anything here or from the reader menu while reading.", 13f, color = ReaderUi.MUTED))
        b.addView(ReaderUi.stepper(this, "Font size", { "${g.fontSize}" }, { set { it.copy(fontSize = (it.fontSize - 1).coerceAtLeast(10)) } }, { set { it.copy(fontSize = (it.fontSize + 1).coerceAtMost(40)) } }))
        b.addView(ReaderUi.choice(this, "Font", listOf("book" to "Book", "serif" to "Serif", "sans-serif" to "Sans", "monospace" to "Mono"), { g.fontFamily }) { v -> set { it.copy(fontFamily = v) } })
        b.addView(ReaderUi.choice(this, "Alignment", listOf("book" to "Book", "left" to "Left", "justify" to "Justify"), { g.align }) { v -> set { it.copy(align = v) } })
        b.addView(ReaderUi.stepper(this, "Side margins", { "${g.margin}" }, { set { it.copy(margin = (it.margin - 2).coerceAtLeast(0)) } }, { set { it.copy(margin = (it.margin + 2).coerceAtMost(60)) } }))
        b.addView(ReaderUi.toggle(this, "Hyphenation", { g.hyphenate }) { v -> set { it.copy(hyphenate = v) } })
        b.addView(ReaderUi.toggle(this, "Focus Reading", { g.focus }) { v -> set { it.copy(focus = v) } })
        b.addView(ReaderUi.toggle(this, "Guide Dots", { g.guideDots }) { v -> set { it.copy(guideDots = v) } })
        b.addView(ReaderUi.choice(this, "Images", listOf("gray" to "Gray", "bw" to "B&W", "placeholder" to "Alt text", "hide" to "Hide"), { g.images }) { v -> set { it.copy(images = v) } })
        b.addView(ReaderUi.toggle(this, "Volume keys turn pages", { g.volumeKeys }) { v -> set { it.copy(volumeKeys = v) } })
        b.addView(ReaderUi.choice(this, "Full refresh", listOf("0" to "Never", "5" to "5 pages", "10" to "10", "20" to "20"), { g.fullRefreshEvery.toString() }) { v -> set { it.copy(fullRefreshEvery = v.toInt()) } })
        show(s)
    }

    private fun koreader() {
        val s = ReaderUi.Sheet(this, "KOReader data") { home() }
        val b = s.body
        val status = ReaderUi.text(this, "Checking…", 14f)
        b.addView(status)
        io.execute {
            val st = KoreaderSync.status(this)
            val e = KoDiscovery.env(this, force = true)
            val text = buildString {
                append(if (e.found) "Folder: ${e.dataDir}\n" else "KOReader data folder: not found\n")
                append("KOReader app: ${e.appVersion ?: "not installed"}\n")
                append("history.lua: ${if (e.historyFile != null) "found" else "not found"}\n")
                append("statistics.sqlite3: ${if (e.statsDb != null) "found" else "not found"}\n")
                append("Book data location: ${mapOf("doc" to "next to each book (.sdr)", "dir" to "koreader/docsettings", "hash" to "koreader/hashdocsettings")[e.metadataFolder]}\n")
                append("Access: ${if (e.found && e.writable) "read and write" else if (e.found) "read only" else "none"}\n\n")
                append("Last sync: ${when_(st.lastSync)}\nLast write to KOReader: ${when_(st.lastWrite)}\nLast import: ${when_(st.lastImport)}\n")
                append("Pending: ${st.pendingStats} page views, ${st.pendingProgress} positions, ${st.pendingKoSync} KOSync pushes\n")
                st.lastError?.let { append("Last problem: $it\n") }
                e.notes.forEach { append("• $it\n") }
            }
            main.post { status.text = text }
        }
        b.addView(ReaderUi.button(this, "Refresh KOReader data now") {
            status.text = "Syncing…"
            KoreaderSync.syncInBackground(this) { m -> main.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); koreader() } }
        }.top())
        b.addView(ReaderUi.label(this, "What to sync both ways"))
        for ((k, lbl) in listOf("progress" to "Reading position", "stats" to "Reading statistics", "annotations" to "Bookmarks and highlights", "history" to "Reading history")) {
            b.addView(ReaderUi.toggle(this, lbl, { KoreaderSync.enabled(this, k) }) { KoreaderSync.setEnabled(this, k, it) })
        }
        b.addView(ReaderUi.choice(this, "When both apps moved the position", listOf("newest" to "Newest wins", "koreader" to "KOReader", "pocket" to "Pocket"), { KoreaderSync.conflictPolicy(this) }) { KoreaderSync.setConflictPolicy(this, it) })
        b.addView(ReaderUi.label(this, "Backup"))
        b.addView(ReaderUi.text(this, "Before Pocket OS changes a KOReader file for the first time each day, a verified copy goes to Pocket OS/KOReader backups (newest ${KoBackup.KEEP} kept).", 13f, color = ReaderUi.MUTED))
        b.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Back up now") { io.execute { val m = KoBackup.backupNow(KoDiscovery.env(this, true)); main.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() } } },
            ReaderUi.button(this, "Restore…") { restore() }).top())
        b.addView(ReaderUi.label(this, "Diagnostics"))
        b.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Sync log") { log() },
            ReaderUi.button(this, "Clear log") { KoLog.clear(); Toast.makeText(this, "Log cleared.", Toast.LENGTH_SHORT).show() }))
        show(s)
    }

    private fun restore() {
        val snaps = KoBackup.list()
        val s = ReaderUi.Sheet(this, "Restore KOReader data") { koreader() }
        s.body.addView(ReaderUi.text(this, "Close KOReader completely before restoring. Your current files are saved first, so a restore can be undone.", 14f))
        if (snaps.isEmpty()) s.body.addView(ReaderUi.text(this, "No backups yet.", 15f).also { it.setPadding(0, 20, 0, 0) })
        for (snap in snaps) {
            s.body.addView(ReaderUi.listItem(this, snap.dir.name, snap.manifest.entries.joinToString(", ") { it.original.substringAfterLast('/') }, onClick = {
                AlertDialog.Builder(this).setTitle("Restore ${snap.dir.name}?")
                    .setMessage("${snap.manifest.entries.size} file(s) will be put back. Make sure KOReader is closed.")
                    .setPositiveButton("Restore") { _, _ -> io.execute { val m = KoBackup.restore(snap); main.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); koreader() } } }
                    .setNegativeButton("Cancel", null).show()
            }))
        }
        show(s)
    }

    private fun log() {
        val s = ReaderUi.Sheet(this, "Sync log") { koreader() }
        s.body.addView(ReaderUi.text(this, KoLog.text().lines().takeLast(250).reversed().joinToString("\n").ifBlank { "Empty." }, 12f))
        show(s)
    }

    private fun kosync() {
        val s = ReaderUi.Sheet(this, "KOReader Sync") { home() }
        val b = s.body
        val st = KoSyncClient.settings(this)
        b.addView(ReaderUi.text(this, "Optional. Local KOReader files are always synced first; KOSync adds sync with other devices through a KOSync server.", 13f, color = ReaderUi.MUTED))
        b.addView(ReaderUi.text(this, if (st.configured) "Signed in as ${st.username} on ${st.server}" else "Not signed in.", 15f, true).top())
        val server = EditText(this).apply { setText(st.server); hint = "Server" }
        val user = EditText(this).apply { setText(st.username); hint = "Username"; inputType = InputType.TYPE_CLASS_TEXT }
        val pass = EditText(this).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        b.addView(server); b.addView(user); b.addView(pass)
        fun run(task: () -> String?, ok: String) {
            io.execute { val err = try { task() } catch (t: Throwable) { t.message ?: "Network error" }; main.post { Toast.makeText(this, err ?: ok, Toast.LENGTH_LONG).show(); if (err == null) kosync() } }
        }
        b.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Sign in") {
                val sv = server.text.toString().ifBlank { KoSyncClient.DEFAULT_SERVER }; val u = user.text.toString().trim(); val key = com.github.gezimos.inkos.pocket.koreader.KoDigest.md5Hex(pass.text.toString())
                run({ KoSyncClient.authorize(sv, u, key) ?: null.also { KoSyncClient.save(this, sv, u, key) } }, "Signed in.")
            },
            ReaderUi.button(this, "Register") {
                val sv = server.text.toString().ifBlank { KoSyncClient.DEFAULT_SERVER }; val u = user.text.toString().trim(); val p = pass.text.toString()
                run({ KoSyncClient.register(sv, u, p) ?: null.also { KoSyncClient.save(this, sv, u, com.github.gezimos.inkos.pocket.koreader.KoDigest.md5Hex(p)) } }, "Account created and signed in.")
            }).top())
        val acc = KoDiscovery.env(this).kosync
        if (acc?.username != null && acc.userkey != null) b.addView(ReaderUi.button(this, "Use KOReader's account (${acc.username})") {
            KoSyncClient.importFromKoreader(this, acc); Toast.makeText(this, "Using KOReader's KOSync account.", Toast.LENGTH_SHORT).show(); kosync()
        }.top())
        b.addView(ReaderUi.toggle(this, "Sync automatically when opening and closing books", { KoSyncClient.settings(this).auto }) { KoSyncClient.save(this, null, null, null, auto = it) })
        b.addView(ReaderUi.choice(this, "Document matching", listOf("binary" to "File content", "filename" to "File name"), { if (KoSyncClient.settings(this).filenameDigest) "filename" else "binary" }) {
            KoSyncClient.save(this, null, null, null, filenameDigest = it == "filename") })
        if (st.configured) b.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Sync now") { KoreaderSync.syncInBackground(this) { m -> main.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() } } },
            ReaderUi.button(this, "Sign out") { KoSyncClient.logout(this); kosync() }).top())
        show(s)
    }

    private fun dictionaries() {
        val s = ReaderUi.Sheet(this, "Dictionaries") { home() }
        val list = Dictionaries.list(this, refresh = true)
        s.body.addView(ReaderUi.text(this, "Put StarDict dictionaries (.ifo, .idx, .dict or .dict.dz) in koreader/data/dict, Dictionaries or Pocket OS/Dictionaries. KOReader's own dictionaries are found automatically.", 13f, color = ReaderUi.MUTED))
        if (list.isEmpty()) s.body.addView(ReaderUi.text(this, "No dictionaries found.", 15f).top())
        for (d in list) s.body.addView(ReaderUi.toggle(this, "${d.name} (${d.wordCount} words)", { Dictionaries.enabled(this, d) }) { Dictionaries.setEnabled(this, d, it) })
        show(s)
    }

    private fun statistics() {
        val s = ReaderUi.Sheet(this, "Statistics") { home() }
        s.body.addView(ReaderUi.toggle(this, "Track reading time in Pocket Reader", { KoreaderSync.enabled(this, "tracking") }) { KoreaderSync.setEnabled(this, "tracking", it) })
        s.body.addView(ReaderUi.text(this, "Page views follow KOReader's rules (at least 5 s, at most 120 s per page) and are written into KOReader's own statistics, so Reading Insights and KOReader show the same time once.", 13f, color = ReaderUi.MUTED).top())
        s.body.addView(ReaderUi.button(this, "Export Pocket Reader sessions (CSV)") {
            io.execute {
                val msg = try {
                    val db = ReaderDb.get(this).readableDatabase
                    val dir = com.github.gezimos.inkos.pocket.data.PocketAccess.roots().first().let { java.io.File(it, "Pocket OS") }.apply { mkdirs() }
                    val f = java.io.File(dir, "pocket-reader-stats.csv")
                    db.rawQuery("SELECT md5,title,page,total_pages,start_time,duration,exported FROM page_stats ORDER BY start_time", null).use { c ->
                        f.bufferedWriter().use { w ->
                            w.write("md5,title,page,total_pages,start_time,duration_s,written_to_koreader\n")
                            while (c.moveToNext()) w.write("${c.getString(0)},\"${(c.getString(1) ?: "").replace("\"", "'")}\",${c.getInt(2)},${c.getInt(3)},${c.getLong(4)},${c.getLong(5)},${c.getInt(6)}\n")
                        }
                    }
                    "Saved to Pocket OS/${f.name}"
                } catch (t: Throwable) { "Export failed: ${t.message}" }
                main.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
            }
        }.top())
        show(s)
    }

    private fun View.top(): View = this.also {
        it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ReaderUi.dp(this@ReaderSettingsActivity, 8) }
    }

    @Suppress("unused") private fun unused(t: TextView) = t
}
