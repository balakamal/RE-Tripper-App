package com.tripperbridge.nav

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TrafficStatusParserTest {

    @Test
    fun classifiesTrafficColorsAccurately() {
        assertEquals(TrafficLevel.CLEAR, TrafficStatusParser.classifyColorInt(0xFF188038.toInt()))
        assertEquals(TrafficLevel.MODERATE, TrafficStatusParser.classifyColorInt(0xFFE37400.toInt()))
        assertEquals(TrafficLevel.HEAVY, TrafficStatusParser.classifyColorInt(0xFFD93025.toInt()))
        assertEquals(null, TrafficStatusParser.classifyColorInt(0xFF9AA0A6.toInt()))
    }

    @Test
    fun extractsTrafficFromSpannedSubTextAndKeywords() {
        val heavySpan = SpannableString("24 min • 6.4 km • 15:27").apply {
            setSpan(ForegroundColorSpan(0xFFD93025.toInt()), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        assertEquals(
            TrafficLevel.HEAVY,
            TrafficStatusParser.parseFromNotification(subText = heavySpan, bigText = null).level
        )

        val keywordResult = TrafficStatusParser.parseFromNotification(
            subText = "18 min • 6.4 km • 12 min slower",
            bigText = null
        )
        assertEquals(TrafficLevel.MODERATE, keywordResult.level)

        val plainResult = TrafficStatusParser.parseFromNotification(
            subText = "13 min • 6.4 km • 15:16",
            bigText = null,
            notificationColor = 0xFF0F9D58.toInt() // Static Maps brand green should remain UNKNOWN
        )
        assertEquals(TrafficLevel.UNKNOWN, plainResult.level)
    }
}
