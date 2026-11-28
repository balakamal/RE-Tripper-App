package com.tripperbridge.nav

enum class DistanceUnit(val code: Byte, val suffix: String) {
    METERS(0x01, "m"),
    KILOMETERS(0x02, "km"),
    FEET(0x03, "ft"),
    MILES(0x04, "mi"),
    NONE(0x00, "")
}

data class NavigationState(
    val isNavigating: Boolean = false,
    val maneuver: ManeuverType = ManeuverType.NONE,
    val distanceText: String = "",
    val distanceValueTenths: Int = 0, // e.g., 250 m -> 2500 tenths, 1.4 km -> 14 tenths
    val distanceUnit: DistanceUnit = DistanceUnit.NONE,
    val instructionText: String = "",
    val remainingDistanceText: String = "",
    val etaText: String = "",
    val etaMinutes: Int = 0,
    val trafficLevel: TrafficLevel = TrafficLevel.UNKNOWN,
    val trafficDebugHint: String = "",
    val classifierConfidence: Float = 0f,
    val iconHashHex: String = "",
    val updatedAtMs: Long = 0L
)
