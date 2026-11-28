package com.tripperbridge.nav

/**
 * Canonical Tripper Pod maneuver IDs. Byte codes are isolated here so they can be tuned
 * 1:1 from Phase 2 Wireshark `btatt` / hardware packet testing.
 */
enum class ManeuverType(val code: Byte, val label: String) {
    NONE(0x00, "Idle"),
    STRAIGHT(0x01, "Continue straight"),
    SLIGHT_LEFT(0x02, "Slight left"),
    LEFT(0x03, "Turn left"),
    SHARP_LEFT(0x04, "Sharp left"),
    SLIGHT_RIGHT(0x05, "Slight right"),
    RIGHT(0x06, "Turn right"),
    SHARP_RIGHT(0x07, "Sharp right"),
    U_TURN_LEFT(0x08, "U-turn left"),
    U_TURN_RIGHT(0x09, "U-turn right"),
    ROUNDABOUT_GENERIC(0x10, "Roundabout"),
    ROUNDABOUT_EXIT_1(0x11, "Roundabout 1st exit"),
    ROUNDABOUT_EXIT_2(0x12, "Roundabout 2nd exit"),
    ROUNDABOUT_EXIT_3(0x13, "Roundabout 3rd exit"),
    ROUNDABOUT_EXIT_4(0x14, "Roundabout 4th exit"),
    FORK_LEFT(0x20, "Keep left at fork"),
    FORK_RIGHT(0x21, "Keep right at fork"),
    MERGE(0x22, "Merge"),
    FLYOVER(0x23, "Take flyover"),
    DESTINATION(0x30, "Destination"),
    REROUTING(0x31, "Rerouting"),
    UNKNOWN(0x7F, "Unknown turn")
}
