package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.github.gezimos.inkos.BuildConfig
import com.github.gezimos.inkos.pocket.data.PocketStore
import com.github.gezimos.inkos.pocket.db.ChecklistRepo
import com.github.gezimos.inkos.pocket.db.FocusSessions
import com.github.gezimos.inkos.pocket.db.NotesRepo
import com.github.gezimos.inkos.pocket.focus.FocusPhase
import com.github.gezimos.inkos.pocket.focus.FocusTimer
import com.github.gezimos.inkos.pocket.growth.GrowthCache
import com.github.gezimos.inkos.pocket.growth.GrowthKind
import com.github.gezimos.inkos.pocket.growth.GrowthNames
import com.github.gezimos.inkos.pocket.growth.GrowthRules
import com.github.gezimos.inkos.pocket.growth.GrowthState
import com.github.gezimos.inkos.pocket.growth.GrowthTheme
import com.github.gezimos.inkos.pocket.growth.drawGrowthScene
import com.github.gezimos.inkos.pocket.insights.InsightsState
import com.github.gezimos.inkos.pocket.insights.KoStats
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pocket Hub API v1. Read endpoints serve what the S4 already computed (growth comes from the same
 * engine and cache the S4 screens use; nothing is recalculated differently here). Writes are limited to
 * notes, checklist tasks, the shared growth-theme preference and uploads into allowlisted folders.
 */
class HubApi(private val ctx: Context) {
    private val app = ctx.applicationContext

    private fun json(o: Any, status: Int = 200) = HubResponse.text(status, "application/json; charset=utf-8", o.toString())
    private fun err(status: Int, msg: String) = json(JSONObject().put("error", msg), status)
    private fun body(r: HubRequest, max: Int = HubHttp.MAX_JSON_BODY): JSONObject = try {
        JSONObject(String(r.readBody(max), Charsets.UTF_8).ifBlank { "{}" })
    } catch (e: HubBadRequest) { throw e } catch (_: Exception) { throw HubBadRequest("Body must be JSON") }

    // ---------- public ----------

    fun public(r: HubRequest, method: String): HubResponse = when ("$method ${r.path}") {
        "GET /api/v1/health" -> json(JSONObject().put("ok", true).put("service", "pocket-hub").put("api", 1)
            .put("app", BuildConfig.VERSION_NAME).put("time", System.currentTimeMillis())
            .put("authenticated", HubAuth.check(r.bearer() ?: r.cookie(HubAuth.COOKIE)) != null)
            .put("device", "XTEINK S4").put("sessionDays", HubAuth.SESSION_TTL_MS / 86_400_000L))
        "POST /api/v1/pair" -> pair(r)
        else -> if (method == "GET" && !r.path.startsWith("/api/")) HubAssets.serve(app, r.path) else err(404, "Not found")
    }

    private fun pair(r: HubRequest): HubResponse {
        val b = body(r)
        val given = b.optString("code").ifBlank { b.optString("secret") }
        if (given.isBlank()) return err(400, "Enter the code shown on the S4.")
        val res = HubAuth.pair(app, given, b.optString("name", "Browser")) ?: return err(401, "Code not valid. Create a new code on the S4.")
        val (token, s) = res
        val maxAge = HubAuth.SESSION_TTL_MS / 1000
        return HubResponse.text(200, "application/json; charset=utf-8",
            JSONObject().put("token", token).put("session", sessionJson(s)).toString(),
            mapOf("Set-Cookie" to "${HubAuth.COOKIE}=$token; Path=/; Max-Age=$maxAge; HttpOnly; SameSite=Strict"))
    }

    private fun sessionJson(s: HubAuth.Session) = JSONObject().put("id", s.id).put("name", s.name)
        .put("created", s.created).put("expiresAt", s.expiresAt)

    // ---------- private ----------

