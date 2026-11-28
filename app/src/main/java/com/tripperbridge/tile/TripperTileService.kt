package com.tripperbridge.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.tripperbridge.TripperApplication
import com.tripperbridge.ble.BleConnectionState
import com.tripperbridge.permissions.PermissionHelper
import com.tripperbridge.service.TripperBridgeService

class TripperTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (!PermissionHelper.hasBlePermissions(this)) {
            syncTileState()
            return
        }
        if (TripperBridgeService.isRunning.value) {
            TripperBridgeService.stopBridge(this)
        } else {
            TripperBridgeService.startBridge(this)
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val hasPerms = PermissionHelper.hasBlePermissions(this)
        val running = TripperBridgeService.isRunning.value
        val conn = (application as TripperApplication).container.gattClient.connectionState.value

        tile.state = when {
            !hasPerms -> Tile.STATE_UNAVAILABLE
            running -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "TripperBridge"
        tile.subtitle = when {
            !hasPerms -> "Grant BLE perms"
            !running -> "Off"
            conn is BleConnectionState.Connected -> "${conn.name} Connected"
            conn is BleConnectionState.Reconnecting -> "Reconnecting…"
            conn is BleConnectionState.Connecting -> "Connecting…"
            else -> "Waiting for Pod"
        }
        tile.updateTile()
    }
}
