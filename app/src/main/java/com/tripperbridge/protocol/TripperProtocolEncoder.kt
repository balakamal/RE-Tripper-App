package com.tripperbridge.protocol

import com.tripperbridge.ble.ChecksumMode
import com.tripperbridge.ble.TripperProtocolSpec
import com.tripperbridge.nav.NavigationState
import com.tripperbridge.nav.PodAlertOverlay
import java.util.Calendar

object TripperProtocolEncoder {

    fun encodeHandshake(
        calendar: Calendar = Calendar.getInstance(),
        checksumMode: ChecksumMode = ChecksumMode.XOR
    ): ByteArray {
        val hour = calendar.get(Calendar.HOUR_OF_DAY).toByte()
        val minute = calendar.get(Calendar.MINUTE).toByte()
        val second = calendar.get(Calendar.SECOND).toByte()
        val body = byteArrayOf(
            TripperProtocolSpec.FRAME_HEADER,
            TripperProtocolSpec.CMD_HANDSHAKE,
            0x00,
            0x01, // Protocol v1 placeholder
            hour,
            minute,
            second
        )
        return appendChecksum(body, checksumMode)
    }

    fun encodeNavigation(
        state: NavigationState,
        sequence: Int,
        checksumMode: ChecksumMode = ChecksumMode.XOR
    ): ByteArray {
        if (!state.isNavigating) return encodeClear(sequence, checksumMode)
        val seqByte = (sequence and 0xFF).toByte()
        val dist = state.distanceValueTenths.coerceIn(0, 65_535)
        val distHi = ((dist ushr 8) and 0xFF).toByte()
        val distLo = (dist and 0xFF).toByte()
        val eta = state.etaMinutes.coerceIn(0, 65_535)
        val etaHi = ((eta ushr 8) and 0xFF).toByte()
        val etaLo = (eta and 0xFF).toByte()

        val streetBytes = state.instructionText
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .take(24)
            .toByteArray(Charsets.US_ASCII)

        val body = ByteArray(10 + streetBytes.size)
        body[0] = TripperProtocolSpec.FRAME_HEADER
        body[1] = TripperProtocolSpec.CMD_NAV_MANEUVER
        body[2] = seqByte
        body[3] = state.maneuver.code
        body[4] = distHi
        body[5] = distLo
        body[6] = state.distanceUnit.code
        body[7] = etaHi
        body[8] = etaLo
        body[9] = streetBytes.size.toByte()
        streetBytes.copyInto(body, destinationOffset = 10)
        return appendChecksum(body, checksumMode)
    }

    fun encodeTheme(
        isNight: Boolean,
        checksumMode: ChecksumMode = ChecksumMode.XOR
    ): ByteArray {
        val body = byteArrayOf(
            TripperProtocolSpec.FRAME_HEADER,
            TripperProtocolSpec.CMD_THEME,
            0x00,
            if (isNight) TripperProtocolSpec.THEME_NIGHT else TripperProtocolSpec.THEME_DAY
        )
        return appendChecksum(body, checksumMode)
    }

    fun encodeAlert(
        alert: PodAlertOverlay,
        sequence: Int,
        checksumMode: ChecksumMode = ChecksumMode.XOR,
        overrideBody: String? = null
    ): ByteArray {
        val alertType = when (alert) {
            is PodAlertOverlay.IncomingCall -> TripperProtocolSpec.ALERT_TYPE_CALL
            is PodAlertOverlay.PhoneNotification -> TripperProtocolSpec.ALERT_TYPE_NOTIFICATION
            is PodAlertOverlay.LowBattery -> TripperProtocolSpec.ALERT_TYPE_LOW_BATTERY
        }
        val textBytes = (overrideBody ?: alert.displayBody)
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .take(20)
            .toByteArray(Charsets.US_ASCII)

        val body = ByteArray(6 + textBytes.size)
        body[0] = TripperProtocolSpec.FRAME_HEADER
        body[1] = TripperProtocolSpec.CMD_ALERT
        body[2] = (sequence and 0xFF).toByte()
        body[3] = alertType
        body[4] = 0x01 // Active
        body[5] = textBytes.size.toByte()
        textBytes.copyInto(body, destinationOffset = 6)
        return appendChecksum(body, checksumMode)
    }

    fun encodeClear(
        sequence: Int,
        checksumMode: ChecksumMode = ChecksumMode.XOR
    ): ByteArray {
        val body = byteArrayOf(
            TripperProtocolSpec.FRAME_HEADER,
            TripperProtocolSpec.CMD_CLEAR,
            (sequence and 0xFF).toByte(),
            0x00
        )
        return appendChecksum(body, checksumMode)
    }

    fun parseHexString(hexInput: String): ByteArray? {
        val cleaned = hexInput.replace(Regex("[\\s,:-]+"), "").uppercase()
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        return runCatching {
            ByteArray(cleaned.length / 2) { idx ->
                cleaned.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    internal fun computeChecksum(bytes: ByteArray, mode: ChecksumMode): Byte = when (mode) {
        ChecksumMode.XOR -> {
            var acc = 0
            for (b in bytes) acc = acc xor (b.toInt() and 0xFF)
            acc.toByte()
        }
        ChecksumMode.CRC8 -> {
            var crc = 0x00
            for (b in bytes) {
                crc = crc xor (b.toInt() and 0xFF)
                repeat(8) {
                    crc = if ((crc and 0x80) != 0) {
                        ((crc shl 1) xor 0x07) and 0xFF
                    } else {
                        (crc shl 1) and 0xFF
                    }
                }
            }
            crc.toByte()
        }
    }

    private fun appendChecksum(body: ByteArray, mode: ChecksumMode): ByteArray {
        val out = ByteArray(body.size + 1)
        body.copyInto(out)
        out[body.size] = computeChecksum(body, mode)
        return out
    }
}
