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
    private fun body(r: HubRequest): JSONObject = try { JSONObject(r.bodyText().ifBlank { "{}" }) } catch (_: Exception) { throw HubBadRequest("Body must be JSON") }

    // ---------- public ----------

    fun public(r: HubRequest, method: String): HubResponse = when ("$method ${r.path}") {
        "GET /" -> HubResponse.text(200, "text/html; charset=utf-8", HubPage.HTML)
        "GET /favicon.ico" -> err(404, "Not found")
        "GET /api/v1/health" -> json(JSONObject().put("ok", true).put("service", "pocket-hub").put("api", 1)
            .put("app", BuildConfig.VERSION_NAME).put("time", System.currentTimeMillis())
            .put("authenticated", HubAuth.check(r.bearer() ?: r.cookie(HubAuth.COOKIE)) != null))
        "POST /api/v1/pair" -> pair(r)
        else -> err(404, "Not found")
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
        return when {
            method == "GET" && p == "/api/v1/session" -> json(JSONObject().put("session", sessionJson(s)))
            method == "DELETE" && p == "/api/v1/session" -> {
                HubAuth.revoke(app, s.id)
                HubResponse.text(200, "application/json; charset=utf-8", "{\"ok\":true}",
                    mapOf("Set-Cookie" to "${HubAuth.COOKIE}=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict"))
            }
            method == "GET" && p == "/api/v1/device" -> json(device())
            method == "GET" && p == "/api/v1/reading" -> json(reading())
            method == "GET" && p == "/api/v1/notes" -> json(notes(r))
            method == "POST" && p == "/api/v1/notes" -> createNote(r)
            method == "GET" && seg.size == 2 && seg[0] == "notes" -> note(seg[1])
            method == "GET" && p == "/api/v1/checklists" -> json(checklists())
            method == "POST" && seg.size == 3 && seg[0] == "checklists" && seg[2] == "tasks" -> addTask(r, seg[1])
            method == "POST" && seg.size == 3 && seg[0] == "checklists" && seg[1] == "tasks" -> setTask(r, seg[2])
            method == "GET" && p == "/api/v1/focus" -> json(focus())
            method == "GET" && p == "/api/v1/gamification" -> json(gamification())
            method == "GET" && p == "/api/v1/gamification/themes" -> json(themes())
            method == "POST" && p == "/api/v1/gamification/theme" -> setTheme(r)
            method == "GET" && p == "/api/v1/gamification/milestones" -> json(milestones())
            method == "GET" && p == "/api/v1/gamification/scene.png" -> scene(r)
            method == "GET" && p == "/api/v1/files" -> files(r)
            method == "GET" && p == "/api/v1/files/download" -> download(r)
            method == "POST" && p == "/api/v1/files/upload" -> upload(r)
            method == "GET" && p == "/api/v1/sync/status" -> json(syncStatus())
            else -> err(404, "Not found")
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

    // ---------- notes ----------

    private fun notes(r: HubRequest): JSONObject {
        val a = JSONArray()
        NotesRepo.notes(app, null, r.query["tag"], r.query["q"] ?: "").take(200).forEach { n ->
            a.put(JSONObject().put("id", n.id).put("title", n.displayTitle).put("preview", n.preview).put("tags", JSONArray(n.tags))
                .put("pinned", n.pinned).put("modified", n.modified))
        }
        return JSONObject().put("notes", a)
    }

    private fun note(id: String): HubResponse {
        val n = id.toLongOrNull()?.let { NotesRepo.note(app, it) } ?: return err(404, "Note not found")
        return json(JSONObject().put("id", n.id).put("title", n.displayTitle).put("body", n.body).put("tags", JSONArray(n.tags))
            .put("pinned", n.pinned).put("created", n.created).put("modified", n.modified))
    }

    private fun createNote(r: HubRequest): HubResponse {
        val b = body(r)
        val text = b.optString("body").take(100_000)
        val title = b.optString("title").take(200)
        if (text.isBlank() && title.isBlank()) return err(422, "A note needs a title or text.")
        val id = NotesRepo.create(app, null, false, text)
        if (title.isNotBlank()) NotesRepo.save(app, id, title, text)
        return json(JSONObject().put("id", id), 201)
    }

    // ---------- checklists ----------

    private fun checklists(): JSONObject {
        val a = JSONArray()
        ChecklistRepo.lists(app).forEach { l ->
            val tasks = JSONArray()
            ChecklistRepo.tasks(app, l.id).forEach { t -> tasks.put(JSONObject().put("id", t.id).put("text", t.text).put("done", t.done)) }
            a.put(JSONObject().put("id", l.id).put("name", l.name).put("open", l.open).put("total", l.total).put("tasks", tasks))
        }
        return JSONObject().put("lists", a)
    }

    private fun addTask(r: HubRequest, list: String): HubResponse {
        val id = list.toLongOrNull() ?: return err(404, "List not found")
        if (ChecklistRepo.lists(app).none { it.id == id }) return err(404, "List not found")
        val text = body(r).optString("text").trim().take(500)
        if (text.isBlank()) return err(422, "Task text is empty.")
        ChecklistRepo.addTask(app, id, text)
        return json(JSONObject().put("ok", true), 201)
    }

    private fun setTask(r: HubRequest, task: String): HubResponse {
        val id = task.toLongOrNull() ?: return err(404, "Task not found")
        val b = body(r)
        if (!b.has("done")) return err(422, "Send {\"done\": true|false}.")
        ChecklistRepo.setDone(app, id, b.getBoolean("done"))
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

    /** The S4's own scene art as PNG, so the web shows exactly the device's world. */
    private fun scene(r: HubRequest): HubResponse {
        val kind = if (r.query["kind"] == "focus") GrowthKind.FOCUS else GrowthKind.READING
        val g = (if (kind == GrowthKind.FOCUS) GrowthCache.focus(app) else GrowthCache.reading(app)) ?: return err(404, "No growth data yet.")
        val w = (r.query["w"]?.toIntOrNull() ?: 480).coerceIn(120, 960)
        val h = w * 9 / 16
        val paper = when (r.query["bg"]) { "yellow" -> Color(0xFFEDB953); "transparent" -> Color.Transparent; else -> Color.White }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp.asImageBitmap())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawGrowthScene(GrowthTheme.selected(app), kind, g.stage, g.unlocked, Color.Black, paper)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return HubResponse(200, "image/png", out.toByteArray())
    }

    // ---------- files ----------

    private fun rootOf(r: HubRequest): File? {
        val name = r.query["dir"]
        val root = HubFiles.root(name) ?: return null
        if (!root.exists() && name != "Download") root.mkdirs()
        return root
    }

    private fun files(r: HubRequest): HubResponse {
        if (r.query["dir"] == null) {
            val a = JSONArray()
            HubFiles.ROOT_NAMES.forEach { n -> val f = HubFiles.root(n)!!; a.put(JSONObject().put("dir", n).put("exists", f.isDirectory)) }
            return json(JSONObject().put("roots", a))
        }
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val dir = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!dir.isDirectory) return err(404, "Folder not found.")
        val a = JSONArray()
        (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })).take(HubFiles.MAX_LIST).forEach { f ->
                a.put(JSONObject().put("name", f.name).put("dir", f.isDirectory).put("size", if (f.isFile) f.length() else 0).put("modified", f.lastModified()))
            }
        return json(JSONObject().put("dir", r.query["dir"]).put("path", r.query["path"] ?: "").put("entries", a))
    }

    private fun download(r: HubRequest): HubResponse {
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val f = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!f.isFile || f.name.startsWith(".")) return err(404, "File not found.")
        return HubResponse(200, "application/octet-stream", file = f, headers = mapOf("Content-Disposition" to HubHttp.attachment(f.name)))
    }

    private val rng = SecureRandom()

    private fun upload(r: HubRequest): HubResponse {
        val root = rootOf(r) ?: return err(403, "Folder not allowed.")
        val dir = HubFiles.resolve(root, r.query["path"]) ?: return err(403, "Path not allowed.")
        if (!dir.isDirectory) return err(404, "Folder not found.")
        val name = HubFiles.safeName(r.query["name"]) ?: return err(422, "File name not allowed.")
        if (!HubFiles.allowedUpload(name)) return err(415, "This file type can't be uploaded.")
        val len = r.contentLength
        if (r.header("content-length") == null) return err(411, "Content-Length required.")
        if (len <= 0) return err(422, "The file is empty.")
        if (len > HubFiles.MAX_UPLOAD) return err(413, "Files up to 200 MB.")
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
            if (r.query["dir"] == "Books") PocketStore.refresh(app, rescanLibrary = true)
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
