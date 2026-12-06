package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The Pocket Hub HTTP server. Bound to the S4's Wi-Fi address only, answers local-network clients only,
 * and checks Host / Origin / Sec-Fetch-Site, a CSRF header on writes, and a session for every private route.
 */
class HubServer(private val ctx: Context, private val ip: InetAddress, val port: Int) {
    companion object {
        /** Private, link-local or loopback addresses only: never the internet. */
        fun isLocal(a: InetAddress?): Boolean = a != null && (a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress)

        private val PUBLIC = setOf("GET /api/v1/health", "POST /api/v1/pair")
    }

    private var socket: ServerSocket? = null
    private val pool = ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16), ThreadPoolExecutor.AbortPolicy())
    @Volatile private var open = false
    private val api = HubApi(ctx)
    /** Accepted Host values: the S4's own address, and its stable mDNS name. Anything else is refused (DNS rebinding). */
    private val hosts get() = setOf("${ip.hostAddress}:$port", "${PocketHub.HOSTNAME}:$port")

    fun start() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(ip, port), 16)
        socket = s
        open = true
        Thread({
            while (open) {
                val c = try { s.accept() } catch (_: Exception) { break }
                try { pool.execute { handle(c) } } catch (_: Exception) { try { c.close() } catch (_: Exception) {} }
            }
        }, "PocketHub-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        open = false
        try { socket?.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    private fun handle(c: Socket) {
        c.use { sock ->
            if (!isLocal(sock.inetAddress)) return
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream(), 64 * 1024)
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
            var head = false
            val resp = try {
                val text = HubHttp.readHead(input) ?: return
                val h = HubHttp.parseHead(text)
                head = h.method == "HEAD"
                PocketHub.touch()
                dispatch(HubRequest(h.method, h.path, h.query, h.headers, input, sock.inetAddress))
            } catch (e: HubBadRequest) {
                error(e.status, e.message ?: "Bad request")
            } catch (_: Exception) {
                error(500, "Something went wrong on the S4.")
            }
            try { HubHttp.write(out, resp, head) } catch (_: Exception) {}
        }
    }

    private fun error(status: Int, msg: String) =
        HubResponse.text(status, "application/json; charset=utf-8", JSONObject().put("error", msg).toString())

    private fun dispatch(r: HubRequest): HubResponse {
        // DNS-rebinding protection: the Host must be the S4's own address.
        if (r.header("host")?.lowercase() !in hosts) return error(421, "Unexpected host")
        r.header("origin")?.let { if (it.removePrefix("http://").lowercase() !in hosts || !it.startsWith("http://")) return error(403, "Cross-origin request refused") }
        if (r.header("sec-fetch-site")?.lowercase() == "cross-site") return error(403, "Cross-site request refused")
        if (r.method == "OPTIONS") return error(405, "Not allowed")
        val write = r.method != "GET" && r.method != "HEAD"
        // CSRF: browsers cannot add this header cross-origin without a CORS preflight, which is never granted.
        if (write && r.header("x-pocket-hub") != "1") return error(403, "Missing X-Pocket-Hub header")
        val method = if (r.method == "HEAD") "GET" else r.method
        val key = "$method ${r.path}"
        if (key in PUBLIC || (method == "GET" && !r.path.startsWith("/api/"))) return api.public(r, method)
        val session = HubAuth.check(r.bearer() ?: r.cookie(HubAuth.COOKIE)) ?: return error(401, "Pair this browser with Pocket Hub first.")
        return api.private(r, method, session)
    }
}
