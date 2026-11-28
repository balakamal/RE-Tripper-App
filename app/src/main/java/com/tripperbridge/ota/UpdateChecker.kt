package com.tripperbridge.ota

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

data class OtaUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String
)

data class NetworkCallEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val method: String,
    val url: String,
    val statusCode: Int?,
    val bytesTransferred: Long,
    val durationMs: Long,
    val outcome: String
)

object NetworkCallMonitor {
    private val _calls = MutableStateFlow<List<NetworkCallEntry>>(emptyList())
    val calls: StateFlow<List<NetworkCallEntry>> = _calls.asStateFlow()

    fun record(entry: NetworkCallEntry) {
        _calls.value = (listOf(entry) + _calls.value).take(100)
    }

    fun clear() {
        _calls.value = emptyList()
    }
}

object GitHubUrlGuard {
    fun isAllowed(urlString: String): Boolean {
        val uri = runCatching { URI(urlString) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" || host.endsWith(".githubusercontent.com")
    }
}

sealed interface OtaCheckState {
    data object Disabled : OtaCheckState
    data object Idle : OtaCheckState
    data object Checking : OtaCheckState
    data object UpToDate : OtaCheckState
    data class UpdateAvailable(val info: OtaUpdateInfo) : OtaCheckState
    data class Downloading(val progressPercent: Int) : OtaCheckState
    data class Error(val message: String) : OtaCheckState
}

interface UpdateChecker {
    val isSupported: Boolean
    suspend fun checkForUpdate(currentVersionCode: Int): OtaCheckState
    suspend fun downloadAndInstall(context: Context, info: OtaUpdateInfo, onProgress: (Int) -> Unit): Result<Unit>
}
