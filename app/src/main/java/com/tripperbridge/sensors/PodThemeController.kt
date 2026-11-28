package com.tripperbridge.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.tripperbridge.data.preferences.PodThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

class PodThemeController(
    context: Context,
    private val luxDarkThreshold: Float = 25f,
    private val luxLightThreshold: Float = 80f,
    private val hysteresisMs: Long = 10_000L
) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val lightSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)

    private val _isNightPod = MutableStateFlow(isNightByLocalClock())
    val isNightPod: StateFlow<Boolean> = _isNightPod.asStateFlow()

    private var currentMode: PodThemeMode = PodThemeMode.AUTO_LIGHT_SENSOR
    private var pendingNightState: Boolean? = null
    private var pendingSinceMs: Long = 0L

    fun start(mode: PodThemeMode) {
        currentMode = mode
        updateMode(mode)
    }

    fun updateMode(mode: PodThemeMode) {
        currentMode = mode
        sensorManager?.unregisterListener(this)
        when (mode) {
            PodThemeMode.ALWAYS_DAY -> _isNightPod.value = false
            PodThemeMode.ALWAYS_NIGHT -> _isNightPod.value = true
            PodThemeMode.AUTO_TIME -> _isNightPod.value = isNightByLocalClock()
            PodThemeMode.AUTO_LIGHT_SENSOR -> {
                if (lightSensor != null) {
                    sensorManager?.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
                } else {
                    _isNightPod.value = isNightByLocalClock()
                }
            }
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (currentMode != PodThemeMode.AUTO_LIGHT_SENSOR || event.sensor.type != Sensor.TYPE_LIGHT) return
        val lux = event.values.firstOrNull() ?: return
        val desiredNight = when {
            lux < luxDarkThreshold -> true
            lux > luxLightThreshold -> false
            else -> return // Dead-band prevents streetlight flicker
        }

        if (desiredNight == _isNightPod.value) {
            pendingNightState = null
            return
        }

        val now = System.currentTimeMillis()
        if (pendingNightState != desiredNight) {
            pendingNightState = desiredNight
            pendingSinceMs = now
        } else if (now - pendingSinceMs >= hysteresisMs) {
            _isNightPod.value = desiredNight
            pendingNightState = null
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun isNightByLocalClock(calendar: Calendar = Calendar.getInstance()): Boolean {
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val minute = calendar.get(Calendar.MINUTE)
            val totalMins = hour * 60 + minute
            return totalMins >= (18 * 60 + 30) || totalMins < (6 * 60)
        }
    }
}
