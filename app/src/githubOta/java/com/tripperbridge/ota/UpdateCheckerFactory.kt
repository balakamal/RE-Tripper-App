package com.tripperbridge.ota

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.tripperbridge.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object UpdateCheckerFactory {
    fun create(): UpdateChecker = GitHubReleaseUpdateChecker()
}

private class GitHubReleaseUpdateChecker : UpdateChecker {
    override val isSupported: Boolean = BuildConfig.OTA_ENABLED && BuildConfig.GITHUB_REPO.isNotBlank()

    override suspend fun checkForUpdate(currentVersionCode: Int): OtaCheckState = withContext(Dispatchers.IO) {
        if (!isSupported) return@withContext OtaCheckState.Disabled
        runCatching {
            val manifestUrl = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest/download/version.json"
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val remoteCode = json.getInt("versionCode")
            if (remoteCode > currentVersionCode) {
                OtaCheckState.UpdateAvailable(
                    OtaUpdateInfo(
                        versionCode = remoteCode,
                        versionName = json.optString("versionName", "1.0.$remoteCode"),
                        apkUrl = json.getString("apkUrl"),
                        sha256 = json.optString("sha256", ""),
                        changelog = json.optString("changelog", "New CI build available")
                    )
                )
            } else {
                OtaCheckState.UpToDate
            }
        }.getOrElse { err ->
            OtaCheckState.Error(err.message ?: "Unable to check GitHub Releases")
        }
    }

    override suspend fun downloadAndInstall(
        context: Context,
        info: OtaUpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
            val apkFile = File(otaDir, "tripperbridge-update.apk")

            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")

            conn.inputStream.use { input ->
                apkFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }

            if (info.sha256.isNotBlank()) {
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                require(actualSha.equals(info.sha256, ignoreCase = true)) {
                    "APK SHA-256 verification failed"
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        }
    }
}