    fun private(r: HubRequest, method: String, s: HubAuth.Session): HubResponse {
        val p = r.path.trimEnd('/')
        val seg = p.removePrefix("/api/v1/").split('/')
        if (!p.startsWith("/api/v1/")) return err(404, "Not found")
        val id = seg.getOrNull(1)
        return when {
            method == "GET" && p == "/api/v1/session" -> json(JSONObject().put("session", sessionJson(s)))
            method == "DELETE" && p == "/api/v1/session" -> {
                HubAuth.revoke(app, s.id)
                HubResponse.text(200, "application/json; charset=utf-8", "{\"ok\":true}",
                    mapOf("Set-Cookie" to "${HubAuth.COOKIE}=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict"))
            }
            method == "GET" && p == "/api/v1/device" -> json(device())
            method == "GET" && p == "/api/v1/overview" -> json(overview())
            method == "GET" && p == "/api/v1/activity" -> json(JSONObject().put("items", activity(60)))
            method == "GET" && p == "/api/v1/reading" -> json(reading())
            // Library + highlights (KOReader, read-only)
            method == "GET" && p == "/api/v1/library" -> json(library(r.query["refresh"] == "1"))
            method == "GET" && seg.size == 2 && seg[0] == "library" -> bookDetail(seg[1])
            method == "GET" && seg.size == 3 && seg[0] == "library" && seg[2] == "cover" -> cover(seg[1])
            method == "GET" && p == "/api/v1/highlights" -> json(highlights(r.query["refresh"] == "1"))
            method == "GET" && p == "/api/v1/hub-meta" -> json(HubMeta.load(app))
            method == "POST" && p == "/api/v1/hub-meta" -> json(HubMeta.replace(app, body(r, 2 * 1024 * 1024)))
            // Notes
            method == "GET" && p == "/api/v1/notes" -> json(notes(r))
            method == "POST" && p == "/api/v1/notes" -> createNote(r)
            method == "GET" && p == "/api/v1/notes/folders" -> json(folders())
            method == "POST" && p == "/api/v1/notes/folders" -> addFolder(r)
            method == "GET" && seg.size == 2 && seg[0] == "notes" -> note(seg[1])
            method == "POST" && seg.size == 2 && seg[0] == "notes" -> updateNote(r, seg[1])
            method == "DELETE" && seg.size == 2 && seg[0] == "notes" -> deleteNote(seg[1])
            // Checklists
            method == "GET" && p == "/api/v1/checklists" -> json(checklists())
            method == "POST" && p == "/api/v1/checklists" -> addList(r)
            method == "POST" && seg.size == 3 && seg[0] == "checklists" && seg[1] == "tasks" -> updateTask(r, seg[2])
            method == "DELETE" && seg.size == 3 && seg[0] == "checklists" && seg[1] == "tasks" -> deleteTask(seg[2])
            method == "POST" && seg.size == 3 && seg[0] == "checklists" && seg[2] == "tasks" -> addTask(r, seg[1])
            method == "POST" && seg.size == 3 && seg[0] == "checklists" && seg[2] == "clear-done" -> clearDone(seg[1])
            method == "POST" && seg.size == 2 && seg[0] == "checklists" -> renameList(r, seg[1])
            method == "DELETE" && seg.size == 2 && seg[0] == "checklists" -> deleteList(seg[1])
            // Focus
            method == "GET" && p == "/api/v1/focus" -> json(focus())
            method == "POST" && seg.size == 2 && seg[0] == "focus" -> focusAction(r, seg[1])
            // Growth (S4 is authoritative)
            method == "GET" && p == "/api/v1/gamification" -> json(gamification())
            method == "GET" && p == "/api/v1/gamification/themes" -> json(themes())
            // Themes are changed only in Pocket OS Settings on the S4; the web companion shows the current theme read-only.
            method == "GET" && p == "/api/v1/gamification/milestones" -> json(milestones())
            method == "GET" && p == "/api/v1/gamification/scene.png" -> scene(r)
            // Growth world (canonical state built on the S4) and Weekly Recaps
            method == "GET" && p == "/api/v1/world" -> json(world())
            method == "GET" && p == "/api/v1/world/manifest" -> worldFile("manifest.json")
            method == "GET" && p == "/api/v1/world/asset" -> worldFile(r.query["p"] ?: "")
            method == "GET" && p == "/api/v1/recaps" -> json(recaps())
            method == "GET" && seg.size == 2 && seg[0] == "recaps" -> recap(seg[1])
            // Files
            method == "GET" && p == "/api/v1/files" -> files(r)
            method == "GET" && p == "/api/v1/files/recent" -> json(recentFiles(r.query["q"]))
            method == "GET" && p == "/api/v1/files/download" -> download(r, inline = false)
            method == "GET" && p == "/api/v1/files/raw" -> download(r, inline = true)
            method == "GET" && p == "/api/v1/files/meta" -> fileMeta(r)
            method == "POST" && p == "/api/v1/files/upload" -> upload(r)
            method == "POST" && p == "/api/v1/files/delete" -> deleteFile(r)
            method == "POST" && p == "/api/v1/files/rename" -> renameFile(r)
            method == "GET" && p == "/api/v1/sync/status" -> json(syncStatus())
            else -> { @Suppress("UNUSED_VARIABLE") val unused = id; err(404, "Not found") }
        }
    }

    // ---------- device ----------

