package com.tripperbridge.data.db

import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface RideStore {
    fun observeAll(): Flow<List<RideEntity>>
    suspend fun insert(ride: RideEntity): Long
    suspend fun finish(id: Long, endedAtMs: Long, maneuverCount: Int, peakRssi: Int?)
    suspend fun delete(id: Long)
    suspend fun clearAll()
}

class RoomRideStore(private val dao: RideDao) : RideStore {
    override fun observeAll(): Flow<List<RideEntity>> = dao.observeAllRides()
    override suspend fun insert(ride: RideEntity): Long = dao.insertRide(ride)
    override suspend fun finish(id: Long, endedAtMs: Long, maneuverCount: Int, peakRssi: Int?) =
        dao.finishRide(id, endedAtMs, maneuverCount, peakRssi)
    override suspend fun delete(id: Long) = dao.deleteRide(id)
    override suspend fun clearAll() = dao.clearAll()
}

class RideLogger(
    private val store: RideStore,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var activeRideId: Long? = null
    private var maneuverCount: Int = 0
    private var peakRssi: Int? = null

    val rides: Flow<List<RideEntity>> = store.observeAll()

    suspend fun onPodConnected(mac: String, name: String, rssi: Int?) {
        if (activeRideId != null) return
        val now = clockMs()
        val label = "Ride • " + SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(now))
        maneuverCount = 0
        peakRssi = rssi
        activeRideId = store.insert(
            RideEntity(
                title = label,
                podMac = mac,
                podName = name,
                startedAtMs = now,
                peakRssi = rssi
            )
        )
    }

    fun onManeuverTransmitted(rssi: Int? = null) {
        if (activeRideId == null) return
        maneuverCount++
        if (rssi != null) {
            peakRssi = maxOf(peakRssi ?: rssi, rssi)
        }
    }

    suspend fun onPodDisconnected() {
        val id = activeRideId ?: return
        activeRideId = null
        store.finish(id, clockMs(), maneuverCount, peakRssi)
        maneuverCount = 0
        peakRssi = null
    }

    suspend fun deleteRide(id: Long) = store.delete(id)

    suspend fun clearAll() = store.clearAll()

    fun buildCsvExport(items: List<RideEntity>): String {
        val header = "id,title,pod_name,pod_mac,started_at_ms,ended_at_ms,duration_min,maneuvers,peak_rssi"
        val rows = items.joinToString("\n") { r ->
            val durationMin = if (r.endedAtMs != null) ((r.endedAtMs - r.startedAtMs) / 60_000L) else 0L
            val safeTitle = r.title.replace(",", " ")
            "${r.id},$safeTitle,${r.podName},${r.podMac},${r.startedAtMs},${r.endedAtMs ?: ""},$durationMin,${r.maneuverCount},${r.peakRssi ?: ""}"
        }
        return "$header\n$rows\n"
    }
}
