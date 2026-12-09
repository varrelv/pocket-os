package com.github.gezimos.inkos.pocket.koreader

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * KOReader Sync (KOSync) client, protocol as in plugins/kosync.koplugin (api.json, KOSyncClient.lua):
 *
 *   POST /users/create        {username, password=md5(password)}         201 / 402 (taken)
 *   GET  /users/auth          x-auth-user, x-auth-key                    200 / 401
 *   PUT  /syncs/progress      {document, progress, percentage, device, device_id}
 *   GET  /syncs/progress/:doc → {document, progress, percentage, device, device_id, timestamp}
 *
 * Every request sends Accept: application/vnd.koreader.v1+json. The document id is the partial MD5 (KOReader's
 * default "binary" checksum) or md5 of the file name when KOReader is set to "filename". The password is never stored,
 * only md5(password), exactly like KOReader. Remote sync is an extra layer: local KOReader files stay primary.
 */
object KoSyncClient {
    const val DEFAULT_SERVER = "https://sync.koreader.rocks/"
    private const val PREFS = "pocket_kosync"

    data class Settings(val server: String, val username: String, val userkey: String, val auto: Boolean, val filenameDigest: Boolean, val deviceId: String) {
        val configured get() = username.isNotBlank() && userkey.isNotBlank()
    }

    data class Remote(val progress: String?, val percentage: Double, val device: String?, val deviceId: String?, val timestamp: Long?)

    class SyncError(val code: Int, msg: String) : Exception(msg)

    fun settings(ctx: Context): Settings {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var id = p.getString("device_id", null)
        if (id == null) {
            id = java.util.UUID.randomUUID().toString().replace("-", "").uppercase()
            p.edit().putString("device_id", id).apply()
        }
        return Settings(p.getString("server", DEFAULT_SERVER)!!, p.getString("username", "")!!, p.getString("userkey", "")!!,
            p.getBoolean("auto", true), p.getBoolean("filename_digest", false), id)
    }

    fun save(ctx: Context, server: String?, username: String?, userkey: String?, auto: Boolean? = null, filenameDigest: Boolean? = null) {
        val e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        server?.let { e.putString("server", it.ifBlank { DEFAULT_SERVER }) }
        username?.let { e.putString("username", it) }
        userkey?.let { e.putString("userkey", it) }
        auto?.let { e.putBoolean("auto", it) }
        filenameDigest?.let { e.putBoolean("filename_digest", it) }
        e.apply()
    }

    fun logout(ctx: Context) = save(ctx, null, "", "")

    /** Uses the account KOReader already signed in with (settings.lua `kosync`), if any. */
    fun importFromKoreader(ctx: Context, acc: KoSyncAccount): Boolean {
        if (acc.username.isNullOrBlank() || acc.userkey.isNullOrBlank()) return false
        save(ctx, acc.server ?: DEFAULT_SERVER, acc.username, acc.userkey, filenameDigest = acc.checksumMethod == 1)
        return true
    }

    private fun base(s: Settings) = s.server.trim().trimEnd('/')

    private fun request(method: String, url: String, s: Settings?, body: JSONObject?): Pair<Int, JSONObject?> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 6000; c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.koreader.v1+json")
            if (s != null) { c.setRequestProperty("x-auth-user", s.username); c.setRequestProperty("x-auth-key", s.userkey) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }
            val json = try { if (text.isNullOrBlank()) null else JSONObject(text) } catch (_: Throwable) { null }
            return code to json
        } finally { c.disconnect() }
    }

    fun register(server: String, username: String, password: String): String? {
        val key = KoDigest.md5Hex(password)
        val (code, json) = request("POST", server.trim().trimEnd('/') + "/users/create", null,
            JSONObject().put("username", username).put("password", key))
        return when (code) {
            201 -> null
            402 -> "That username is already taken."
            else -> json?.optString("message")?.ifBlank { null } ?: "Server answered $code."
        }
    }

    /** Returns null when the credentials work. */
    fun authorize(server: String, username: String, userkey: String): String? {
        val s = Settings(server, username, userkey, true, false, "")
        val (code, json) = request("GET", base(s) + "/users/auth", s, null)
        return if (code == 200) null else json?.optString("message")?.ifBlank { null } ?: if (code == 401) "Wrong username or password." else "Server answered $code."
    }

    fun push(s: Settings, document: String, progress: String, percentage: Double) {
        val (code, json) = request("PUT", base(s) + "/syncs/progress", s, JSONObject()
            .put("document", document).put("progress", progress).put("percentage", Math.round(percentage * 10000) / 10000.0)
            .put("device", "Pocket OS").put("device_id", s.deviceId))
        if (code !in listOf(200, 202)) throw SyncError(code, json?.optString("message") ?: "push failed ($code)")
    }

    fun pull(s: Settings, document: String): Remote? {
        val (code, json) = request("GET", base(s) + "/syncs/progress/" + URLEncoder.encode(document, "UTF-8"), s, null)
        if (code != 200) throw SyncError(code, json?.optString("message") ?: "pull failed ($code)")
        if (json == null || !json.has("percentage")) return null
        return Remote(json.optString("progress").ifBlank { null }, json.optDouble("percentage", 0.0),
            json.optString("device").ifBlank { null }, json.optString("device_id").ifBlank { null },
            if (json.has("timestamp")) json.optLong("timestamp") else null)
    }

    fun documentId(s: Settings, md5: String?, fileName: String): String? =
        if (s.filenameDigest) KoDigest.md5Hex(fileName) else md5
}
