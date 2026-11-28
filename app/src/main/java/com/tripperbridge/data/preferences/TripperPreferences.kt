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
import java.util.Base64

private val Context.tripperDataStore: DataStore<Preferences> by preferencesDataStore(name = "tripper_prefs")

enum class PodThemeMode {
    AUTO_LIGHT_SENSOR,
    AUTO_TIME,
    ALWAYS_DAY,
    ALWAYS_NIGHT
}

enum class TimeFormatMode {
    SYSTEM_DEFAULT,
    HOUR_12,
    HOUR_24
}

data class SavedPodDevice(
    val mac: String,
    val advertisedName: String,
    val nickname: String = ""
) {
    val displayName: String
        get() = nickname.trim().ifEmpty { advertisedName }
}

internal object SavedPodCodec {
    fun encode(pods: List<SavedPodDevice>): String =
        pods.joinToString("\n") { pod ->
            val advB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(pod.advertisedName.toByteArray(Charsets.UTF_8))
            val nickB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(pod.nickname.toByteArray(Charsets.UTF_8))
            "${pod.mac}|$advB64|$nickB64"
        }

    fun decode(raw: String?): List<SavedPodDevice> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 2) return@mapNotNull null
                val mac = parts[0].trim()
                if (mac.isEmpty()) return@mapNotNull null
                val adv = runCatching {
                    String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
                }.getOrDefault("RE_DISP")
                val nick = if (parts.size >= 3 && parts[2].isNotEmpty()) {
                    runCatching {
                        String(Base64.getUrlDecoder().decode(parts[2]), Charsets.UTF_8)
                    }.getOrDefault("")
                } else {
                    ""
                }
                SavedPodDevice(mac = mac, advertisedName = adv, nickname = nick)
            }
            .toList()
    }
}

