package com.tripperbridge.ota

import android.content.Context

object UpdateCheckerFactory {
    fun create(): UpdateChecker = object : UpdateChecker {
        override val isSupported: Boolean = false

        override suspend fun checkForUpdate(currentVersionCode: Int): OtaCheckState =
            OtaCheckState.Disabled

        override suspend fun downloadAndInstall(
            context: Context,
            info: OtaUpdateInfo,
            onProgress: (Int) -> Unit
        ): Result<Unit> = Result.failure(UnsupportedOperationException("OTA disabled in offline build"))
    }
}
