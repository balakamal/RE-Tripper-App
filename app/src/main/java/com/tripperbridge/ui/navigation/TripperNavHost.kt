package com.tripperbridge.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tripperbridge.ui.TripperMainViewModel
import com.tripperbridge.ui.cockpit.CockpitScreen
import com.tripperbridge.ui.diagnostics.DiagnosticsScreen
import com.tripperbridge.ui.rides.RidesScreen
import com.tripperbridge.ui.settings.SettingsScreen

enum class TripperTab(val label: String, val icon: ImageVector) {
    COCKPIT("Cockpit", Icons.Rounded.Navigation),
    SNIFFER("Sniffer", Icons.Rounded.Terminal),
    RIDES("Rides", Icons.Rounded.History),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@Composable
fun TripperAppScaffold(
    viewModel: TripperMainViewModel,
    widthSizeClass: WindowWidthSizeClass,
    onRequestRuntimePermissions: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    var currentTab by rememberSaveable { mutableStateOf(TripperTab.COCKPIT) }
    val useRail = widthSizeClass != WindowWidthSizeClass.Compact

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val bondState by viewModel.bondState.collectAsStateWithLifecycle()
    val isBridgeRunning by viewModel.isBridgeRunning.collectAsStateWithLifecycle()
    val navigationState by viewModel.navigationState.collectAsStateWithLifecycle()
    val activeAlert by viewModel.activeAlert.collectAsStateWithLifecycle()
    val isNightPod by viewModel.isNightPod.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()
    val otaState by viewModel.otaState.collectAsStateWithLifecycle()
    val networkCalls by viewModel.networkCalls.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val scannedDevices by viewModel.scannedDevices.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val discoveredServices by viewModel.discoveredServices.collectAsStateWithLifecycle()
    val packetLogs by viewModel.packetLogs.collectAsStateWithLifecycle()
    val unknownIcons by viewModel.unknownIcons.collectAsStateWithLifecycle()
    val rides by viewModel.rides.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!useRail) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    TripperTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    TripperTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                when (currentTab) {
                    TripperTab.COCKPIT -> CockpitScreen(
                        settings = settings,
                        connectionState = connectionState,
                        isBridgeRunning = isBridgeRunning,
                        navigationState = navigationState,
                        activeAlert = activeAlert,
                        isNightPod = isNightPod,
                        permissionStatus = permissionStatus,
                        otaState = otaState,
                        onRequestRuntimePermissions = onRequestRuntimePermissions,
                        onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                        onToggleBridge = viewModel::toggleBridge,
                        onTogglePodThemeQuick = viewModel::togglePodThemeQuick,
                        onInstallOta = viewModel::installOtaUpdate,
                        onRenamePod = viewModel::renamePod,
                        onForgetPod = viewModel::forgetPod,
                        onOpenDiagnostics = { currentTab = TripperTab.SNIFFER }
                    )
                    TripperTab.SNIFFER -> DiagnosticsScreen(
                        connectionState = connectionState,
                        bondState = bondState,
                        bondedMac = settings.bondedMac,
                        scannedDevices = scannedDevices,
                        isScanning = isScanning,
                        discoveredServices = discoveredServices,
                        packetLogs = packetLogs,
                        unknownIcons = unknownIcons,
                        onStartScan = viewModel::startScan,
                        onStopScan = viewModel::stopScan,
                        onConnectPod = viewModel::selectAndConnectPod,
                        onDisconnectPod = viewModel::disconnectPod,
                        onRequestBond = viewModel::requestBond,
                        onForgetPod = viewModel::forgetPod,
                        onSendRawHex = viewModel::sendRawHex,
                        onSendPreset = viewModel::sendProbePreset,
                        onClearLogs = viewModel::clearPacketLogs
                    )
                    TripperTab.RIDES -> RidesScreen(
                        rides = rides,
                        onDeleteRide = viewModel::deleteRide,
                        onClearRides = viewModel::clearRides,
                        onExportCsv = viewModel::shareRidesCsv
                    )
                    TripperTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        permissionStatus = permissionStatus,
                        otaState = otaState,
                        networkCalls = networkCalls,
                        installedApps = installedApps,
                        onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onSetAutoConnect = viewModel::setAutoConnect,
                        onSetPodThemeMode = viewModel::setPodThemeMode,
                        onSetThrottle = viewModel::setThrottleEnabled,
                        onSetLowBatteryAlert = viewModel::setLowBatteryAlert,
                        onSetCallAlert = viewModel::setCallAlert,
                        onSetNotifMirror = viewModel::setNotifMirror,
                        onRefreshInstalledApps = viewModel::loadInstalledApps,
                        onToggleAllowedPackage = viewModel::toggleAllowedPackage,
                        onClearAllowedPackages = viewModel::clearAllowedPackages,
                        onSetChecksumMode = viewModel::setChecksumMode,
                        onRenamePod = viewModel::renamePod,
                        onSelectSavedPod = viewModel::selectSavedPod,
                        onForgetPod = viewModel::forgetPod,
                        onCheckOtaUpdate = viewModel::checkForOtaUpdate,
                        onClearNetworkCalls = viewModel::clearNetworkCalls
                    )
                }
            }
        }
    }
}
