package com.github.gezimos.inkos.pocket.reader

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.gezimos.inkos.pocket.koreader.KoreaderSync
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Every highlight and note across books (Pocket Reader's copy, merged with KOReader's on each sync), searchable. */
class ClippingsActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var list: LinearLayout
    private var all: List<Triple<String, JSONObject, ReaderDb.Progress?>> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        val sheet = ReaderUi.Sheet(this, "Clippings") { finish() }
        val search = EditText(this).apply { hint = "Search clippings" }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.body.addView(search); sheet.body.addView(list)
        sheet.attach(root)
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = render(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        io.execute {
            val db = ReaderDb.get(this)
            val prog = db.allProgress().associateBy { it.md5 }
            all = db.allAnnotations().mapNotNull { (md5, _, json) ->
                val o = try { JSONObject(json) } catch (_: Throwable) { null } ?: return@mapNotNull null
                if (!o.has("pos0")) null else Triple(md5, o, prog[md5])
            }
            runOnUiThread { render("") }
        }
    }

    private fun render(q: String) {
        list.removeAllViews()
        val hits = all.filter { (_, o, p) -> q.isBlank() || o.optString("text").contains(q, true) || o.optString("note").contains(q, true) || (p?.title ?: "").contains(q, true) }
        if (hits.isEmpty()) list.addView(ReaderUi.text(this, if (all.isEmpty()) "No highlights yet. Hold a word while reading to highlight it." else "No clippings match.", 15f))
        for ((_, o, p) in hits.take(300)) {
            val sub = listOfNotNull(p?.title, o.optString("chapter").ifBlank { null }, o.optString("note").ifBlank { null }).joinToString(" · ")
            list.addView(ReaderUi.listItem(this, "“${o.optString("text").take(220)}”", sub, onClick = {
                val path = p?.path
                if (path != null && File(path).isFile) ReaderActivity.start(this, path, o.optString("pos0"))
            }))
        }
    }

    override fun finish() { super.finish(); overridePendingTransition(0, 0) }

    @Suppress("unused") private val keep = KoreaderSync
}
