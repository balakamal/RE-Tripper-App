package com.tripperbridge.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tripperbridge.ble.ChecksumMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.tripperDataStore: DataStore<Preferences> by preferencesDataStore(name = "tripper_prefs")

enum class PodThemeMode {
    AUTO_LIGHT_SENSOR,
    AUTO_TIME,
    ALWAYS_DAY,
    ALWAYS_NIGHT
}

data class TripperSettings(
    val bondedMac: String? = null,
    val bondedName: String? = null,
    val autoConnect: Boolean = true,
    val podThemeMode: PodThemeMode = PodThemeMode.AUTO_LIGHT_SENSOR,
    val throttleEnabled: Boolean = true,
    val lowBatteryAlertEnabled: Boolean = true,
    val callAlertEnabled: Boolean = true,
    val notifMirrorEnabled: Boolean = false,
    val allowedNotifPackages: Set<String> = DEFAULT_ALLOWED_PACKAGES,
    val checksumMode: ChecksumMode = ChecksumMode.XOR
) {
    companion object {
        val DEFAULT_ALLOWED_PACKAGES = setOf(
            "com.whatsapp",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging"
        )
    }
}

class TripperPreferences(private val context: Context) {
    private object Keys {
        val BONDED_MAC = stringPreferencesKey("bonded_mac")
        val BONDED_NAME = stringPreferencesKey("bonded_name")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val POD_THEME_MODE = stringPreferencesKey("pod_theme_mode")
        val THROTTLE_ENABLED = booleanPreferencesKey("throttle_enabled")
        val LOW_BATTERY_ALERT = booleanPreferencesKey("low_battery_alert")
        val CALL_ALERT = booleanPreferencesKey("call_alert")
        val NOTIF_MIRROR = booleanPreferencesKey("notif_mirror")
        val ALLOWED_PACKAGES = stringSetPreferencesKey("allowed_notif_packages")
        val CHECKSUM_MODE = stringPreferencesKey("checksum_mode")
    }

    val settings: Flow<TripperSettings> = context.tripperDataStore.data.map { prefs ->
        TripperSettings(
            bondedMac = prefs[Keys.BONDED_MAC],
            bondedName = prefs[Keys.BONDED_NAME],
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: true,
            podThemeMode = prefs[Keys.POD_THEME_MODE]
                ?.let { runCatching { PodThemeMode.valueOf(it) }.getOrNull() }
                ?: PodThemeMode.AUTO_LIGHT_SENSOR,
            throttleEnabled = prefs[Keys.THROTTLE_ENABLED] ?: true,
            lowBatteryAlertEnabled = prefs[Keys.LOW_BATTERY_ALERT] ?: true,
            callAlertEnabled = prefs[Keys.CALL_ALERT] ?: true,
            notifMirrorEnabled = prefs[Keys.NOTIF_MIRROR] ?: false,
            allowedNotifPackages = prefs[Keys.ALLOWED_PACKAGES] ?: TripperSettings.DEFAULT_ALLOWED_PACKAGES,
            checksumMode = prefs[Keys.CHECKSUM_MODE]
                ?.let { runCatching { ChecksumMode.valueOf(it) }.getOrNull() }
                ?: ChecksumMode.XOR
        )
    }

    suspend fun saveBondedDevice(mac: String, name: String) {
        context.tripperDataStore.edit { prefs ->
            prefs[Keys.BONDED_MAC] = mac
            prefs[Keys.BONDED_NAME] = name
        }
    }

    suspend fun clearBondedDevice() {
        context.tripperDataStore.edit { prefs ->
            prefs.remove(Keys.BONDED_MAC)
            prefs.remove(Keys.BONDED_NAME)
        }
    }

    suspend fun setAutoConnect(enabled: Boolean) = updateBoolean(Keys.AUTO_CONNECT, enabled)
    suspend fun setThrottleEnabled(enabled: Boolean) = updateBoolean(Keys.THROTTLE_ENABLED, enabled)
    suspend fun setLowBatteryAlert(enabled: Boolean) = updateBoolean(Keys.LOW_BATTERY_ALERT, enabled)
    suspend fun setCallAlert(enabled: Boolean) = updateBoolean(Keys.CALL_ALERT, enabled)
    suspend fun setNotifMirror(enabled: Boolean) = updateBoolean(Keys.NOTIF_MIRROR, enabled)

    suspend fun setPodThemeMode(mode: PodThemeMode) {
        context.tripperDataStore.edit { it[Keys.POD_THEME_MODE] = mode.name }
    }

    suspend fun setChecksumMode(mode: ChecksumMode) {
        context.tripperDataStore.edit { it[Keys.CHECKSUM_MODE] = mode.name }
    }

    suspend fun setAllowedPackages(packages: Set<String>) {
        context.tripperDataStore.edit { it[Keys.ALLOWED_PACKAGES] = packages }
    }

    private suspend fun updateBoolean(key: Preferences.Key<Boolean>, value: Boolean) {
        context.tripperDataStore.edit { it[key] = value }
    }
}
