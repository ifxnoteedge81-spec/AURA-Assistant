package com.personal.utility

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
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

    fun checkGitHubRelease(context: Context, repoSlug: String, forceDownload: Boolean = false): UpdateCheckResult {
        val (curCode, curName) = getInstalledVersionInfo(context)
        val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
        if (!cleanRepo.contains('/')) {
            return UpdateCheckResult(false, curCode, curCode, curName, "", "Enter GitHub repo as owner/repo first.")
        }

        val directVersionUrl = "https://github.com/$cleanRepo/releases/download/latest/version.json"
        val directApkUrl = "https://github.com/$cleanRepo/releases/download/latest/app-debug.apk"

        var remoteCode = 0L
        var remoteName = curName
        var apkUrl = ""

        // 1. Direct CDN check first (bypasses api.github.com mobile-data rate limits!)
        val directVersionRaw = httpGetString(directVersionUrl)
        if (directVersionRaw.isNotBlank()) {
            try {
                val vJson = JSONObject(directVersionRaw)
                remoteCode = vJson.optLong("versionCode", 0L)
                remoteName = vJson.optString("versionName", remoteName)
                apkUrl = directApkUrl
            } catch (_: Exception) {
            }
        }

        // 2. GitHub Releases API fallback
        if (apkUrl.isBlank()) {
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
                if (forceDownload) {
                    return UpdateCheckResult(true, curCode, curCode, curName, directApkUrl, "Trying direct APK download from GitHub Release...")
                }
                return UpdateCheckResult(false, curCode, curCode, curName, "", "No GitHub Release found for $cleanRepo yet (or rate limited; tap Force Update).")
            }

            val assets = releaseJson.optJSONArray("assets")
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
            remoteName = releaseJson.optString("name", curName)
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
        }

        if (apkUrl.isBlank()) {
            apkUrl = directApkUrl
        }

        val hasUpdate = forceDownload || remoteCode > curCode
        val msg = when {
            forceDownload -> "Force downloading latest APK (build $remoteCode vs installed $curCode)..."
            remoteCode > curCode -> "New update v$remoteName (build $remoteCode) ready! Current: $curCode"
            else -> "Already on latest version ($curName, build $curCode). Tap 'Force Re-install' if needed."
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
            return "Allow 'Install unknown apps' for WaNexus, then tap Update again."
        }

        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updateDir, "app-debug.apk")
        val tmpFile = File(updateDir, "app-debug.apk.tmp")

        var conn: HttpURLConnection? = null
        try {
            onProgress?.invoke(5, 15, "Connecting to GitHub Release CDN...")
            conn = openFollowingRedirects(apkUrl)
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
                        if (now - lastEmit >= 200L) {
                            lastEmit = now
                            val mbDone = String.format(Locale.US, "%.1f", downloaded / (1024.0 * 1024.0))
                            val pct = if (totalBytes > 0) ((downloaded * 90) / totalBytes).toInt().coerceIn(5, 92) else 50
                            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.5)
                            val rate = downloaded / elapsedSec
                            val eta = if (totalBytes > downloaded && rate > 0) ((totalBytes - downloaded) / rate).toInt().coerceIn(1, 300) else 5
                            val totalLabel = if (totalBytes > 0) " / ${String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))} MB" else ""
                            onProgress?.invoke(pct, eta, "Downloading APK: $mbDone$totalLabel ($pct%)")
                        }
                    }
                }
            }

            // Validate APK ZIP magic bytes ('P','K',0x03,0x04) & minimum size
            if (!tmpFile.exists() || tmpFile.length() < 512_000L || !hasZipMagic(tmpFile)) {
                tmpFile.delete()
                onProgress?.invoke(0, 0, "Downloaded file was not a valid APK")
                return "Downloaded file appears invalid or incomplete. Check internet & retry."
            }

            if (apkFile.exists()) apkFile.delete()
            tmpFile.renameTo(apkFile)
            onProgress?.invoke(94, 2, "Installing via Android PackageInstaller...")
        } catch (e: Exception) {
            onProgress?.invoke(0, 0, "Download error: ${e.message}")
            return "Download error: ${e.message}"
        } finally {
            conn?.disconnect()
        }

        // Primary path: Official Android PackageInstaller.Session (works cleanly across Android 8-16 & ColorOS/MIUI)
        return try {
            installViaPackageInstallerSession(context, apkFile)
            "System Update prompt launched! Tap Update to upgrade in-place."
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("PackageInstaller session note: ${e.message} — using ContentProvider fallback")
            fallbackViewApk(context)
            "Fallback installer opened! Tap Update."
        }
    }

    private fun installViaPackageInstallerSession(context: Context, apkFile: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            FileInputStream(apkFile).use { input ->
                session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                    }
                    session.fsync(out)
                }
            }

            val receiverIntent = Intent(context, UpdateInstallReceiver::class.java).apply {
                action = "com.personal.utility.ACTION_INSTALL_COMMIT"
                setPackage(context.packageName)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(context, sessionId, receiverIntent, flags)
            session.commit(pi.intentSender)
        } catch (e: Exception) {
            session.abandon()
            throw e
        } finally {
            session.close()
        }
    }

    fun fallbackViewApk(context: Context) {
        try {
            val contentUri = Uri.parse("content://${context.packageName}.apkprovider/app-debug.apk")
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (!MainActivity.launchInstallerDialog(installIntent)) {
                context.startActivity(installIntent)
            }
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("Fallback installer failed: ${e.message}")
        }
    }

    fun openDownloadInBrowser(context: Context, repoSlug: String) {
        val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").trim('/')
        val url = "https://github.com/$cleanRepo/releases/download/latest/app-debug.apk"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun hasZipMagic(file: File): Boolean {
        return try {
            FileInputStream(file).use { fis ->
                val b = ByteArray(4)
                fis.read(b) == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte() && b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun openFollowingRedirects(
        startUrl: String,
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 60000,
        maxHops: Int = 6
    ): HttpURLConnection {
        var cur = startUrl
        repeat(maxHops) {
            val conn = (URL(cur).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "WaNexus-Android-Updater")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw java.io.IOException("Empty redirect from $cur")
                cur = URL(URL(cur), loc).toString()
            } else {
                return conn
            }
        }
        throw java.io.IOException("Too many redirects for $startUrl")
    }

    private fun httpGetString(urlStr: String): String {
        var conn: HttpURLConnection? = null
        return try {
            conn = openFollowingRedirects(urlStr, connectTimeoutMs = 8000, readTimeoutMs = 12000)
            if (conn.responseCode !in 200..299) return ""
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }
}
