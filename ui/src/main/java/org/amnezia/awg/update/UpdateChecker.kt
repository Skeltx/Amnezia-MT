/*
 * Copyright 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val build: Int,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
)

/**
 * Checks GitHub releases for a newer build. The release tag is `v<run number>` and CI passes that
 * number as the APK versionCode, so the comparison is a simple integer check.
 */
object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/Skeltx/Amnezia-MT/releases/latest"
    private const val USER_AGENT = "AmneziaMT"

    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = fetch(API_URL)
        val json = JSONObject(body)
        val tag = json.optString("tag_name")
        val build = Regex("""^v(\d+)$""").find(tag)?.groupValues?.get(1)?.toIntOrNull()
            ?: return@withContext null
        if (build <= currentBuild(context)) return@withContext null

        val assets = json.optJSONArray("assets") ?: return@withContext null
        var apkUrl: String? = null
        var apkSize = 0L
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name") == "ui-release.apk") {
                apkUrl = asset.optString("browser_download_url")
                apkSize = asset.optLong("size")
                break
            }
        }
        if (apkUrl.isNullOrBlank()) return@withContext null

        val name = json.optString("name")
        val version = Regex("""\d+\.\d+\.\d+""").find(name)?.value ?: tag
        UpdateInfo(
            build = build,
            versionName = version,
            notes = cleanNotes(json.optString("body")),
            apkUrl = apkUrl,
            apkSize = apkSize,
        )
    }

    fun currentBuild(context: Context): Int {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }

    private fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", USER_AGENT)
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun cleanNotes(body: String): String = body
        .lineSequence()
        .filterNot { it.startsWith(">") || it.startsWith("**Файлы**") || it.startsWith("**Установка**") }
        .joinToString("\n")
        .replace("**", "")
        .replace(Regex("""\[([^\]]+)]\((?:[^)]+)\)"""), "$1")
        .trim()
        .take(4000)
}

/** Downloads the release APK and hands it to the system installer. */
object UpdateInstaller {
    private const val APK_MIME = "application/vnd.android.package-archive"

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            android.net.Uri.parse("package:${context.packageName}"),
        )
        context.startActivity(intent)
    }

    /** A previously downloaded, fully sized APK for this release, if any. */
    fun cached(context: Context, info: UpdateInfo): File? {
        val apk = File(File(context.cacheDir, "updates"), "amnezia-mt-v${info.build}.apk")
        return apk.takeIf { it.isFile && (info.apkSize <= 0 || it.length() == info.apkSize) }
    }

    /**
     * Downloads with HTTP range resume and a few retries: a 90 MB APK over a mobile link often
     * drops mid-transfer, and restarting from zero is both slow and data-hungry.
     */
    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "amnezia-mt-v${info.build}.apk")
        var lastError: IOException? = null
        for (attempt in 1..3) {
            try {
                downloadOnce(target, info, onProgress)
                if (info.apkSize > 0 && target.length() != info.apkSize) {
                    throw IOException("incomplete APK (${target.length()} of ${info.apkSize})")
                }
                return@withContext target
            } catch (e: IOException) {
                lastError = e
                if (attempt < 3) delay(1500L * attempt)
            }
        }
        throw lastError ?: IOException("download failed")
    }

    private fun downloadOnce(target: File, info: UpdateInfo, onProgress: (Int) -> Unit) {
        val existing = target.length().takeIf { it > 0 } ?: 0L
        val connection = URL(info.apkUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "AmneziaMT")
        if (existing > 0) connection.setRequestProperty("Range", "bytes=$existing-")
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                if (existing > 0) target.delete()
            } else if (code == HttpURLConnection.HTTP_PARTIAL) {
                // Resume from the byte we already have, but only if the server confirms the
                // range; otherwise the file would silently contain a wrong byte sequence.
                val contentRange = connection.getHeaderField("Content-Range")
                val match = contentRange?.let { Regex("""bytes\s+(\d+)-(\d+)/(\d+)""").find(it) }
                val start = match?.groupValues?.get(1)?.toLongOrNull()
                val total = match?.groupValues?.get(3)?.toLongOrNull()
                if (start != existing || (total != null && info.apkSize > 0 && total != info.apkSize)) {
                    target.delete()
                    throw IOException("bad Content-Range: $contentRange")
                }
            } else {
                if (code == 416) target.delete() // stale partial file, restart from zero
                throw IOException("HTTP $code")
            }
            val resumed = code == HttpURLConnection.HTTP_PARTIAL
            val start = if (resumed) existing else 0L
            val total = info.apkSize.takeIf { it > 0 }
                ?: connection.contentLengthLong.takeIf { it > 0 }?.plus(start)
            var copied = start
            connection.inputStream.use { input ->
                java.io.FileOutputStream(target, resumed).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total != null && total > 0) {
                            onProgress((copied * 100 / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (target.length() <= 0) throw IOException("empty APK")
    }

    @Suppress("DEPRECATION")
    fun verifySignature(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: return false
        // Never hand a different package to the installer, even if the signing key matches.
        if (archive.packageName != context.packageName) return false
        val remote = archive.signingInfo?.apkContentsSigners ?: return false
        val local = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners ?: return false
        return remote.any { candidate ->
            local.any { own -> candidate.toByteArray().contentEquals(own.toByteArray()) }
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
