package com.tripperbridge.ota

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tripperbridge.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateCheckerFactory {
    fun create(): UpdateChecker = GitHubReleaseUpdateChecker()
}

private class GitHubReleaseUpdateChecker : UpdateChecker {
    override val isSupported: Boolean = BuildConfig.OTA_ENABLED && BuildConfig.GITHUB_REPO.isNotBlank()

    override suspend fun checkForUpdate(currentVersionCode: Int): OtaCheckState = withContext(Dispatchers.IO) {
        if (!isSupported) return@withContext OtaCheckState.Disabled
        val manifestUrl = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/latest/version.json"
        val startedAt = System.currentTimeMillis()
        var statusCode: Int? = null
        var bytesCount = 0L

        runCatching {
            require(GitHubUrlGuard.isAllowed(manifestUrl)) { "Blocked non-GitHub host: $manifestUrl" }
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
            }
            statusCode = conn.responseCode
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            bytesCount = body.toByteArray(Charsets.UTF_8).size.toLong()
            require(GitHubUrlGuard.isAllowed(conn.url.toString())) { "Blocked redirect host: ${conn.url}" }

            val json = JSONObject(body)
            val remoteCode = json.getInt("versionCode")
            val apkUrl = json.getString("apkUrl")
            require(GitHubUrlGuard.isAllowed(apkUrl)) { "Blocked non-GitHub APK URL: $apkUrl" }

            NetworkCallMonitor.record(
                NetworkCallEntry(
                    method = "GET",
                    url = manifestUrl,
                    statusCode = statusCode,
                    bytesTransferred = bytesCount,
                    durationMs = System.currentTimeMillis() - startedAt,
                    outcome = if (remoteCode > currentVersionCode) "Update v$remoteCode found" else "Up to date"
                )
            )

            if (remoteCode > currentVersionCode) {
                OtaCheckState.UpdateAvailable(
                    OtaUpdateInfo(
                        versionCode = remoteCode,
                        versionName = json.optString("versionName", "1.0.$remoteCode"),
                        apkUrl = apkUrl,
                        sha256 = json.optString("sha256", ""),
                        changelog = json.optString("changelog", "New CI build available")
                    )
                )
            } else {
                OtaCheckState.UpToDate
            }
        }.getOrElse { err ->
            NetworkCallMonitor.record(
                NetworkCallEntry(
                    method = "GET",
                    url = manifestUrl,
                    statusCode = statusCode,
                    bytesTransferred = bytesCount,
                    durationMs = System.currentTimeMillis() - startedAt,
                    outcome = "Error: ${err.message ?: "Request failed"}"
                )
            )
            OtaCheckState.Error(err.message ?: "Unable to check GitHub Releases")
        }
    }

    override fun openReleaseInBrowser(context: Context, info: OtaUpdateInfo): Result<Unit> = runCatching {
        require(GitHubUrlGuard.isAllowed(info.apkUrl)) { "Blocked non-GitHub APK URL" }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
