package com.tripperbridge.protocol

import com.tripperbridge.ble.ChecksumMode
import com.tripperbridge.ble.TripperProtocolSpec
import com.tripperbridge.nav.DistanceUnit
import com.tripperbridge.nav.ManeuverType
import com.tripperbridge.nav.NavigationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TripperProtocolEncoderTest {

    @Test
    fun encodesNavigationFrameWithXorChecksum() {
        val state = NavigationState(
            isNavigating = true,
            maneuver = ManeuverType.RIGHT,
            distanceText = "250 m",
            distanceValueTenths = 2500,
            distanceUnit = DistanceUnit.METERS,
            instructionText = "MG Road",
            etaMinutes = 15
        )
        val frame = TripperProtocolEncoder.encodeNavigation(state, sequence = 14, checksumMode = ChecksumMode.XOR)

        assertEquals(TripperProtocolSpec.FRAME_HEADER, frame[0])
        assertEquals(TripperProtocolSpec.CMD_NAV_MANEUVER, frame[1])
        assertEquals(14.toByte(), frame[2])
        assertEquals(ManeuverType.RIGHT.code, frame[3])
        assertEquals(DistanceUnit.METERS.code, frame[6])

        val expectedXor = TripperProtocolEncoder.computeChecksum(frame.copyOf(frame.size - 1), ChecksumMode.XOR)
        assertEquals(expectedXor, frame.last())
    }

    @Test
    fun parsesValidAndInvalidHexStrings() {
        val parsed = TripperProtocolEncoder.parseHexString("AA 01 00 FF")
        assertNotNull(parsed)
        assertEquals(4, parsed!!.size)
        assertEquals(0xAA.toByte(), parsed[0])
        assertEquals(0xFF.toByte(), parsed[3])

        assertNull(TripperProtocolEncoder.parseHexString("AA 0"))
        assertNull(TripperProtocolEncoder.parseHexString("ZZ 01"))
    }

    @Test
    fun encodesAlertWithSlidingOverrideBodyUpTo20Bytes() {
        val alert = com.tripperbridge.nav.PodAlertOverlay.PhoneNotification(
            packageName = "com.whatsapp",
            senderOrTitle = "Aarav",
            snippet = "Fuel stop at Shell near Silk Board?"
        )
        val frame = TripperProtocolEncoder.encodeAlert(
            alert = alert,
            sequence = 5,
            checksumMode = ChecksumMode.XOR,
            overrideBody = "Fuel stop at Shell n"
        )
        assertEquals(TripperProtocolSpec.CMD_ALERT, frame[1])
        assertEquals(20.toByte(), frame[5])
    }
}
