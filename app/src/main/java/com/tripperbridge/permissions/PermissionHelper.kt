package com.tripperbridge.permissions

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.tripperbridge.nav.MapNotificationListener

data class PermissionStatus(
    val bleScanGranted: Boolean = false,
    val bleConnectGranted: Boolean = false,
    val postNotificationsGranted: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val batteryUnrestricted: Boolean = false
) {
    val allCoreGranted: Boolean
        get() = bleScanGranted && bleConnectGranted && postNotificationsGranted && notificationListenerEnabled
}

object PermissionHelper {
    val requiredRuntimePermissions: Array<String> = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.POST_NOTIFICATIONS
    )

    fun hasBlePermissions(context: Context): Boolean =
        isGranted(context, Manifest.permission.BLUETOOTH_SCAN) &&
            isGranted(context, Manifest.permission.BLUETOOTH_CONNECT)

    fun getStatus(context: Context): PermissionStatus {
        val powerManager = context.getSystemService(PowerManager::class.java)
        return PermissionStatus(
            bleScanGranted = isGranted(context, Manifest.permission.BLUETOOTH_SCAN),
            bleConnectGranted = isGranted(context, Manifest.permission.BLUETOOTH_CONNECT),
            postNotificationsGranted = isGranted(context, Manifest.permission.POST_NOTIFICATIONS),
            notificationListenerEnabled = isNotificationListenerEnabled(context),
            batteryUnrestricted = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val expected = ComponentName(context, MapNotificationListener::class.java).flattenToString()
        return enabledListeners.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun notificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun batteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
