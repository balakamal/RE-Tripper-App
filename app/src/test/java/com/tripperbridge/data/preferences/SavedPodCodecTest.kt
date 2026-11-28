package com.tripperbridge.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedPodCodecTest {

    @Test
    fun roundTripsMultiplePodsWithCustomNicknames() {
        val input = listOf(
            SavedPodDevice("E4:65:B8:00:35:01", "RE_DISP", "My Classic 350"),
            SavedPodDevice("E4:65:B8:00:45:02", "RE_DISP", "")
        )

        val encoded = SavedPodCodec.encode(input)
        val decoded = SavedPodCodec.decode(encoded)

        assertEquals(2, decoded.size)
        assertEquals("My Classic 350", decoded[0].displayName)
        assertEquals("RE_DISP", decoded[1].displayName)
    }
}
