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
import android.view.MotionEvent
import android.view.ScaleGestureDetector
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
import android.widget.SeekBar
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
        const val FONT_MIN = 10
        const val FONT_MAX = 40
        const val ZONE_TOP = 0.12
        const val ZONE_BOTTOM = 0.88
        const val ZONE_CORNER = 0.2
        const val ZONE_LEFT = 0.33
        val TOP_CYCLE = listOf("chapter,clock,battery" to "Chapter, clock, battery", "title,clock,battery" to "Book title, clock, battery",
            "chapter,percent" to "Chapter and progress", "clock,battery" to "Clock and battery")
        val BOTTOM_CYCLE = listOf("page,percent" to "Page in chapter", "globalpage,percent" to "Page in book",
            "timeleft,percent" to "Time left in chapter", "bookleft,percent" to "Time left in book", "percent,clock" to "Progress and clock")
        val TOP_ITEMS = listOf("title" to "Title", "chapter" to "Chapter", "clock" to "Clock", "battery" to "Battery", "percent" to "Progress")
        val BOTTOM_ITEMS = listOf("page" to "Page", "globalpage" to "Book page", "percent" to "Progress", "timeleft" to "Chapter time",
            "bookleft" to "Book time", "clock" to "Clock", "battery" to "Battery")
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
    private lateinit var topBarView: View
    private lateinit var bottomBarView: View
    private lateinit var zoomBadge: TextView
    private var menu: View? = null
    private var aaPanel: View? = null
    private var tour: View? = null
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
                    perBook = ReaderSettings.hasBookOverride(this, md5)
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
        topBarView = top; bottomBarView = bottom
        // Tap a bar to switch what it shows (Kindle-style); hold it to customise or hide it.
        top.isClickable = true; bottom.isClickable = true
        top.setOnClickListener { cycleBar(true) }
        bottom.setOnClickListener { cycleBar(false) }
        top.setOnLongClickListener { showAa("display"); true }
        bottom.setOnLongClickListener { showAa("display"); true }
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
        // Two fingers = pinch to resize text; the WebView gets a cancel so no tap or word selection fires.
        val scaler = ScaleGestureDetector(this, PinchListener())
        web.setOnTouchListener { _, e ->
            val pinchOn = this::settings.isInitialized && settings.pinchZoom && doc != null
            if (pinchOn) scaler.onTouchEvent(e)
            if (pinchOn && e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && !pinching) {
                pinching = true
                val c = MotionEvent.obtain(e); c.action = MotionEvent.ACTION_CANCEL; web.onTouchEvent(c); c.recycle()
            }
            if (pinching) {
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false
                true
            } else e.actionMasked == MotionEvent.ACTION_MOVE && !web.selecting
        }
        col.addView(top)
        col.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(bottom)
        root.addView(col)
        bookmarkMark = ReaderUi.text(this, "▼", 14f, true).apply { visibility = View.GONE }
        root.addView(bookmarkMark, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            rightMargin = ReaderUi.dp(this@ReaderActivity, 4) })
        zoomBadge = ReaderUi.text(this, "", 22f, true, ReaderUi.PAPER).apply {
            visibility = View.GONE; gravity = Gravity.CENTER
            background = ReaderUi.outline(this@ReaderActivity, true)
            setPadding(ReaderUi.dp(context, 22), ReaderUi.dp(context, 14), ReaderUi.dp(context, 22), ReaderUi.dp(context, 14))
        }
        root.addView(zoomBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
        hideSystemBars()
    }

    /** Full-screen reading: Android's status and navigation bars are hidden; a swipe from the edge shows them briefly. */
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // ------------------------------------------------------------------ pinch to resize text

    private var pinching = false
    private var pinchBase = 0
    private var pinchScale = 1f
    private var pinchTarget = 0

    private inner class PinchListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            if (doc == null) return false
            hideMenu(); closeAa()
            pinchBase = settings.fontSize; pinchScale = 1f; pinchTarget = pinchBase
            zoomBadge.text = "Text size  $pinchBase"; zoomBadge.visibility = View.VISIBLE
            return true
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            pinchScale *= d.scaleFactor
            val t = Math.round(pinchBase * pinchScale).coerceIn(FONT_MIN, FONT_MAX)
            // E-Ink: only redraw the badge when the number actually changes.
            if (t != pinchTarget) { pinchTarget = t; zoomBadge.text = "Text size  $t" }
            return true
        }
        override fun onScaleEnd(d: ScaleGestureDetector) {
            zoomBadge.visibility = View.GONE
            if (pinchTarget != settings.fontSize) change { it.copy(fontSize = pinchTarget) }
        }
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
            showTourIfFirstTime()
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
            if (tour != null) return@post
            if (menu != null) { hideMenu(); return@post }
            if (aaPanel != null) { closeAa(); return@post }
            web.evaluateJavascript("Pocket.annotationAt($x,$y)") { r ->
                val i = r?.toIntOrNull() ?: -1
                val visible = annotations.filter { it["pos0"] != null }
                if (i >= 0 && i < visible.size) annotationActions(visible[i]) else tapZone(fx, fy)
            }
        }

        @JavascriptInterface fun onLink(href: String, note: String, isNoteref: Boolean) = main.post { link(href, note, isNoteref) }
    }

    /**
     * Tap map (see the first-run guide): top band = menu, top-right corner = bookmark, bottom band = text settings (Aa),
     * the rest turns pages: left third back, right two thirds forward (or top/bottom, or any tap).
     */
    private fun tapZone(fx: Double, fy: Double) {
        when (zoneAt(fx, fy)) {
            "bookmark" -> toggleBookmark()
            "menu" -> showMenu()
            "aa" -> showAa(null)
            "prev" -> if (settings.touchPaging) prev() else pagingOffHint()
            else -> if (settings.touchPaging) next() else pagingOffHint()
        }
    }

    private fun zoneAt(fx: Double, fy: Double): String = when {
        fy < ZONE_TOP && fx > 1 - ZONE_CORNER -> "bookmark"
        fy < ZONE_TOP -> "menu"
        fy > ZONE_BOTTOM -> "aa"
        settings.tapZones == "all" -> "next"
        settings.tapZones == "tb" -> if (fy < 0.45) "prev" else "next"
        fx < ZONE_LEFT -> "prev"
        else -> "next"
    }

    private var pagingHintShown = false
    private fun pagingOffHint() {
        if (pagingHintShown) return
        pagingHintShown = true
        Toast.makeText(this, "Tap-to-turn is off. Use the page keys, or turn it on in Aa › Display.", Toast.LENGTH_LONG).show()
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
            "timeleft" -> secondsPerPage()?.let { "${fmtLeft(it * (pages - page - 1).coerceAtLeast(0))} left in chapter" } ?: "Learning your pace…"
            "bookleft" -> secondsPerPage()?.let { "${fmtLeft(it * (estTotal - globalPage()).coerceAtLeast(0))} left in book" } ?: "Learning your pace…"
            else -> null
        }
        val topItems = if (settings.topBarOn) settings.topBar.split(',').filter { it.isNotBlank() && it != "none" } else emptyList()
        val botItems = if (settings.bottomBarOn) settings.bottomBar.split(',').filter { it.isNotBlank() && it != "none" } else emptyList()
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

    /** One tap on a bar: next preset (Kindle's tap-to-cycle reading progress). */
    private fun cycleBar(top: Boolean) {
        if (doc == null) return
        val cycle = if (top) TOP_CYCLE else BOTTOM_CYCLE
        val cur = if (top) settings.topBar else settings.bottomBar
        val nextIdx = (cycle.indexOfFirst { it.first == cur } + 1) % cycle.size
        val (v, name) = cycle[nextIdx]
        change { if (top) it.copy(topBar = v) else it.copy(bottomBar = v) }
        Toast.makeText(this, "${if (top) "Top" else "Bottom"} bar: $name. Hold to customise.", Toast.LENGTH_SHORT).show()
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
        if (dir != 0 && doc != null && sheet == null && tour == null) {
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
                tour != null -> {}
                sheet != null -> closeSheet()
                aaPanel != null -> closeAa()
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

    // ------------------------------------------------------------------ menu (Kindle-style: toolbar on top, position at the bottom)

    private fun showMenu() {
        if (doc == null || menu != null) return
        closeAa()
        val d = doc!!
        val dp = { v: Int -> ReaderUi.dp(this, v) }
        val overlay = FrameLayout(this).apply { isClickable = true; setOnClickListener { hideMenu() } }

        // Top: toolbar
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); isClickable = true }
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(2)) }
        tools.addView(ReaderUi.iconButton(this, "back", "Close") { finish() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tools.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.4f))
        val marked = page in bookmarkPages
        for ((ic, cap, act) in listOf<Triple<String, String, () -> Unit>>(
            Triple("toc", "Contents") { hideMenu(); showToc() },
            Triple("search", "Search") { hideMenu(); showFind() },
            Triple("aa", "Aa") { hideMenu(); showAa(null) },
            Triple(if (marked) "bookmark_on" else "bookmark", "Bookmark") { hideMenu(); toggleBookmark() },
            Triple("more", "More") { hideMenu(); showMore() })) {
            tools.addView(ReaderUi.iconButton(this, ic, cap, onClick = act), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        top.addView(tools)
        top.addView(ReaderUi.text(this, book.title, 15f, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(14), dp(4), dp(14), dp(8)) })
        top.addView(View(this).apply { setBackgroundColor(Color.BLACK) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        overlay.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Bottom: where you are + a position slider + chapter jumps
        val bottom = ReaderUi.column(this, 12).apply { setBackgroundColor(Color.WHITE); isClickable = true }
        bottom.addView(View(this).apply { setBackgroundColor(Color.BLACK) }, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        bottom.addView(ReaderUi.text(this, chapterTitle(), 14f, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(8), 0, 0) })
        val where = ReaderUi.text(this, "Page ${page + 1} of $pages in chapter  ·  ${(bookPercent() * 100).toInt()}% of book", 13f, color = ReaderUi.MUTED).apply { setPadding(0, dp(4), 0, dp(4)) }
        bottom.addView(where)
        val bar = SeekBar(this).apply {
            max = 1000; progress = (bookPercent() * 1000).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(Color.BLACK)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.BLACK)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF999999.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) where.text = "Go to ${v / 10}% of book  ·  release to jump" }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) { hideMenu(); linkReturn = spine to xp; openAt(null, sb.progress / 1000.0) }
            })
        }
        bottom.addView(bar)
        bottom.addView(ReaderUi.row(this,
            ReaderUi.iconButton(this, "prev_ch", "Chapter") { hideMenu(); load((if (page > 0) spine else spine - 1).coerceAtLeast(0), JSONObject().put("fraction", 0)) },
            ReaderUi.iconButton(this, "goto", "Go to") { hideMenu(); showGoTo() },
            ReaderUi.iconButton(this, "notes", "Notes") { hideMenu(); showAnnotations() },
            ReaderUi.iconButton(this, "next_ch", "Chapter") { hideMenu(); if (spine < d.spine.size - 1) load(spine + 1, JSONObject().put("fraction", 0)) else endOfBook() }))
        overlay.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        menu = overlay
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showMore() {
        val s = ReaderUi.Sheet(this, "More") { closeSheet() }
        fun item(ic: String, main: String, sub: String?, act: () -> Unit) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            r.addView(android.widget.ImageView(this).apply { setImageDrawable(ReaderUi.icon(this@ReaderActivity, ic)) },
                LinearLayout.LayoutParams(ReaderUi.dp(this, 24), ReaderUi.dp(this, 24)).apply { rightMargin = ReaderUi.dp(this@ReaderActivity, 12) })
            r.addView(ReaderUi.listItem(this, main, sub, onClick = act), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.isClickable = true; r.setOnClickListener { act() }
            s.body.addView(r)
        }
        item("goto", "Go to page or percent", null) { closeSheet(); showGoTo() }
        item("notes", "Notes and highlights", "${annotations.size} in this book") { closeSheet(); showAnnotations() }
        item("lookup", "Look up a word", "Offline dictionaries and history") { closeSheet(); showLookupInput() }
        item("settings", if (settings.touchPaging) "Turn off tap-to-turn" else "Turn on tap-to-turn",
            if (settings.touchPaging) "Only the page keys will turn pages" else "Taps on the page turn pages again") {
            change { it.copy(touchPaging = !it.touchPaging) }; closeSheet()
            Toast.makeText(this, if (settings.touchPaging) "Tap-to-turn is on." else "Tap-to-turn is off. Menu taps still work.", Toast.LENGTH_SHORT).show()
        }
        item("sync", "Sync with KOReader now", "Position, highlights and reading time") { closeSheet(); syncNow() }
        item("done", "Mark as finished", null) { closeSheet(); endOfBook() }
        item("help", "Reader guide", "How everything works") { closeSheet(); showGuide() }
        item("tab_display", "Show the tap guide again", null) { closeSheet(); showTour() }
        item("settings", "Reader and sync settings", "KOReader, KOSync, dictionaries") { closeSheet(); startActivity(Intent(this, ReaderSettingsActivity::class.java)) }
        showSheet(s)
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

    // ------------------------------------------------------------------ "Aa": one settings panel, page stays visible above it

    private var perBook = false
    private var aaTab = "font"

    private fun change(f: (ReaderSettings) -> ReaderSettings) {
        settings = f(settings)
        if (perBook) {
            ReaderSettings.saveForBook(this, book.md5, settings)
            ReaderSettings.saveGlobal(this, settings.globalsInto(ReaderSettings.global(this)))
        } else {
            ReaderSettings.saveGlobal(this, settings)
        }
        val fonts = UserFonts.list(this).mapIndexed { i, ft -> ft.name to "${HOST}__font/$i" }
        web.evaluateJavascript("Pocket.relayout(${JSONObject.quote(settings.toJson(fonts, doc?.language))})", null)
        applyOrientation(); updateBars()
    }

    private fun closeAa() { aaPanel?.let { root.removeView(it) }; aaPanel = null }

    /** The text and display panel. [tab] null = last used. Covers the lower part of the screen so changes show live above. */
    private fun showAa(tab: String?) {
        if (doc == null) return
        hideMenu(); closeSheet(); closeAa()
        if (tab != null) aaTab = tab
        val dp = { v: Int -> ReaderUi.dp(this, v) }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); isClickable = true }
        panel.addView(View(this).apply { setBackgroundColor(Color.BLACK) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2))
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(4)) }
        for ((k, ic, cap) in listOf(Triple("font", "tab_font", "Font"), Triple("layout", "tab_layout", "Layout"),
                Triple("aids", "tab_aids", "Aids"), Triple("display", "tab_display", "Display"))) {
            tabs.addView(ReaderUi.iconButton(this, ic, cap, k == aaTab) { aaTab = k; showAa(k) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(4) })
        }
        tabs.addView(ReaderUi.button(this, "Done") { closeAa() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(4) })
        panel.addView(tabs)
        val body = ReaderUi.column(this, 14).apply { setPadding(dp(14), dp(4), dp(14), dp(14)) }
        if (aaTab != "display") {
            body.addView(ReaderUi.choice(this, "Apply to", listOf("all" to "All books", "book" to "Only this book"), { if (perBook) "book" else "all" }) {
                perBook = it == "book"
                if (perBook) ReaderSettings.saveForBook(this, book.md5, settings)
                else { ReaderSettings.clearBook(this, book.md5); settings = ReaderSettings.global(this); change { x -> x } }
            })
        }
        when (aaTab) {
            "font" -> fontTab(body)
            "layout" -> layoutTab(body)
            "aids" -> aidsTab(body)
            else -> displayTab(body)
        }
        panel.addView(android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = true; addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        aaPanel = panel
        val h = (root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) * 58 / 100
        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h, Gravity.BOTTOM))
    }

    private val STYLES = listOf(
        "compact" to "Compact", "standard" to "Standard", "large" to "Large", "easy" to "Easy read")

    private fun styleOf(s: ReaderSettings): String = when {
        s.fontSize == 15 && s.lineHeight == "1.3" && s.margin == 10 -> "compact"
        s.fontSize == 17 && s.lineHeight == "1.45" && s.margin == 18 && s.weight == "normal" -> "standard"
        s.fontSize == 21 && s.lineHeight == "1.6" && s.margin == 18 -> "large"
        s.fontSize == 22 && s.lineHeight == "1.8" && s.weight == "medium" -> "easy"
        else -> ""
    }

    private fun applyStyle(k: String) = change {
        when (k) {
            "compact" -> it.copy(fontSize = 15, lineHeight = "1.3", margin = 10, marginTop = 6, weight = "normal", letterSpacing = 0, wordSpacing = 0)
            "large" -> it.copy(fontSize = 21, lineHeight = "1.6", margin = 18, marginTop = 10, weight = "normal", letterSpacing = 0, wordSpacing = 0)
            "easy" -> it.copy(fontSize = 22, lineHeight = "1.8", margin = 18, marginTop = 10, weight = "medium", darkness = "darker", letterSpacing = 1, wordSpacing = 1, align = "left")
            else -> it.copy(fontSize = 17, lineHeight = "1.45", margin = 18, marginTop = 10, weight = "normal", letterSpacing = 0, wordSpacing = 0)
        }
    }

    private fun fontTab(b: LinearLayout) {
        b.addView(ReaderUi.choice(this, "Quick styles", STYLES, { styleOf(settings) }) { applyStyle(it); showAa("font") })
        // Size: big A− / A+ with the number between them; pinching the page does the same.
        val size = ReaderUi.text(this, "${settings.fontSize}", 22f, true).apply { gravity = Gravity.CENTER }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ReaderUi.outline(this@ReaderActivity) }
        row.addView(ReaderUi.iconButton(this, "font_small", "Smaller") { change { it.copy(fontSize = (it.fontSize - 1).coerceAtLeast(FONT_MIN)) }; size.text = "${settings.fontSize}" },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(size, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ReaderUi.iconButton(this, "font_large", "Larger") { change { it.copy(fontSize = (it.fontSize + 1).coerceAtMost(FONT_MAX)) }; size.text = "${settings.fontSize}" },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        b.addView(ReaderUi.text(this, "Text size", 14f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 8), 0, ReaderUi.dp(context, 4)) })
        b.addView(row)
        b.addView(ReaderUi.text(this, "Tip: pinch the page with two fingers to resize.", 12f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 4), 0, 0) })

        // Typefaces shown in their own face.
        b.addView(ReaderUi.text(this, "Typeface", 14f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 12), 0, ReaderUi.dp(context, 2)) })
        val user = UserFonts.list(this)
        val faces = listOf(Triple("book", "Book's own", android.graphics.Typeface.SERIF), Triple("serif", "Serif", android.graphics.Typeface.SERIF),
            Triple("sans-serif", "Sans", android.graphics.Typeface.SANS_SERIF), Triple("monospace", "Mono", android.graphics.Typeface.MONOSPACE)) +
            user.map { f -> Triple(f.name, f.name, try { android.graphics.Typeface.createFromFile(f.file) } catch (_: Throwable) { android.graphics.Typeface.SERIF }) }
        faces.chunked(2).forEach { pair ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, (k, lbl, tf) ->
                val on = settings.fontFamily == k
                r.addView(ReaderUi.button(this, "Aa  $lbl", on) { change { it.copy(fontFamily = k) }; showAa("font") }.apply { typeface = tf; maxLines = 1 },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) leftMargin = ReaderUi.dp(this@ReaderActivity, 6); topMargin = ReaderUi.dp(this@ReaderActivity, 6) })
            }
            if (pair.size == 1) r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = ReaderUi.dp(this@ReaderActivity, 6) })
            b.addView(r)
        }
        if (user.isEmpty()) b.addView(ReaderUi.text(this, "Add your own TTF or OTF files to a “Fonts” folder to see them here.", 12f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 6), 0, 0) })

        b.addView(ReaderUi.choice(this, "Weight", listOf("normal" to "Regular", "medium" to "Medium", "bold" to "Bold"), { settings.weight }) { v -> change { it.copy(weight = v) } }.withTopMargin())
        b.addView(ReaderUi.choice(this, "Contrast", listOf("normal" to "Normal", "dark" to "Dark", "darker" to "Darker"), { settings.darkness }) { v -> change { it.copy(darkness = v) } })
        b.addView(ReaderUi.stepper(this, "Word spacing", { "${settings.wordSpacing}" }, { change { it.copy(wordSpacing = (it.wordSpacing - 1).coerceAtLeast(-4)) } }, { change { it.copy(wordSpacing = (it.wordSpacing + 1).coerceAtMost(4)) } }))
        b.addView(ReaderUi.stepper(this, "Letter spacing", { "${settings.letterSpacing}" }, { change { it.copy(letterSpacing = (it.letterSpacing - 1).coerceAtLeast(-5)) } }, { change { it.copy(letterSpacing = (it.letterSpacing + 1).coerceAtMost(5)) } }))
    }

    private fun layoutTab(b: LinearLayout) {
        b.addView(ReaderUi.iconChoice(this, "Line spacing", listOf(Triple("book", "lh_book", "Book"), Triple("1.2", "lh_tight", "Tight"),
            Triple("1.45", "lh_normal", "Normal"), Triple("1.8", "lh_loose", "Loose"), Triple("2.0", "lh_xloose", "Extra")), { settings.lineHeight }) { v -> change { it.copy(lineHeight = v) } })
        b.addView(ReaderUi.iconChoice(this, "Margins", listOf(Triple("narrow", "mg_narrow", "Narrow"), Triple("normal", "mg_normal", "Normal"), Triple("wide", "mg_wide", "Wide")),
            { when { settings.margin <= 10 -> "narrow"; settings.margin <= 24 -> "normal"; else -> "wide" } }) { v ->
            change { when (v) { "narrow" -> it.copy(margin = 8, marginTop = 6); "wide" -> it.copy(margin = 32, marginTop = 16); else -> it.copy(margin = 18, marginTop = 10) } } })
        b.addView(ReaderUi.iconChoice(this, "Alignment", listOf(Triple("book", "align_book", "Book"), Triple("left", "align_left", "Left"), Triple("justify", "align_justify", "Justified")),
            { settings.align }) { v -> change { it.copy(align = v) } })
        b.addView(ReaderUi.iconChoice(this, "Page", listOf(Triple("light", "light", "Light"), Triple("dark", "dark", "Dark")), { settings.theme }) { v -> change { it.copy(theme = v) } })
        b.addView(ReaderUi.iconChoice(this, "Orientation", listOf(Triple("portrait", "portrait", "Portrait"), Triple("landscape", "landscape", "Landscape"), Triple("reverse", "reverse", "Flipped")),
            { settings.orientation }) { v -> change { it.copy(orientation = v) } })
        b.addView(ReaderUi.choice(this, "Paragraph spacing", listOf("book" to "Book", "0" to "None", "0.5" to "Small", "1" to "Large"), { settings.paraSpacing }) { v -> change { it.copy(paraSpacing = v) } })
        b.addView(ReaderUi.choice(this, "Images", listOf("gray" to "Gray", "bw" to "B&W", "placeholder" to "Text", "hide" to "Hide"), { settings.images }) { v -> change { it.copy(images = v) } })
        b.addView(ReaderUi.toggle(this, "Hyphenation", { settings.hyphenate }) { v -> change { it.copy(hyphenate = v) } })
        b.addView(ReaderUi.toggle(this, "Indent every paragraph", { settings.indent }) { v -> change { it.copy(indent = v) } })
        b.addView(ReaderUi.toggle(this, "Publisher styles", { settings.publisher }) { v -> change { it.copy(publisher = v) } })
        b.addView(ReaderUi.text(this, "Fine margins", 14f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 10), 0, 0) })
        b.addView(ReaderUi.stepper(this, "Sides", { "${settings.margin}" }, { change { it.copy(margin = (it.margin - 2).coerceAtLeast(0)) } }, { change { it.copy(margin = (it.margin + 2).coerceAtMost(60)) } }))
        b.addView(ReaderUi.stepper(this, "Top and bottom", { "${settings.marginTop}" }, { change { it.copy(marginTop = (it.marginTop - 2).coerceAtLeast(0)) } }, { change { it.copy(marginTop = (it.marginTop + 2).coerceAtMost(60)) } }))
    }

    private fun aidsTab(b: LinearLayout) {
        b.addView(ReaderUi.toggle(this, "Focus Reading: bold the start of each word", { settings.focus }) { v -> change { it.copy(focus = v) } })
        b.addView(ReaderUi.choice(this, "Bionic fixation", listOf("0.0" to "Off", "0.3" to "Light", "0.45" to "Medium", "0.6" to "Strong"), { settings.bionic.toString() }) { v -> change { it.copy(bionic = v.toDouble()) } })
        b.addView(ReaderUi.toggle(this, "Guide Dots between words", { settings.guideDots }) { v -> change { it.copy(guideDots = v) } })
        b.addView(ReaderUi.choice(this, "Ruled lines", listOf("" to "Off", "light" to "Light", "medium" to "Medium", "dark" to "Dark"), { settings.ruled }) { v -> change { it.copy(ruled = v) } })
        b.addView(ReaderUi.text(this, "Aids only change how the page looks. Your place, highlights and KOReader data stay the same.", 12f, color = ReaderUi.MUTED).withTopMargin())
    }

    private fun displayTab(b: LinearLayout) {
        b.addView(ReaderUi.text(this, "These apply to every book. Tip: tap a bar while reading to switch what it shows, hold it to come here.", 12f, color = ReaderUi.MUTED))
        fun barBlock(top: Boolean) {
            val name = if (top) "Top bar" else "Bottom bar"
            b.addView(ReaderUi.label(this, name))
            b.addView(ReaderUi.toggle(this, "Show the $name".lowercase().replaceFirstChar { it.uppercase() }, { if (top) settings.topBarOn else settings.bottomBarOn }) { v ->
                change { if (top) it.copy(topBarOn = v) else it.copy(bottomBarOn = v) } })
            val all = if (top) TOP_ITEMS else BOTTOM_ITEMS
            b.addView(ReaderUi.text(this, "Shows (first item on the left)", 13f, color = ReaderUi.MUTED).apply { setPadding(0, ReaderUi.dp(context, 6), 0, 0) })
            b.addView(ReaderUi.chips(this, all, { k -> (if (top) settings.topBar else settings.bottomBar).split(',').contains(k) }) { k ->
                val cur = (if (top) settings.topBar else settings.bottomBar).split(',').filter { it.isNotBlank() }.toMutableSet()
                if (!cur.remove(k)) cur.add(k)
                val v = all.map { it.first }.filter { it in cur }.joinToString(",")
                if (v.isEmpty()) { Toast.makeText(this, "Keep at least one item, or turn the bar off.", Toast.LENGTH_SHORT).show(); return@chips }
                change { if (top) it.copy(topBar = v, topBarOn = true) else it.copy(bottomBar = v, bottomBarOn = true) }
            })
        }
        barBlock(true); barBlock(false)
        b.addView(ReaderUi.stepper(this, "Bar text size", { "${settings.statusSize}" }, { change { it.copy(statusSize = (it.statusSize - 1).coerceAtLeast(9)) } }, { change { it.copy(statusSize = (it.statusSize + 1).coerceAtMost(18)) } }).withTopMargin())

        b.addView(ReaderUi.label(this, "Touch and keys"))
        b.addView(ReaderUi.toggle(this, "Tap to turn pages", { settings.touchPaging }) { v -> change { it.copy(touchPaging = v) } })
        b.addView(ReaderUi.choice(this, "Turn pages by tapping", listOf("lr" to "Left / right", "tb" to "Top / bottom", "all" to "Anywhere"), { settings.tapZones }) { v -> change { it.copy(tapZones = v) } })
        b.addView(ReaderUi.toggle(this, "Pinch to resize text", { settings.pinchZoom }) { v -> change { it.copy(pinchZoom = v) } })
        b.addView(ReaderUi.toggle(this, "Volume keys turn pages", { settings.volumeKeys }) { v -> change { it.copy(volumeKeys = v) } })
        b.addView(ReaderUi.toggle(this, "Hold a page key to skip a chapter", { settings.longPressChapter }) { v -> change { it.copy(longPressChapter = v) } })
        b.addView(ReaderUi.choice(this, "Holding a word", listOf("menu" to "Menu", "lookup" to "Look up", "highlight" to "Highlight"), { settings.holdAction }) { v -> change { it.copy(holdAction = v) } })
        b.addView(ReaderUi.choice(this, "Full refresh", listOf("0" to "Never", "5" to "5 pages", "10" to "10", "20" to "20"), { settings.fullRefreshEvery.toString() }) { v -> change { it.copy(fullRefreshEvery = v.toInt()) } })
        b.addView(ReaderUi.row(this,
            ReaderUi.button(this, "Show tap guide") { closeAa(); showTour() },
            ReaderUi.button(this, "Reader guide") { closeAa(); showGuide() }).withTopMargin())
    }

    // ------------------------------------------------------------------ first-run guide

    private fun tourDone() = getSharedPreferences("pocket_reader", MODE_PRIVATE).getBoolean("tour_done", false)

    private fun showTourIfFirstTime() { if (!tourDone()) main.postDelayed({ if (!isFinishing && doc != null) showTour() }, 400) }

    private fun showTour() {
        if (tour != null || doc == null) return
        hideMenu(); closeAa(); closeSheet()
        val webRect = android.graphics.Rect(web.left, web.top, web.right, web.bottom)
        val topRect = if (topBarView.visibility == View.VISIBLE) android.graphics.Rect(0, topBarView.top, root.width, topBarView.bottom) else null
        val botRect = if (bottomBarView.visibility == View.VISIBLE) android.graphics.Rect(0, bottomBarView.top, root.width, bottomBarView.bottom) else null
        val v = ReaderTour(this, webRect, topRect, botRect, settings.tapZones, settings.touchPaging) {
            tour?.let { root.removeView(it) }; tour = null
            getSharedPreferences("pocket_reader", MODE_PRIVATE).edit().putBoolean("tour_done", true).apply()
        }
        tour = v
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showGuide() {
        val s = ReaderUi.Sheet(this, "Reader guide") { closeSheet() }
        for ((h, body) in ReaderTour.GUIDE) {
            s.body.addView(ReaderUi.label(this, h))
            s.body.addView(ReaderUi.text(this, body, 15f).apply { setLineSpacing(0f, 1.25f) })
        }
        s.body.addView(ReaderUi.button(this, "Show the tap guide") { closeSheet(); showTour() }.withTopMargin())
        showSheet(s)
    }
}
