package com.tripperbridge.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnIconClassifierTest {

    @Test
    fun classifiesAllCanonicalManeuverMasks() {
        val testedTypes = listOf(
            ManeuverType.STRAIGHT,
            ManeuverType.LEFT,
            ManeuverType.RIGHT,
            ManeuverType.SLIGHT_LEFT,
            ManeuverType.SLIGHT_RIGHT,
            ManeuverType.SHARP_LEFT,
            ManeuverType.SHARP_RIGHT,
            ManeuverType.U_TURN_LEFT,
            ManeuverType.U_TURN_RIGHT,
            ManeuverType.ROUNDABOUT_GENERIC,
            ManeuverType.FORK_LEFT,
            ManeuverType.FORK_RIGHT,
            ManeuverType.MERGE,
            ManeuverType.FLYOVER,
            ManeuverType.DESTINATION
        )

        for (expected in testedTypes) {
            val mask = TurnIconClassifier.renderTemplateForTest(expected)
            val result = TurnIconClassifier.classifyMask(mask)
            assertEquals("Failed classifying $expected", expected, result.maneuver)
            assertTrue("Expected high confidence for $expected, got ${result.confidence}", result.confidence > 0.8f)
        }
    }

    @Test
    fun refinesRoundaboutExitFromInstructionText() {
        val roundaboutMask = TurnIconClassifier.renderTemplateForTest(ManeuverType.ROUNDABOUT_GENERIC)
        val result = TurnIconClassifier.classifyMask(roundaboutMask, "At the roundabout, take the 2nd exit")
        assertEquals(ManeuverType.ROUNDABOUT_EXIT_2, result.maneuver)
    }

    @Test
    fun detectsFlyoverFromInstructionText() {
        val straightMask = TurnIconClassifier.renderTemplateForTest(ManeuverType.STRAIGHT)
        val result = TurnIconClassifier.classifyMask(straightMask, "Take the flyover onto Hosur Road")
        assertEquals(ManeuverType.FLYOVER, result.maneuver)
    }
}
