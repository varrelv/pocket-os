package com.github.gezimos.inkos.pocket.reader

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.text.InputType
import android.view.ActionMode
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.gezimos.inkos.pocket.koreader.KoLog
import com.github.gezimos.inkos.pocket.koreader.KoreaderSync
import com.github.gezimos.inkos.pocket.koreader.KoDigest
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Pocket Reader: the reading screen. A WebView renders one spine item at a time with CSS-column pages; everything else
 * (status bars, menus, lists, settings) is plain native Views so E-Ink redraws stay small. All KOReader reads and writes
 * go through [KoreaderSync].
 */
class ReaderActivity : Activity() {

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_XP = "xp"

        fun start(ctx: Context, path: String, xp: String? = null) {
            ctx.startActivity(Intent(ctx, ReaderActivity::class.java).putExtra(EXTRA_PATH, path).putExtra(EXTRA_XP, xp)
                .addFlags(if (ctx is Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        private const val HOST = "https://book.pocket/"
        private const val MIN_SEC = 5L    // KOReader statistics defaults: shorter page views are not counted
        private const val MAX_SEC = 120L  // … and longer ones are capped
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var root: FrameLayout
    private lateinit var web: PageView
    private lateinit var topLeft: TextView
    private lateinit var topRight: TextView
    private lateinit var bottomLeft: TextView
    private lateinit var bottomRight: TextView
    private lateinit var bookmarkMark: TextView
    private var menu: View? = null
    private var sheet: ReaderUi.Sheet? = null

    private var doc: BookDoc? = null
    private lateinit var book: KoreaderSync.Book
    private lateinit var settings: ReaderSettings
    private var spine = 0
    private var page = 0
    private var pages = 1
    private var xp: String? = null
    private var pendingStart: JSONObject? = null
    private val htmlMode = HashSet<Int>()
    private var annotations: MutableList<MutableMap<Any, Any?>> = ArrayList()
    private var bookmarkPages: List<Int> = emptyList()
    private var linkReturn: Pair<Int, String?>? = null

    // statistics: the current page view
    private var viewStart = 0L
    private var viewPage = 0
    private var estTotal = 0
    private val pace = ArrayDeque<Long>()
    private var turns = 0

    // ------------------------------------------------------------------ lifecycle

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        KoLog.init(this)
        val path = intent.getStringExtra(EXTRA_PATH)
        val f = path?.let { File(Uri.parse(it).path ?: it) }
        if (f == null || !f.isFile) { Toast.makeText(this, "This book file is not available.", Toast.LENGTH_LONG).show(); finish(); return }
        buildViews()
        topLeft.text = "Opening…"
        io.execute {
            try {
                val d = BookDoc.open(f)
                val md5 = KoDigest.partialMd5(f) ?: KoDigest.md5Hex(f.absolutePath)
                val title = d.title ?: f.nameWithoutExtension.replace('_', ' ')
                val b = KoreaderSync.Book(f, md5, title, d.authors.joinToString("\n").ifBlank { "N/A" }, d.language ?: "N/A")
                val start = intent.getStringExtra(EXTRA_XP)?.let { KoreaderSync.Start(it, 0.0, "link", null) }
                    ?: KoreaderSync.startPosition(this, b)
                val ann = KoreaderSync.annotationsFor(this, b).map { LinkedHashMap(it) }
                main.post {
                    if (isFinishing) { d.close(); return@post }
                    doc = d; book = b
                    settings = ReaderSettings.forBook(this, md5)
                    applyOrientation()
                    annotations = ann.toMutableList()
                    start.note?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
                    openAt(start.xpointer, start.percent)
                }
            } catch (t: Throwable) {
                KoLog.i("Open failed for ${f.name}: ${t.javaClass.simpleName} ${t.message}")
                main.post { Toast.makeText(this, "Could not open this book: ${t.message ?: t.javaClass.simpleName}", Toast.LENGTH_LONG).show(); finish() }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (doc != null) { endPageView(); saveLocal(); KoreaderSync.flushBook(this, book, estTotal) }
    }

    override fun onResume() {
        super.onResume()
        if (doc != null) viewStart = now()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { web.destroy() } catch (_: Throwable) {}
        doc?.close()
    }

    private fun now() = System.currentTimeMillis() / 1000

    private fun applyOrientation() {
        requestedOrientation = when (settings.orientation) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "reverse" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // ------------------------------------------------------------------ views

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun buildViews() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun bar(): Pair<LinearLayout, Pair<TextView, TextView>> {
            val l = ReaderUi.text(this, "", 12f, color = ReaderUi.MUTED).apply { maxLines = 1 }
            val r = ReaderUi.text(this, "", 12f, color = ReaderUi.MUTED).apply { gravity = Gravity.END; maxLines = 1 }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(ReaderUi.dp(context, 14), ReaderUi.dp(context, 4), ReaderUi.dp(context, 14), ReaderUi.dp(context, 4))
                addView(l, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            return row to (l to r)
        }
        val (top, tv) = bar(); topLeft = tv.first; topRight = tv.second
        val (bottom, bv) = bar(); bottomLeft = bv.first; bottomRight = bv.second
        web = PageView(this)
        web.setBackgroundColor(Color.WHITE)
        web.isVerticalScrollBarEnabled = false; web.isHorizontalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false; allowContentAccess = false
            setSupportZoom(false); builtInZoomControls = false; displayZoomControls = false
            loadWithOverviewMode = false; useWideViewPort = false
            textZoom = 100
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        }
        web.addJavascriptInterface(Bridge(), "PocketBridge")
        web.webViewClient = Client()
        // Swipes must not scroll the column strip: only programmatic page changes move it.
        web.setOnTouchListener { _, e -> e.actionMasked == android.view.MotionEvent.ACTION_MOVE && !web.selecting }
        col.addView(top)
        col.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(bottom)
        root.addView(col)
        bookmarkMark = ReaderUi.text(this, "▼", 14f, true).apply { visibility = View.GONE }
        root.addView(bookmarkMark, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            rightMargin = ReaderUi.dp(this@ReaderActivity, 4) })
        setContentView(root)
    }

    /** WebView whose text-selection toolbar is Pocket's own: Highlight, Note, Look up, Copy. */
    inner class PageView(ctx: Context) : WebView(ctx) {
        var selecting = false
        override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? {
            selecting = true
            val cb = object : ActionMode.Callback2() {
                override fun onCreateActionMode(mode: ActionMode, m: Menu): Boolean {
                    m.clear()
                    m.add(0, 1, 0, "Highlight"); m.add(0, 2, 1, "Note"); m.add(0, 3, 2, "Look up"); m.add(0, 4, 3, "Copy")
                    if (this@ReaderActivity.settings.holdAction == "lookup") main.post { selectionAction(3); mode.finish() }
                    if (this@ReaderActivity.settings.holdAction == "highlight") main.post { selectionAction(1); mode.finish() }
                    return true
                }
                override fun onPrepareActionMode(mode: ActionMode, m: Menu) = false
                override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean { selectionAction(item.itemId); mode.finish(); return true }
                override fun onDestroyActionMode(mode: ActionMode) { selecting = false; callback.onDestroyActionMode(mode) }
                override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
                    if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
                }
            }
            return super.startActionMode(cb, type)
        }
    }

    // ------------------------------------------------------------------ loading chapters

    private fun openAt(xpointer: String?, percent: Double) {
        val d = doc ?: return
        val frag = xpointer?.let { Regex("^/body/DocFragment\\[(\\d+)]").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        if (d.xpointerCompatible && frag != null && frag in 1..d.spine.size) {
            load(frag - 1, JSONObject().put("xp", xpointer))
        } else {
            // Percent only (TXT, or no KOReader position): find the spine item by size and the fraction inside it.
            val target = (percent.coerceIn(0.0, 1.0) * d.totalSize).toLong()
            var i = 0
            while (i < d.spine.size - 1 && d.offsetBefore(i + 1) <= target) i++
            val within = (target - d.offsetBefore(i)).toDouble() / d.spine[i].size.coerceAtLeast(1)
            load(i, JSONObject().put("fraction", within.coerceIn(0.0, 0.999)))
        }
    }

    private fun load(index: Int, target: JSONObject) {
        val d = doc ?: return
        if (index !in d.spine.indices) return
        if (index != spine && viewStart > 0) endPageView()
        val chapterChanged = index != spine
        spine = index
        pendingStart = target
        topLeft.text = chapterTitle()
        web.loadUrl(HOST + d.spine[index].href + "?s=" + index)
        if (chapterChanged && this::book.isInitialized) { saveLocal(); KoreaderSync.flushBook(this, book, estTotal) }
    }

    private fun startJson(): String {
        val t = pendingStart ?: JSONObject()
        val fonts = UserFonts.list(this).mapIndexed { i, f -> f.name to "${HOST}__font/$i" }
        t.put("frag", spine + 1)
        t.put("settings", JSONObject(settings.toJson(fonts, doc?.language)))
        t.put("annotations", JSONArray(annotations.filter { it["pos0"] != null }.map { KoreaderSync.mapToJson(it) }))
        return t.toString()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (url.host != "book.pocket") return WebResourceResponse("text/plain", "utf-8", 404, "Blocked", null, ByteArrayInputStream(ByteArray(0)))
            val path = (url.path ?: "/").trimStart('/')
            return try {
                when {
                    path == "__pocket/reader.js" -> WebResourceResponse("application/javascript", "utf-8", assets.open("reader/reader.js"))
                    path.startsWith("__font/") -> {
                        val f = UserFonts.list(this@ReaderActivity).getOrNull(path.removePrefix("__font/").toIntOrNull() ?: -1)
                        if (f == null) null else WebResourceResponse(if (f.file.name.endsWith(".otf", true)) "font/otf" else "font/ttf", null, f.file.inputStream())
                    }
                    else -> {
                        val d = doc ?: return null
                        val (bytes, type) = d.open(path) ?: return WebResourceResponse("text/plain", "utf-8", 404, "Missing", null, ByteArrayInputStream(ByteArray(0)))
                        val s = url.getQueryParameter("s")?.toIntOrNull()
                        if (s != null && (type.contains("html") || type.contains("xml"))) {
                            val html = inject(EpubDoc.decodeXml(bytes))
                            val mime = if (s in htmlMode || type == "text/html") "text/html" else "application/xhtml+xml"
                            WebResourceResponse(mime, "utf-8", ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
                        } else WebResourceResponse(type, null, ByteArrayInputStream(bytes))
                    }
                }
            } catch (t: Throwable) {
                WebResourceResponse("text/plain", "utf-8", 500, "Error", null, ByteArrayInputStream(ByteArray(0)))
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun onPageFinished(view: WebView, url: String) {
            if (!url.startsWith(HOST)) return
            web.evaluateJavascript("(window.Pocket&&!document.querySelector('parsererror'))?1:0") { r ->
                if (r == "1") web.evaluateJavascript("Pocket.start(${JSONObject.quote(startJson())})", null)
                else if (spine !in htmlMode) { htmlMode += spine; load(spine, pendingStart ?: JSONObject()) } // malformed XHTML: HTML parser
                else web.evaluateJavascript("window.Pocket&&Pocket.start(${JSONObject.quote(startJson())})", null)
            }
        }
    }

    /** Adds the page engine to a chapter without touching its markup otherwise. */
    private fun inject(src: String): String {
        val tag = "<script src=\"/__pocket/reader.js\"></script>"
        var s = src.replaceFirst(Regex("<\\?xml[^>]*encoding=[\"'][^\"']*[\"'][^>]*\\?>"), "<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        val head = Regex("</head\\s*>", RegexOption.IGNORE_CASE).find(s)
        s = if (head != null) s.substring(0, head.range.first) + tag + s.substring(head.range.first)
        else Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(s)?.let { m -> s.substring(0, m.range.last + 1) + tag + s.substring(m.range.last + 1) } ?: (tag + s)
        return s
    }

    // ------------------------------------------------------------------ JS bridge

    private inner class Bridge {
        @JavascriptInterface fun log(m: String) { KoLog.i("reader.js: $m") }

        @JavascriptInterface fun onReady(json: String) = main.post {
            val o = JSONObject(json)
            if (!o.optBoolean("xml", true) && spine !in htmlMode) {
                // Not well-formed XHTML: show it through the forgiving HTML parser instead.
                htmlMode += spine; load(spine, pendingStart ?: JSONObject()); return@post
            }
            pages = o.optInt("pages", 1).coerceAtLeast(1)
            page = o.optInt("page", 0)
            doc?.let { d -> val size = d.spine[spine].size.coerceAtLeast(1); estTotal = ((d.totalSize.toDouble() / size) * pages).toInt().coerceAtLeast(pages) }
            pendingStart = null
            viewStart = now(); viewPage = globalPage()
            refreshBookmarkPages()
        }

        @JavascriptInterface fun onPage(json: String) = main.post {
            val o = JSONObject(json)
            if (o.optInt("frag") != spine + 1) return@post
            val newPage = o.optInt("page"); pages = o.optInt("pages", pages)
            xp = o.optString("xp").ifBlank { xp }
            if (newPage != page || viewStart == 0L) { endPageView(); page = newPage; viewStart = now(); viewPage = globalPage() }
            page = newPage
            saveLocal()
            updateBars()
            fullRefreshMaybe()
        }

        @JavascriptInterface fun onEdge(dir: Int) = main.post {
            val d = doc ?: return@post
            if (dir > 0 && spine < d.spine.size - 1) load(spine + 1, JSONObject().put("fraction", 0))
            else if (dir < 0 && spine > 0) load(spine - 1, JSONObject().put("end", true))
            else if (dir > 0) endOfBook()
        }

        @JavascriptInterface fun onTap(fx: Double, fy: Double, x: Double, y: Double) = main.post {
            if (menu != null) { hideMenu(); return@post }
            web.evaluateJavascript("Pocket.annotationAt($x,$y)") { r ->
                val i = r?.toIntOrNull() ?: -1
                val visible = annotations.filter { it["pos0"] != null }
                if (i >= 0 && i < visible.size) annotationActions(visible[i]) else tapZone(fx, fy)
            }
        }

        @JavascriptInterface fun onLink(href: String, note: String, isNoteref: Boolean) = main.post { link(href, note, isNoteref) }
    }

    private fun tapZone(fx: Double, fy: Double) {
        val centre = fx in 0.3..0.7 && fy in 0.25..0.75
        when {
            centre -> showMenu()
            settings.tapZones == "all" -> next()
            settings.tapZones == "tb" -> if (fy < 0.33) prev() else next()
            fx < 0.33 -> prev()
            else -> next()
        }
    }

    private fun next() = web.evaluateJavascript("Pocket.next()", null)
    private fun prev() = web.evaluateJavascript("Pocket.prev()", null)

    // ------------------------------------------------------------------ progress & statistics

    private fun bookPercent(): Double {
        val d = doc ?: return 0.0
        val size = d.spine[spine].size.coerceAtLeast(1)
        return ((d.offsetBefore(spine) + size * (page.toDouble() / pages)) / d.totalSize).coerceIn(0.0, 1.0)
    }

    private fun globalPage(): Int = (bookPercent() * estTotal).toInt() + 1

    private fun saveLocal() {
        if (!this::book.isInitialized) return
        val d = doc ?: return
        KoreaderSync.saveLocal(this, book, if (d.xpointerCompatible) xp else null, bookPercent(), spine)
    }

    /** Closes the current page view: counted like KOReader (≥ 5 s, capped at 120 s). */
    private fun endPageView() {
        if (viewStart <= 0 || !this::book.isInitialized) return
        val secs = now() - viewStart
        viewStart = 0
        if (secs < MIN_SEC) return
        val counted = secs.coerceAtMost(MAX_SEC)
        if (KoreaderSync.enabled(this, "tracking")) KoreaderSync.recordPage(this, book, viewPage, now() - secs, counted, estTotal.coerceAtLeast(1))
        pace.addLast(counted); while (pace.size > 20) pace.removeFirst()
    }

    private fun secondsPerPage(): Long? = if (pace.size < 3) null else pace.sum() / pace.size

    private fun fmtLeft(s: Long): String = if (s < 3600) "${(s + 59) / 60} min" else "${s / 3600} h ${(s % 3600) / 60} min"

    private fun updateBars() {
        val d = doc ?: return
        val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
            val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0) "${l * 100 / sc}%" else null
        }
        fun item(k: String): String? = when (k) {
            "title" -> book.title
            "chapter" -> chapterTitle()
            "clock" -> clock
            "battery" -> battery
            "page" -> "${page + 1} / $pages"
            "percent" -> "${(bookPercent() * 100).toInt()}%"
            "globalpage" -> "${globalPage()} / $estTotal"
            "timeleft" -> secondsPerPage()?.let { "${fmtLeft(it * (pages - page - 1).coerceAtLeast(0))} left in chapter" }
            "bookleft" -> secondsPerPage()?.let { "${fmtLeft(it * (estTotal - globalPage()).coerceAtLeast(0))} left in book" }
            else -> null
        }
        val topItems = settings.topBar.split(',').filter { it.isNotBlank() && it != "none" }
        val botItems = settings.bottomBar.split(',').filter { it.isNotBlank() && it != "none" }
        topLeft.text = topItems.firstOrNull()?.let(::item) ?: ""
        topRight.text = topItems.drop(1).mapNotNull(::item).joinToString("  ·  ")
        bottomLeft.text = botItems.firstOrNull()?.let(::item) ?: ""
        bottomRight.text = botItems.drop(1).mapNotNull(::item).joinToString("  ·  ")
        (topLeft.parent as View).visibility = if (topItems.isEmpty()) View.GONE else View.VISIBLE
        (bottomLeft.parent as View).visibility = if (botItems.isEmpty()) View.GONE else View.VISIBLE
        listOf(topLeft, topRight, bottomLeft, bottomRight).forEach { it.textSize = settings.statusSize.toFloat() }
        bookmarkMark.visibility = if (page in bookmarkPages) View.VISIBLE else View.GONE
        if (d.spine.isEmpty()) return
    }

    private fun chapterTitle(): String {
        val d = doc ?: return ""
        return d.toc.lastOrNull { it.spine <= spine }?.title ?: book.title
    }

    private fun fullRefreshMaybe() {
        val n = settings.fullRefreshEvery
        if (n <= 0) return
        if (++turns % n != 0) return
        val flash = View(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(flash, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        main.postDelayed({ root.removeView(flash) }, 90)
    }

    private fun endOfBook() {
        val s = ReaderUi.Sheet(this, "End of book") { closeSheet() }
        s.body.addView(ReaderUi.text(this, "You reached the end of “${book.title}”.", 16f))
        s.body.addView(ReaderUi.button(this, "Mark as finished") {
            KoreaderSync.saveLocal(this, book, xp, 1.0, spine, finished = true)
            KoreaderSync.flushBook(this, book, estTotal)
            Toast.makeText(this, "Marked as finished.", Toast.LENGTH_SHORT).show(); closeSheet()
        }.withTopMargin())
        showSheet(s)
    }

    // ------------------------------------------------------------------ keys

    private var keyDownAt = 0L
    private var longFired = false

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val dir = when (e.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT -> 1
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (this::settings.isInitialized && settings.volumeKeys) 1 else 0
            KeyEvent.KEYCODE_VOLUME_UP -> if (this::settings.isInitialized && settings.volumeKeys) -1 else 0
            else -> 0
        }
        if (dir != 0 && doc != null && sheet == null) {
            if (e.action == KeyEvent.ACTION_DOWN) {
                if (e.repeatCount == 0) { keyDownAt = e.eventTime; longFired = false }
                else if (!longFired && settings.longPressChapter && e.eventTime - keyDownAt > 650) {
                    longFired = true
                    val d = doc!!
                    if (dir > 0 && spine < d.spine.size - 1) load(spine + 1, JSONObject().put("fraction", 0))
                    if (dir < 0) load((if (page > 0) spine else spine - 1).coerceAtLeast(0), JSONObject().put("fraction", 0))
                }
            } else if (e.action == KeyEvent.ACTION_UP && !longFired) {
                if (menu != null) hideMenu()
                if (dir > 0) next() else prev()
            }
            return true
        }
        if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) {
            when {
                sheet != null -> closeSheet()
                menu != null -> hideMenu()
                linkReturn != null -> { val (s, x) = linkReturn!!; linkReturn = null; load(s, if (x != null) JSONObject().put("xp", x) else JSONObject()) }
                else -> finish()
            }
            return true
        }
        if ((e.keyCode == KeyEvent.KEYCODE_MENU || e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER) && e.action == KeyEvent.ACTION_UP) {
            if (menu == null) showMenu() else hideMenu(); return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    // ------------------------------------------------------------------ links & footnotes

    private fun link(href: String, note: String, isNoteref: Boolean) {
        val d = doc ?: return
        if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) {
            Toast.makeText(this, href, Toast.LENGTH_LONG).show(); return
        }
        if (note.isNotBlank()) {
            val s = ReaderUi.Sheet(this, "Note") { closeSheet() }
            s.body.addView(ReaderUi.text(this, note, 16f))
            showSheet(s); return
        }
        val base = d.spine[spine].href
        val dir = if (base.contains('/')) base.substringBeforeLast('/') + "/" else ""
        val anchor = href.substringAfter('#', "").ifBlank { null }
        val target = if (href.startsWith("#")) base else EpubDoc.resolve(dir, href)
        val idx = d.spine.indexOfFirst { it.href == target }
        if (idx < 0) { Toast.makeText(this, "Link target is not part of this book.", Toast.LENGTH_SHORT).show(); return }
        linkReturn = spine to xp
        if (isNoteref) Toast.makeText(this, "Press Back to return.", Toast.LENGTH_SHORT).show()
        if (idx == spine && anchor != null) web.evaluateJavascript("Pocket.goAnchor(${JSONObject.quote(anchor)})", null)
        else load(idx, if (anchor != null) JSONObject().put("anchor", anchor) else JSONObject())
    }

    // ------------------------------------------------------------------ selection actions

    private fun selectionAction(id: Int) {
        web.evaluateJavascript("Pocket.selection()") { raw ->
            val s = try { JSONObject(JSONArray("[$raw]").getString(0)) } catch (_: Throwable) { null } ?: return@evaluateJavascript
            val text = s.optString("text")
            when (id) {
                1, 2 -> addHighlight(s.optString("pos0"), s.optString("pos1"), text, if (id == 2) "" else null)
                3 -> lookup(text)
                4 -> { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", text)); Toast.makeText(this, "Copied.", Toast.LENGTH_SHORT).show() }
            }
            web.evaluateJavascript("Pocket.clearSelection()", null)
        }
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())

    private fun addHighlight(pos0: String, pos1: String, text: String, note: String?) {
        if (pos0.isBlank() || pos1.isBlank()) return
        var dt = stamp()
        while (annotations.any { it["datetime"] == dt }) dt += " "
        val a = linkedMapOf<Any, Any?>("datetime" to dt, "drawer" to "lighten", "color" to "gray", "text" to text,
            "chapter" to chapterTitle(), "page" to pos0, "pos0" to pos0, "pos1" to pos1, "pageno" to globalPage().toLong())
        annotations += a
        persistAnnotation(a)
        appendClipping(text, null)
        pushAnnotations()
        if (note != null) editNote(a)
    }

    private fun persistAnnotation(a: Map<Any, Any?>) {
        io.execute { ReaderDb.get(this).putAnnotation(book.md5, a["datetime"].toString(), KoreaderSync.mapToJson(a).toString()) }
    }

    private fun pushAnnotations() {
        web.evaluateJavascript("Pocket.annotations(${JSONObject.quote(JSONArray(annotations.filter { it["pos0"] != null }.map { KoreaderSync.mapToJson(it) }).toString())})", null)
        refreshBookmarkPages()
    }

    private fun refreshBookmarkPages() {
        val bms = annotations.filter { it["pos0"] == null && it["page"] is String }.map { it["page"] as String }
        if (bms.isEmpty()) { bookmarkPages = emptyList(); updateBars(); return }
        web.evaluateJavascript("Pocket.pagesOf(${JSONObject.quote(JSONArray(bms).toString())})") { r ->
            bookmarkPages = try { val a = JSONArray(JSONArray("[$r]").getString(0)); (0 until a.length()).map { a.getInt(it) } } catch (_: Throwable) { emptyList() }
            updateBars()
        }
    }

    private fun editNote(a: MutableMap<Any, Any?>) {
        val s = ReaderUi.Sheet(this, "Note") { closeSheet() }
        val input = EditText(this).apply { setText(a["note"] as? String ?: ""); minLines = 4; gravity = Gravity.TOP; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        s.body.addView(ReaderUi.text(this, "“${a["text"] ?: ""}”", 14f, color = ReaderUi.MUTED))
        s.body.addView(input)
        s.body.addView(ReaderUi.button(this, "Save note") {
            val t = input.text.toString().trim()
            if (t.isEmpty()) a.remove("note") else a["note"] = t
            a["datetime_updated"] = stamp()
            persistAnnotation(a); pushAnnotations(); closeSheet()
        }.withTopMargin())
        showSheet(s)
    }

    private fun annotationActions(a: MutableMap<Any, Any?>) {
        val s = ReaderUi.Sheet(this, "Highlight") { closeSheet() }
        s.body.addView(ReaderUi.text(this, "“${a["text"] ?: ""}”", 16f))
        (a["note"] as? String)?.let { s.body.addView(ReaderUi.text(this, it, 15f, color = ReaderUi.MUTED).withTopMargin()) }
        s.body.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Note") { closeSheet(); editNote(a) },
            ReaderUi.button(this, "Style") {
                val order = listOf("lighten", "underscore", "strikeout")
                a["drawer"] = order[(order.indexOf(a["drawer"]) + 1) % order.size]; a["datetime_updated"] = stamp()
                persistAnnotation(a); pushAnnotations()
            },
            ReaderUi.button(this, "Delete") {
                annotations.remove(a)
                io.execute { ReaderDb.get(this).deleteAnnotation(book.md5, a["datetime"].toString()) }
                pushAnnotations(); closeSheet()
            }).withTopMargin())
        showSheet(s)
    }

    /** CrossInk/Kindle-style My Clippings.txt in `Pocket OS/`. */
    private fun appendClipping(text: String, note: String?) {
        io.execute {
            try {
                val dir = com.github.gezimos.inkos.pocket.data.PocketAccess.roots().firstOrNull()?.let { File(it, "Pocket OS") } ?: return@execute
                dir.mkdirs()
                val date = SimpleDateFormat("EEEE, MMMM d, yyyy h:mm:ss a", Locale.US).format(Date())
                val author = book.authors.replace('\n', ';').takeIf { it != "N/A" }
                File(dir, "My Clippings.txt").appendText("${book.title}${author?.let { " ($it)" } ?: ""}\r\n- Your Highlight on page ${globalPage()} | Added on $date\r\n\r\n$text\r\n==========\r\n")
                if (note != null) File(dir, "My Clippings.txt").appendText("${book.title}\r\n- Your Note on page ${globalPage()} | Added on $date\r\n\r\n$note\r\n==========\r\n")
            } catch (_: Throwable) {}
        }
    }

    private fun lookup(word: String) {
        val s = ReaderUi.Sheet(this, word.take(40)) { closeSheet() }
        val body = ReaderUi.text(this, "Looking up…", 16f)
        s.body.addView(body)
        showSheet(s)
        io.execute {
            ReaderDb.get(this).addLookup(word)
            val res = Dictionaries.lookup(this, word)
            main.post {
                if (res.isEmpty()) {
                    body.text = if (Dictionaries.list(this).isEmpty())
                        "No offline dictionary installed. Copy StarDict files (.ifo, .idx, .dict.dz) into koreader/data/dict or Pocket OS/Dictionaries."
                    else "“$word” was not found in your dictionaries."
                    s.body.addView(ReaderUi.button(this, "Look up in another app") { externalLookup(word) }.withTopMargin())
                } else {
                    body.text = ""
                    for ((name, html) in res) {
                        s.body.addView(ReaderUi.label(this, name))
                        @Suppress("DEPRECATION")
                        s.body.addView(ReaderUi.text(this, Html.fromHtml(html), 16f))
                    }
                }
            }
        }
    }

    /** Fallback lookup: any installed dictionary app that handles PROCESS_TEXT or ColorDict's search intent. */
    private fun externalLookup(word: String) {
        val tries = listOf(
            Intent("colordict.intent.action.SEARCH").putExtra("EXTRA_QUERY", word),
            Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, word).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, word)
        )
        for (i in tries) if (i.resolveActivity(packageManager) != null) { try { startActivity(i); return } catch (_: Throwable) {} }
        Toast.makeText(this, "No dictionary app is installed.", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ menu

    private fun showMenu() {
        if (doc == null || menu != null) return
        val c = ReaderUi.column(this, 10).apply { setBackgroundColor(Color.WHITE); isClickable = true }
        c.addView(ReaderUi.text(this, book.title, 17f, true).apply { maxLines = 2 })
        c.addView(ReaderUi.text(this, "${chapterTitle()}  ·  ${(bookPercent() * 100).toInt()}%", 13f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 4), 0, ReaderUi.dp(context, 8)); maxLines = 1 })
        c.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Contents") { hideMenu(); showToc() },
            ReaderUi.button(this, "Go to") { hideMenu(); showGoTo() },
            ReaderUi.button(this, "Bookmarks") { hideMenu(); showAnnotations() }))
        val hasBm = page in bookmarkPages
        c.addView(ReaderUi.row(this,
            ReaderUi.button(this, if (hasBm) "Remove bookmark" else "Add bookmark") { hideMenu(); toggleBookmark() },
            ReaderUi.button(this, "Find") { hideMenu(); showFind() },
            ReaderUi.button(this, "Look up") { hideMenu(); showLookupInput() }).withTopMargin())
        c.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Font") { hideMenu(); showFontSettings() },
            ReaderUi.button(this, "Layout") { hideMenu(); showLayoutSettings() },
            ReaderUi.button(this, "Aids") { hideMenu(); showAidSettings() }).withTopMargin())
        c.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Sync") { hideMenu(); syncNow() },
            ReaderUi.button(this, "Finished") { hideMenu(); endOfBook() },
            ReaderUi.button(this, "Close book") { finish() }).withTopMargin())
        menu = c
        root.addView(c, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        val line = View(this).apply { setBackgroundColor(Color.BLACK); tag = "menuLine" }
        c.addView(line, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
    }

    private fun hideMenu() { menu?.let { root.removeView(it) }; menu = null }

    private fun showSheet(s: ReaderUi.Sheet) { closeSheet(); hideMenu(); sheet = s; s.attach(root) }
    private fun closeSheet() { sheet?.let { root.removeView(it.view) }; sheet = null }

    private fun View.withTopMargin(): View = this.also {
        it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ReaderUi.dp(this@ReaderActivity, 8) }
    }

    private fun showToc() {
        val d = doc ?: return
        val s = ReaderUi.Sheet(this, "Contents") { closeSheet() }
        if (d.toc.isEmpty()) {
            d.spine.forEachIndexed { i, it -> s.body.addView(ReaderUi.listItem(this, "Section ${i + 1}", it.href.substringAfterLast('/'), bold = i == spine, onClick = { closeSheet(); load(i, JSONObject()) })) }
        } else {
            val current = d.toc.lastOrNull { it.spine <= spine }
            for (t in d.toc) s.body.addView(ReaderUi.listItem(this, t.title, null, t.depth, t === current, {
                closeSheet(); load(t.spine, if (t.fragment != null) JSONObject().put("anchor", t.fragment) else JSONObject())
            }))
        }
        showSheet(s)
    }

    private fun showGoTo() {
        val d = doc ?: return
        val s = ReaderUi.Sheet(this, "Go to") { closeSheet() }
        val input = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "Percent (0–100)"; setText((bookPercent() * 100).toInt().toString()) }
        s.body.addView(ReaderUi.label(this, "Percent of book"))
        s.body.addView(input)
        s.body.addView(ReaderUi.button(this, "Go") {
            val p = (input.text.toString().toIntOrNull() ?: 0).coerceIn(0, 100) / 100.0
            closeSheet(); linkReturn = spine to xp; openAt(null, p)
        }.withTopMargin())
        s.body.addView(ReaderUi.label(this, "Page in this chapter (1–$pages)"))
        val pin = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText((page + 1).toString()) }
        s.body.addView(pin)
        s.body.addView(ReaderUi.button(this, "Go to page") {
            val p = ((pin.text.toString().toIntOrNull() ?: 1) - 1).coerceIn(0, pages - 1)
            closeSheet(); web.evaluateJavascript("Pocket.goPage($p)", null)
        }.withTopMargin())
        s.body.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Previous chapter") { closeSheet(); load((spine - 1).coerceAtLeast(0), JSONObject()) },
            ReaderUi.button(this, "Next chapter") { closeSheet(); load((spine + 1).coerceAtMost(d.spine.size - 1), JSONObject()) }).withTopMargin())
        showSheet(s)
    }

    private fun toggleBookmark() {
        val here = annotations.filter { it["pos0"] == null && it["page"] is String }
        if (page in bookmarkPages) {
            // Remove the bookmark(s) on this page.
            web.evaluateJavascript("Pocket.pagesOf(${JSONObject.quote(JSONArray(here.map { it["page"] }).toString())})") { r ->
                val pg = try { val a = JSONArray(JSONArray("[$r]").getString(0)); (0 until a.length()).map { a.getInt(it) } } catch (_: Throwable) { emptyList() }
                here.forEachIndexed { i, a -> if (pg.getOrNull(i) == page) {
                    annotations.remove(a); io.execute { ReaderDb.get(this).deleteAnnotation(book.md5, a["datetime"].toString()) } } }
                refreshBookmarkPages()
            }
            return
        }
        val p = xp ?: return
        val a = linkedMapOf<Any, Any?>("datetime" to stamp(), "page" to p, "chapter" to chapterTitle(), "text" to "in ${chapterTitle()}", "pageno" to globalPage().toLong())
        annotations += a; persistAnnotation(a); refreshBookmarkPages()
        Toast.makeText(this, "Bookmark added.", Toast.LENGTH_SHORT).show()
    }

    private fun showAnnotations() {
        val s = ReaderUi.Sheet(this, "Bookmarks & highlights") { closeSheet() }
        if (annotations.isEmpty()) s.body.addView(ReaderUi.text(this, "Nothing saved in this book yet. Add a bookmark from the menu, or hold a word to highlight.", 15f))
        for (a in annotations.sortedBy { (it["pos0"] ?: it["page"]).toString().let(::sortKey) }) {
            val isHl = a["pos0"] != null
            val main = if (isHl) "“${(a["text"] as? String)?.take(160)}”" else "Bookmark"
            val sub = listOfNotNull(a["chapter"] as? String, a["note"] as? String, a["datetime"] as? String).joinToString(" · ")
            s.body.addView(ReaderUi.listItem(this, main, sub, onClick = { closeSheet(); goToXp((a["pos0"] ?: a["page"]) as? String) },
                onLong = { if (isHl) { closeSheet(); annotationActions(a) } else { annotations.remove(a); io.execute { ReaderDb.get(this).deleteAnnotation(book.md5, a["datetime"].toString()) }; closeSheet(); refreshBookmarkPages() } }))
        }
        s.body.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Export clippings") { exportClippings() },
            ReaderUi.button(this, "All clippings") { startActivity(Intent(this, ClippingsActivity::class.java)) }).withTopMargin())
        showSheet(s)
    }

    private fun sortKey(xp: String): String = Regex("\\d+").replace(xp) { it.value.padStart(6, '0') }

    private fun goToXp(x: String?) {
        if (x == null) return
        linkReturn = spine to xp
        val frag = Regex("^/body/DocFragment\\[(\\d+)]").find(x)?.groupValues?.get(1)?.toIntOrNull() ?: return
        if (frag - 1 == spine) web.evaluateJavascript("Pocket.goXp(${JSONObject.quote(x)})", null) else load(frag - 1, JSONObject().put("xp", x))
    }

    private fun exportClippings() {
        io.execute {
            val dir = com.github.gezimos.inkos.pocket.data.PocketAccess.roots().firstOrNull()?.let { File(it, "Pocket OS/Clippings") }
            val msg = try {
                dir!!.mkdirs()
                val f = File(dir, book.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80) + ".md")
                val sb = StringBuilder("# ${book.title}\n\n")
                annotations.filter { it["pos0"] != null }.sortedBy { sortKey(it["pos0"].toString()) }.forEach { a ->
                    sb.append("> ${a["text"]}\n\n")
                    (a["note"] as? String)?.let { sb.append("$it\n\n") }
                    sb.append("— ${a["chapter"] ?: ""}, ${a["datetime"]}\n\n")
                }
                f.writeText(sb.toString()); "Saved to Pocket OS/Clippings/${f.name}"
            } catch (t: Throwable) { "Export failed: ${t.message}" }
            main.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }
    }

    private fun showFind() {
        val s = ReaderUi.Sheet(this, "Find in chapter") { closeSheet() }
        val input = EditText(this).apply { hint = "Word or phrase"; inputType = InputType.TYPE_CLASS_TEXT }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        s.body.addView(input)
        s.body.addView(ReaderUi.button(this, "Find") {
            val q = input.text.toString().trim(); if (q.length < 2) return@button
            web.evaluateJavascript("Pocket.find(${JSONObject.quote(q)})") { r ->
                results.removeAllViews()
                val a = try { JSONArray(JSONArray("[$r]").getString(0)) } catch (_: Throwable) { JSONArray() }
                if (a.length() == 0) results.addView(ReaderUi.text(this, "Not found in this chapter.", 15f))
                for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                    results.addView(ReaderUi.listItem(this, "…${o.optString("text")}…", null, onClick = { closeSheet(); goToXp(o.optString("xp")) })) }
            }
        }.withTopMargin())
        s.body.addView(results)
        showSheet(s)
    }

    private fun showLookupInput() {
        val s = ReaderUi.Sheet(this, "Dictionary") { closeSheet() }
        val input = EditText(this).apply { hint = "Word"; inputType = InputType.TYPE_CLASS_TEXT }
        s.body.addView(input)
        s.body.addView(ReaderUi.button(this, "Look up") { val w = input.text.toString(); if (w.isNotBlank()) lookup(w) }.withTopMargin())
        s.body.addView(ReaderUi.label(this, "Recent lookups"))
        io.execute { val h = ReaderDb.get(this).lookups().take(30); main.post { h.forEach { w -> s.body.addView(ReaderUi.listItem(this, w, null, onClick = { lookup(w) })) } } }
        showSheet(s)
    }

    private fun syncNow() {
        Toast.makeText(this, "Syncing with KOReader…", Toast.LENGTH_SHORT).show()
        endPageView(); saveLocal(); viewStart = now()
        KoreaderSync.flushBook(this, book, estTotal) { m -> main.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() } }
    }

    // ------------------------------------------------------------------ settings sheets

    private var perBook = false

    private fun change(f: (ReaderSettings) -> ReaderSettings) {
        settings = f(settings)
        if (perBook) ReaderSettings.saveForBook(this, book.md5, settings) else {
            // Global change: keep the book's own overrides, refresh the rest.
            val g = f(ReaderSettings.global(this)); ReaderSettings.saveGlobal(this, g)
            if (ReaderSettings.hasBookOverride(this, book.md5)) ReaderSettings.saveForBook(this, book.md5, settings)
        }
        val fonts = UserFonts.list(this).mapIndexed { i, ft -> ft.name to "${HOST}__font/$i" }
        web.evaluateJavascript("Pocket.relayout(${JSONObject.quote(settings.toJson(fonts, doc?.language))})", null)
        applyOrientation(); updateBars()
    }

    private fun scopeRow(s: ReaderUi.Sheet) {
        perBook = ReaderSettings.hasBookOverride(this, book.md5)
        s.body.addView(ReaderUi.choice(this, "Apply to", listOf("all" to "All books", "book" to "This book"), { if (perBook) "book" else "all" }) {
            perBook = it == "book"
            if (perBook) ReaderSettings.saveForBook(this, book.md5, settings)
            else { ReaderSettings.clearBook(this, book.md5); settings = ReaderSettings.global(this); change { x -> x } }
        })
    }

    private fun showFontSettings() {
        val s = ReaderUi.Sheet(this, "Font") { closeSheet() }
        scopeRow(s)
        val fonts = listOf("book" to "Book", "serif" to "Serif", "sans-serif" to "Sans", "monospace" to "Mono") + UserFonts.list(this).map { it.name to it.name }
        s.body.addView(ReaderUi.label(this, "Font family"))
        for ((k, lbl) in fonts) s.body.addView(ReaderUi.listItem(this, lbl + if (settings.fontFamily == k) "  ✓" else "", null, onClick = { change { it.copy(fontFamily = k) }; closeSheet(); showFontSettings() }))
        if (UserFonts.list(this).isEmpty()) s.body.addView(ReaderUi.text(this, "Add your own TTF/OTF fonts to a “Fonts” folder on storage.", 13f, color = ReaderUi.MUTED))
        s.body.addView(ReaderUi.label(this, "Size and weight"))
        s.body.addView(ReaderUi.stepper(this, "Font size", { "${settings.fontSize}" }, { change { it.copy(fontSize = (it.fontSize - 1).coerceAtLeast(10)) } }, { change { it.copy(fontSize = (it.fontSize + 1).coerceAtMost(40)) } }))
        s.body.addView(ReaderUi.choice(this, "Weight", listOf("normal" to "Regular", "medium" to "Medium", "bold" to "Bold"), { settings.weight }) { v -> change { it.copy(weight = v) } })
        s.body.addView(ReaderUi.choice(this, "Text darkness", listOf("normal" to "Normal", "dark" to "Dark", "darker" to "Darker"), { settings.darkness }) { v -> change { it.copy(darkness = v) } })
        s.body.addView(ReaderUi.stepper(this, "Word spacing", { "${settings.wordSpacing}" }, { change { it.copy(wordSpacing = (it.wordSpacing - 1).coerceAtLeast(-4)) } }, { change { it.copy(wordSpacing = (it.wordSpacing + 1).coerceAtMost(4)) } }))
        s.body.addView(ReaderUi.stepper(this, "Character spacing", { "${settings.letterSpacing}" }, { change { it.copy(letterSpacing = (it.letterSpacing - 1).coerceAtLeast(-5)) } }, { change { it.copy(letterSpacing = (it.letterSpacing + 1).coerceAtMost(5)) } }))
        showSheet(s)
    }

    private fun showLayoutSettings() {
        val s = ReaderUi.Sheet(this, "Layout") { closeSheet() }
        scopeRow(s)
        val lhs = listOf("book", "1.2", "1.3", "1.45", "1.6", "1.8", "2.0")
        s.body.addView(ReaderUi.stepper(this, "Line spacing", { if (settings.lineHeight == "book") "Book" else settings.lineHeight },
            { change { it.copy(lineHeight = lhs[(lhs.indexOf(it.lineHeight).coerceAtLeast(0) - 1).coerceAtLeast(0)]) } },
            { change { it.copy(lineHeight = lhs[(lhs.indexOf(it.lineHeight) + 1).coerceAtMost(lhs.size - 1)]) } }))
        s.body.addView(ReaderUi.choice(this, "Paragraph spacing", listOf("book" to "Book", "0" to "None", "0.5" to "Small", "1" to "Large"), { settings.paraSpacing }) { v -> change { it.copy(paraSpacing = v) } })
        s.body.addView(ReaderUi.stepper(this, "Side margins", { "${settings.margin}" }, { change { it.copy(margin = (it.margin - 2).coerceAtLeast(0)) } }, { change { it.copy(margin = (it.margin + 2).coerceAtMost(60)) } }))
        s.body.addView(ReaderUi.stepper(this, "Top/bottom margins", { "${settings.marginTop}" }, { change { it.copy(marginTop = (it.marginTop - 2).coerceAtLeast(0)) } }, { change { it.copy(marginTop = (it.marginTop + 2).coerceAtMost(60)) } }))
        s.body.addView(ReaderUi.choice(this, "Alignment", listOf("book" to "Book", "left" to "Left", "justify" to "Justify"), { settings.align }) { v -> change { it.copy(align = v) } })
        s.body.addView(ReaderUi.toggle(this, "Force paragraph indents", { settings.indent }) { v -> change { it.copy(indent = v) } })
        s.body.addView(ReaderUi.toggle(this, "Hyphenation", { settings.hyphenate }) { v -> change { it.copy(hyphenate = v) } })
        s.body.addView(ReaderUi.toggle(this, "Publisher colours and backgrounds", { settings.publisher }) { v -> change { it.copy(publisher = v) } })
        s.body.addView(ReaderUi.choice(this, "Images", listOf("gray" to "Gray", "bw" to "B&W", "placeholder" to "Alt text", "hide" to "Hide"), { settings.images }) { v -> change { it.copy(images = v) } })
        s.body.addView(ReaderUi.choice(this, "Theme", listOf("light" to "Light", "dark" to "Dark"), { settings.theme }) { v -> change { it.copy(theme = v) } })
        s.body.addView(ReaderUi.choice(this, "Orientation", listOf("portrait" to "Portrait", "landscape" to "Landscape", "reverse" to "Upside down"), { settings.orientation }) { v -> change { it.copy(orientation = v) } })
        s.body.addView(ReaderUi.label(this, "Status bars (all books)"))
        s.body.addView(ReaderUi.choice(this, "Top", listOf("chapter,clock" to "Chapter", "title,clock,battery" to "Title", "none" to "Off"), { settings.topBar }) { v -> change { it.copy(topBar = v) } })
        s.body.addView(ReaderUi.choice(this, "Bottom", listOf("page,percent,timeleft" to "Pages", "globalpage,bookleft" to "Book", "percent" to "%", "none" to "Off"), { settings.bottomBar }) { v -> change { it.copy(bottomBar = v) } })
        s.body.addView(ReaderUi.label(this, "Controls (all books)"))
        s.body.addView(ReaderUi.choice(this, "Tap zones", listOf("lr" to "Left/right", "tb" to "Top/bottom", "all" to "Any tap"), { settings.tapZones }) { v -> change { it.copy(tapZones = v) } })
        s.body.addView(ReaderUi.toggle(this, "Volume keys turn pages", { settings.volumeKeys }) { v -> change { it.copy(volumeKeys = v) } })
        s.body.addView(ReaderUi.toggle(this, "Hold page key for next chapter", { settings.longPressChapter }) { v -> change { it.copy(longPressChapter = v) } })
        s.body.addView(ReaderUi.choice(this, "Holding a word", listOf("menu" to "Menu", "lookup" to "Look up", "highlight" to "Highlight"), { settings.holdAction }) { v -> change { it.copy(holdAction = v) } })
        s.body.addView(ReaderUi.choice(this, "Full refresh", listOf("0" to "Never", "5" to "5 pages", "10" to "10 pages", "20" to "20"), { settings.fullRefreshEvery.toString() }) { v -> change { it.copy(fullRefreshEvery = v.toInt()) } })
        showSheet(s)
    }

    private fun showAidSettings() {
        val s = ReaderUi.Sheet(this, "Reading aids") { closeSheet() }
        scopeRow(s)
        s.body.addView(ReaderUi.toggle(this, "Focus Reading (bold the start of each word)", { settings.focus }) { v -> change { it.copy(focus = v) } })
        s.body.addView(ReaderUi.choice(this, "Bionic Reading fixation", listOf("0.0" to "Off", "0.3" to "Light", "0.45" to "Medium", "0.6" to "Strong"), { settings.bionic.toString() }) { v -> change { it.copy(bionic = v.toDouble()) } })
        s.body.addView(ReaderUi.toggle(this, "Guide Dots between words", { settings.guideDots }) { v -> change { it.copy(guideDots = v) } })
        s.body.addView(ReaderUi.choice(this, "Ruled lines", listOf("" to "Off", "light" to "Light", "medium" to "Medium", "dark" to "Dark"), { settings.ruled }) { v -> change { it.copy(ruled = v) } })
        s.body.addView(ReaderUi.text(this, "Aids change only how the page is drawn. Your positions, highlights and KOReader data are unaffected.", 13f, color = ReaderUi.MUTED).withTopMargin())
        showSheet(s)
    }
}
