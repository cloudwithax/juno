package org.minerva.juno.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.minerva.juno.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub Releases for newer Juno APKs, downloads with progress + SHA-256
 * verification, and hands the APK off to Android's package installer.
 */
object AppUpdater {

    const val REPO = "cloudwithax/juno"
    const val LATEST_RELEASE_URL = "https://github.com/$REPO/releases/latest"
    private const val API_LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    data class ReleaseInfo(
        val tag: String,
        val version: String,
        val notes: String,
        val htmlUrl: String,
        val apkUrl: String?,
        val apkSize: Long,
        val sha256: String?,
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Compare semantic version strings like "0.1.1" vs "0.1.0" (ignoring leading 'v'). */
    fun isNewer(latest: String, current: String = BuildConfig.VERSION_NAME): Boolean {
        val a = parseVersion(latest)
        val b = parseVersion(current)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    private fun parseVersion(raw: String): List<Int> =
        raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

    suspend fun checkLatest(): ReleaseInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(API_LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Juno/${BuildConfig.VERSION_NAME} (Android)")
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("GitHub returned HTTP ${res.code}")
            val body = res.body?.string() ?: error("Empty response from GitHub")
            val json = JSONObject(body)
            val tag = json.optString("tag_name").ifBlank { error("Release has no tag") }
            val htmlUrl = json.optString("html_url").ifBlank { LATEST_RELEASE_URL }
            val notes = json.optString("body").trim()
            val assets = json.optJSONArray("assets")

            var apkUrl: String? = null
            var apkSize = 0L
            var sha256: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url").ifBlank { null }
                        apkSize = a.optLong("size", 0L)
                        val digest = a.optString("digest")
                        if (digest.startsWith("sha256:", ignoreCase = true)) {
                            sha256 = digest.substringAfter(':').trim().takeIf { it.length == 64 }
                        }
                        break
                    }
                }
            }

            ReleaseInfo(
                tag = tag,
                version = tag.removePrefix("v").removePrefix("V"),
                notes = notes,
                htmlUrl = htmlUrl,
                apkUrl = apkUrl,
                apkSize = apkSize,
                sha256 = sha256,
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (done: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val url = release.apkUrl ?: error("This release has no APK attached")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles { f -> f.name.endsWith(".apk", ignoreCase = true) }?.forEach { it.delete() }

        val target = File(dir, "juno-${release.version}.apk")
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Juno/${BuildConfig.VERSION_NAME} (Android)")
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("Download failed (HTTP ${res.code})")
            val body = res.body ?: error("Empty download body")
            val total = body.contentLength().takeIf { it > 0L } ?: release.apkSize
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastEmit = 0L

            body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(1 shl 15)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || done == total) {
                            lastEmit = now
                            onProgress(done, total)
                        }
                    }
                }
            }

            val expected = release.sha256
            if (expected != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    target.delete()
                    error("APK checksum mismatch — download may be corrupted")
                }
            }
        }
        target
    }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openReleasePage(context: Context, url: String = LATEST_RELEASE_URL) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
