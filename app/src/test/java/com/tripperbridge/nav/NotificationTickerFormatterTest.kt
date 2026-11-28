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
    fun formatsAlertsAndSlides1HzWindowsAcrossLongMessages() {
        val shortMsg = PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav",
            snippet = "Fuel stop?",
            appLabel = "WhatsApp"
        )
        assertEquals("[WA] Aarav: Fuel stop?", NotificationTickerFormatter.formatTickerText(shortMsg))
        assertEquals(5_000L, NotificationTickerFormatter.suggestedAlertDurationMs(22))

        val longMsg = PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav",
            snippet = "Fuel stop at Shell near Silk Board?",
            appLabel = "WhatsApp"
        )
        val full = NotificationTickerFormatter.formatFullTickerText(longMsg)
        assertEquals("[WA] Aarav: Fuel stop at Shell near Silk Board?", full)

        val step0 = NotificationTickerFormatter.formatTickerText(longMsg, stepIndex = 0)
        val step1 = NotificationTickerFormatter.formatTickerText(longMsg, stepIndex = 1)
        val stepEnd = NotificationTickerFormatter.formatTickerText(longMsg, stepIndex = 10)

        assertEquals("[WA] Aarav: Fuel stop at", step0)
        assertEquals("av: Fuel stop at Shell n", step1)
        assertTrue(stepEnd.endsWith("Silk Board?"))
        assertTrue(step0.length <= 24 && step1.length <= 24 && stepEnd.length <= 24)
        assertTrue(NotificationTickerFormatter.suggestedAlertDurationMs(full.length) > 5_000L)

        val batt = PodAlertOverlay.LowBattery(percent = 12)
        assertEquals("BATT 12% LOW", NotificationTickerFormatter.formatTickerText(batt))
    }

    @Test
    fun applyToNavigationPreservesTurnAndDistanceWhileSlidingTicker() {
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
            snippet = "Fuel stop at Shell near Silk Board?",
            appLabel = "WhatsApp"
        )

        val step0Nav = NotificationTickerFormatter.applyToNavigation(nav, alert, tickerStep = 0)
        val step1Nav = NotificationTickerFormatter.applyToNavigation(nav, alert, tickerStep = 1)
        assertEquals(ManeuverType.FLYOVER, step0Nav.maneuver)
        assertEquals(3500, step0Nav.distanceValueTenths)
        assertEquals(DistanceUnit.METERS, step0Nav.distanceUnit)
        assertEquals(13, step0Nav.etaMinutes)
        assertEquals("6.4 km", step0Nav.remainingDistanceText)
        assertEquals("[WA] Aarav: Fuel stop at", step0Nav.instructionText)
        assertEquals("av: Fuel stop at Shell n", step1Nav.instructionText)

        val idle = NavigationState(isNavigating = false)
        assertEquals(idle, NotificationTickerFormatter.applyToNavigation(idle, alert, tickerStep = 1))
    }
}
