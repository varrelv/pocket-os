package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Pocket Hub's own metadata for highlights: favourites, tags and collections. Kept in a separate file
 * in Pocket OS's app storage, keyed by highlight id; KOReader's annotations are never modified.
 */
object HubMeta {
    private fun file(ctx: Context) = File(ctx.filesDir, "hub_meta.json")

    @Synchronized
    fun load(ctx: Context): JSONObject = try {
        file(ctx).takeIf { it.isFile }?.readText()?.let(::JSONObject) ?: empty()
    } catch (_: Exception) { empty() }

    private fun empty() = JSONObject().put("highlights", JSONObject()).put("collections", JSONArray()).put("version", 1)

    @Synchronized
    fun save(ctx: Context, o: JSONObject) {
        val f = file(ctx)
        val tmp = File(f.parentFile, "hub_meta.json.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
    }

    /** Validates and stores a full metadata document sent by the web app. */
    @Synchronized
    fun replace(ctx: Context, incoming: JSONObject): JSONObject {
        val out = empty()
        val hs = incoming.optJSONObject("highlights") ?: JSONObject()
        val clean = JSONObject()
        hs.keys().asSequence().take(20_000).forEach { id ->
            if (!id.matches(Regex("[0-9a-f]{16}"))) return@forEach
            val h = hs.optJSONObject(id) ?: return@forEach
            val tags = JSONArray()
            h.optJSONArray("tags")?.let { a -> (0 until minOf(a.length(), 30)).map { a.optString(it).trim().take(40) }.filter { it.isNotEmpty() }.distinct().forEach { tags.put(it) } }
            val fav = h.optBoolean("fav", false)
            if (fav || tags.length() > 0) clean.put(id, JSONObject().put("fav", fav).put("tags", tags))
        }
        out.put("highlights", clean)
        val cols = JSONArray()
        incoming.optJSONArray("collections")?.let { a ->
            for (i in 0 until minOf(a.length(), 200)) {
                val c = a.optJSONObject(i) ?: continue
                val name = c.optString("name").trim().take(60)
                val id = c.optString("id").take(32)
                if (name.isEmpty() || !id.matches(Regex("[A-Za-z0-9_-]{1,32}"))) continue
                val items = JSONArray()
                c.optJSONArray("items")?.let { it2 -> (0 until minOf(it2.length(), 5000)).map { j -> it2.optString(j) }.filter { s -> s.matches(Regex("[0-9a-f]{16}")) }.distinct().forEach { s -> items.put(s) } }
                cols.put(JSONObject().put("id", id).put("name", name).put("items", items).put("created", c.optLong("created", System.currentTimeMillis())))
            }
        }
        out.put("collections", cols)
        save(ctx, out)
        return out
    }
}
