package com.tripperbridge.ble

import java.util.UUID

/**
 * Single source of truth for Royal Enfield Classic 350 Tripper Pod (RE_DISP) GATT attributes
 * and wire-frame placeholders. Replace the placeholder UUIDs and opcodes once verified
 * against your Wireshark `btatt` HCI snoop capture.
 */
object TripperProtocolSpec {
    const val DEVICE_NAME_PREFIX = "RE_DISP"

    // NXP Wireless UART GATT service & stream characteristic discovered on Classic 350 RE_DISP
    val TRIPPER_SERVICE_UUID: UUID = UUID.fromString("01FF0100-BA5E-F4EE-5CA1-EB1E5E4B1CE0")
    val NAV_WRITE_CHAR_UUID: UUID = UUID.fromString("01FF0101-BA5E-F4EE-5CA1-EB1E5E4B1CE0")
    val POD_NOTIFY_CHAR_UUID: UUID = UUID.fromString("01FF0101-BA5E-F4EE-5CA1-EB1E5E4B1CE0")
    val THEME_CHAR_UUID: UUID = UUID.fromString("01FF0101-BA5E-F4EE-5CA1-EB1E5E4B1CE0")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    // Frame header & command bytes (placeholders ready for btatt verification)
    const val FRAME_HEADER: Byte = 0xAA.toByte()
    const val CMD_HANDSHAKE: Byte = 0x01
    const val CMD_NAV_MANEUVER: Byte = 0x02
    const val CMD_THEME: Byte = 0x03
    const val CMD_ALERT: Byte = 0x04
    const val CMD_CLEAR: Byte = 0x05

    const val ALERT_TYPE_CALL: Byte = 0x01
    const val ALERT_TYPE_NOTIFICATION: Byte = 0x02
    const val ALERT_TYPE_LOW_BATTERY: Byte = 0x03

    const val THEME_DAY: Byte = 0x00
    const val THEME_NIGHT: Byte = 0x01

    const val DEFAULT_MTU = 185
}

enum class ChecksumMode {
    XOR,
    CRC8
}