    private fun device(): JSONObject {
        val bat = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.let { val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100); if (l >= 0) l * 100 / sc else null }
        val charging = bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)?.let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL }
        val st = try { StatFs(HubFiles.storageBase().path) } catch (_: Exception) { null }
        val hub = PocketHub.state.value
        return JSONObject().put("name", "XTEINK S4").put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
            .put("android", Build.VERSION.RELEASE).put("app", BuildConfig.VERSION_NAME)
            .put("battery", level ?: JSONObject.NULL).put("charging", charging ?: JSONObject.NULL)
            .put("storageFree", st?.availableBytes ?: JSONObject.NULL).put("storageTotal", st?.totalBytes ?: JSONObject.NULL)
            .put("address", hub.address ?: JSONObject.NULL).put("serverStartedAt", hub.startedAt)
    }

    // ---------- reading ----------

    @Volatile private var insights: Pair<Long, InsightsState>? = null

    private fun insightsState(): InsightsState {
        val c = insights
        if (c != null && System.currentTimeMillis() - c.first < 2 * 60_000L) return c.second
        return KoStats.load(app).also { insights = System.currentTimeMillis() to it }
    }

    private fun reading(): JSONObject {
        val o = JSONObject()
        val recent = JSONArray()
        PocketStore.recent.value.take(10).forEach { b ->
            recent.put(JSONObject().put("title", b.displayTitle).put("author", b.author ?: JSONObject.NULL)
                .put("openedAt", b.openedAt).put("file", File(b.path).name))
        }
        o.put("recent", recent).put("libraryCount", PocketStore.library.value.size)
        when (val st = insightsState()) {
            is InsightsState.Ready -> {
                val d = st.data
                val today = LocalDate.now()
                val t = d.days[today]
                o.put("source", "koreader").put("today", JSONObject().put("seconds", t?.seconds ?: 0).put("pages", t?.pages ?: 0).put("sessions", t?.sessions ?: 0))
                o.put("totalSeconds", d.totalSeconds).put("pages", d.uniquePages).put("currentStreak", d.currentStreak).put("longestStreak", d.longestStreak)
                val days = JSONArray()
                for (i in 13 downTo 0) {
                    val day = today.minusDays(i.toLong()); val ds = d.days[day]
                    days.put(JSONObject().put("date", day.toString()).put("seconds", ds?.seconds ?: 0).put("pages", ds?.pages ?: 0))
                }
                o.put("days", days)
                val books = JSONArray()
                d.books.sortedByDescending { it.lastActivity }.take(20).forEach { b ->
                    books.put(JSONObject().put("title", b.title).put("author", b.authors ?: JSONObject.NULL).put("seconds", b.seconds)
                        .put("pagesRead", b.pagesRead).put("totalPages", b.totalPages ?: JSONObject.NULL).put("lastActivity", b.lastActivity * 1000))
                }
                o.put("books", books).put("loadedAt", d.loadedAt)
            }
            is InsightsState.NoAccess -> o.put("source", JSONObject.NULL).put("unavailable", st.why)
            is InsightsState.NotFound -> o.put("source", JSONObject.NULL).put("unavailable", st.why)
            is InsightsState.Error -> o.put("source", JSONObject.NULL).put("unavailable", st.why)
            else -> o.put("source", JSONObject.NULL)
        }
        return o
    }

    // ---------- library & highlights (KOReader, read-only) ----------

    private fun bookJson(b: HubBook, full: Boolean): JSONObject {
        val o = JSONObject().put("id", b.id).put("title", b.title).put("author", b.author ?: JSONObject.NULL)
            .put("series", b.series ?: JSONObject.NULL).put("format", b.format).put("onDevice", b.exists).put("size", b.size)
            .put("added", b.added).put("lastRead", b.lastRead).put("status", b.status)
            .put("percent", b.percent ?: JSONObject.NULL).put("pages", b.pages ?: JSONObject.NULL)
            .put("currentPage", if (b.percent != null && b.pages != null) Math.round(b.percent * b.pages).toInt().coerceAtLeast(1) else JSONObject.NULL)
            .put("readSeconds", b.readSeconds ?: JSONObject.NULL).put("pagesRead", b.pagesRead ?: JSONObject.NULL)
            .put("highlights", b.highlights.size).put("bookmarks", b.bookmarks.size)
            .put("cover", "/api/v1/library/${b.id}/cover")
            .put("file", if (b.exists) fileRef(File(b.path)) ?: JSONObject.NULL else JSONObject.NULL)
        if (full) {
            o.put("sidecar", b.sidecar != null)
            val a = JSONArray(); b.annotations.forEach { a.put(annJson(it, null)) }
            o.put("annotations", a)
        }
        return o
    }

    /** Where a book file sits inside an allowlisted root, so the web can offer a download. */
    private fun fileRef(f: File): JSONObject? {
        val base = HubFiles.storageBase()
        for (n in HubFiles.ROOT_NAMES) {
            val root = File(base, n)
            val rc = runCatching { root.canonicalPath }.getOrNull() ?: continue
            val fc = runCatching { f.canonicalPath }.getOrNull() ?: continue
            if (fc.startsWith("$rc/")) return JSONObject().put("dir", n).put("path", fc.removePrefix("$rc/"))
        }
        return null
    }

    private fun annJson(a: HubAnnotation, b: HubBook?): JSONObject {
        val o = JSONObject().put("id", a.id).put("bookId", a.bookId).put("kind", a.kind).put("text", a.text)
            .put("note", a.note ?: JSONObject.NULL).put("chapter", a.chapter ?: JSONObject.NULL).put("page", a.page ?: JSONObject.NULL)
            .put("datetime", a.datetime ?: JSONObject.NULL).put("style", a.drawer ?: JSONObject.NULL).put("color", a.color ?: JSONObject.NULL)
        if (b != null) o.put("title", b.title).put("author", b.author ?: JSONObject.NULL)
        return o
    }

    private fun library(refresh: Boolean): JSONObject {
        if (refresh) { HubLibrary.invalidate(); PocketStore.refresh(app, rescanLibrary = true) }
        val books = HubLibrary.books(app, refresh)
        val a = JSONArray(); books.forEach { a.put(bookJson(it, false)) }
        return JSONObject().put("books", a).put("lastSync", HubLibrary.lastSync).put("error", HubLibrary.lastError ?: JSONObject.NULL)
            .put("koreader", HubLibrary.koreaderDir() != null)
    }

    private fun bookDetail(id: String): HubResponse {
        val b = HubLibrary.book(app, id) ?: return err(404, "Book not found")
        return json(bookJson(b, true))
    }

    private fun cover(id: String): HubResponse {
        val b = HubLibrary.book(app, id) ?: return err(404, "Book not found")
        val f = HubCovers.cover(app, b) ?: return err(404, "No cover")
        val type = if (f.name.endsWith(".png", true)) "image/png" else "image/jpeg"
        return HubResponse(200, type, file = f, headers = mapOf("Cache-Control" to "private, max-age=86400"))
    }

    private fun highlights(refresh: Boolean): JSONObject {
        val books = HubLibrary.books(app, refresh)
        val a = JSONArray()
        books.forEach { b -> b.annotations.forEach { a.put(annJson(it, b)) } }
        return JSONObject().put("items", a).put("lastSync", HubLibrary.lastSync).put("koreader", HubLibrary.koreaderDir() != null)
            .put("error", HubLibrary.lastError ?: JSONObject.NULL)
    }

    // ---------- overview & activity ----------

    private fun overview(): JSONObject {
        val o = JSONObject()
        val r = reading()
        o.put("readingToday", r.optJSONObject("today") ?: JSONObject.NULL)
        val f = focus()
        o.put("focusToday", f.optJSONObject("today")).put("timer", f.optJSONObject("timer"))
        val books = HubLibrary.books(app)
        books.firstOrNull { it.lastRead > 0 }?.let { o.put("continue", bookJson(it, false)) }
        val recentHl = books.flatMap { b -> b.highlights.map { it to b } }.sortedByDescending { it.first.datetime ?: "" }.take(6)
        val hl = JSONArray(); recentHl.forEach { (a, b) -> hl.put(annJson(a, b)) }
        o.put("highlights", hl)
        o.put("growth", gamification())
        o.put("activity", activity(12))
        o.put("counts", JSONObject().put("books", books.size).put("highlights", books.sumOf { it.highlights.size })
            .put("notes", NotesRepo.count(app)).put("openTasks", ChecklistRepo.openCount(app)))
        return o
    }

    private val dtFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private fun koTime(s: String?): Long = try {
        java.time.LocalDateTime.parse(s, dtFmt).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (_: Exception) { 0L }

    /** A light activity feed built only from records that carry real timestamps. */
    private fun activity(limit: Int): JSONArray {
        data class Item(val at: Long, val kind: String, val title: String, val detail: String?, val ref: String?)
        val items = ArrayList<Item>()
        val since = System.currentTimeMillis() - 30L * 86_400_000L
        val books = HubLibrary.books(app)
        books.filter { it.lastRead > since }.forEach { items += Item(it.lastRead, "reading", it.title, it.author, it.id) }
        books.forEach { b -> b.highlights.forEach { a -> val t = koTime(a.datetime); if (t > since) items += Item(t, "highlight", b.title, a.text.take(140), a.id) } }
        NotesRepo.notes(app).filter { it.modified > since }.take(30).forEach { items += Item(it.modified, "note", it.displayTitle, null, it.id.toString()) }
        FocusSessions.all(app, FocusPhase.FOCUS.key).filter { it.completed && it.ended > since }.take(30)
            .forEach { items += Item(it.ended, "focus", "${it.actualS / 60} min focus", it.intention, null) }
        val zone = ZoneId.systemDefault()
        listOfNotNull(GrowthCache.snapshot.value.reading, GrowthCache.snapshot.value.focus).forEach { g ->
            g.milestones.forEach { m -> m.achievedOn?.let { d -> val t = d.atStartOfDay(zone).toInstant().toEpochMilli(); if (t > since) items += Item(t + 12 * 3600_000L, "milestone", m.title, g.kind.name.lowercase(), null) } }
        }
        for (n in listOf("Books", "Download")) {
            HubFiles.root(n)?.listFiles()?.filter { it.isFile && !it.name.startsWith(".") && it.lastModified() > since }?.take(20)
                ?.forEach { items += Item(it.lastModified(), "file", it.name, n, null) }
        }
        val a = JSONArray()
        items.sortedByDescending { it.at }.take(limit).forEach {
            a.put(JSONObject().put("at", it.at).put("kind", it.kind).put("title", it.title).put("detail", it.detail ?: JSONObject.NULL).put("ref", it.ref ?: JSONObject.NULL))
        }
        return a
    }

    // ---------- notes ----------

    private fun noteJson(n: com.github.gezimos.inkos.pocket.db.Note, full: Boolean) = JSONObject().put("id", n.id).put("title", n.displayTitle)
        .put("rawTitle", n.title).put("preview", n.preview).put("tags", JSONArray(n.tags)).put("pinned", n.pinned)
        .put("folderId", n.folderId ?: JSONObject.NULL).put("created", n.created).put("modified", n.modified)
        .apply { if (full) put("body", n.body) }

    private fun notes(r: HubRequest): JSONObject {
        val a = JSONArray()
        val folder = r.query["folder"]?.toLongOrNull()
        NotesRepo.notes(app, folder, r.query["tag"]?.takeIf { it.isNotBlank() }, r.query["q"] ?: "").take(500).forEach { a.put(noteJson(it, false)) }
        return JSONObject().put("notes", a).put("tags", JSONArray(NotesRepo.allTags(app))).put("folders", folders().getJSONArray("folders"))
    }

    private fun folders(): JSONObject {
        val a = JSONArray()
        NotesRepo.folders(app).forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("count", it.count)) }
        return JSONObject().put("folders", a)
    }

    private fun addFolder(r: HubRequest): HubResponse {
        val name = body(r).optString("name").trim().take(60)
        if (name.isBlank()) return err(422, "Folder name is empty.")
        return json(JSONObject().put("id", NotesRepo.addFolder(app, name)), 201)
    }

    private fun note(id: String): HubResponse {
        val n = id.toLongOrNull()?.let { NotesRepo.note(app, it) } ?: return err(404, "Note not found")
        return json(noteJson(n, true))
    }

    private fun createNote(r: HubRequest): HubResponse {
        val b = body(r)
        val text = b.optString("body").take(100_000)
        val title = b.optString("title").take(200)
        if (text.isBlank() && title.isBlank()) return err(422, "A note needs a title or text.")
        val folder = if (b.has("folderId") && !b.isNull("folderId")) b.optLong("folderId") else null
        val id = NotesRepo.create(app, folder, false, text)
        NotesRepo.save(app, id, title, text)
        return json(JSONObject().put("id", id), 201)
    }

    private fun updateNote(r: HubRequest, idS: String): HubResponse {
        val id = idS.toLongOrNull() ?: return err(404, "Note not found")
        val n = NotesRepo.note(app, id) ?: return err(404, "Note not found")
        val b = body(r)
        if (b.has("title") || b.has("body")) NotesRepo.save(app, id, b.optString("title", n.title).take(200), b.optString("body", n.body).take(100_000))
        if (b.has("pinned")) NotesRepo.setPinned(app, id, b.getBoolean("pinned"))
        if (b.has("folderId")) NotesRepo.moveToFolder(app, id, if (b.isNull("folderId")) null else b.getLong("folderId"))
        return json(noteJson(NotesRepo.note(app, id)!!, true))
    }

    private fun deleteNote(idS: String): HubResponse {
        val id = idS.toLongOrNull() ?: return err(404, "Note not found")
        NotesRepo.note(app, id) ?: return err(404, "Note not found")
        NotesRepo.delete(app, id)
        return json(JSONObject().put("ok", true))
    }

    // ---------- checklists ----------

    private fun checklists(): JSONObject {
        val a = JSONArray()
        ChecklistRepo.lists(app).forEach { l ->
            val tasks = JSONArray()
            ChecklistRepo.tasks(app, l.id).forEach { t -> tasks.put(JSONObject().put("id", t.id).put("text", t.text).put("done", t.done).put("position", t.position)) }
            a.put(JSONObject().put("id", l.id).put("name", l.name).put("open", l.open).put("total", l.total).put("tasks", tasks))
        }
        return JSONObject().put("lists", a)
    }

    private fun listId(s: String): Long? = s.toLongOrNull()?.takeIf { id -> ChecklistRepo.lists(app).any { it.id == id } }

    private fun addList(r: HubRequest): HubResponse {
        val name = body(r).optString("name").trim().take(60)
        if (name.isBlank()) return err(422, "List name is empty.")
        return json(JSONObject().put("id", ChecklistRepo.addList(app, name)), 201)
    }

    private fun renameList(r: HubRequest, s: String): HubResponse {
        val id = listId(s) ?: return err(404, "List not found")
        val name = body(r).optString("name").trim().take(60)
        if (name.isBlank()) return err(422, "List name is empty.")
        ChecklistRepo.renameList(app, id, name)
        return json(JSONObject().put("ok", true))
    }

    private fun deleteList(s: String): HubResponse {
        val id = listId(s) ?: return err(404, "List not found")
        if (!ChecklistRepo.deleteList(app, id)) return err(409, "Pocket OS keeps at least one list.")
        return json(JSONObject().put("ok", true))
    }

    private fun addTask(r: HubRequest, list: String): HubResponse {
        val id = listId(list) ?: return err(404, "List not found")
        val text = body(r).optString("text").trim().take(500)
        if (text.isBlank()) return err(422, "Task text is empty.")
        ChecklistRepo.addTask(app, id, text)
        return json(JSONObject().put("ok", true), 201)
    }

    private fun updateTask(r: HubRequest, task: String): HubResponse {
        val id = task.toLongOrNull() ?: return err(404, "Task not found")
        val b = body(r)
        if (b.has("done")) ChecklistRepo.setDone(app, id, b.getBoolean("done"))
        if (b.has("text")) { val t = b.optString("text").trim().take(500); if (t.isBlank()) return err(422, "Task text is empty."); ChecklistRepo.updateTask(app, id, t) }
        if (b.has("move")) ChecklistRepo.moveTask(app, id, b.getInt("move").coerceIn(-1, 1))
        if (b.has("listId")) { val l = listId(b.optString("listId")) ?: return err(404, "List not found"); ChecklistRepo.moveTaskToList(app, id, l) }
        return json(JSONObject().put("ok", true))
    }

    private fun deleteTask(task: String): HubResponse {
        val id = task.toLongOrNull() ?: return err(404, "Task not found")
        ChecklistRepo.deleteTask(app, id)
        return json(JSONObject().put("ok", true))
    }

    private fun clearDone(list: String): HubResponse {
        val id = listId(list) ?: return err(404, "List not found")
        ChecklistRepo.clearDone(app, id)
        return json(JSONObject().put("ok", true))
    }

    // ---------- focus ----------

    private fun focus(): JSONObject {
        FocusTimer.load(app)
        val s = FocusTimer.state.value
        val zone = ZoneId.systemDefault(); val today = LocalDate.now()
        val all = FocusSessions.all(app, FocusPhase.FOCUS.key)
        val done = all.filter { it.completed }
        val todayDone = done.filter { Instant.ofEpochMilli(it.started).atZone(zone).toLocalDate() == today }
        val recent = JSONArray()
        all.take(20).forEach { f ->
            recent.put(JSONObject().put("started", f.started).put("minutes", f.actualS / 60).put("planned", f.plannedS / 60)
                .put("completed", f.completed).put("intention", f.intention ?: JSONObject.NULL))
        }
        return JSONObject()
            .put("timer", JSONObject().put("phase", s.phase.key).put("running", s.running).put("paused", s.paused)
                .put("remainingMs", s.remaining()).put("endAt", if (s.running) s.endAt else JSONObject.NULL).put("intention", s.intention))
            .put("today", JSONObject().put("sessions", todayDone.size).put("minutes", todayDone.sumOf { it.actualS } / 60))
            .put("totalSessions", done.size).put("totalMinutes", done.sumOf { it.actualS } / 60)
            .put("recent", recent)
            .put("durations", JSONObject().put("focus", FocusTimer.minutes(app, FocusPhase.FOCUS)).put("short", FocusTimer.minutes(app, FocusPhase.SHORT_BREAK))
                .put("long", FocusTimer.minutes(app, FocusPhase.LONG_BREAK)))
            .put("completedAt", if (s.completedAt != 0L) s.completedAt else JSONObject.NULL)
    }

    /** Timer control through the same FocusTimer the S4 uses (alarms, history and growth rules unchanged). */
    private fun focusAction(r: HubRequest, action: String): HubResponse {
        FocusTimer.load(app)
        val b = body(r)
        when (action) {
            "start" -> { if (b.has("phase")) FocusPhase.entries.firstOrNull { it.key == b.optString("phase") }?.let { FocusTimer.selectPhase(app, it) }; FocusTimer.start(app) }
            "pause" -> FocusTimer.pause(app)
            "resume" -> FocusTimer.resume(app)
            "reset" -> FocusTimer.end(app)
            "dismiss" -> FocusTimer.dismissCompletion(app)
            "phase" -> FocusPhase.entries.firstOrNull { it.key == b.optString("phase") }?.let { FocusTimer.selectPhase(app, it) } ?: return err(422, "Unknown phase.")
            "intention" -> FocusTimer.setIntention(app, b.optString("text").take(80))
            else -> return err(404, "Not found")
        }
        return json(focus())
    }

    // ---------- gamification (S4 is authoritative) ----------

    private fun growthJson(g: GrowthState?, theme: GrowthTheme, kind: GrowthKind): Any {
        if (g == null) return JSONObject.NULL
        val last = GrowthRules.STAGE_POINTS.size - 1
        val weekly = JSONArray()
        g.weeklyPoints.forEach { (d, pts) -> weekly.put(JSONObject().put("weekStart", d.toString()).put("points", pts)) }
        return JSONObject().put("kind", kind.name.lowercase()).put("world", GrowthNames.world(theme, kind))
            .put("points", g.points).put("stage", g.stage).put("stageName", GrowthNames.stage(theme, g.stage))
            .put("nextStageName", if (g.stage < last) GrowthNames.stage(theme, g.stage + 1) else JSONObject.NULL)
            .put("stageProgress", g.stageProgress.toDouble()).put("pointsToNext", g.pointsToNext)
            .put("totalMinutes", g.totalMinutes).put("totalSessions", g.totalSessions).put("activeDays", g.activeDays)
            .put("activeLast7", g.activeLast7).put("activeLast28", g.activeLast28).put("steadyWeeks", g.steadyWeeks)
            .put("milestonesUnlocked", g.unlocked).put("milestonesTotal", g.milestones.size)
            .put("nextMilestone", g.nextMilestone?.title ?: JSONObject.NULL).put("weekly", weekly)
    }

    private fun gamification(): JSONObject {
        val theme = GrowthTheme.selected(app)
        val reading = GrowthCache.reading(app)
        val focus = GrowthCache.focus(app)
        val snap = GrowthCache.snapshot.value
        return JSONObject().put("theme", theme.id).put("authority", "s4")
            .put("stages", JSONArray(GrowthRules.STAGE_POINTS.toList()))
            .put("reading", growthJson(reading, theme, GrowthKind.READING))
            .put("focus", growthJson(focus, theme, GrowthKind.FOCUS))
            .put("computedAt", JSONObject().put("reading", snap.readingAt).put("focus", snap.focusAt))
    }

    private fun themes(): JSONObject {
        val sel = GrowthTheme.selected(app)
        val a = JSONArray()
        GrowthTheme.entries.forEach { t -> a.put(JSONObject().put("id", t.id).put("label", t.label).put("description", t.description).put("selected", t == sel)) }
        return JSONObject().put("themes", a)
    }

    private fun setTheme(r: HubRequest): HubResponse {
        val id = body(r).optString("id")
        val t = GrowthTheme.entries.firstOrNull { it.id == id } ?: return err(422, "Unknown theme.")
        GrowthTheme.select(app, t) // the same preference the S4 Settings screen writes; progress is untouched
        return json(themes())
    }

    private fun milestones(): JSONObject {
        fun arr(g: GrowthState?): JSONArray {
            val a = JSONArray()
            g?.milestones?.forEach { m -> a.put(JSONObject().put("id", m.id).put("title", m.title).put("achievedOn", m.achievedOn?.toString() ?: JSONObject.NULL)) }
            return a
        }
        return JSONObject().put("reading", arr(GrowthCache.reading(app))).put("focus", arr(GrowthCache.focus(app)))
    }

    // ---------- growth world & weekly recaps ----------

    private fun world(): JSONObject {
        val live = com.github.gezimos.inkos.pocket.growth.WorldStore.refresh(app)
        val o = com.github.gezimos.inkos.pocket.growth.WorldStore.liveJson(live)
            .put("sprites", com.github.gezimos.inkos.pocket.growth.WorldRenderer.available(app))
            .put("seasons", com.github.gezimos.inkos.pocket.growth.WorldStore.seasonsOn(app))
        val last = com.github.gezimos.inkos.pocket.growth.RecapWeeks.lastComplete(LocalDate.now())
        o.put("lastWeek", last.toString())
        return o
    }

    private val WORLD_PATH = Regex("^(manifest\\.json|color/[a-z]+(/[a-z])?/[A-Za-z0-9_.-]+\\.png)$")

    /** Licensed sprites are only served to paired browsers (never public), colour set only. */
    private fun worldFile(rel: String): HubResponse {
        if (!WORLD_PATH.matches(rel) || rel.contains("..")) return err(404, "Not found")
        val bytes = try { app.assets.open("world/$rel").use { it.readBytes() } } catch (_: Exception) { return err(404, "Not found") }
        return HubResponse(200, if (rel.endsWith(".json")) "application/json; charset=utf-8" else "image/png", bytes,
            headers = mapOf("Cache-Control" to "private, max-age=86400"))
    }

    private fun recaps(): JSONObject {
        runCatching { com.github.gezimos.inkos.pocket.growth.RecapStore.ensure(app) }
        val a = JSONArray()
        com.github.gezimos.inkos.pocket.growth.RecapStore.list(app).forEach { r ->
            a.put(JSONObject().put("week", r.optString("week")).put("weekEnd", r.optString("weekEnd"))
                .put("reading", r.opt("reading") ?: JSONObject.NULL).put("growth", r.optJSONObject("growth")?.let { g ->
                    JSONObject().put("weekPoints", g.optInt("weekPoints")).put("stageName", g.optString("stageName")).put("theme", g.optString("theme")) } ?: JSONObject.NULL)
                .put("books", r.optJSONArray("books")?.length() ?: 0).put("partialFrom", r.optString("partialFrom").ifBlank { null } ?: JSONObject.NULL))
        }
        val today = LocalDate.now()
        return JSONObject().put("recaps", a).put("lastComplete", com.github.gezimos.inkos.pocket.growth.RecapWeeks.lastComplete(today).toString())
            .put("currentWeek", com.github.gezimos.inkos.pocket.growth.RecapWeeks.weekStart(today).toString())
    }

    private fun recap(week: String): HubResponse {
        val d = runCatching { LocalDate.parse(week) }.getOrNull() ?: return err(404, "Not found")
        val r = com.github.gezimos.inkos.pocket.growth.RecapStore.forWeek(app, d)
            ?: return err(409, "This week isn't over yet. Its recap is prepared after Sunday.")
        return json(r)
    }

    /** The S4's own scene art as PNG, so the web shows exactly the device's world. */
    private fun scene(r: HubRequest): HubResponse {
        val kind = if (r.query["kind"] == "focus") GrowthKind.FOCUS else GrowthKind.READING
        val g = (if (kind == GrowthKind.FOCUS) GrowthCache.focus(app) else GrowthCache.reading(app)) ?: return err(404, "No growth data yet.")
        val w = (r.query["w"]?.toIntOrNull() ?: 480).coerceIn(120, 960)
        val h = w * 9 / 16
        val paper = when (r.query["bg"]) { "yellow" -> Color(0xFFEDB953); "transparent" -> Color.Transparent; else -> Color.White }
        val theme = GrowthTheme.entries.firstOrNull { it.id == r.query["theme"] } ?: GrowthTheme.selected(app)
        if (com.github.gezimos.inkos.pocket.growth.WorldRenderer.available(app)) {
            val live = com.github.gezimos.inkos.pocket.growth.WorldStore.rebuild(app, GrowthTheme.selected(app))
                ?: com.github.gezimos.inkos.pocket.growth.WorldStore.refresh(app)
            val state = if (theme == live.world.theme) live.world else
                com.github.gezimos.inkos.pocket.growth.GrowthWorld.build(theme, live.world.points, live.world.seed, live.world.season)
            val b = com.github.gezimos.inkos.pocket.growth.WorldRenderer.render(app, state, eink = false)
            if (b != null) {
                val big = com.github.gezimos.inkos.pocket.growth.WorldRenderer.scaled(b, (w / com.github.gezimos.inkos.pocket.growth.GrowthWorld.W).coerceIn(1, 4))
                val out = ByteArrayOutputStream(); big.compress(Bitmap.CompressFormat.PNG, 100, out); if (big !== b) big.recycle()
                return HubResponse(200, "image/png", out.toByteArray())
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp.asImageBitmap())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawGrowthScene(theme, kind, g.stage, g.unlocked, Color.Black, paper)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return HubResponse(200, "image/png", out.toByteArray())
    }

    // ---------- files ----------

    private fun rootOf(r: HubRequest): File? = rootNamed(r.query["dir"])

    private fun rootNamed(name: String?): File? {
        val root = HubFiles.root(name) ?: return null
        if (!root.exists() && name in setOf("Books", "Pocket OS")) root.mkdirs()
        return root
    }

    private fun entryJson(f: File, dir: String, rel: String) = JSONObject().put("name", f.name).put("dir", f.isDirectory)
        .put("root", dir).put("path", rel).put("size", if (f.isFile) f.length() else 0).put("modified", f.lastModified())
        .put("kind", if (f.isDirectory) "folder" else HubFiles.kind(f.name))

    private fun files(r: HubRequest): HubResponse {
        if (r.query["dir"] == null) {
            val a = JSONArray()
            HubFiles.ROOT_NAMES.forEach { n ->
                val f = HubFiles.root(n)!!
                a.put(JSONObject().put("dir", n).put("exists", f.isDirectory).put("count", f.listFiles()?.count { !it.name.startsWith(".") } ?: 0))
            }
            val st = try { android.os.StatFs(HubFiles.storageBase().path) } catch (_: Exception) { null }
            return json(JSONObject().put("roots", a).put("free", st?.availableBytes ?: JSONObject.NULL).put("total", st?.totalBytes ?: JSONObject.NULL)
                .put("maxUpload", HubFiles.MAX_UPLOAD).put("types", JSONArray(HubFiles.UPLOAD_EXT.sorted())))
        }
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val dir = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!dir.isDirectory) return err(404, "Folder not found.")
        val rc = root.canonicalPath
        val a = JSONArray()
        (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })).take(HubFiles.MAX_LIST).forEach { f ->
                a.put(entryJson(f, r.query["dir"]!!, f.canonicalPath.removePrefix("$rc/")))
            }
        return json(JSONObject().put("dir", r.query["dir"]).put("path", r.query["path"] ?: "").put("entries", a))
    }

    /** Recent files across the allowlisted folders (or a name search when q is given). */
    private fun recentFiles(q: String?): JSONObject {
        val found = ArrayList<Triple<File, String, String>>()
        val needle = q?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        for (n in HubFiles.ROOT_NAMES) {
            val root = HubFiles.root(n) ?: continue
            if (!root.isDirectory) continue
            val rc = root.canonicalPath
            FileScannerLite.walk(root, 4, 4000).forEach { f ->
                if (needle == null || f.name.lowercase().contains(needle)) found += Triple(f, n, f.canonicalPath.removePrefix("$rc/"))
            }
        }
        val a = JSONArray()
        found.sortedByDescending { it.first.lastModified() }.take(if (needle == null) 60 else 200).forEach { (f, n, rel) -> a.put(entryJson(f, n, rel)) }
        return JSONObject().put("entries", a)
    }

    private fun download(r: HubRequest, inline: Boolean): HubResponse {
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val f = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!f.isFile || f.name.startsWith(".")) return err(404, "File not found.")
        val mime = HubFiles.mime(f.name)
        // Inline only for passive media; everything else downloads. Inline responses are sandboxed.
        val asInline = inline && HubFiles.inlineSafe(mime)
        val headers = HashMap<String, String>()
        headers["Content-Disposition"] = if (asInline) "inline" else HubHttp.attachment(f.name)
        headers["Accept-Ranges"] = "bytes"
        headers["Cache-Control"] = "private, max-age=300"
        if (asInline) headers["Content-Security-Policy"] = "sandbox; default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'"
        val type = if (asInline) mime else "application/octet-stream"
        val range = HubHttp.range(r.header("range"), f.length())
        if (r.header("range") != null && range == null) return HubResponse(416, type, ByteArray(0), headers = headers + ("Content-Range" to "bytes */${f.length()}"))
        return if (range != null) {
            HubResponse(206, type, file = f, rangeStart = range.first, rangeLength = range.second,
                headers = headers + ("Content-Range" to "bytes ${range.first}-${range.first + range.second - 1}/${f.length()}"))
        } else HubResponse(200, type, file = f, headers = headers)
    }

    /** Embedded title/author and a proposed "Title - Author.ext" name. Nothing is renamed here. */
    private fun fileMeta(r: HubRequest): HubResponse {
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val f = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!f.isFile) return err(404, "File not found.")
        val ext = f.name.substringAfterLast('.', "").lowercase()
        val m = if (ext == "epub") EpubOpf.meta(f) else null
        val o = JSONObject().put("name", f.name).put("size", f.length()).put("modified", f.lastModified()).put("kind", HubFiles.kind(f.name))
            .put("title", m?.title ?: JSONObject.NULL).put("author", m?.author ?: JSONObject.NULL)
        if (HubFiles.mime(f.name).startsWith("image/")) {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.path, opts)
            if (opts.outWidth > 0) o.put("width", opts.outWidth).put("height", opts.outHeight)
        }
        HubFiles.proposedName(m?.title, m?.author, ext)?.let { p ->
            o.put("proposed", p).put("proposedConflict", p != f.name && File(f.parentFile, p).exists())
        }
        return json(o)
    }

    private fun deleteFile(r: HubRequest): HubResponse {
        val b = body(r)
        val root = rootNamed(b.optString("dir")) ?: return err(403, "Folder not allowed.")
        val f = HubFiles.resolve(root, b.optString("path")) ?: return err(403, "Path not allowed.")
        if (f == root.canonicalFile) return err(403, "Root folders can't be deleted.")
        if (!f.isFile) return err(404, "Only files can be deleted from Pocket Hub.")
        if (!f.delete()) return err(500, "Could not delete the file.")
        if (b.optString("dir") == "Books") { HubLibrary.invalidate(); PocketStore.refresh(app, rescanLibrary = true) }
        return json(JSONObject().put("ok", true))
    }

    /** Renames a file in place. Never overwrites: an existing target returns 409. */
    private fun renameFile(r: HubRequest): HubResponse {
        val b = body(r)
        val root = rootNamed(b.optString("dir")) ?: return err(403, "Folder not allowed.")
        val f = HubFiles.resolve(root, b.optString("path")) ?: return err(403, "Path not allowed.")
        if (!f.isFile) return err(404, "File not found.")
        val name = HubFiles.safeName(b.optString("name")) ?: return err(422, "File name not allowed.")
        if (name.substringAfterLast('.', "").lowercase() != f.name.substringAfterLast('.', "").lowercase()) return err(422, "Keep the same file extension.")
        if (name == f.name) return json(JSONObject().put("ok", true).put("name", name))
        val target = File(f.parentFile, name)
        if (target.exists() && !target.canonicalPath.equals(f.canonicalPath, ignoreCase = true)) return err(409, "A file with that name already exists.")
        if (!f.renameTo(target)) return err(500, "Could not rename the file.")
        if (b.optString("dir") == "Books") { HubLibrary.invalidate(); PocketStore.refresh(app, rescanLibrary = true) }
        return json(JSONObject().put("ok", true).put("name", name))
    }

    private val rng = SecureRandom()

    private fun upload(r: HubRequest): HubResponse {
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val dir = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!dir.isDirectory) return err(404, "Folder not found.")
        val name = HubFiles.safeName(r.query["name"]) ?: return err(422, "File name not allowed.")
        if (!HubFiles.allowedUpload(name)) return err(415, "This file type can't be uploaded to the S4.")
        val len = r.contentLength
        if (r.header("content-length") == null) return err(411, "Content-Length required.")
        if (len <= 0) return err(422, "The file is empty.")
        if (len > HubFiles.MAX_UPLOAD) return err(413, "Files up to ${HubFiles.MAX_UPLOAD / 1024 / 1024} MB.")
        if (dir.usableSpace < len + 20L * 1024 * 1024) return err(507, "Not enough free space on the S4.")
        val expected = r.header("x-content-sha256")?.lowercase()

        val id = HubFiles.hex(ByteArray(6).also { rng.nextBytes(it) })
        val tmp = File(dir, ".pocket-upload-$id.part")
        val md = MessageDigest.getInstance("SHA-256")
        var got = 0L
        try {
            PocketHub.progress(id, HubUpload(name, 0, len))
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(64 * 1024)
                var lastReport = 0L
                while (got < len) {
                    val n = r.body.read(buf, 0, minOf(buf.size.toLong(), len - got).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n); md.update(buf, 0, n); got += n
                    if (got - lastReport > 512 * 1024) { PocketHub.progress(id, HubUpload(name, got, len)); PocketHub.touch(); lastReport = got }
                }
                out.fd.sync()
            }
            if (got != len) return err(400, "Upload interrupted ($got of $len bytes).")
            val sha = HubFiles.hex(md.digest())
            if (expected != null && expected != sha) return err(422, "Checksum mismatch: the file was damaged in transfer.")
            val existing = File(dir, name)
            if (existing.isFile && existing.length() == len && HubFiles.sha256(existing) == sha) {
                return json(JSONObject().put("status", "duplicate").put("name", existing.name).put("size", len).put("sha256", sha))
            }
            val target = HubFiles.uniqueTarget(dir, name)
            if (!tmp.renameTo(target)) return err(500, "Could not save the file.")
            if (r.query["dir"] == "Books") { HubLibrary.invalidate(); PocketStore.refresh(app, rescanLibrary = true) }
            return json(JSONObject().put("status", "stored").put("name", target.name).put("size", len).put("sha256", sha), 201)
        } finally {
            if (tmp.exists()) tmp.delete()
            PocketHub.progress(id, null)
        }
    }

    // ---------- sync ----------

    private fun syncStatus(): JSONObject {
        val hub = PocketHub.state.value
        val snap = GrowthCache.snapshot.value
        val ups = JSONArray()
        hub.uploads.values.forEach { u -> ups.put(JSONObject().put("name", u.name).put("received", u.received).put("total", u.total)) }
        return JSONObject().put("server", JSONObject().put("startedAt", hub.startedAt).put("lastActivity", hub.lastActivity).put("address", hub.address ?: JSONObject.NULL))
            .put("revisions", JSONObject().put("checklists", ChecklistRepo.rev.value).put("notes", NotesRepo.rev.value).put("focus", FocusSessions.rev.value))
            .put("library", JSONObject().put("books", PocketStore.library.value.size).put("lastScan", PocketStore.status.value.lastScan))
            .put("growth", JSONObject().put("readingAt", snap.readingAt).put("focusAt", snap.focusAt))
            .put("uploads", ups)
    }
}
