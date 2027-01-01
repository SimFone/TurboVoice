package com.turbovoice.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** A newer published release, as read from the GitHub Releases API. */
data class UpdateRelease(
    val versionName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
)

/**
 * Self-update from the repo's GitHub Releases, same as FlipLaunch: releases
 * are published by hand (a signed release APK attached to a `vX.Y` tag - see
 * the README), and this reads `releases/latest`, which skips drafts and
 * pre-releases.
 *
 * [fetchLatest] and [download] do network I/O and must run off the main thread.
 */
object UpdateChecker {

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/SimFone/TurboVoice/releases/latest"

    /** How often it checks on its own (MainActivity.maybeCheckForUpdate and UpdateJob). */
    const val CHECK_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

    /** After a failed automatic check (offline, rate-limited...), retry about a day later. */
    const val RETRY_AFTER_FAILURE_MS = 24L * 60 * 60 * 1000

    private const val TIMEOUT_MS = 15_000

    fun isCheckDue(context: Context): Boolean {
        // A last-check time in the future means the clock was turned back; check anyway.
        val since = System.currentTimeMillis() - ProvisioningSettings.getLastUpdateCheckAt(context)
        return since !in 0 until CHECK_INTERVAL_MS
    }

    /** [fetchLatest], remembering what it found for the Update button and the notification. A
     *  failed check is due again in a day rather than a week. */
    fun check(context: Context): UpdateRelease? {
        val now = System.currentTimeMillis()
        // Recorded up front so another check doesn't start while this one is under way.
        ProvisioningSettings.setLastUpdateCheckAt(context, now)
        try {
            return fetchLatest(context).also { ProvisioningSettings.setAvailableUpdate(context, it) }
        } catch (e: Exception) {
            ProvisioningSettings.setLastUpdateCheckAt(context, now - CHECK_INTERVAL_MS + RETRY_AFTER_FAILURE_MS)
            throw e
        }
    }

    /**
     * The latest release if it's newer than the installed version and has an
     * APK attached, else null. Throws on network/parse errors.
     */
    fun fetchLatest(context: Context): UpdateRelease? {
        val conn = open(LATEST_RELEASE_URL).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        val json = try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("HTTP ${conn.responseCode}")
            }
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }

        val version = json.getString("tag_name").removePrefix("v").removePrefix("V")
        if (!isNewer(version, installedVersion(context))) return null

        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                return UpdateRelease(
                    versionName = version,
                    apkUrl = asset.getString("browser_download_url"),
                    apkSizeBytes = asset.optLong("size"),
                )
            }
        }
        return null
    }

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    /** True if dotted version [candidate] (e.g. "1.10.2") is higher than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    // "1.2-beta" -> [1, 2]: anything after the first non-numeric part is ignored.
    private fun parts(version: String): List<Int> =
        version.split('.').map { it.takeWhile(Char::isDigit) }
            .takeWhile { it.isNotEmpty() }
            .map { it.toInt() }

    /** Downloads [release]'s APK, replacing any earlier download, and returns the file. Stops
     *  with an exception once [cancelled] is set. [onProgress] gets 0 to 100, off the main thread. */
    fun download(
        context: Context,
        release: UpdateRelease,
        cancelled: AtomicBoolean,
        onProgress: (Int) -> Unit,
    ): File {
        val dir = File(updateCacheDir(context), "updates")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        // Its own name each time, so a download being cancelled can't write into the next one.
        val file = File(dir, "update-${System.currentTimeMillis()}.apk")
        // github.com download links redirect (https -> https) to a CDN host,
        // which HttpURLConnection follows on its own.
        val conn = open(release.apkUrl)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("HTTP ${conn.responseCode}")
            }
            val expected = if (release.apkSizeBytes > 0) release.apkSizeBytes else conn.contentLength.toLong()
            var done = 0L
            var shown = -1
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        if (cancelled.get()) throw java.io.IOException("cancelled")
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (expected > 0) {
                            val percent = (done * 100 / expected).toInt().coerceAtMost(100)
                            if (percent != shown) {
                                shown = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (expected > 0 && done != expected) throw java.io.IOException("got $done of $expected bytes")
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        return file
    }

    /** Below Android 7 the installer can't read content:// links, only a plain file outside the
     *  app's private storage. The external cache needs no permission. */
    private fun updateCacheDir(context: Context): File =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) context.cacheDir
        else context.externalCacheDir ?: context.cacheDir

    /**
     * Hands [apk] to the system package installer. On Android 8+ the installer
     * itself asks the user to allow "Install unknown apps" for TurboVoice the
     * first time, then carries on with the install.
     */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        } else {
            Uri.fromFile(apk)
        }
        @Suppress("DEPRECATION")
        return Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            return cm.activeNetworkInfo?.type == ConnectivityManager.TYPE_WIFI
        }
        return cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // GitHub's API rejects requests without a User-Agent.
            setRequestProperty("User-Agent", "TurboVoice")
        }
}
