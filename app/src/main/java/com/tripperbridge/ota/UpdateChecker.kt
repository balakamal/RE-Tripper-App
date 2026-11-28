package com.tripperbridge.ota

import android.content.Context

data class OtaUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val changelog: String
)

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
