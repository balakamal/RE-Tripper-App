package com.tripperbridge.ui.cockpit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tripperbridge.ble.BleConnectionState
import com.tripperbridge.data.preferences.TripperSettings
import com.tripperbridge.nav.NavigationState
import com.tripperbridge.nav.NotificationTickerFormatter
import com.tripperbridge.nav.PodAlertOverlay
import com.tripperbridge.ota.OtaCheckState
import com.tripperbridge.ota.OtaUpdateInfo
import com.tripperbridge.permissions.PermissionStatus
import com.tripperbridge.ui.components.RenamePodDialog
import com.tripperbridge.ui.theme.LocalTripperStatusColors

@Composable
fun CockpitScreen(
    settings: TripperSettings,
    connectionState: BleConnectionState,
    isBridgeRunning: Boolean,
    navigationState: NavigationState,
    activeAlert: PodAlertOverlay?,
    isNightPod: Boolean,
    permissionStatus: PermissionStatus,
    otaState: OtaCheckState,
    onRequestRuntimePermissions: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onToggleBridge: () -> Unit,
    onTogglePodThemeQuick: () -> Unit,
    onInstallOta: (OtaUpdateInfo) -> Unit,
    onRenamePod: (mac: String, nickname: String) -> Unit,
    onForgetPod: (mac: String) -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val statusColors = LocalTripperStatusColors.current
    var showRenameDialog by remember { mutableStateOf(false) }

    val activePod = settings.activePod
    if (showRenameDialog && activePod != null) {
        RenamePodDialog(
            pod = activePod,
            onDismiss = { showRenameDialog = false },
            onConfirm = { nickname ->
                onRenamePod(activePod.mac, nickname)
                showRenameDialog = false
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Status Pill (paired icon + text, never color alone)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("TripperBridge", style = MaterialTheme.typography.headlineSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = activePod?.let { pod ->
                            if (pod.nickname.isNotBlank()) "${pod.nickname} • ${pod.advertisedName}" else "Classic 350 • ${pod.advertisedName}"
                        } ?: "No pod paired yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (activePod != null) {
                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Name paired pod",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { onForgetPod(activePod.mac) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delink and delete paired pod",
                                tint = statusColors.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            val (pillColor, pillIcon, pillLabel) = when (connectionState) {
                is BleConnectionState.Connected -> Triple(statusColors.connected, Icons.Rounded.CheckCircle, "Connected")
                is BleConnectionState.Connecting,
                is BleConnectionState.DiscoveringServices,
                is BleConnectionState.Reconnecting -> Triple(statusColors.warning, Icons.Rounded.BluetoothSearching, "Linking")
                is BleConnectionState.Error -> Triple(statusColors.error, Icons.Rounded.Error, "Error")
                BleConnectionState.Disconnected -> Triple(MaterialTheme.colorScheme.onSurfaceVariant, Icons.Rounded.Bluetooth, "Standby")
            }

            Surface(
                color = pillColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(pillIcon, contentDescription = null, tint = pillColor, modifier = Modifier.size(16.dp))
                    Text(pillLabel, style = MaterialTheme.typography.labelLarge, color = pillColor)
                }
            }
        }

        // Optional OTA Update Banner (githubOta flavor only)
        when (otaState) {
            is OtaCheckState.UpdateAvailable -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Update Available • ${otaState.info.versionName}", style = MaterialTheme.typography.titleMedium)
                            Text(otaState.info.changelog, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = { onInstallOta(otaState.info) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Download")
                        }
                    }
                }
            }
            else -> Unit
        }

        // Actionable Permission Card when incomplete
        if (!permissionStatus.allCoreGranted) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = statusColors.warning)
                        Text("Setup Required", style = MaterialTheme.typography.titleMedium)
                    }
                    if (!permissionStatus.bleScanGranted || !permissionStatus.bleConnectGranted || !permissionStatus.postNotificationsGranted) {
                        Text(
                            "Grant Nearby Devices (BLE) and Notification permissions so TripperBridge can stream to RE_DISP.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onRequestRuntimePermissions, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Grant BLE & Notification Permissions")
                        }
                    }
                    if (!permissionStatus.notificationListenerEnabled) {
                        Text(
                            "Enable Notification Access so TripperBridge can forward Google Maps turns and allowlisted alerts to your Tripper Pod.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onOpenNotificationListenerSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Enable Notification Access")
                        }
                    }
                }
            }
        }

        // Pocket BLE Bridge Summary Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "BLE STREAM TO TRIPPER POD",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val codeHex = "0x%02X".format(navigationState.maneuver.code)
                    Text(
                        text = if (navigationState.isNavigating) "$codeHex • ${(navigationState.classifierConfidence * 100).toInt()}%" else "Idle",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (navigationState.isNavigating) {
                    Text(
                        text = "${navigationState.maneuver.label} • ${navigationState.distanceText.ifBlank { "--" }}",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Pod 24B text: \"${NotificationTickerFormatter.applyToNavigation(navigationState, activeAlert).instructionText}\"",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (navigationState.remainingDistanceText.isNotBlank() || navigationState.etaMinutes > 0) {
                        val summaryParts = buildList {
                            if (navigationState.remainingDistanceText.isNotBlank()) add("${navigationState.remainingDistanceText} remaining")
                            if (navigationState.etaMinutes > 0) add("ETA ${navigationState.etaMinutes} min")
                        }.joinToString(" • ")
                        Text(
                            text = summaryParts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        text = activeAlert?.let { "Idle alert: ${NotificationTickerFormatter.formatFullTickerText(it)}" }
                            ?: "Pocket Bridge Ready",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Keep your phone in your pocket and start Google Maps navigation. Only your ${settings.allowedNotifPackages.size} allowed apps can slide across the pod without interrupting turns.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (settings.bondedMac == null) {
                    TextButton(onClick = onOpenDiagnostics, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Pair RE_DISP Pod in Sniffer")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = false))

        // Bottom-Anchored Thumb Zone Controls (>= 48dp touch targets)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = {
                    if (settings.bondedMac == null) onOpenDiagnostics() else onToggleBridge()
                },
                enabled = permissionStatus.bleConnectGranted && permissionStatus.bleScanGranted,
                modifier = Modifier
                    .weight(1.4f)
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = if (isBridgeRunning) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        settings.bondedMac == null -> "Scan & Pair Pod"
                        isBridgeRunning -> "Stop Bridge"
                        else -> "Start Bridge"
                    }
                )
            }

            OutlinedButton(
                onClick = onTogglePodThemeQuick,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(
                    imageVector = if (isNightPod) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                    contentDescription = null
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isNightPod) "Night" else "Day")
            }
        }
    }
}
