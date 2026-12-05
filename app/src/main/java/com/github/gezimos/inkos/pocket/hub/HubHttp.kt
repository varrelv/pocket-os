package com.github.gezimos.inkos.pocket.hub

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.URLDecoder
import java.net.URLEncoder

class HubBadRequest(message: String, val status: Int = 400) : Exception(message)

class HubRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: InputStream,
    val remote: InetAddress?
) {
    fun header(name: String): String? = headers[name.lowercase()]
    val contentLength: Long get() = header("content-length")?.trim()?.toLongOrNull() ?: 0L
    fun cookie(name: String): String? = header("cookie")?.split(';')?.map { it.trim() }
        ?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')
    fun bearer(): String? = header("authorization")?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()

    /** Reads the whole body (small JSON bodies only). */
    fun readBody(max: Int = HubHttp.MAX_JSON_BODY): ByteArray {
        val len = contentLength
        if (len < 0 || len > max) throw HubBadRequest("Body too large", 413)
        val out = ByteArray(len.toInt())
        var off = 0
        while (off < out.size) {
            val n = body.read(out, off, out.size - off)
            if (n < 0) throw HubBadRequest("Body ended early")
            off += n
        }
        return out
    }

    fun bodyText(): String = String(readBody(), Charsets.UTF_8)
}

class HubResponse(
    val status: Int,
    val type: String = "application/json; charset=utf-8",
    val bytes: ByteArray? = null,
    val file: File? = null,
    val headers: Map<String, String> = emptyMap()
) {
    companion object {
        fun text(status: Int, type: String, text: String, headers: Map<String, String> = emptyMap()) =
            HubResponse(status, type, text.toByteArray(Charsets.UTF_8), headers = headers)
    }
}

/** A deliberately small HTTP/1.1 implementation: one request per connection, Content-Length bodies only. */
object HubHttp {
    const val MAX_HEADER = 16 * 1024
    const val MAX_JSON_BODY = 256 * 1024

    data class Head(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>)

    fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (buf.size() == 0) return null
                throw HubBadRequest("Incomplete request")
            }
            buf.write(b)
            if (buf.size() > MAX_HEADER) throw HubBadRequest("Headers too large", 431)
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) return buf.toString("ISO-8859-1")
        }
    }

    fun parseHead(text: String): Head {
        val lines = text.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) throw HubBadRequest("Empty request")
        val parts = lines[0].split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw HubBadRequest("Bad request line")
        val method = parts[0].uppercase()
        if (method !in setOf("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS")) throw HubBadRequest("Method not allowed", 405)
        val target = parts[1]
        if (!target.startsWith("/") || target.length > 2048) throw HubBadRequest("Bad target")
        val path = target.substringBefore('?').substringBefore('#')
        if (path.contains("..") || path.contains('\\') || path.contains('%')) throw HubBadRequest("Bad path")
        val query = if (target.contains('?')) parseQuery(target.substringAfter('?').substringBefore('#')) else emptyMap()
        val headers = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val i = l.indexOf(':')
            if (i <= 0) throw HubBadRequest("Bad header")
            val k = l.substring(0, i).trim().lowercase()
            if (k in headers && k in setOf("host", "content-length", "authorization", "origin")) throw HubBadRequest("Duplicate header")
            headers[k] = l.substring(i + 1).trim()
        }
        if (headers.containsKey("transfer-encoding")) throw HubBadRequest("Chunked bodies are not supported", 411)
        return Head(method, path, query, headers)
    }

    fun parseQuery(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate {
        val k = it.substringBefore('=')
        val v = if (it.contains('=')) it.substringAfter('=') else ""
        decode(k) to decode(v)
    }

    private fun decode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { throw HubBadRequest("Bad query") }

    fun reason(status: Int) = when (status) {
        200 -> "OK"; 201 -> "Created"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"
        404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"; 411 -> "Length Required"; 413 -> "Payload Too Large"
        415 -> "Unsupported Media Type"; 421 -> "Misdirected Request"; 422 -> "Unprocessable Entity"; 429 -> "Too Many Requests"
        431 -> "Request Header Fields Too Large"; 507 -> "Insufficient Storage"; else -> if (status >= 500) "Server Error" else "Error"
    }

    /** Security headers on every response. No CORS headers are ever sent. */
    private val BASE_HEADERS = linkedMapOf(
        "Cache-Control" to "no-store",
        "X-Content-Type-Options" to "nosniff",
        "X-Frame-Options" to "DENY",
        "Referrer-Policy" to "no-referrer",
        "Content-Security-Policy" to "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; form-action 'self'; base-uri 'none'",
        "Connection" to "close"
    )

    fun write(out: OutputStream, r: HubResponse, headOnly: Boolean = false) {
        val len = r.file?.length() ?: r.bytes?.size?.toLong() ?: 0L
        val sb = StringBuilder("HTTP/1.1 ${r.status} ${reason(r.status)}\r\n")
        sb.append("Content-Type: ${r.type}\r\n").append("Content-Length: $len\r\n")
        (BASE_HEADERS + r.headers).forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) {
            r.bytes?.let { out.write(it) }
            r.file?.let { f -> FileInputStream(f).use { it.copyTo(out, 64 * 1024) } }
        }
        out.flush()
    }

    fun attachment(name: String): String {
        val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        return "attachment; filename=\"$ascii\"; filename*=UTF-8''" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    }
}
