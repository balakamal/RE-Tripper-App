package com.tripperbridge.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.bluetooth.BluetoothDevice
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tripperbridge.ble.BleConnectionState
import com.tripperbridge.ble.DiscoveredServiceInfo
import com.tripperbridge.ble.PacketLogEntry
import com.tripperbridge.ble.ScannedPodDevice
import com.tripperbridge.ble.TripperProtocolSpec
import com.tripperbridge.nav.UnknownIconSnapshot
import com.tripperbridge.ui.theme.LocalTripperStatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun DiagnosticsScreen(
    connectionState: BleConnectionState,
    bondState: Int,
    bondedMac: String?,
    scannedDevices: List<ScannedPodDevice>,
    isScanning: Boolean,
    discoveredServices: List<DiscoveredServiceInfo>,
    packetLogs: List<PacketLogEntry>,
    unknownIcons: List<UnknownIconSnapshot>,
    onStartScan: (filterTripperOnly: Boolean) -> Unit,
    onStopScan: () -> Unit,
    onConnectPod: (mac: String, name: String) -> Unit,
    onDisconnectPod: () -> Unit,
    onRequestBond: () -> Unit,
    onForgetPod: (mac: String) -> Unit,
    onSendRawHex: (hex: String, targetCharUuid: UUID) -> Boolean,
    onSendPreset: (preset: String, targetCharUuid: UUID) -> Unit,
    onClearLogs: () -> Unit
) {
    var filterTripperOnly by remember { mutableStateOf(true) }
    var pairingLogsOnly by remember { mutableStateOf(false) }
    var targetCharUuid by remember { mutableStateOf(TripperProtocolSpec.NAV_WRITE_CHAR_UUID) }
    var hexInput by remember { mutableStateOf("AA 02 01 06 00 FA 01 00 0F 48") }
    var hexError by remember { mutableStateOf<String?>(null) }
    val statusColors = LocalTripperStatusColors.current
    val context = LocalContext.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LaunchedEffect(discoveredServices) {
        val writableChars = discoveredServices
            .flatMap { it.characteristics }
            .filter { it.canWrite || it.canWriteNoResponse }
        if (writableChars.isNotEmpty() && writableChars.none { it.uuid == targetCharUuid }) {
            targetCharUuid = writableChars.first().uuid
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("BLE GATT & Packet Sniffer", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = when (connectionState) {
                    is BleConnectionState.Connected -> {
                        val bondLabel = when (bondState) {
                            BluetoothDevice.BOND_BONDED -> "Bonded"
                            BluetoothDevice.BOND_BONDING -> "Pairing…"
                            else -> "Unbonded"
                        }
                        "Connected: ${connectionState.name} (${connectionState.mac}) • $bondLabel • MTU ${connectionState.mtu} • ${connectionState.rssi ?: "--"} dBm"
                    }
                    is BleConnectionState.Connecting -> "Connecting to ${connectionState.mac}…"
                    is BleConnectionState.Reconnecting -> "Reconnecting (${connectionState.reason})…"
                    is BleConnectionState.DiscoveringServices -> "Discovering GATT Services…"
                    is BleConnectionState.Error -> "Error: ${connectionState.message}"
                    BleConnectionState.Disconnected -> "Disconnected — scan below to bind RE_DISP"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (connectionState !is BleConnectionState.Disconnected || bondedMac != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (connectionState is BleConnectionState.Connected && bondState != BluetoothDevice.BOND_BONDED) {
                        OutlinedButton(
                            onClick = onRequestBond,
                            enabled = bondState != BluetoothDevice.BOND_BONDING,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text(if (bondState == BluetoothDevice.BOND_BONDING) "Pairing…" else "Pair / Bond")
                        }
                    }
                    if (connectionState !is BleConnectionState.Disconnected) {
                        OutlinedButton(
                            onClick = onDisconnectPod,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Delink")
                        }
                    }
                    if (bondedMac != null) {
                        OutlinedButton(
                            onClick = { onForgetPod(bondedMac) },
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = statusColors.error)
                            Spacer(Modifier.width(6.dp))
                            Text("Delete Device", color = statusColors.error)
                        }
                    }
                }
            }
        }

        // BLE Scanner Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = filterTripperOnly,
                            onClick = { filterTripperOnly = !filterTripperOnly },
                            label = { Text("RE_DISP only") }
                        )
                        Button(
                            onClick = { if (isScanning) onStopScan() else onStartScan(filterTripperOnly) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isScanning) "Stop Scan" else "Scan BLE")
                        }
                    }

                    if (scannedDevices.isEmpty()) {
                        Text(
                            text = if (isScanning) "Scanning for Tripper Pod…" else "Tap Scan BLE near your Classic 350 ignition.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        scannedDevices.forEach { dev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onConnectPod(dev.mac, dev.name) }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dev.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${dev.mac} • ${dev.rssi} dBm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                OutlinedButton(
                                    onClick = { onConnectPod(dev.mac, dev.name) },
                                    modifier = Modifier.heightIn(min = 44.dp)
                                ) {
                                    Text("Connect")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Discovered GATT Services & Characteristics Tree
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Discovered GATT Tree (${discoveredServices.size} services)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tap a writable characteristic below to target Raw Hex TX:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Target: $targetCharUuid",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    discoveredServices.forEach { svc ->
                        Text("SVC ${svc.uuid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                        svc.characteristics.forEach { ch ->
                            val badges = buildList {
                                if (ch.canRead) add("R")
                                if (ch.canWrite) add("W")
                                if (ch.canWriteNoResponse) add("W_NR")
                                if (ch.canNotify) add("N")
                                if (ch.canIndicate) add("I")
                            }.joinToString("/")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = ch.canWrite || ch.canWriteNoResponse) {
                                        targetCharUuid = ch.uuid
                                    }
                                    .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = ch.uuid.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ch.uuid == targetCharUuid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(badges, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        // Raw Hex Packet Sender & Call/Text Capability Probes
        item {
            val isConnected = connectionState is BleConnectionState.Connected
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Raw Hex Sender & Hardware Probes", style = MaterialTheme.typography.titleMedium)
                    if (!isConnected) {
                        Text(
                            text = "Connect to your Tripper Pod above before sending test packets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.warning
                        )
                    }
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = {
                            hexInput = it
                            hexError = null
                        },
                        enabled = isConnected,
                        label = { Text("Hex Bytes (space-separated)") },
                        isError = hexError != null,
                        supportingText = hexError?.let { err -> { Text(err) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (!onSendRawHex(hexInput, targetCharUuid)) {
                                hexError = "Enter even-length hex pairs (e.g. AA 01 00)"
                            }
                        },
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Send Raw Packet")
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "handshake" to "Handshake",
                            "left" to "Left 100m",
                            "call" to "Call Probe",
                            "notif" to "Text Probe",
                            "night" to "Pod Night",
                            "clear" to "Clear Pod"
                        ).forEach { (key, label) ->
                            OutlinedButton(
                                onClick = { onSendPreset(key, targetCharUuid) },
                                enabled = isConnected,
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text(label)
                            }
                        }
                    }
                }
            }
        }

        // Unknown Maps Icon Hashes (if any encountered during Phase 3 testing)
        if (unknownIcons.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Unrecognized Maps Arrow Hashes", style = MaterialTheme.typography.titleMedium)
                        unknownIcons.forEach { snap ->
                            Text("${snap.dHashHex} • ${snap.instructionText}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Live TX/RX/SYS Console Header
        val displayedLogs = if (pairingLogsOnly) {
            packetLogs.filter {
                it.direction == PacketLogEntry.Direction.SYS &&
                    (it.note.contains("PAIRING", ignoreCase = true) ||
                        it.note.contains("bond", ignoreCase = true) ||
                        it.note.contains("Connecting", ignoreCase = true) ||
                        it.note.contains("Connected", ignoreCase = true) ||
                        it.note.contains("Link lost", ignoreCase = true) ||
                        it.note.contains("Disconnected", ignoreCase = true))
            }
        } else {
            packetLogs
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Live GATT Hex Stream (${displayedLogs.size})", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = pairingLogsOnly,
                        onClick = { pairingLogsOnly = !pairingLogsOnly },
                        label = { Text("Pairing only") }
                    )
                    IconButton(
                        onClick = {
                            val text = displayedLogs.joinToString("\n") { entry ->
                                val ts = timeFmt.format(Date(entry.timestampMs))
                                val body = if (entry.payload.isNotEmpty()) "${entry.hexString}  (${entry.note})" else entry.note
                                "${entry.direction.name} $ts  $body"
                            }
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("TripperBridge Logs", text))
                            Toast.makeText(context, "Copied ${displayedLogs.size} log lines", Toast.LENGTH_SHORT).show()
                        },
                        enabled = displayedLogs.isNotEmpty()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy logs")
                    }
                    IconButton(onClick = onClearLogs) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Clear packet logs")
                    }
                }
            }
        }

        items(displayedLogs) { entry ->
            val color = when (entry.direction) {
                PacketLogEntry.Direction.TX -> MaterialTheme.colorScheme.primary
                PacketLogEntry.Direction.RX -> statusColors.connected
                PacketLogEntry.Direction.SYS -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val ts = timeFmt.format(Date(entry.timestampMs))
            val body = if (entry.payload.isNotEmpty()) "${entry.hexString}  (${entry.note})" else entry.note
            Text(
                text = "${entry.direction.name} $ts  $body",
                style = MaterialTheme.typography.labelSmall,
                color = color,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
