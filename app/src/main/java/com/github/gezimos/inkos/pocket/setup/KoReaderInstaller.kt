package com.github.gezimos.inkos.pocket.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Optional KOReader installer. The release is always read from the official KOReader GitHub releases API
 * (nothing is hardcoded), the 32-bit ARM APK is picked by name, downloaded natively, checked with SHA-256
 * and handed to Android's own package installer. No silent install, no root, no uninstalling.
 */
object KoReaderInstaller {
    const val API = "https://api.github.com/repos/koreader/koreader/releases/latest"

    data class Asset(val name: String, val url: String, val size: Long, val sha256: String?)
    data class Release(val tag: String, val asset: Asset)

    class InstallProblem(val userMessage: String, cause: Throwable? = null) : Exception(userMessage, cause)

    // ---- pure helpers (unit tested) ----

    fun pickArmV7(names: List<String>) = KoAssets.pickArmV7(names)
    fun parseDigest(d: String?) = KoAssets.parseDigest(d)
    fun parseChecksumFile(text: String, fileName: String) = KoAssets.parseChecksumFile(text, fileName)

    fun parseRelease(json: String): ReleaseInfo {
        val o = JSONObject(json)
        val arr = o.getJSONArray("assets")
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }
        return ReleaseInfo(o.optString("tag_name"), all.map {
            Asset(it.optString("name"), it.optString("browser_download_url"), it.optLong("size"), parseDigest(it.optString("digest", "")))
        })
    }

    data class ReleaseInfo(val tag: String, val assets: List<Asset>)

    fun select(info: ReleaseInfo): Release? {
        val name = pickArmV7(info.assets.map { it.name }) ?: return null
        return Release(info.tag, info.assets.first { it.name == name })
    }

    // ---- network ----

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "PocketOS-Setup")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return c
    }

    private fun text(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode == 403 || c.responseCode == 429) throw InstallProblem("GitHub is limiting requests right now. Try again in a few minutes.")
            if (c.responseCode != 200) throw InstallProblem("Couldn't read the KOReader release list (${c.responseCode}).")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Latest stable release with a usable 32-bit ARM APK and a checksum. Blocking: call off the main thread. */
    fun fetchLatest(): Release {
        val info = try { parseRelease(text(API)) } catch (e: InstallProblem) { throw e } catch (e: IOException) {
            throw InstallProblem("No internet connection. Connect to Wi-Fi and try again.", e)
        } catch (e: Exception) { throw InstallProblem("Couldn't understand the KOReader release list.", e) }
        val rel = select(info) ?: throw InstallProblem("This KOReader release has no 32-bit ARM Android APK for the S4.")
        if (rel.asset.sha256 != null) return rel
        // No digest on the asset: look for a published checksum file next to it.
        val side = info.assets.firstOrNull { it.name.equals(rel.asset.name + ".sha256", true) || it.name.equals(rel.asset.name + ".sha256sum", true) }
        val sum = side?.let { try { parseChecksumFile(text(it.url), rel.asset.name) } catch (_: Exception) { null } }
        if (sum == null) throw InstallProblem("This release doesn't publish a checksum, so Pocket OS can't verify it. Nothing was installed.")
        return rel.copy(asset = rel.asset.copy(sha256 = sum))
    }

    fun cacheFile(ctx: Context, name: String) = File(File(ctx.cacheDir, "koreader").apply { mkdirs() }, name)

    /** Downloads and verifies. Blocking. [progress] gets bytes done and total; [cancelled] aborts. Deletes bad files. */
    fun download(ctx: Context, rel: Release, cancelled: () -> Boolean, progress: (Long, Long) -> Unit): File {
        val out = cacheFile(ctx, rel.asset.name)
        val part = File(out.path + ".part")
        val md = MessageDigest.getInstance("SHA-256")
        try {
            val c = open(rel.asset.url).also { it.setRequestProperty("Accept", "application/octet-stream") }
            try {
                if (c.responseCode != 200) throw InstallProblem("The download was refused (${c.responseCode}).")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.asset.size
                var done = 0L
                c.inputStream.use { ins -> part.outputStream().use { os ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelled()) throw InstallProblem("Download cancelled.")
                        val n = ins.read(buf); if (n < 0) break
                        os.write(buf, 0, n); md.update(buf, 0, n); done += n; progress(done, total)
                    }
                } }
            } finally { c.disconnect() }
        } catch (e: InstallProblem) { part.delete(); throw e
        } catch (e: IOException) { part.delete(); throw InstallProblem("The download was interrupted. Check your connection and try again.", e) }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (!hex.equals(rel.asset.sha256, true)) { part.delete(); throw InstallProblem("The downloaded file didn't match its checksum, so it was discarded. Try again.") }
        out.delete(); part.renameTo(out)
        return out
    }

    // ---- install ----

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context) = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    fun installIntent(ctx: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
