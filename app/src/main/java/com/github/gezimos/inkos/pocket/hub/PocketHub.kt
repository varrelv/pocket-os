package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import com.github.gezimos.inkos.pocket.PocketPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.InetAddress

data class HubUpload(val name: String, val received: Long, val total: Long)

data class HubState(
    val running: Boolean = false,
    val starting: Boolean = false,
    val ip: String? = null,
    val port: Int = 0,
    /** Why the server is off, shown on the connection screen (lease ended, Wi-Fi lost, no port). */
    val error: String? = null,
    val startedAt: Long = 0,
    val lastActivity: Long = 0,
    /** A paired browser has talked to the server in this session. */
    val clientSeen: Boolean = false,
    val uploads: Map<String, HubUpload> = emptyMap()
) {
    val address: String? get() = if (running && ip != null) "$ip:$port" else null
    val url: String? get() = address?.let { "http://$it" }
    /** "stopped", "starting", "running" or "error" */
    val serverStatus: String get() = when { running -> "running"; starting -> "starting"; error != null -> "error"; else -> "stopped" }
}

/**
 * Pocket Hub controller. Independent from XTEINK's native File Transfer (its own port, pairing and screens).
 *
 * The server is on demand: it runs only while the Pocket Hub screen is in use. There is no foreground service,
 * no notification, no wake lock and no background polling. Everything it holds (socket, threads, network
 * callback, timer) is released in [stop]. A browser pairing outlives a session, a running server never does.
 *
 * Ending a session:
 *  - the S4 leaves the Pocket Hub screen (a few seconds' grace for rotation and quick returns),
 *  - the user presses Stop,
 *  - the browser stops talking: [LEASE_MS] after its last authenticated request (the web app pings every ~20 s
 *    while visible, so a closed Safari is noticed within the lease, not instantly),
 *  - nobody connects at all within [WAIT_MS],
 *  - Wi-Fi is lost.
 */
object PocketHub {
    const val BASE_PORT = 8765
    const val LAST_PORT = 8775
    /** Silence after which a connected browser is considered gone. Longer than a Safari refresh or app switch. */
    const val LEASE_MS = 3 * 60_000L
    /** How long a freshly started server waits for the first browser. */
    const val WAIT_MS = 10 * 60_000L
    /** Grace before leaving the screen stops the server (screen rotation, accidental Back, quick return). */
    const val LEAVE_GRACE_MS = 5_000L
    private const val PORT = "hub_port"

    private val _state = MutableStateFlow(HubState())
    val state: StateFlow<HubState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var server: HubServer? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var appCtx: Context? = null

    private val leaseCheck = Runnable { checkLease() }
    private val leaveStop = Runnable { appCtx?.let { if (_state.value.uploads.isEmpty()) stop(it) else scheduleLeave() } }

    /** Starts a fresh session (new pairing code, current IP). No-op while running. */
    fun start(ctx: Context) {
        val c = ctx.applicationContext
        appCtx = c
        main.removeCallbacks(leaveStop)
        if (server != null) return
        HubAuth.init(c)
        _state.value = HubState(starting = true)
        val ip = wifiIp(c)
        if (ip == null) { _state.value = HubState(error = "Connect the S4 to Wi-Fi, then open Pocket Hub again."); return }
        if (!bind(c, ip, lastPort(c))) return
        HubAuth.newPairing()
        watchNetwork(c)
        scheduleLease()
    }

    /** Ends the session and releases everything the server held. */
    fun stop(ctx: Context? = null, reason: String? = null) {
        main.removeCallbacks(leaseCheck); main.removeCallbacks(leaveStop)
        server?.stop(); server = null
        (ctx?.applicationContext ?: appCtx)?.let { c -> unwatchNetwork(c) }
        HubAuth.clearPairing()
        _state.value = HubState(error = reason)
    }

    /** The Pocket Hub screen was left: stop after a short grace, or once running uploads finish. */
    fun screenLeft(ctx: Context) { appCtx = ctx.applicationContext; scheduleLeave() }
    fun screenBack() { main.removeCallbacks(leaveStop) }
    private fun scheduleLeave() { main.removeCallbacks(leaveStop); main.postDelayed(leaveStop, LEAVE_GRACE_MS) }

    private fun lastPort(c: Context) = PocketPrefs.int(c, PORT, BASE_PORT)

    private fun bind(c: Context, ip: InetAddress, preferred: Int): Boolean {
        val ports = listOf(preferred) + (BASE_PORT..LAST_PORT).filter { it != preferred }
        for (p in ports) {
            try {
                val srv = HubServer(c, ip, p)
                srv.start()
                server = srv
                PocketPrefs.put(c, PORT, p)
                val now = System.currentTimeMillis()
                _state.value = HubState(running = true, ip = ip.hostAddress, port = p, startedAt = now, lastActivity = now)
                return true
            } catch (_: Exception) { /* port busy: next one */ }
        }
        _state.value = HubState(error = "No free port between $BASE_PORT and $LAST_PORT.")
        return false
    }

    // ---- lease: one pending timer, rescheduled only when it fires ----

    private fun deadline(s: HubState) = if (s.clientSeen) s.lastActivity + LEASE_MS else s.startedAt + WAIT_MS

    private fun scheduleLease() {
        main.removeCallbacks(leaseCheck)
        val s = _state.value
        if (!s.running) return
        main.postDelayed(leaseCheck, (deadline(s) - System.currentTimeMillis()).coerceAtLeast(1_000L))
    }

    private fun checkLease() {
        val s = _state.value
        if (!s.running) return
        if (s.uploads.isNotEmpty()) { touch(); scheduleLease(); return }
        if (System.currentTimeMillis() >= deadline(s)) {
            stop(reason = if (s.clientSeen) "Session ended: the browser stopped responding." else "Stopped: no browser connected.")
        } else scheduleLease()
    }

    /** Any request keeps the timestamp fresh (uploads use it too). */
    fun touch() = _state.update { it.copy(lastActivity = System.currentTimeMillis()) }

    /** A paired browser made an authenticated request: it counts for the lease. */
    fun clientActive() = _state.update { it.copy(lastActivity = System.currentTimeMillis(), clientSeen = true) }

    internal fun progress(id: String, up: HubUpload?) = _state.update {
        it.copy(uploads = if (up == null) it.uploads - id else it.uploads + (id to up))
    }

    // ---- network: only while a session runs ----

    private fun wifiIp(c: Context): InetAddress? {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && HubServer.isLocal(it) }?.let { return it }
        }
        return null
    }

    private fun watchNetwork(c: Context) {
        if (netCb != null) return
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { main.postDelayed({ networkChanged() }, 1500) }
            override fun onLost(network: Network) { main.postDelayed({ networkChanged() }, 1500) }
        }
        try { cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb); netCb = cb } catch (_: Exception) {}
    }

    private fun unwatchNetwork(c: Context) {
        val cb = netCb ?: return
        netCb = null
        try { c.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (_: Exception) {}
    }

    /** Wi-Fi lost: end the session. IP changed: end it and start a fresh one, so no stale address or pairing code survives. */
    private fun networkChanged() {
        val c = appCtx ?: return
        val cur = _state.value
        if (server == null || !cur.running) return
        val ip = wifiIp(c)
        if (ip == null) { stop(c, "Wi-Fi disconnected. Open Pocket Hub again when it is back."); return }
        if (ip.hostAddress == cur.ip) return
        server?.stop(); server = null
        HubAuth.clearPairing()
        _state.value = HubState(starting = true)
        if (bind(c, ip, cur.port)) { HubAuth.newPairing(); scheduleLease() } else unwatchNetwork(c)
    }
}
