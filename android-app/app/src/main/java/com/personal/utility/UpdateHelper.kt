package com.personal.utility

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val currentVersionCode: Long,
    val remoteVersionCode: Long,
    val remoteVersionName: String,
    val apkDownloadUrl: String,
    val message: String
)

object UpdateHelper {
    fun getInstalledVersionInfo(context: Context): Pair<Long, String> {
        val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pInfo.versionCode.toLong()
        }
        val name = pInfo.versionName ?: "1.0.$code"
        return code to name
    }

    fun checkGitHubRelease(context: Context, repoSlug: String): UpdateCheckResult {
        val (curCode, curName) = getInstalledVersionInfo(context)
        val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
        if (!cleanRepo.contains('/')) {
            return UpdateCheckResult(false, curCode, curCode, curName, "", "Enter GitHub repo as owner/repo first.")
        }

        val endpoints = listOf(
            "https://api.github.com/repos/$cleanRepo/releases/tags/latest",
            "https://api.github.com/repos/$cleanRepo/releases/latest"
        )

        var releaseJson: JSONObject? = null
        for (ep in endpoints) {
            val res = httpGetString(ep)
            if (res.isNotBlank()) {
                releaseJson = try { JSONObject(res) } catch (_: Exception) { null }
                if (releaseJson != null && releaseJson.has("assets")) break
            }
        }

        if (releaseJson == null) {
            return UpdateCheckResult(false, curCode, curCode, curName, "", "No GitHub Release found for $cleanRepo yet.")
        }

        val assets = releaseJson.optJSONArray("assets")
        var apkUrl = ""
        var versionJsonUrl = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val dl = asset.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true)) apkUrl = dl
                if (name.equals("version.json", ignoreCase = true)) versionJsonUrl = dl
            }
        }

        var remoteCode = 0L
        var remoteName = releaseJson.optString("name", curName)
        if (versionJsonUrl.isNotBlank()) {
            val vRaw = httpGetString(versionJsonUrl)
            if (vRaw.isNotBlank()) {
                try {
                    val vJson = JSONObject(vRaw)
                    remoteCode = vJson.optLong("versionCode", 0L)
                    remoteName = vJson.optString("versionName", remoteName)
                } catch (_: Exception) {
                }
            }
        }
        if (remoteCode <= 0L) {
            val body = releaseJson.optString("body", "")
            Regex("""VERSION_CODE=(\d+)""").find(body)?.let {
                remoteCode = it.groupValues[1].toLongOrNull() ?: 0L
            }
        }

        if (apkUrl.isBlank()) {
            return UpdateCheckResult(false, curCode, remoteCode, remoteName, "", "Release found, but app-debug.apk asset is missing.")
        }

        val hasUpdate = remoteCode > curCode
        val msg = if (hasUpdate) {
            "New update v$remoteName (build $remoteCode) ready! Current: $curCode"
        } else {
            "Already on latest version ($curName, build $curCode)."
        }
        return UpdateCheckResult(hasUpdate, curCode, remoteCode, remoteName, apkUrl, msg)
    }

    fun downloadAndPromptInstall(
        context: Context,
        apkUrl: String,
        onProgress: ((percent: Int, etaSec: Int, detail: String) -> Unit)? = null
    ): String {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return "Allow 'Install unknown apps' for WaNexus, then tap Check Update again."
        }

        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updateDir, "app-debug.apk")
        val tmpFile = File(updateDir, "app-debug.apk.tmp")

        var conn: HttpURLConnection? = null
        try {
            onProgress?.invoke(5, 15, "Connecting to GitHub Release...")
            conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 60000
            }
            if (conn.responseCode !in 200..299) {
                onProgress?.invoke(0, 0, "Download failed (HTTP ${conn.responseCode})")
                return "Download failed (HTTP ${conn.responseCode})."
            }
            val totalBytes = conn.contentLengthLong
            val startMs = System.currentTimeMillis()
            var downloaded = 0L
            val buf = ByteArray(16384)
            var lastEmit = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            val mbDone = String.format(Locale.US, "%.1f", downloaded / (1024.0 * 1024.0))
                            val pct = if (totalBytes > 0) ((downloaded * 95) / totalBytes).toInt().coerceIn(5, 95) else 50
                            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.5)
                            val rate = downloaded / elapsedSec
                            val eta = if (totalBytes > downloaded && rate > 0) ((totalBytes - downloaded) / rate).toInt().coerceIn(1, 300) else 5
                            val totalLabel = if (totalBytes > 0) " / ${String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))} MB" else ""
                            onProgress?.invoke(pct, eta, "Downloading APK: $mbDone$totalLabel ($pct%)")
                        }
                    }
                }
            }
            if (apkFile.exists()) apkFile.delete()
            tmpFile.renameTo(apkFile)
            onProgress?.invoke(100, 0, "Download complete! Opening Android installer...")
        } catch (e: Exception) {
            onProgress?.invoke(0, 0, "Download error: ${e.message}")
            return "Download error: ${e.message}"
        } finally {
            conn?.disconnect()
        }

        val contentUri = Uri.parse("content://${context.packageName}.apkprovider/app-debug.apk")
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return "Installer opened! Tap Update to upgrade without uninstalling."
    }

    private fun httpGetString(urlStr: String): String {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "WaNexus-Android-Updater")
            }
            if (conn.responseCode !in 200..299) return ""
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }
}
