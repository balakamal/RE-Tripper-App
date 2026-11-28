package com.tripperbridge.nav

import com.tripperbridge.data.apps.InstalledAppsProvider

/**
 * Formats navigation text and non-interrupting inline notification tickers within
 * RE_DISP's 24-byte US-ASCII payload budget (`CMD_NAV_MANEUVER`) with 1 Hz sliding windows
 * for longer messages.
 */
object NotificationTickerFormatter {
    const val POD_TEXT_LIMIT = 24
    const val IDLE_ALERT_TEXT_LIMIT = 20
    const val SLIDE_STRIDE_CHARS = 6
    private const val MAX_FULL_TICKER_CHARS = 96

    private val REDUNDANT_VERB_PREFIXES = listOf(
        Regex("^(?:take the flyover|take flyover|take the overpass|take overpass)\\s+(?:onto|toward|towards|to)\\s+", RegexOption.IGNORE_CASE),
        Regex("^(?:take the ramp|take ramp)\\s+(?:onto|toward|towards|to)\\s+", RegexOption.IGNORE_CASE),
        Regex("^(?:turn sharp left|turn sharp right|turn slight left|turn slight right|turn left|turn right)\\s+(?:onto|toward|towards|to)\\s+", RegexOption.IGNORE_CASE),
        Regex("^(?:keep left|keep right|bear left|bear right|continue straight|go straight|head (?:north|south|east|west|straight))\\s+(?:onto|on|toward|towards|to|at)?\\s*", RegexOption.IGNORE_CASE),
        Regex("^(?:make a u-turn|u-turn)\\s+(?:at|onto|on)?\\s*", RegexOption.IGNORE_CASE),
        Regex("^at (?:the )?roundabout,?\\s*take (?:the )?(?:1st|2nd|3rd|4th) exit\\s*(?:onto|toward|to)?\\s*", RegexOption.IGNORE_CASE),
        Regex("^merge\\s+(?:onto|with)\\s+", RegexOption.IGNORE_CASE)
    )

    private val ROAD_ABBREVIATIONS = listOf(
        Regex("\\bRoad\\b", RegexOption.IGNORE_CASE) to "Rd",
        Regex("\\bStreet\\b", RegexOption.IGNORE_CASE) to "St",
        Regex("\\bAvenue\\b", RegexOption.IGNORE_CASE) to "Ave",
        Regex("\\bHighway\\b", RegexOption.IGNORE_CASE) to "Hwy",
        Regex("\\bFlyover\\b", RegexOption.IGNORE_CASE) to "Flyvr",
        Regex("\\bOverpass\\b", RegexOption.IGNORE_CASE) to "Ovrps",
        Regex("\\bCircle\\b", RegexOption.IGNORE_CASE) to "Cir",
        Regex("\\bExpressway\\b", RegexOption.IGNORE_CASE) to "Expwy",
        Regex("\\bFeet\\b", RegexOption.IGNORE_CASE) to "ft"
    )

    fun compactNavigationText(state: NavigationState, maxLength: Int = POD_TEXT_LIMIT): String {
        if (maxLength <= 0) return ""
        val raw = sanitizeAscii(state.instructionText)
        if (raw.isEmpty()) return sanitizeAscii(state.maneuver.label).take(maxLength)

        var shortened = raw
        for (prefix in REDUNDANT_VERB_PREFIXES) {
            val stripped = prefix.replaceFirst(shortened, "")
            if (stripped.isNotBlank() && stripped != shortened) {
                shortened = stripped
                break
            }
        }
        for ((pattern, replacement) in ROAD_ABBREVIATIONS) {
            shortened = pattern.replace(shortened, replacement)
        }
        shortened = shortened.replace(Regex("\\s+"), " ").trim()

        val prefix = when (state.maneuver) {
            ManeuverType.FLYOVER -> if (shortened.startsWith("[FLY]", ignoreCase = true)) "" else "[FLY] "
            ManeuverType.ROUNDABOUT_EXIT_1 -> "[EX1] "
            ManeuverType.ROUNDABOUT_EXIT_2 -> "[EX2] "
            ManeuverType.ROUNDABOUT_EXIT_3 -> "[EX3] "
            ManeuverType.ROUNDABOUT_EXIT_4 -> "[EX4] "
            else -> ""
        }

        val candidate = (prefix + shortened).trim()
        return candidate.ifBlank { sanitizeAscii(state.maneuver.label) }.take(maxLength).trimEnd()
    }

    fun formatFullTickerText(alert: PodAlertOverlay): String {
        val raw = when (alert) {
            is PodAlertOverlay.PhoneNotification -> {
                val tag = InstalledAppsProvider.resolveShortTag(alert.packageName, alert.appLabel)
                val sender = sanitizeAscii(alert.senderOrTitle)
                val body = sanitizeAscii(alert.snippet)
                val detail = when {
                    sender.isNotEmpty() && body.isNotEmpty() -> "$sender: $body"
                    sender.isNotEmpty() -> sender
                    else -> body.ifEmpty { "Notification" }
                }
                "[$tag] $detail"
            }
            is PodAlertOverlay.IncomingCall -> {
                val caller = sanitizeAscii(alert.callerName).ifEmpty { "Incoming" }
                "CALL: $caller"
            }
            is PodAlertOverlay.LowBattery -> {
                "BATT ${alert.percent}% LOW"
            }
        }
        return raw.replace(Regex("\\s+"), " ").trim().take(MAX_FULL_TICKER_CHARS).trimEnd()
    }

    fun sliceSlidingWindow(
        fullText: String,
        windowSize: Int = POD_TEXT_LIMIT,
        stepIndex: Int = 0,
        stride: Int = SLIDE_STRIDE_CHARS
    ): String {
        if (windowSize <= 0) return ""
        val clean = fullText.trim()
        if (clean.length <= windowSize) return clean
        val safeStride = stride.coerceAtLeast(1)
        val maxOffset = clean.length - windowSize
        val offset = (stepIndex.coerceAtLeast(0) * safeStride).coerceAtMost(maxOffset)
        return clean.substring(offset, offset + windowSize).trimEnd()
    }

    fun suggestedAlertDurationMs(
        fullLength: Int,
        windowSize: Int = POD_TEXT_LIMIT,
        stride: Int = SLIDE_STRIDE_CHARS
    ): Long {
        if (fullLength <= windowSize) return 5_000L
        val safeStride = stride.coerceAtLeast(1)
        val extraShifts = ((fullLength - windowSize) + safeStride - 1) / safeStride
        // 1s per shift + 2s hold on start/end windows, capped at 9s
        return (5_000L + (extraShifts - 1).coerceAtLeast(0) * 1_000L).coerceIn(5_000L, 9_000L)
    }

    fun formatTickerText(
        alert: PodAlertOverlay,
        maxLength: Int = POD_TEXT_LIMIT,
        stepIndex: Int = 0
    ): String = sliceSlidingWindow(
        fullText = formatFullTickerText(alert),
        windowSize = maxLength,
        stepIndex = stepIndex
    )

    fun applyToNavigation(
        nav: NavigationState,
        alert: PodAlertOverlay?,
        tickerStep: Int = 0
    ): NavigationState {
        if (!nav.isNavigating) return nav
        val text = if (alert != null) {
            formatTickerText(alert, POD_TEXT_LIMIT, tickerStep)
        } else {
            compactNavigationText(nav)
        }
        return nav.copy(instructionText = text)
    }

    private fun sanitizeAscii(input: String): String =
        input.replace(Regex("[^\\x20-\\x7E]"), "").replace(Regex("\\s+"), " ").trim()
}
