package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.NetworkInterface

/**
 * Minimal mDNS responder: answers A queries for [name] (pocketos.local) with the S4's Wi-Fi address, so the same
 * URL keeps working when the IP changes. Android 11 cannot publish a custom hostname through NsdManager, hence
 * this small responder. iPhone Safari resolves *.local through Bonjour. Some networks block multicast
 * (client isolation, guest Wi-Fi); the IP address stays available as the fallback.
 */
class HubMdns(private val ctx: Context, private val name: String = PocketHub.HOSTNAME) {
    companion object {
        private const val GROUP = "224.0.0.251"
        private const val PORT = 5353

        /** True when [packet] is a standard query asking for the A (or ANY) record of [host]. */
        fun wantsAddress(packet: ByteArray, len: Int, host: String): Boolean {
            if (len < 12) return false
            if (u16(packet, 2) and 0x8000 != 0) return false // a response, not a query
            var pos = 12
            val want = host.lowercase()
            repeat(u16(packet, 4)) {
                val labels = ArrayList<String>()
                while (true) {
                    if (pos >= len) return false
                    val l = packet[pos].toInt() and 0xFF
                    if (l == 0) { pos++; break }
                    if (l and 0xC0 != 0 || pos + 1 + l > len) return false // compressed names don't appear in our own question
                    labels.add(String(packet, pos + 1, l, Charsets.US_ASCII).lowercase()); pos += 1 + l
                }
                if (pos + 4 > len) return false
                val type = u16(packet, pos); pos += 4
                if (labels.joinToString(".") == want && (type == 1 || type == 255)) return true
            }
            return false
        }

        fun answer(host: String, ip: ByteArray, id: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            fun w16(v: Int) { out.write(v shr 8 and 0xFF); out.write(v and 0xFF) }
            w16(id); w16(0x8400); w16(0); w16(1); w16(0); w16(0)
            host.split('.').forEach { out.write(it.length); out.write(it.toByteArray(Charsets.US_ASCII)) }
            out.write(0)
            w16(1); w16(0x8001); w16(0); w16(120) // A, IN + cache-flush, TTL 120 s
            w16(4); out.write(ip)
            return out.toByteArray()
        }

        private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF shl 8) or (b[i + 1].toInt() and 0xFF)
    }

    @Volatile private var socket: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null
    @Volatile private var addr: ByteArray = ByteArray(4)

    /** Starts (or restarts) answering for [ip]. Returns false when multicast could not be set up. */
    @Synchronized
    fun start(ip: InetAddress): Boolean {
        stop()
        val v4 = (ip as? Inet4Address)?.address ?: return false
        addr = v4
        return try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            lock = wm?.createMulticastLock("PocketOS:HubMdns")?.apply { setReferenceCounted(false); acquire() }
            val s = MulticastSocket(null)
            s.reuseAddress = true
            s.bind(java.net.InetSocketAddress(PORT))
            NetworkInterface.getByInetAddress(ip)?.let { s.networkInterface = it }
            s.joinGroup(InetAddress.getByName(GROUP))
            s.timeToLive = 255
            socket = s
            Thread({ loop(s) }, "PocketHub-mdns").apply { isDaemon = true }.start()
            announce(s)
            true
        } catch (_: Exception) { stop(); false }
    }

    private fun announce(s: MulticastSocket) {
        try {
            val a = answer(name, addr, 0)
            val g = InetAddress.getByName(GROUP)
            s.send(DatagramPacket(a, a.size, g, PORT))
        } catch (_: Exception) {}
    }

    private fun loop(s: MulticastSocket) {
        val buf = ByteArray(1500)
        while (socket === s && !s.isClosed) {
            try {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                if (!HubServer.isLocal(p.address) || !wantsAddress(buf, p.length, name)) continue
                val legacy = p.port != PORT // a plain resolver (not mDNS) expects a unicast reply echoing its id
                val id = if (legacy) u16(buf, 0) else 0
                val a = answer(name, addr, id)
                if (legacy) s.send(DatagramPacket(a, a.size, p.address, p.port))
                else s.send(DatagramPacket(a, a.size, InetAddress.getByName(GROUP), PORT))
            } catch (_: Exception) { if (socket !== s || s.isClosed) break }
        }
    }

    @Synchronized
    fun stop() {
        val s = socket; socket = null
        try { s?.close() } catch (_: Exception) {}
        try { lock?.release() } catch (_: Exception) {}
        lock = null
    }
}
