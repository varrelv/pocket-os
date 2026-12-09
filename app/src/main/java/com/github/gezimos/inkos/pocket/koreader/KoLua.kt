package com.github.gezimos.inkos.pocket.koreader

import com.github.gezimos.inkos.pocket.data.LuaTable
import java.util.Locale

/**
 * Writes Lua tables in the same shape KOReader's own `dump()` produces (frontend/dump.lua with ordered pairs),
 * so a file Pocket OS rewrites still reads exactly like one KOReader wrote:
 *
 *     -- /path/to/file.lua
 *     return {
 *         ["key"] = value,
 *     }
 *
 * Reading goes through [LuaTable], which never executes Lua. Values are Map (keys Long or String), String,
 * Long, Double, Boolean or null. Unknown keys are kept as they were read, so a merge never drops KOReader data.
 */
object KoLua {
    private const val INDENT = "    "

    fun parseFile(text: String): MutableMap<Any, Any?>? {
        @Suppress("UNCHECKED_CAST")
        val v = LuaTable.parse(text) as? Map<Any, Any?> ?: return null
        return deepCopy(v)
    }

    @Suppress("UNCHECKED_CAST")
    fun deepCopy(m: Map<Any, Any?>): LinkedHashMap<Any, Any?> {
        val out = LinkedHashMap<Any, Any?>()
        for ((k, v) in m) out[k] = if (v is Map<*, *>) deepCopy(v as Map<Any, Any?>) else v
        return out
    }

    /** Full file text, header included, as util.writeToFile(…, lua_dofile_ready=true) writes it. */
    fun fileText(path: String, data: Any?): String = "-- $path\nreturn ${dump(data)}\n"

    fun dump(data: Any?): String = StringBuilder().also { write(it, data, 0) }.toString()

    private fun write(sb: StringBuilder, v: Any?, indent: Int) {
        when (v) {
            null -> sb.append("nil")
            is Map<*, *> -> {
                sb.append('{')
                val keys = v.keys.filterNotNull().sortedWith(KEY_ORDER)
                for (k in keys) {
                    val value = v[k] ?: continue // Lua tables cannot hold nil values
                    sb.append('\n').append(INDENT.repeat(indent + 1)).append('[')
                    write(sb, k, indent + 1)
                    sb.append("] = ")
                    write(sb, value, indent + 1)
                    sb.append(',')
                }
                if (keys.any { v[it] != null }) sb.append('\n').append(INDENT.repeat(indent))
                sb.append('}')
            }
            is String -> quote(sb, v)
            is Boolean -> sb.append(if (v) "true" else "false")
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Float -> number(sb, v.toDouble())
            is Double -> number(sb, v)
            is Number -> sb.append(v.toString())
            is List<*> -> write(sb, v.withIndex().associate { (i, x) -> (i + 1).toLong() to x }, indent)
            else -> quote(sb, v.toString())
        }
    }

    /** ffi/util.orderedPairs: numbers before strings, each in natural order. */
    private val KEY_ORDER = Comparator<Any> { a, b ->
        val an = a is Number; val bn = b is Number
        when {
            an && bn -> (a as Number).toDouble().compareTo((b as Number).toDouble())
            an -> -1
            bn -> 1
            else -> a.toString().compareTo(b.toString())
        }
    }

    /** LuaJIT tostring(number): integers without a fraction, otherwise %.14g. */
    private fun number(sb: StringBuilder, d: Double) {
        when {
            d.isNaN() -> sb.append("0/0")
            d.isInfinite() -> sb.append(if (d > 0) "math.huge" else "-math.huge")
            d == Math.floor(d) && Math.abs(d) < 1e15 -> sb.append(d.toLong().toString())
            else -> {
                var s = String.format(Locale.ROOT, "%.14g", d)
                if (s.contains('e') || s.contains('E')) {
                    val (m, e) = s.lowercase(Locale.ROOT).split('e')
                    var mm = m
                    if (mm.contains('.')) mm = mm.trimEnd('0').trimEnd('.')
                    val exp = e.toInt()
                    s = mm + "e" + (if (exp < 0) "-" else "+") + String.format(Locale.ROOT, "%02d", Math.abs(exp))
                } else if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
                sb.append(s)
            }
        }
    }

    /** string.format("%q"): quotes, backslashes and newlines escaped as Lua reads them back. */
    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (i in s.indices) {
            val c = s[i]
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\\n")
                c == '\r' -> sb.append("\\r")
                c == '\u0000' -> sb.append("\\000")
                c.code < 32 || c.code == 127 -> sb.append('\\').append(String.format(Locale.ROOT, "%03d", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    // ---- small typed readers for parsed tables ----
    fun str(m: Map<*, *>?, k: String): String? = m?.get(k) as? String
    fun num(m: Map<*, *>?, k: String): Double? = (m?.get(k) as? Number)?.toDouble()
    fun long(m: Map<*, *>?, k: String): Long? = (m?.get(k) as? Number)?.toLong()
    fun map(m: Map<*, *>?, k: String): Map<*, *>? = m?.get(k) as? Map<*, *>

    /** Array part of a Lua table (keys 1..n) in order. */
    fun list(m: Map<*, *>?): List<Any?> {
        if (m == null) return emptyList()
        val out = ArrayList<Any?>()
        var i = 1L
        while (m.containsKey(i)) { out += m[i]; i++ }
        return out
    }

    fun fromList(items: List<Any?>): LinkedHashMap<Any, Any?> {
        val out = LinkedHashMap<Any, Any?>()
        items.forEachIndexed { i, v -> out[(i + 1).toLong()] = v }
        return out
    }
}
