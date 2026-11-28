package com.tripperbridge.protocol

import com.tripperbridge.nav.NavigationState

/**
 * Enforces a 1 Hz max steady-state transmission rate to protect RE_DISP's BLE buffer,
 * while flushing immediately on maneuver changes or navigation start/stop transitions.
 */
class PacketThrottler(
    private val minIntervalMs: Long = 1_000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastSentAtMs: Long = Long.MIN_VALUE
    private var lastState: NavigationState? = null

    fun shouldSend(candidate: NavigationState): Boolean {
        val prev = lastState
        val now = clockMs()

        val isSemanticChange = prev == null ||
            prev.isNavigating != candidate.isNavigating ||
            prev.maneuver != candidate.maneuver

        if (isSemanticChange) {
            lastState = candidate
            lastSentAtMs = now
            return true
        }

        val isIdenticalPayload = prev.distanceValueTenths == candidate.distanceValueTenths &&
            prev.distanceUnit == candidate.distanceUnit &&
            prev.instructionText == candidate.instructionText &&
            prev.etaMinutes == candidate.etaMinutes

        if (isIdenticalPayload) {
            return false
        }

        if (now - lastSentAtMs >= minIntervalMs) {
            lastState = candidate
            lastSentAtMs = now
            return true
        }

        return false
    }

    fun reset() {
        lastSentAtMs = Long.MIN_VALUE
        lastState = null
    }
}
