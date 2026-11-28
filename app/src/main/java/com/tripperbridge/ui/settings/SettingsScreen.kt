package com.tripperbridge.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tripperbridge.BuildConfig
import com.tripperbridge.ble.ChecksumMode
import com.tripperbridge.data.apps.InstalledAppInfo
import com.tripperbridge.data.apps.InstalledAppsProvider
import com.tripperbridge.data.preferences.PodThemeMode
import com.tripperbridge.data.preferences.SavedPodDevice
import com.tripperbridge.data.preferences.TimeFormatMode
import com.tripperbridge.data.preferences.TripperSettings
import com.tripperbridge.ota.NetworkCallEntry
import com.tripperbridge.ota.OtaCheckState
import com.tripperbridge.permissions.PermissionStatus
import com.tripperbridge.ui.components.AllowedAppsPickerDialog
import com.tripperbridge.ui.components.RenamePodDialog
import com.tripperbridge.ui.theme.LocalTripperStatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: TripperSettings,
    permissionStatus: PermissionStatus,
    otaState: OtaCheckState,
    networkCalls: List<NetworkCallEntry>,
    installedApps: List<InstalledAppInfo>,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSetAutoConnect: (Boolean) -> Unit,
    onSetPodThemeMode: (PodThemeMode) -> Unit,
    onSetTimeFormatMode: (TimeFormatMode) -> Unit,
    onSetThrottle: (Boolean) -> Unit,
    onSetLowBatteryAlert: (Boolean) -> Unit,
    onSetCallAlert: (Boolean) -> Unit,
    onSetNotifMirror: (Boolean) -> Unit,
    onRefreshInstalledApps: () -> Unit,
    onToggleAllowedPackage: (String) -> Unit,
    onClearAllowedPackages: () -> Unit,
    onSetChecksumMode: (ChecksumMode) -> Unit,
    onRenamePod: (mac: String, nickname: String) -> Unit,
    onSelectSavedPod: (mac: String) -> Unit,
    onForgetPod: (mac: String) -> Unit,
    onCheckOtaUpdate: () -> Unit,
    onClearNetworkCalls: () -> Unit
) {
    val context = LocalContext.current
    val statusColors = LocalTripperStatusColors.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    var showAppPicker by remember { mutableStateOf(false) }
    var podBeingRenamed by remember { mutableStateOf<SavedPodDevice?>(null) }

    LaunchedEffect(Unit) {
        onRefreshInstalledApps()
    }

    if (showAppPicker) {
        AllowedAppsPickerDialog(
            installedApps = installedApps,
            allowedPackages = settings.allowedNotifPackages,
            onTogglePackage = onToggleAllowedPackage,
            onClearAll = onClearAllowedPackages,
            onDismiss = { showAppPicker = false }
        )
    }

    podBeingRenamed?.let { targetPod ->
        RenamePodDialog(
            pod = targetPod,
            onDismiss = { podBeingRenamed = null },
            onConfirm = { nickname ->
                onRenamePod(targetPod.mac, nickname)
                podBeingRenamed = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Pod & Privacy Settings", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Android 14–17 • Samsung One UI Optimization",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Permissions & One UI Battery Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Permissions & Background Survival", style = MaterialTheme.typography.titleMedium)
                    PermissionRow("Nearby Devices (BLE)", permissionStatus.bleScanGranted && permissionStatus.bleConnectGranted)
                    PermissionRow("Post Notifications", permissionStatus.postNotificationsGranted)
                    PermissionRow("Notification Access (Maps + Calls)", permissionStatus.notificationListenerEnabled)
                    PermissionRow("One UI Battery Unrestricted", permissionStatus.batteryUnrestricted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenNotificationListenerSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Notification Access")
                        }
                        OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Battery Settings")
                        }
                    }
                }
            }
        }

        // Smart Pod Automation
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Smart Pod Controls", style = MaterialTheme.typography.titleMedium)
                    SettingSwitchRow("Auto-Reconnect (autoConnect)", "Keep bonded link ready when ignition starts", settings.autoConnect, onSetAutoConnect)
                    SettingSwitchRow("1 Hz BLE Throttle", "Protect RE_DISP buffer while flushing turn changes instantly", settings.throttleEnabled, onSetThrottle)
                    SettingSwitchRow(
                        title = "Caller Name on Pod",
                        subtitle = "Show native Phone calls & allowlisted app calls without interrupting navigation",
                        checked = settings.callAlertEnabled,
                        onCheckedChange = onSetCallAlert
                    )
                    SettingSwitchRow(
                        title = "Phone Notification Mirroring",
                        subtitle = "Show selected apps as an inline 5s ticker without interrupting turn-by-turn navigation",
                        checked = settings.notifMirrorEnabled,
                        onCheckedChange = onSetNotifMirror
                    )
                    SettingSwitchRow("Low Phone Battery Pod Alert", "Warn on pod below 15% phone charge", settings.lowBatteryAlertEnabled, onSetLowBatteryAlert)

                    if (settings.notifMirrorEnabled || settings.callAlertEnabled) {
                        val allowedLabels = remember(settings.allowedNotifPackages, installedApps) {
                            val byPkg = installedApps.associateBy { it.packageName }
                            settings.allowedNotifPackages
                                .map { pkg -> byPkg[pkg]?.appName ?: InstalledAppsProvider.resolveAppLabel(context, pkg) }
                                .sortedBy { it.lowercase() }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Allowed Notification Apps", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${settings.allowedNotifPackages.size} selected",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = if (allowedLabels.isEmpty()) {
                                        "No apps selected — all app notifications and third-party app calls are muted."
                                    } else {
                                        val preview = allowedLabels.take(3).joinToString(", ")
                                        val extra = allowedLabels.size - 3
                                        if (extra > 0) "$preview (+$extra more)" else preview
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = {
                                        onRefreshInstalledApps()
                                        showAppPicker = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("Choose Allowed Apps")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Day/Night Mode & Checksum
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pod Dial Theme Mode", style = MaterialTheme.typography.titleMedium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PodThemeMode.entries.take(2).forEach { mode ->
                            FilterChip(
                                selected = settings.podThemeMode == mode,
                                onClick = { onSetPodThemeMode(mode) },
                                label = { Text(if (mode == PodThemeMode.AUTO_LIGHT_SENSOR) "Light Sensor" else "Local Clock") }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PodThemeMode.entries.drop(2).forEach { mode ->
                            FilterChip(
                                selected = settings.podThemeMode == mode,
                                onClick = { onSetPodThemeMode(mode) },
                                label = { Text(if (mode == PodThemeMode.ALWAYS_DAY) "Always Day" else "Always Night") }
                            )
                        }
                    }

                    Text("Pod Clock Format", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            TimeFormatMode.SYSTEM_DEFAULT to "System",
                            TimeFormatMode.HOUR_12 to "12-Hour",
                            TimeFormatMode.HOUR_24 to "24-Hour"
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = settings.timeFormatMode == mode,
                                onClick = { onSetTimeFormatMode(mode) },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("BLE Checksum Mode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChecksumMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.checksumMode == mode,
                                onClick = { onSetChecksumMode(mode) },
                                label = { Text(mode.name) }
                            )
                        }
                    }

                    if (settings.savedPods.isNotEmpty()) {
                        Text("Saved Tripper Pods", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
                        settings.savedPods.forEach { pod ->
                            val isActive = pod.mac == settings.bondedMac
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isActive) "${pod.displayName} (Active)" else pod.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${pod.advertisedName} • ${pod.mac}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!isActive) {
                                    TextButton(
                                        onClick = { onSelectSavedPod(pod.mac) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Use")
                                    }
                                }
                                IconButton(onClick = { podBeingRenamed = pod }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename ${pod.displayName}")
                                }
                                IconButton(onClick = { onForgetPod(pod.mac) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Forget ${pod.displayName}", tint = statusColors.error)
                                }
                            }
                        }
                    }
                }
            }
        }

        // OTA & Privacy Guarantee
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = statusColors.connected)
                        Text(
                            text = if (BuildConfig.OTA_ENABLED) "GitHub Releases OTA Flavor (${BuildConfig.VERSION_NAME})" else "100% Offline Privacy Sandbox (${BuildConfig.VERSION_NAME})",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Text(
                        text = if (BuildConfig.OTA_ENABLED) {
                            "This build only uses INTERNET to check GitHub Releases (${BuildConfig.GITHUB_REPO}) for signed APK updates. Zero analytics or route data ever leaves your phone."
                        } else {
                            "Zero network permissions (INTERNET and ACCESS_NETWORK_STATE removed). All Maps parsing, turn classification, and Room ride logs stay strictly on-device."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (BuildConfig.OTA_ENABLED) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = when (otaState) {
                                    OtaCheckState.UpToDate -> "Up to date"
                                    OtaCheckState.Checking -> "Checking GitHub Releases…"
                                    is OtaCheckState.Error -> otaState.message
                                    else -> "Ready to check"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = onCheckOtaUpdate, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Check Updates")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Network Calls (${networkCalls.size})",
                                style = MaterialTheme.typography.titleMedium
                            )
                            TextButton(
                                onClick = onClearNetworkCalls,
                                enabled = networkCalls.isNotEmpty(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Clear")
                            }
                        }

                        if (networkCalls.isEmpty()) {
                            Text(
                                text = "No network calls recorded in this session.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            networkCalls.forEach { call ->
                                val ts = timeFmt.format(Date(call.timestampMs))
                                val statusLabel = call.statusCode?.toString() ?: "ERR"
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "$ts • ${call.method} $statusLabel • ${call.bytesTransferred} B • ${call.durationMs}ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (call.statusCode in 200..299) statusColors.connected else statusColors.warning
                                    )
                                    Text(
                                        text = call.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = call.outcome,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    val statusColors = LocalTripperStatusColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (granted) "Granted" else "Action Needed",
            style = MaterialTheme.typography.labelLarge,
            color = if (granted) statusColors.connected else statusColors.warning
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
