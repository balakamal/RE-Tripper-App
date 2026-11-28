package com.tripperbridge.nav

object DistanceParser {

    data class ParsedDistance(
        val raw: String,
        val valueTenths: Int,
        val unit: DistanceUnit
    )

    private val distanceRegex = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft|yds|yd)\b""", RegexOption.IGNORE_CASE)
    private val etaMinutesRegex = Regex("""(?:(\d+)\s*(?:hr|hrs|h)\s*)?(?:(\d+)\s*(?:min|mins|m))""", RegexOption.IGNORE_CASE)

    fun parseDistance(text: String?): ParsedDistance {
        if (text.isNullOrBlank()) return ParsedDistance("", 0, DistanceUnit.NONE)
        val match = distanceRegex.find(text) ?: return ParsedDistance(text.trim(), 0, DistanceUnit.NONE)
        val numeric = match.groupValues[1].replace(',', '.').toDoubleOrNull()
            ?: return ParsedDistance(text.trim(), 0, DistanceUnit.NONE)
        val unitToken = match.groupValues[2].lowercase()

        val unit = when (unitToken) {
            "km" -> DistanceUnit.KILOMETERS
            "m" -> DistanceUnit.METERS
            "mi" -> DistanceUnit.MILES
            "ft", "yd", "yds" -> DistanceUnit.FEET
            else -> DistanceUnit.NONE
        }
        val adjusted = if (unitToken == "yd" || unitToken == "yds") numeric * 3.0 else numeric
        val tenths = (adjusted * 10.0).toInt().coerceIn(0, 65_535)
        return ParsedDistance(
            raw = match.value.trim(),
            valueTenths = tenths,
            unit = unit
        )
    }

    fun parseEtaMinutes(subText: String?): Int {
        if (subText.isNullOrBlank()) return 0
        val match = etaMinutesRegex.find(subText) ?: return 0
        val hours = match.groupValues[1].toIntOrNull() ?: 0
        val mins = match.groupValues[2].toIntOrNull() ?: 0
        return (hours * 60 + mins).coerceAtLeast(0)
    }

    fun parseRemainingDistance(subText: String?): String {
        if (subText.isNullOrBlank()) return ""
        return distanceRegex.find(subText)?.value?.trim().orEmpty()
    }
}
