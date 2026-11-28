package com.tripperbridge.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "rides")
data class RideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val podMac: String,
    val podName: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val maneuverCount: Int = 0,
    val peakRssi: Int? = null
)
