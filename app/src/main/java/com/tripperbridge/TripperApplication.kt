package com.tripperbridge

import android.app.Application
import com.tripperbridge.ble.BleScanner
import com.tripperbridge.ble.TripperGattClient
import com.tripperbridge.data.db.RideLogger
import com.tripperbridge.data.db.RoomRideStore
import com.tripperbridge.data.db.TripperDatabase
import com.tripperbridge.data.preferences.TripperPreferences
import com.tripperbridge.ota.UpdateChecker
import com.tripperbridge.ota.UpdateCheckerFactory
import com.tripperbridge.sensors.PodThemeController

class AppContainer(application: Application) {
    val preferences = TripperPreferences(application)
    val bleScanner = BleScanner(application)
    val gattClient = TripperGattClient(application)
    val database = TripperDatabase.create(application)
    val rideLogger = RideLogger(RoomRideStore(database.rideDao()))
    val themeController = PodThemeController(application)
    val updateChecker: UpdateChecker = UpdateCheckerFactory.create()
}

class TripperApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
