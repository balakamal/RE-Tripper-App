package com.tripperbridge.nav

sealed interface PodAlertOverlay {
    val priority: Int
    val createdAtMs: Long
    val displayTitle: String
    val displayBody: String

    data class IncomingCall(
        val callerName: String,
        val packageName: String = "",
        val isOngoing: Boolean = true,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : PodAlertOverlay {
        override val priority: Int = 100
        override val displayTitle: String = "CALL"
        override val displayBody: String = callerName.ifBlank { "Incoming Call" }
    }

    data class PhoneNotification(
        val packageName: String,
        val senderOrTitle: String,
        val snippet: String,
        val appLabel: String = "",
        val expiresAtMs: Long = System.currentTimeMillis() + 5_000L,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : PodAlertOverlay {
        override val priority: Int = 50
        override val displayTitle: String = senderOrTitle.ifBlank { "MSG" }
        override val displayBody: String = snippet
    }

    data class LowBattery(
        val percent: Int,
        val expiresAtMs: Long = System.currentTimeMillis() + 6_000L,
        override val createdAtMs: Long = System.currentTimeMillis()
    ) : PodAlertOverlay {
        override val priority: Int = 25
        override val displayTitle: String = "BATT $percent%"
        override val displayBody: String = "Phone battery low ($percent%)"
    }
}
