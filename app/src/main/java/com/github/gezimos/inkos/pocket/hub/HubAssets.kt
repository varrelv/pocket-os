package com.github.gezimos.inkos.pocket.hub

import android.content.Context

/** Serves the Companion Web app bundled in the APK (assets/hub). Static, public, read-only. */
object HubAssets {
    private val SAFE = Regex("^/[A-Za-z0-9._/-]{0,200}$")

    fun type(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html; charset=utf-8"
        "js" -> "text/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "webmanifest" -> "application/manifest+json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "txt" -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }

    fun serve(ctx: Context, path: String): HubResponse {
        if (!SAFE.matches(path) || path.contains("..") || path.contains("//")) return notFound()
        val name = if (path == "/" || path == "/index.html") "index.html" else path.removePrefix("/")
        val bytes = try { ctx.assets.open("hub/$name").use { it.readBytes() } } catch (_: Exception) { return notFound() }
        val cache = when {
            name == "index.html" || name.endsWith(".webmanifest") -> "no-cache"
            name.startsWith("fonts/") || name.startsWith("icons/") -> "public, max-age=604800"
            else -> "no-cache"
        }
        return HubResponse(200, type(name), bytes, headers = mapOf("Cache-Control" to cache))
    }

    private fun notFound() = HubResponse.text(404, "text/plain; charset=utf-8", "Not found")
}
