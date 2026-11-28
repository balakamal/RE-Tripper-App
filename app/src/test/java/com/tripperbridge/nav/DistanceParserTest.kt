package com.tripperbridge.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class DistanceParserTest {

    @Test
    fun parsesMetricAndImperialDistances() {
        val meters = DistanceParser.parseDistance("250 m")
        assertEquals(DistanceUnit.METERS, meters.unit)
        assertEquals(2500, meters.valueTenths)

        val km = DistanceParser.parseDistance("1.4 km")
        assertEquals(DistanceUnit.KILOMETERS, km.unit)
        assertEquals(14, km.valueTenths)

        val commaKm = DistanceParser.parseDistance("2,5 km")
        assertEquals(DistanceUnit.KILOMETERS, commaKm.unit)
        assertEquals(25, commaKm.valueTenths)

        val feet = DistanceParser.parseDistance("500 ft")
        assertEquals(DistanceUnit.FEET, feet.unit)
        assertEquals(5000, feet.valueTenths)

        val miles = DistanceParser.parseDistance("0.8 mi")
        assertEquals(DistanceUnit.MILES, miles.unit)
        assertEquals(8, miles.valueTenths)
    }

    @Test
    fun parsesEtaHoursAndMinutes() {
        assertEquals(15, DistanceParser.parseEtaMinutes("15 min • 4.2 km • 15:18"))
        assertEquals(75, DistanceParser.parseEtaMinutes("1 hr 15 min • 48 km"))
        assertEquals(0, DistanceParser.parseEtaMinutes(null))
    }

    @Test
    fun parsesRemainingDestinationDistanceFromSubText() {
        assertEquals("4.2 km", DistanceParser.parseRemainingDistance("15 min • 4.2 km • 15:18"))
        assertEquals("48 km", DistanceParser.parseRemainingDistance("1 hr 15 min • 48 km"))
        assertEquals("", DistanceParser.parseRemainingDistance("15 min • 15:18"))
        assertEquals("", DistanceParser.parseRemainingDistance(null))
    }
}
