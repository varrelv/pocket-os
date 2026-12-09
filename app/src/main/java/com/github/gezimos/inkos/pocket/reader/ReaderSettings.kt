package com.github.gezimos.inkos.pocket.reader

import android.content.Context
import com.github.gezimos.inkos.pocket.data.PocketAccess
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Reader preferences. Global defaults live in SharedPreferences; a book can override the layout keys
 * ([BOOK_KEYS], CrossInk's "per-book" set) in pocket_reader.db. Status bars, controls and refresh are always global.
 */
data class ReaderSettings(
    val fontSize: Int = 17,
    val fontFamily: String = "book",          // book | serif | sans-serif | monospace | user font name
    val lineHeight: String = "1.45",          // book | 1.2 … 2.0
    val margin: Int = 18,
    val marginTop: Int = 10,
    val align: String = "justify",            // book | left | justify
    val wordSpacing: Int = 0,                 // -4 … +4
    val letterSpacing: Int = 0,               // -5 … +5
    val paraSpacing: String = "book",         // book | 0 | 0.5 | 1
    val indent: Boolean = false,              // force paragraph indents
    val weight: String = "normal",            // normal | medium | bold
    val darkness: String = "dark",            // normal | dark | darker
    val theme: String = "light",              // light | dark
    val publisher: Boolean = true,            // keep the book's own colours/backgrounds
    val hyphenate: Boolean = true,
    val images: String = "gray",              // gray | bw | placeholder | hide
    val focus: Boolean = false,               // Focus Reading (CrossInk): bold the first half of each word
    val bionic: Double = 0.0,                 // Bionic Reading fixation 0 (off), 0.3, 0.4, 0.5, 0.6
    val guideDots: Boolean = false,
    val ruled: String = "",                   // "" | light | medium | dark
    // global only
    val topBar: String = "chapter,clock,battery", // items in display order: title, chapter, clock, battery, percent
    val bottomBar: String = "page,percent",   // page, globalpage, percent, timeleft, bookleft, clock, battery
    val topBarOn: Boolean = true,
    val bottomBarOn: Boolean = true,
    val tapZones: String = "lr",              // lr: left third back / right two-thirds forward; tb: top back; all: any tap forward
    val volumeKeys: Boolean = true,
    val touchPaging: Boolean = true,          // taps turn pages (off: only keys turn pages; menu zones still work)
    val pinchZoom: Boolean = true,            // pinch the page to change the font size
    val longPressChapter: Boolean = true,     // hold a page key: next/previous chapter
    val fullRefreshEvery: Int = 0,            // 0 = never; flash a full refresh every N page turns
    val orientation: String = "portrait",     // portrait | landscape | reverse
    val holdAction: String = "menu",          // menu | lookup | highlight (what a held word does)
    val statusSize: Int = 12
) {
    fun toJson(userFonts: List<Pair<String, String>>, lang: String?): String = JSONObject().apply {
        put("fontSize", fontSize); put("fontFamily", familyCss()); put("lineHeight", lineHeight); put("margin", margin)
        put("marginTop", marginTop); put("align", align); put("wordSpacing", wordSpacing); put("letterSpacing", letterSpacing)
        put("paraSpacing", paraSpacing); put("indent", indent); put("weight", weight); put("darkness", darkness); put("theme", theme)
        put("publisher", publisher); put("hyphenate", hyphenate); put("images", images); put("focus", focus); put("bionic", bionic)
        put("guideDots", guideDots); put("ruled", ruled); put("lang", lang ?: JSONObject.NULL)
        put("userFonts", JSONArray().apply { userFonts.forEach { (n, u) -> put(JSONObject().put("name", n).put("url", u)) } })
    }.toString()

    /** [g] with this object's always-global keys (display, bars, controls) copied in. */
    fun globalsInto(g: ReaderSettings) = g.copy(theme = theme, topBar = topBar, bottomBar = bottomBar, topBarOn = topBarOn,
        bottomBarOn = bottomBarOn, tapZones = tapZones, volumeKeys = volumeKeys, touchPaging = touchPaging, pinchZoom = pinchZoom,
        longPressChapter = longPressChapter, fullRefreshEvery = fullRefreshEvery, orientation = orientation, holdAction = holdAction,
        statusSize = statusSize)

    private fun familyCss() = when (fontFamily) {
        "book" -> "book"
        "serif", "sans-serif", "monospace" -> fontFamily
        else -> "\"$fontFamily\", serif"
    }

    companion object {
        private const val PREFS = "pocket_reader"
        val BOOK_KEYS = setOf("fontSize", "fontFamily", "lineHeight", "margin", "marginTop", "align", "wordSpacing", "letterSpacing",
            "paraSpacing", "indent", "weight", "darkness", "publisher", "hyphenate", "images", "focus", "bionic", "guideDots", "ruled")

        fun global(ctx: Context): ReaderSettings =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("global", null)?.let { fromJson(JSONObject(it), ReaderSettings()) } ?: ReaderSettings()

        fun saveGlobal(ctx: Context, s: ReaderSettings) =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("global", toStore(s, null).toString()).apply()

        fun forBook(ctx: Context, md5: String): ReaderSettings {
            val g = global(ctx)
            val j = ReaderDb.get(ctx).bookPrefs(md5) ?: return g
            return try { fromJson(JSONObject(j), g) } catch (_: Throwable) { g }
        }

        fun hasBookOverride(ctx: Context, md5: String) = ReaderDb.get(ctx).bookPrefs(md5) != null

        fun saveForBook(ctx: Context, md5: String, s: ReaderSettings) = ReaderDb.get(ctx).setBookPrefs(md5, toStore(s, BOOK_KEYS).toString())
        fun clearBook(ctx: Context, md5: String) = ReaderDb.get(ctx).setBookPrefs(md5, null)

        private fun toStore(s: ReaderSettings, only: Set<String>?): JSONObject {
            val all = JSONObject().apply {
                put("fontSize", s.fontSize); put("fontFamily", s.fontFamily); put("lineHeight", s.lineHeight); put("margin", s.margin)
                put("marginTop", s.marginTop); put("align", s.align); put("wordSpacing", s.wordSpacing); put("letterSpacing", s.letterSpacing)
                put("paraSpacing", s.paraSpacing); put("indent", s.indent); put("weight", s.weight); put("darkness", s.darkness)
                put("theme", s.theme); put("publisher", s.publisher); put("hyphenate", s.hyphenate); put("images", s.images)
                put("focus", s.focus); put("bionic", s.bionic); put("guideDots", s.guideDots); put("ruled", s.ruled)
                put("topBar", s.topBar); put("bottomBar", s.bottomBar); put("topBarOn", s.topBarOn); put("bottomBarOn", s.bottomBarOn); put("tapZones", s.tapZones); put("volumeKeys", s.volumeKeys); put("touchPaging", s.touchPaging); put("pinchZoom", s.pinchZoom)
                put("longPressChapter", s.longPressChapter); put("fullRefreshEvery", s.fullRefreshEvery); put("orientation", s.orientation)
                put("holdAction", s.holdAction); put("statusSize", s.statusSize)
            }
            if (only == null) return all
            return JSONObject().apply { only.forEach { k -> if (all.has(k)) put(k, all.get(k)) } }
        }

        fun fromJson(j: JSONObject, d: ReaderSettings) = ReaderSettings(
            fontSize = j.optInt("fontSize", d.fontSize), fontFamily = j.optString("fontFamily", d.fontFamily),
            lineHeight = j.optString("lineHeight", d.lineHeight), margin = j.optInt("margin", d.margin),
            marginTop = j.optInt("marginTop", d.marginTop), align = j.optString("align", d.align),
            wordSpacing = j.optInt("wordSpacing", d.wordSpacing), letterSpacing = j.optInt("letterSpacing", d.letterSpacing),
            paraSpacing = j.optString("paraSpacing", d.paraSpacing), indent = j.optBoolean("indent", d.indent),
            weight = j.optString("weight", d.weight), darkness = j.optString("darkness", d.darkness), theme = j.optString("theme", d.theme),
            publisher = j.optBoolean("publisher", d.publisher), hyphenate = j.optBoolean("hyphenate", d.hyphenate),
            images = j.optString("images", d.images), focus = j.optBoolean("focus", d.focus), bionic = j.optDouble("bionic", d.bionic),
            guideDots = j.optBoolean("guideDots", d.guideDots), ruled = j.optString("ruled", d.ruled),
            topBar = j.optString("topBar", d.topBar).takeIf { it != "none" && it.isNotBlank() } ?: d.topBar,
            bottomBar = j.optString("bottomBar", d.bottomBar).takeIf { it != "none" && it.isNotBlank() } ?: d.bottomBar,
            topBarOn = j.optBoolean("topBarOn", j.optString("topBar") != "none"), bottomBarOn = j.optBoolean("bottomBarOn", j.optString("bottomBar") != "none"),
            tapZones = j.optString("tapZones", d.tapZones), volumeKeys = j.optBoolean("volumeKeys", d.volumeKeys),
            touchPaging = j.optBoolean("touchPaging", d.touchPaging), pinchZoom = j.optBoolean("pinchZoom", d.pinchZoom),
            longPressChapter = j.optBoolean("longPressChapter", d.longPressChapter), fullRefreshEvery = j.optInt("fullRefreshEvery", d.fullRefreshEvery),
            orientation = j.optString("orientation", d.orientation), holdAction = j.optString("holdAction", d.holdAction),
            statusSize = j.optInt("statusSize", d.statusSize)
        )
    }
}

/**
 * Fonts the user supplies: TTF/OTF files in `Fonts`, `Pocket OS/Fonts` or `koreader/fonts` on storage. Pocket OS bundles
 * no font files of its own (so no font licence travels with the APK); the system serif/sans/mono families are built in.
 */
object UserFonts {
    data class Font(val name: String, val file: File)

    @Volatile private var cache: List<Font>? = null

    fun list(ctx: Context, refresh: Boolean = false): List<Font> {
        if (!refresh) cache?.let { return it }
        if (!PocketAccess.hasAllFiles(ctx)) return emptyList()
        val out = LinkedHashMap<String, Font>()
        for (root in PocketAccess.roots()) for (dir in listOf("Fonts", "fonts", "Pocket OS/Fonts", "koreader/fonts")) {
            val d = File(root, dir)
            d.walkTopDown().maxDepth(2).filter { it.isFile && (it.name.endsWith(".ttf", true) || it.name.endsWith(".otf", true)) }.forEach { f ->
                val family = f.nameWithoutExtension.replace(Regex("[-_ ]?(Regular|Bold|Italic|BoldItalic|Medium|Light|Book)$", RegexOption.IGNORE_CASE), "").replace('_', ' ').trim()
                if (family.isNotEmpty() && !out.containsKey(family) && !f.nameWithoutExtension.contains(Regex("(Bold|Italic)", RegexOption.IGNORE_CASE))) out[family] = Font(family, f)
            }
        }
        return out.values.sortedBy { it.name.lowercase() }.also { cache = it }
    }
}
