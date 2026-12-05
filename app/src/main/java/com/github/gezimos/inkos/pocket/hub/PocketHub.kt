package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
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
    val uploads: Map<String, HubUpload> = emptyMap()
) {
    val address: String? get() = if (running && ip != null) "$ip:$port" else null
    val url: String? get() = address?.let { "http://$it" }
}

/**
 * Pocket Hub controller. Independent from XTEINK's native File Transfer: its own service, server, port,
 * pairing and screens. It runs only after an explicit Start, stops on Stop, on Wi-Fi loss, and after
 * [IDLE_MS] without requests.
 */
object PocketHub {
    const val BASE_PORT = 8765
    const val LAST_PORT = 8775
    const val IDLE_MS = 30 * 60_000L

    private val _state = MutableStateFlow(HubState())
    val state: StateFlow<HubState> = _state.asStateFlow()

    fun start(ctx: Context) {
        HubAuth.init(ctx)
        _state.update { it.copy(starting = true, error = null) }
        ContextCompat.startForegroundService(ctx, Intent(ctx, PocketHubService::class.java))
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, PocketHubService::class.java))
    }

    internal fun set(f: (HubState) -> HubState) = _state.update(f)

    fun touch() = _state.update { it.copy(lastActivity = System.currentTimeMillis()) }

    internal fun progress(id: String, up: HubUpload?) = _state.update {
        it.copy(uploads = if (up == null) it.uploads - id else it.uploads + (id to up))
    }
}
