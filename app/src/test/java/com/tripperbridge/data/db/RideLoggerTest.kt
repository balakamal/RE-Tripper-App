package com.tripperbridge.data.db

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeRideStore : RideStore {
    private val items = MutableStateFlow<List<RideEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<RideEntity>> = items

    override suspend fun insert(ride: RideEntity): Long {
        val id = nextId++
        items.value = listOf(ride.copy(id = id)) + items.value
        return id
    }

    override suspend fun finish(id: Long, endedAtMs: Long, maneuverCount: Int, peakRssi: Int?) {
        items.value = items.value.map {
            if (it.id == id) it.copy(endedAtMs = endedAtMs, maneuverCount = maneuverCount, peakRssi = peakRssi) else it
        }
    }

    override suspend fun delete(id: Long) {
        items.value = items.value.filterNot { it.id == id }
    }

    override suspend fun clearAll() {
        items.value = emptyList()
    }
}

class RideLoggerTest {

    @Test
    fun recordsRideLifecycleAndCsvExport() = runTest {
        var now = 1_000_000L
        val store = FakeRideStore()
        val logger = RideLogger(store) { now }

        logger.onPodConnected("E4:65:B8:00:35:01", "RE_DISP", -62)
        logger.onManeuverTransmitted(-58)
        logger.onManeuverTransmitted(-55)
        now = 1_120_000L // +2 min
        logger.onPodDisconnected()

        val saved = logger.rides.first()
        assertEquals(1, saved.size)
        assertEquals(2, saved.first().maneuverCount)
        assertEquals(-55, saved.first().peakRssi)
        assertEquals(1_120_000L, saved.first().endedAtMs)

        val csv = logger.buildCsvExport(saved)
        assertTrue(csv.contains("RE_DISP"))
        assertTrue(csv.contains(",2,-55"))
    }
}
