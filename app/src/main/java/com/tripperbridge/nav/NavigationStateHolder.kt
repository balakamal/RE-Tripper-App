package com.tripperbridge.nav

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UnknownIconSnapshot(
    val dHashHex: String,
    val instructionText: String,
    val capturedAtMs: Long
)

object NavigationStateHolder {
    private val _navigationState = MutableStateFlow(NavigationState())
    val navigationState: StateFlow<NavigationState> = _navigationState.asStateFlow()

    private val _activeAlert = MutableStateFlow<PodAlertOverlay?>(null)
    val activeAlert: StateFlow<PodAlertOverlay?> = _activeAlert.asStateFlow()

    private val _unknownIconSnapshots = MutableStateFlow<List<UnknownIconSnapshot>>(emptyList())
    val unknownIconSnapshots: StateFlow<List<UnknownIconSnapshot>> = _unknownIconSnapshots.asStateFlow()

    fun updateNavigation(state: NavigationState) {
        _navigationState.value = state
        if (state.maneuver == ManeuverType.UNKNOWN && state.iconHashHex.isNotBlank()) {
            val current = _unknownIconSnapshots.value
            if (current.none { it.dHashHex == state.iconHashHex }) {
                _unknownIconSnapshots.value = (listOf(
                    UnknownIconSnapshot(
                        dHashHex = state.iconHashHex,
                        instructionText = state.instructionText,
                        capturedAtMs = state.updatedAtMs
                    )
                ) + current).take(10)
            }
        }
    }

    fun clearNavigation() {
        _navigationState.value = NavigationState(isNavigating = false, updatedAtMs = System.currentTimeMillis())
    }

    fun postAlert(alert: PodAlertOverlay) {
        val current = _activeAlert.value
        if (current == null || alert.priority >= current.priority) {
            _activeAlert.value = alert
        }
    }

    fun clearCallAlert(packageName: String? = null) {
        val current = _activeAlert.value
        if (current is PodAlertOverlay.IncomingCall &&
            (packageName == null || current.packageName.isBlank() || current.packageName == packageName)
        ) {
            _activeAlert.value = null
        }
    }

    fun clearExpiredAlert(nowMs: Long = System.currentTimeMillis()) {
        val current = _activeAlert.value
        val expired = when (current) {
            is PodAlertOverlay.PhoneNotification -> nowMs >= current.expiresAtMs
            is PodAlertOverlay.LowBattery -> nowMs >= current.expiresAtMs
            else -> false
        }
        if (expired) {
            _activeAlert.value = null
        }
    }

    fun clearAlert() {
        _activeAlert.value = null
    }
}
