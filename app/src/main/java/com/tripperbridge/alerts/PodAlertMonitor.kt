package com.tripperbridge.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.tripperbridge.nav.NavigationStateHolder
import com.tripperbridge.nav.PodAlertOverlay

class PodAlertMonitor(
    private val context: Context,
    private val lowBatteryThresholdPercent: Int = 15
) {
    private var registered = false
    private var lowBatteryAlerted = false
    var enabled: Boolean = true

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (!enabled) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

            if (level < 0) return
            val percent = (level * 100) / scale

            if (!isCharging && percent <= lowBatteryThresholdPercent && !lowBatteryAlerted) {
                lowBatteryAlerted = true
                NavigationStateHolder.postAlert(PodAlertOverlay.LowBattery(percent))
            } else if (isCharging || percent > lowBatteryThresholdPercent + 5) {
                lowBatteryAlerted = false
            }
        }
    }

    fun start() {
        if (registered) return
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(batteryReceiver) }
        registered = false
    }
}
