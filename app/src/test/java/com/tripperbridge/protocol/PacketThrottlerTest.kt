package com.tripperbridge.protocol

import com.tripperbridge.nav.DistanceUnit
import com.tripperbridge.nav.ManeuverType
import com.tripperbridge.nav.NavigationState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketThrottlerTest {

    @Test
    fun throttlesSteadyUpdatesToOneHertzButFlushesOnManeuverChange() {
        var now = 1_000L
        val throttler = PacketThrottler(minIntervalMs = 1_000L) { now }

        val first = NavigationState(
            isNavigating = true,
            maneuver = ManeuverType.RIGHT,
            distanceValueTenths = 3000,
            distanceUnit = DistanceUnit.METERS
        )
        assertTrue(throttler.shouldSend(first))

        // Changed distance within < 1000ms of lastSentAtMs (1_000L) must be throttled
        now = 1_500L
        val closer = first.copy(distanceValueTenths = 2800)
        assertFalse(throttler.shouldSend(closer))

        // Changed distance after >= 1000ms of lastSentAtMs (1_000L) is allowed
        now = 2_100L
        assertTrue(throttler.shouldSend(closer))

        // Duplicate identical payload rejected even after time passes
        now = 2_150L
        assertFalse(throttler.shouldSend(closer))

        // Maneuver change flushes immediately within 100ms of lastSentAtMs (2_100L)
        now = 2_200L
        val nextTurn = closer.copy(maneuver = ManeuverType.U_TURN_LEFT, distanceValueTenths = 800)
        assertTrue(throttler.shouldSend(nextTurn))
    }
}
