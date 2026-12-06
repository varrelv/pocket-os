package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.github.gezimos.inkos.pocket.PocketPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class HubUpload(val name: String, val received: Long, val total: Long)

data class HubState(
    val running: Boolean = false,
    val starting: Boolean = false,
    val ip: String? = null,
    val port: Int = 0,
    val error: String? = null,
    val startedAt: Long = 0,
    val lastActivity: Long = 0,
    val uploads: Map<String, HubUpload> = emptyMap(),
    /** The user switched Pocket Hub on and has not stopped it. Independent from [running] (no Wi-Fi, recovering). */
    val enabled: Boolean = false,
    /** Enabled but the S4 has no Wi-Fi address right now: the service stays alive and waits. */
    val waiting: Boolean = false,
    val mdns: Boolean = false
) {
    val address: String? get() = if (running && ip != null) "$ip:$port" else null
    /** Direct address, valid only while the S4 keeps this IP. */
    val url: String? get() = address?.let { "http://$it" }
    /** Stable address: the name does not change when the IP does. */
    val stableUrl: String? get() = if (running) "http://${PocketHub.HOSTNAME}:$port" else null
    /** "stopped", "starting", "running", "recovering" or "error" */
    val serverStatus: String get() = when {
        running -> "running"; starting -> "starting"; enabled && waiting -> "recovering"; error != null -> "error"; else -> "stopped"
    }
}

/**
 * Pocket Hub controller. Independent from XTEINK's native File Transfer: its own service, server, port,
 * pairing and screens. It runs after an explicit Start and stops only on an explicit Stop (or when Android
 * ends the service). Wi-Fi loss, IP changes, browser sessions and idle time never stop it: the server
 * waits for Wi-Fi and comes back on the same port and the same name.
 */
object PocketHub {
    const val BASE_PORT = 8765
    const val LAST_PORT = 8775
    const val HOSTNAME = "pocketos.local"
    private const val ENABLED = "hub_enabled"
    private const val PORT = "hub_port"

    fun isEnabled(ctx: Context) = PocketPrefs.bool(ctx, ENABLED, false)
    fun lastPort(ctx: Context) = PocketPrefs.int(ctx, PORT, BASE_PORT)
    internal fun rememberPort(ctx: Context, p: Int) = PocketPrefs.put(ctx, PORT, p)
    internal fun setEnabled(ctx: Context, on: Boolean) = PocketPrefs.put(ctx, ENABLED, on)

    private val _state = MutableStateFlow(HubState())
    val state: StateFlow<HubState> = _state.asStateFlow()

    fun start(ctx: Context) {
        HubAuth.init(ctx)
        setEnabled(ctx, true)
        _state.update { it.copy(starting = true, enabled = true, error = null) }
        ContextCompat.startForegroundService(ctx, Intent(ctx, PocketHubService::class.java))
    }

    fun stop(ctx: Context) {
        setEnabled(ctx, false)
        ctx.stopService(Intent(ctx, PocketHubService::class.java))
    }

    internal fun set(f: (HubState) -> HubState) = _state.update(f)

    fun touch() = _state.update { it.copy(lastActivity = System.currentTimeMillis()) }

    internal fun progress(id: String, up: HubUpload?) = _state.update {
        it.copy(uploads = if (up == null) it.uploads - id else it.uploads + (id to up))
    }
}
