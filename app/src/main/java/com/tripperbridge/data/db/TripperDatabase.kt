package com.tripperbridge.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RideEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TripperDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao

    companion object {
        fun create(context: Context): TripperDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TripperDatabase::class.java,
                "tripper_bridge.db"
            ).build()
    }
}
