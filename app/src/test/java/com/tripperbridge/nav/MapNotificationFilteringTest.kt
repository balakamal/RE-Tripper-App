package com.tripperbridge.nav

import android.app.Notification
import com.tripperbridge.data.preferences.TripperSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class MapNotificationFilteringTest {

    private val baseSettings = TripperSettings(
        callAlertEnabled = true,
        notifMirrorEnabled = true,
        allowedNotifPackages = setOf("com.whatsapp")
    )

    @Test
    fun allowsOnlyAllowlistedAppsAndFiltersNoise() {
        assertEquals(
            NotificationDecision.ALLOWED_APP_MESSAGE,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.whatsapp",
                flags = 0,
                category = Notification.CATEGORY_MESSAGE,
                hasProgressBar = false,
                isNativeDialer = false,
                settings = baseSettings
            )
        )

        assertEquals(
            NotificationDecision.IGNORE,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.instagram.android",
                flags = 0,
                category = Notification.CATEGORY_SOCIAL,
                hasProgressBar = false,
                isNativeDialer = false,
                settings = baseSettings
            )
        )

        assertEquals(
            NotificationDecision.IGNORE,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.whatsapp",
                flags = Notification.FLAG_ONGOING_EVENT,
                category = Notification.CATEGORY_SERVICE,
                hasProgressBar = false,
                isNativeDialer = false,
                settings = baseSettings
            )
        )

        assertEquals(
            NotificationDecision.IGNORE,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.whatsapp",
                flags = 0,
                category = Notification.CATEGORY_PROGRESS,
                hasProgressBar = true,
                isNativeDialer = false,
                settings = baseSettings
            )
        )
    }

    @Test
    fun gatesThirdPartyCallsByAllowlistWhileKeepingNativeDialerSeparate() {
        assertEquals(
            NotificationDecision.INCOMING_CALL,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.samsung.android.dialer",
                flags = Notification.FLAG_ONGOING_EVENT,
                category = Notification.CATEGORY_CALL,
                hasProgressBar = false,
                isNativeDialer = true,
                settings = baseSettings
            )
        )

        assertEquals(
            NotificationDecision.INCOMING_CALL,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "com.whatsapp",
                flags = Notification.FLAG_ONGOING_EVENT,
                category = Notification.CATEGORY_CALL,
                hasProgressBar = false,
                isNativeDialer = false,
                settings = baseSettings
            )
        )

        assertEquals(
            NotificationDecision.IGNORE,
            NotificationFilterPolicy.classify(
                selfPackageName = "com.tripperbridge",
                sbnPackageName = "org.telegram.messenger",
                flags = Notification.FLAG_ONGOING_EVENT,
                category = Notification.CATEGORY_CALL,
                hasProgressBar = false,
                isNativeDialer = false,
                settings = baseSettings
            )
        )
    }
}
