package com.github.gezimos.inkos.pocket.hub

import android.content.Context
import android.util.Base64
import com.github.gezimos.inkos.pocket.PocketPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pairing and sessions. A pairing is created on the S4 (QR secret + 6-digit code), is single-use and
 * expires after [PAIR_TTL_MS]. A successful pairing issues a random session token; only its SHA-256 is stored.
 * Sessions expire [SESSION_TTL_MS] after their last use and can be revoked one by one or all at once on the S4.
 */
object HubAuth {
    const val PAIR_TTL_MS = 5 * 60_000L
    const val SESSION_TTL_MS = 30L * 86_400_000L  // sliding: renewed while the browser keeps using it
    private const val MAX_FAILS = 5
    private const val KEY = "hub_sessions"
    const val COOKIE = "pocket_hub"

    data class Pairing(val secret: String, val code: String, val expiresAt: Long) {
        val expired get() = System.currentTimeMillis() > expiresAt
    }

    data class Session(val id: String, val hash: String, val name: String, val created: Long, val lastSeen: Long, val expiresAt: Long)

    private val rng = SecureRandom()
    private val _pairing = MutableStateFlow<Pairing?>(null)
    val pairing: StateFlow<Pairing?> = _pairing.asStateFlow()
    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    val sessions: StateFlow<List<Session>> = _sessions.asStateFlow()
    private var fails = 0
    private var loaded = false
    private var appCtx: Context? = null

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        appCtx = ctx.applicationContext
        _sessions.value = try {
            val a = JSONArray(PocketPrefs.str(ctx, KEY, "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Session(it.getString("id"), it.getString("hash"), it.optString("name", "Browser"), it.optLong("created"),
                    it.optLong("lastSeen"), it.optLong("expiresAt"))
            }.filter { it.expiresAt > System.currentTimeMillis() }
        } catch (_: Exception) { emptyList() }
    }

    private fun persist(ctx: Context) {
        val a = JSONArray()
        _sessions.value.forEach {
            a.put(JSONObject().put("id", it.id).put("hash", it.hash).put("name", it.name).put("created", it.created)
                .put("lastSeen", it.lastSeen).put("expiresAt", it.expiresAt))
        }
        PocketPrefs.put(ctx, KEY, a.toString())
    }

    private fun random(bytes: Int): String {
        val b = ByteArray(bytes); rng.nextBytes(b)
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun hash(token: String) = HubFiles.hex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))

    private fun constantEquals(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    @Synchronized
    fun newPairing(): Pairing {
        fails = 0
        val code = (rng.nextInt(900_000) + 100_000).toString()
        return Pairing(random(24), code, System.currentTimeMillis() + PAIR_TTL_MS).also { _pairing.value = it }
    }

    @Synchronized
    fun clearPairing() { _pairing.value = null }

    /** Exchanges the QR secret or the 6-digit code for a session token. Single use. */
    @Synchronized
    fun pair(ctx: Context, secretOrCode: String, name: String): Pair<String, Session>? {
        val p = _pairing.value ?: return null
        if (p.expired) { _pairing.value = null; return null }
        val given = secretOrCode.trim().replace(" ", "")
        if (!(constantEquals(given, p.secret) || constantEquals(given, p.code))) {
            fails += 1
            if (fails >= MAX_FAILS) _pairing.value = null // too many guesses: the code is burned
            return null
        }
        _pairing.value = null
        val token = random(32)
        val now = System.currentTimeMillis()
        val s = Session(random(9), hash(token), name.take(40).ifBlank { "Browser" }, now, now, now + SESSION_TTL_MS)
        _sessions.value = (_sessions.value.filter { it.expiresAt > now } + s).takeLast(8)
        persist(ctx)
        return token to s
    }

    /** The session for a token, or null if unknown or expired. */
    fun check(token: String?): Session? {
        if (token.isNullOrBlank() || token.length > 128) return null
        val h = hash(token)
        val now = System.currentTimeMillis()
        val s = _sessions.value.firstOrNull { constantEquals(it.hash, h) } ?: return null
        if (s.expiresAt <= now) return null
        if (now - s.lastSeen > 10 * 60_000) {
            synchronized(this) {
                _sessions.value = _sessions.value.map { if (it.id == s.id) it.copy(lastSeen = now, expiresAt = now + SESSION_TTL_MS) else it }
                appCtx?.let { persist(it) }
            }
        }
        return s
    }

    @Synchronized
    fun revoke(ctx: Context, id: String) { _sessions.value = _sessions.value.filter { it.id != id }; persist(ctx) }

    @Synchronized
    fun revokeAll(ctx: Context) { _sessions.value = emptyList(); persist(ctx) }

    fun active(): List<Session> = _sessions.value.filter { it.expiresAt > System.currentTimeMillis() }
}
