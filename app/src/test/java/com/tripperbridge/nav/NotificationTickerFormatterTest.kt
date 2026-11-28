package com.tripperbridge.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTickerFormatterTest {

    @Test
    fun compactsNavigationTextWithin24Bytes() {
        val flyover = NavigationState(
            isNavigating = true,
            maneuver = ManeuverType.FLYOVER,
            instructionText = "Take the flyover onto Hosur Road"
        )
        val compactedFlyover = NotificationTickerFormatter.compactNavigationText(flyover)
        assertEquals("[FLY] Hosur Rd", compactedFlyover)
        assertTrue(compactedFlyover.length <= NotificationTickerFormatter.POD_TEXT_LIMIT)

        val longTurn = NavigationState(
            isNavigating = true,
            maneuver = ManeuverType.RIGHT,
            instructionText = "Turn right onto Mahatma Gandhi Road"
        )
        val compactedTurn = NotificationTickerFormatter.compactNavigationText(longTurn)
        assertEquals("Mahatma Gandhi Rd", compactedTurn)
        assertTrue(compactedTurn.length <= NotificationTickerFormatter.POD_TEXT_LIMIT)
    }

    @Test
    fun formatsAlertsWithin24AsciiBytes() {
        val msg = PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav Sharma",
            snippet = "Fuel stop ahead near Hosur?",
            appLabel = "WhatsApp"
        )
        val formattedMsg = NotificationTickerFormatter.formatTickerText(msg)
        assertTrue(formattedMsg.startsWith("[WA] Aarav"))
        assertTrue(formattedMsg.length <= NotificationTickerFormatter.POD_TEXT_LIMIT)
        assertTrue(formattedMsg.all { it.code in 0x20..0x7E })

        val call = PodAlertOverlay.IncomingCall(callerName = "Home Landline Number Extended")
        val formattedCall = NotificationTickerFormatter.formatTickerText(call)
        assertTrue(formattedCall.startsWith("CALL: "))
        assertTrue(formattedCall.length <= NotificationTickerFormatter.POD_TEXT_LIMIT)

        val batt = PodAlertOverlay.LowBattery(percent = 12)
        assertEquals("BATT 12% LOW", NotificationTickerFormatter.formatTickerText(batt))
    }

    @Test
    fun applyToNavigationPreservesTurnAndDistanceWhileShowingTicker() {
        val nav = NavigationState(
            isNavigating = true,
            maneuver = ManeuverType.FLYOVER,
            distanceText = "350 m",
            distanceValueTenths = 3500,
            distanceUnit = DistanceUnit.METERS,
            instructionText = "Take the flyover onto Hosur Road",
            remainingDistanceText = "6.4 km",
            etaMinutes = 13
        )
        val alert = PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav",
            snippet = "Fuel stop?",
            appLabel = "WhatsApp"
        )

        val combined = NotificationTickerFormatter.applyToNavigation(nav, alert)
        assertEquals(ManeuverType.FLYOVER, combined.maneuver)
        assertEquals(3500, combined.distanceValueTenths)
        assertEquals(DistanceUnit.METERS, combined.distanceUnit)
        assertEquals(13, combined.etaMinutes)
        assertEquals("6.4 km", combined.remainingDistanceText)
        assertEquals("[WA] Aarav: Fuel stop?", combined.instructionText)

        val idle = NavigationState(isNavigating = false)
        assertEquals(idle, NotificationTickerFormatter.applyToNavigation(idle, alert))
    }
}