data class TripperSettings(
    val bondedMac: String? = null,
    val bondedName: String? = null,
    val savedPods: List<SavedPodDevice> = emptyList(),
    val autoConnect: Boolean = true,
    val podThemeMode: PodThemeMode = PodThemeMode.AUTO_LIGHT_SENSOR,
    val throttleEnabled: Boolean = true,
    val lowBatteryAlertEnabled: Boolean = true,
    val callAlertEnabled: Boolean = true,
    val notifMirrorEnabled: Boolean = false,
    val allowedNotifPackages: Set<String> = DEFAULT_ALLOWED_PACKAGES,
    val timeFormatMode: TimeFormatMode = TimeFormatMode.SYSTEM_DEFAULT,
    val checksumMode: ChecksumMode = ChecksumMode.XOR
) {
    val activePod: SavedPodDevice?
        get() = savedPods.firstOrNull { it.mac == bondedMac }
            ?: bondedMac?.let { SavedPodDevice(it, bondedName ?: "RE_DISP") }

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
        val SAVED_PODS = stringPreferencesKey("saved_pods")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val POD_THEME_MODE = stringPreferencesKey("pod_theme_mode")
        val THROTTLE_ENABLED = booleanPreferencesKey("throttle_enabled")
        val LOW_BATTERY_ALERT = booleanPreferencesKey("low_battery_alert")
        val CALL_ALERT = booleanPreferencesKey("call_alert")
        val NOTIF_MIRROR = booleanPreferencesKey("notif_mirror")
        val ALLOWED_PACKAGES = stringSetPreferencesKey("allowed_notif_packages")
        val TIME_FORMAT_MODE = stringPreferencesKey("time_format_mode")
        val CHECKSUM_MODE = stringPreferencesKey("checksum_mode")
    }

    val settings: Flow<TripperSettings> = context.tripperDataStore.data.map { prefs ->
        val legacyMac = prefs[Keys.BONDED_MAC]
        val legacyName = prefs[Keys.BONDED_NAME]
        val decodedPods = SavedPodCodec.decode(prefs[Keys.SAVED_PODS])
        val pods = if (decodedPods.isEmpty() && !legacyMac.isNullOrBlank()) {
            listOf(SavedPodDevice(mac = legacyMac, advertisedName = legacyName ?: "RE_DISP"))
        } else {
            decodedPods
        }
        val active = pods.firstOrNull { it.mac == legacyMac }

        TripperSettings(
            bondedMac = legacyMac,
            bondedName = active?.displayName ?: legacyName,
            savedPods = pods,
            autoConnect = prefs[Keys.AUTO_CONNECT] ?: true,
            podThemeMode = prefs[Keys.POD_THEME_MODE]
                ?.let { runCatching { PodThemeMode.valueOf(it) }.getOrNull() }
                ?: PodThemeMode.AUTO_LIGHT_SENSOR,
            throttleEnabled = prefs[Keys.THROTTLE_ENABLED] ?: true,
            lowBatteryAlertEnabled = prefs[Keys.LOW_BATTERY_ALERT] ?: true,
            callAlertEnabled = prefs[Keys.CALL_ALERT] ?: true,
            notifMirrorEnabled = prefs[Keys.NOTIF_MIRROR] ?: false,
            allowedNotifPackages = prefs[Keys.ALLOWED_PACKAGES] ?: TripperSettings.DEFAULT_ALLOWED_PACKAGES,
            timeFormatMode = prefs[Keys.TIME_FORMAT_MODE]
                ?.let { runCatching { TimeFormatMode.valueOf(it) }.getOrNull() }
                ?: TimeFormatMode.SYSTEM_DEFAULT,
            checksumMode = prefs[Keys.CHECKSUM_MODE]
                ?.let { runCatching { ChecksumMode.valueOf(it) }.getOrNull() }
                ?: ChecksumMode.XOR
        )
    }

    suspend fun saveBondedDevice(mac: String, advertisedName: String) {
        context.tripperDataStore.edit { prefs ->
            val currentPods = SavedPodCodec.decode(prefs[Keys.SAVED_PODS]).toMutableList()
            val existingIdx = currentPods.indexOfFirst { it.mac == mac }
            val updatedPod = if (existingIdx >= 0) {
                currentPods[existingIdx].copy(advertisedName = advertisedName).also {
                    currentPods[existingIdx] = it
                }
            } else {
                SavedPodDevice(mac = mac, advertisedName = advertisedName).also {
                    currentPods.add(0, it)
                }
            }
            prefs[Keys.SAVED_PODS] = SavedPodCodec.encode(currentPods)
            prefs[Keys.BONDED_MAC] = updatedPod.mac
            prefs[Keys.BONDED_NAME] = updatedPod.displayName
        }
    }

    suspend fun renamePod(mac: String, nickname: String) {
        val cleaned = nickname.trim()
        context.tripperDataStore.edit { prefs ->
            val currentPods = SavedPodCodec.decode(prefs[Keys.SAVED_PODS]).toMutableList()
            val idx = currentPods.indexOfFirst { it.mac == mac }
            if (idx >= 0) {
                val updated = currentPods[idx].copy(nickname = cleaned)
                currentPods[idx] = updated
                prefs[Keys.SAVED_PODS] = SavedPodCodec.encode(currentPods)
                if (prefs[Keys.BONDED_MAC] == mac) {
                    prefs[Keys.BONDED_NAME] = updated.displayName
                }
            }
        }
    }

    suspend fun selectActivePod(mac: String) {
        context.tripperDataStore.edit { prefs ->
            val pod = SavedPodCodec.decode(prefs[Keys.SAVED_PODS]).firstOrNull { it.mac == mac }
                ?: return@edit
            prefs[Keys.BONDED_MAC] = pod.mac
            prefs[Keys.BONDED_NAME] = pod.displayName
        }
    }

    suspend fun forgetPod(mac: String) {
        context.tripperDataStore.edit { prefs ->
            val remaining = SavedPodCodec.decode(prefs[Keys.SAVED_PODS]).filterNot { it.mac == mac }
            prefs[Keys.SAVED_PODS] = SavedPodCodec.encode(remaining)
            if (prefs[Keys.BONDED_MAC] == mac) {
                val next = remaining.firstOrNull()
                if (next != null) {
                    prefs[Keys.BONDED_MAC] = next.mac
                    prefs[Keys.BONDED_NAME] = next.displayName
                } else {
                    prefs.remove(Keys.BONDED_MAC)
                    prefs.remove(Keys.BONDED_NAME)
                }
            }
        }
    }

    suspend fun clearBondedDevice() {
        context.tripperDataStore.edit { prefs ->
            val activeMac = prefs[Keys.BONDED_MAC]
            if (activeMac != null) {
                val remaining = SavedPodCodec.decode(prefs[Keys.SAVED_PODS]).filterNot { it.mac == activeMac }
                prefs[Keys.SAVED_PODS] = SavedPodCodec.encode(remaining)
            }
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

    suspend fun toggleAllowedPackage(packageName: String) {
        context.tripperDataStore.edit { prefs ->
            val current = (prefs[Keys.ALLOWED_PACKAGES] ?: TripperSettings.DEFAULT_ALLOWED_PACKAGES).toMutableSet()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.ALLOWED_PACKAGES] = current
        }
    }

    suspend fun setTimeFormatMode(mode: TimeFormatMode) {
        context.tripperDataStore.edit { it[Keys.TIME_FORMAT_MODE] = mode.name }
    }

    private suspend fun updateBoolean(key: Preferences.Key<Boolean>, value: Boolean) {
        context.tripperDataStore.edit { it[key] = value }
    }
}
