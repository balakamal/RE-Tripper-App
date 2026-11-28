package com.tripperbridge.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {
    @Query("SELECT * FROM rides ORDER BY startedAtMs DESC")
    fun observeAllRides(): Flow<List<RideEntity>>

    @Insert
    suspend fun insertRide(ride: RideEntity): Long

    @Query("UPDATE rides SET endedAtMs = :endedAtMs, maneuverCount = :maneuverCount, peakRssi = :peakRssi WHERE id = :id")
    suspend fun finishRide(id: Long, endedAtMs: Long, maneuverCount: Int, peakRssi: Int?)

    @Query("DELETE FROM rides WHERE id = :id")
    suspend fun deleteRide(id: Long)

    @Query("DELETE FROM rides")
    suspend fun clearAll()
}
