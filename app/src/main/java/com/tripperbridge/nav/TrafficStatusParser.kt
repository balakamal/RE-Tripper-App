package com.tripperbridge.nav

import android.text.Spanned
import android.text.style.ForegroundColorSpan
import kotlin.math.max
import kotlin.math.min

enum class TrafficLevel(val label: String) {
    UNKNOWN(""),
    CLEAR("CLEAR"),
    MODERATE("SLOW"),
    HEAVY("HEAVY")
}

data class TrafficParseResult(
    val level: TrafficLevel,
    val debugHint: String = ""
)

/**
 * Best-effort 100% offline traffic inference from Google Maps' local StatusBarNotification.
 * Inspects Spanned ForegroundColorSpan tints in EXTRA_SUB_TEXT/EXTRA_BIG_TEXT, delay keywords,
 * and non-default amber/red notification accent colors.
 */
object TrafficStatusParser {

    fun parseFromNotification(
        subText: CharSequence?,
        bigText: CharSequence?,
        notificationColor: Int = 0
    ): TrafficParseResult {
        var bestSpanLevel: TrafficLevel? = null
        var bestSpanHex = ""

        for (cs in listOf(subText, bigText)) {
            if (cs is Spanned) {
                val spans = cs.getSpans(0, cs.length, ForegroundColorSpan::class.java)
                for (span in spans) {
                    val classified = classifyColorInt(span.foregroundColor) ?: continue
                    if (bestSpanLevel == null || severity(classified) > severity(bestSpanLevel)) {
                        bestSpanLevel = classified
                        bestSpanHex = "#%06X".format(span.foregroundColor and 0xFFFFFF)
                    }
                }
            }
        }
        if (bestSpanLevel != null) {
            return TrafficParseResult(bestSpanLevel, "span:$bestSpanHex")
        }

        val combined = "${subText ?: ""} ${bigText ?: ""}".lowercase()
        when {
            "heavy traffic" in combined || "severe delay" in combined || "standstill" in combined ->
                return TrafficParseResult(TrafficLevel.HEAVY, "kw:heavy")
            "moderate traffic" in combined || "slower" in combined || "slow traffic" in combined || "delay" in combined ->
                return TrafficParseResult(TrafficLevel.MODERATE, "kw:slow")
            "light traffic" in combined || "typical traffic" in combined || "no delay" in combined || "fastest route" in combined ->
                return TrafficParseResult(TrafficLevel.CLEAR, "kw:clear")
        }

        if (notificationColor != 0) {
            val fromNotifColor = classifyColorInt(notificationColor)
            val hex = "#%06X".format(notificationColor and 0xFFFFFF)
            // Ignore static Google Maps green brand color when not corroborated by spans/keywords
            if (fromNotifColor == TrafficLevel.HEAVY || fromNotifColor == TrafficLevel.MODERATE) {
                return TrafficParseResult(fromNotifColor, "notif:$hex")
            }
            return TrafficParseResult(TrafficLevel.UNKNOWN, "notif:$hex")
        }

        return TrafficParseResult(TrafficLevel.UNKNOWN, "")
    }

    fun classifyColorInt(argb: Int): TrafficLevel? {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val sat = if (maxC == 0f) 0f else delta / maxC
        if (delta == 0f || sat < 0.30f || maxC < 0.25f) return null

        var hue = when (maxC) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (hue < 0f) hue += 360f

        return when {
            hue <= 18f || hue >= 338f -> TrafficLevel.HEAVY
            hue in 18f..58f -> TrafficLevel.MODERATE
            hue in 85f..165f -> TrafficLevel.CLEAR
            else -> null
        }
    }

    private fun severity(level: TrafficLevel): Int = when (level) {
        TrafficLevel.UNKNOWN -> 0
        TrafficLevel.CLEAR -> 1
        TrafficLevel.MODERATE -> 2
        TrafficLevel.HEAVY -> 3
    }
}
