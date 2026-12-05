package com.github.gezimos.inkos.pocket.data

/**
 * Data-only reader for KOReader's Lua table files (history.lua, sidecar metadata).
 * It NEVER executes Lua: it accepts only `return <table>` built from tables, strings,
 * numbers, booleans and nil. Anything else (function calls, operators, identifiers as
 * values) is rejected with [LuaParseException].
 *
 * Tables become LinkedHashMap<Any, Any?> whose keys are Long (array part or [n]) or String.
 */
class LuaParseException(msg: String) : Exception(msg)

object LuaTable {
    private const val MAX_DEPTH = 32
    private const val MAX_LEN = 5 * 1024 * 1024

    fun parse(text: String): Any? {
        if (text.length > MAX_LEN) throw LuaParseException("file too large")
        val p = Parser(text)
        p.skipWs()
        if (p.peekWord("return")) p.pos += 6
        p.skipWs()
        val v = p.value(0)
        p.skipWs()
        if (p.pos < text.length && text[p.pos] == ';') p.pos++
        p.skipWs()
        if (p.pos != text.length) throw LuaParseException("unexpected content at ${p.pos}")
        return v
    }

    private class Parser(val s: String) {
        var pos = 0

        fun peekWord(w: String): Boolean =
            s.startsWith(w, pos) && (pos + w.length >= s.length || !isIdent(s[pos + w.length]))

        fun isIdent(c: Char) = c.isLetterOrDigit() || c == '_'

        fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c.isWhitespace()) { pos++; continue }
                if (c == '-' && pos + 1 < s.length && s[pos + 1] == '-') {
                    pos += 2
                    val lvl = longBracketLevel()
                    if (lvl >= 0) { longString(lvl); continue }
                    while (pos < s.length && s[pos] != '\n') pos++
                    continue
                }
                break
            }
        }

        /** If at "[", "[=", ... "[" returns the level and leaves pos untouched, else -1. */
        fun longBracketLevel(): Int {
            if (pos >= s.length || s[pos] != '[') return -1
            var i = pos + 1; var lvl = 0
            while (i < s.length && s[i] == '=') { lvl++; i++ }
            return if (i < s.length && s[i] == '[') lvl else -1
        }

        fun longString(lvl: Int): String {
            pos += lvl + 2
            if (pos < s.length && s[pos] == '\n') pos++
            val close = "]" + "=".repeat(lvl) + "]"
            val end = s.indexOf(close, pos)
            if (end < 0) throw LuaParseException("unterminated long string")
            val r = s.substring(pos, end)
            pos = end + close.length
            return r
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw LuaParseException("nesting too deep")
            skipWs()
            if (pos >= s.length) throw LuaParseException("unexpected end")
            val c = s[pos]
            return when {
                c == '{' -> table(depth + 1)
                c == '"' || c == '\'' -> quoted()
                c == '[' && longBracketLevel() >= 0 -> longString(longBracketLevel())
                c == '-' || c.isDigit() || c == '.' -> number()
                peekWord("true") -> { pos += 4; true }
                peekWord("false") -> { pos += 5; false }
                peekWord("nil") -> { pos += 3; null }
                else -> throw LuaParseException("unsupported token at $pos")
            }
        }

        fun table(depth: Int): LinkedHashMap<Any, Any?> {
            pos++ // {
            val map = LinkedHashMap<Any, Any?>()
            var arrayIndex = 1L
            while (true) {
                skipWs()
                if (pos >= s.length) throw LuaParseException("unterminated table")
                if (s[pos] == '}') { pos++; return map }
                if (s[pos] == '[' && longBracketLevel() < 0) {
                    pos++
                    val k = value(depth)
                    skipWs(); expect(']'); skipWs(); expect('=')
                    val v = value(depth)
                    if (k != null) map[normKey(k)] = v
                } else if (s[pos].isLetter() || s[pos] == '_') {
                    val start = pos
                    while (pos < s.length && isIdent(s[pos])) pos++
                    val name = s.substring(start, pos)
                    skipWs()
                    if (pos < s.length && s[pos] == '=') {
                        pos++
                        map[name] = value(depth)
                    } else {
                        pos = start
                        map[arrayIndex++] = value(depth)
                    }
                } else {
                    map[arrayIndex++] = value(depth)
                }
                skipWs()
                if (pos < s.length && (s[pos] == ',' || s[pos] == ';')) pos++
            }
        }

        fun normKey(k: Any): Any = when (k) {
            is Double -> if (k == Math.floor(k)) k.toLong() else k
            else -> k
        }

        fun expect(c: Char) {
            if (pos >= s.length || s[pos] != c) throw LuaParseException("expected '$c' at $pos")
            pos++
        }

        fun quoted(): String {
            val q = s[pos++]
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) throw LuaParseException("unterminated string")
                val c = s[pos++]
                if (c == q) return sb.toString()
                if (c == '\n') throw LuaParseException("newline in string")
                if (c != '\\') { sb.append(c); continue }
                if (pos >= s.length) throw LuaParseException("bad escape")
                when (val e = s[pos++]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    'a' -> sb.append('\u0007')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000c')
                    'v' -> sb.append('\u000b')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    '\n' -> sb.append('\n')
                    'x' -> { sb.append(s.substring(pos, pos + 2).toInt(16).toChar()); pos += 2 }
                    'z' -> { while (pos < s.length && s[pos].isWhitespace()) pos++ }
                    else -> if (e.isDigit()) {
                        var n = e - '0'; var k = 0
                        while (k < 2 && pos < s.length && s[pos].isDigit()) { n = n * 10 + (s[pos++] - '0'); k++ }
                        sb.append(n.toChar())
                    } else throw LuaParseException("bad escape \\$e")
                }
            }
        }

        fun number(): Any {
            val start = pos
            if (s[pos] == '-') pos++
            if (s.startsWith("0x", pos) || s.startsWith("0X", pos)) {
                pos += 2
                while (pos < s.length && (s[pos].isLetterOrDigit())) pos++
                val t = s.substring(start, pos).replace("0x", "").replace("0X", "")
                return t.toLong(16)
            }
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' ||
                        ((s[pos] == '-' || s[pos] == '+') && (s[pos - 1] == 'e' || s[pos - 1] == 'E')))) pos++
            val t = s.substring(start, pos)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: throw LuaParseException("bad number '$t'")
        }
    }
}
