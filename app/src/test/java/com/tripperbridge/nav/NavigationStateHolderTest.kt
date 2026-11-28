package com.tripperbridge.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationStateHolderTest {

    @Test
    fun expiresBothPhoneNotificationAndLowBatteryAlerts() {
        NavigationStateHolder.clearAlert()

        val notif = PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav",
            snippet = "On my way",
            expiresAtMs = 5_000L,
            createdAtMs = 1_000L
        )
        NavigationStateHolder.postAlert(notif)
        NavigationStateHolder.clearExpiredAlert(nowMs = 4_999L)
        assertEquals(notif, NavigationStateHolder.activeAlert.value)
        NavigationStateHolder.clearExpiredAlert(nowMs = 5_000L)
        assertNull(NavigationStateHolder.activeAlert.value)

        val batt = PodAlertOverlay.LowBattery(percent = 14, expiresAtMs = 10_000L, createdAtMs = 4_000L)
        NavigationStateHolder.postAlert(batt)
        NavigationStateHolder.clearExpiredAlert(nowMs = 9_999L)
        assertEquals(batt, NavigationStateHolder.activeAlert.value)
        NavigationStateHolder.clearExpiredAlert(nowMs = 10_000L)
        assertNull(NavigationStateHolder.activeAlert.value)
    }

    @Test
    fun clearsCallAlertOnlyForMatchingPackage() {
        NavigationStateHolder.clearAlert()
        val call = PodAlertOverlay.IncomingCall(
            callerName = "Home",
            packageName = "com.samsung.android.dialer"
        )
        NavigationStateHolder.postAlert(call)

        NavigationStateHolder.clearCallAlert("com.instagram.android")
        assertEquals(call, NavigationStateHolder.activeAlert.value)

        NavigationStateHolder.clearCallAlert("com.samsung.android.dialer")
        assertNull(NavigationStateHolder.activeAlert.value)
    }
}
