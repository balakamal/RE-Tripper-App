package com.tripperbridge.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tripperbridge.BuildConfig
import com.tripperbridge.TripperApplication
import com.tripperbridge.ble.BleConnectionState
import com.tripperbridge.ble.ChecksumMode
import com.tripperbridge.ble.DiscoveredServiceInfo
import com.tripperbridge.ble.PacketLogEntry
import com.tripperbridge.ble.ScannedPodDevice
import com.tripperbridge.ble.TripperProtocolSpec
import com.tripperbridge.data.apps.InstalledAppInfo
import com.tripperbridge.data.apps.InstalledAppsProvider
import com.tripperbridge.data.db.RideEntity
import com.tripperbridge.data.preferences.PodThemeMode
import com.tripperbridge.data.preferences.TripperSettings
import com.tripperbridge.nav.DistanceUnit
import com.tripperbridge.nav.ManeuverType
import com.tripperbridge.nav.NavigationState
import com.tripperbridge.nav.NavigationStateHolder
import com.tripperbridge.nav.PodAlertOverlay
import com.tripperbridge.nav.UnknownIconSnapshot
import com.tripperbridge.ota.NetworkCallEntry
import com.tripperbridge.ota.NetworkCallMonitor
import com.tripperbridge.ota.OtaCheckState
import com.tripperbridge.ota.OtaUpdateInfo
import com.tripperbridge.permissions.PermissionHelper
import com.tripperbridge.permissions.PermissionStatus
import com.tripperbridge.protocol.TripperProtocolEncoder
import com.tripperbridge.service.TripperBridgeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class TripperMainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as TripperApplication).container

    val settings: StateFlow<TripperSettings> = container.preferences.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TripperSettings()
    )

    val connectionState: StateFlow<BleConnectionState> = container.gattClient.connectionState
    val bondState: StateFlow<Int> = container.gattClient.bondState
    val isBridgeRunning: StateFlow<Boolean> = TripperBridgeService.isRunning
    val navigationState: StateFlow<NavigationState> = NavigationStateHolder.navigationState
    val activeAlert: StateFlow<PodAlertOverlay?> = NavigationStateHolder.activeAlert
    val unknownIcons: StateFlow<List<UnknownIconSnapshot>> = NavigationStateHolder.unknownIconSnapshots
    val isNightPod: StateFlow<Boolean> = container.themeController.isNightPod

    val scannedDevices: StateFlow<List<ScannedPodDevice>> = container.bleScanner.devices
    val isScanning: StateFlow<Boolean> = container.bleScanner.isScanning
    val discoveredServices: StateFlow<List<DiscoveredServiceInfo>> = container.gattClient.discoveredServices

    val rides: StateFlow<List<RideEntity>> = container.rideLogger.rides.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    private val _packetLogs = MutableStateFlow<List<PacketLogEntry>>(emptyList())
    val packetLogs: StateFlow<List<PacketLogEntry>> = _packetLogs.asStateFlow()

    private val _permissionStatus = MutableStateFlow(PermissionHelper.getStatus(application))
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    private val _otaState = MutableStateFlow(
        if (container.updateChecker.isSupported) OtaCheckState.Idle else OtaCheckState.Disabled
    )
    val otaState: StateFlow<OtaCheckState> = _otaState.asStateFlow()
    val networkCalls: StateFlow<List<NetworkCallEntry>> = NetworkCallMonitor.calls

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    init {
        viewModelScope.launch {
            container.gattClient.packetLogs.collect { entry ->
                _packetLogs.value = (listOf(entry) + _packetLogs.value).take(200)
            }
        }
        if (container.updateChecker.isSupported) {
            checkForOtaUpdate()
        }
    }

    fun refreshPermissions() {
        _permissionStatus.value = PermissionHelper.getStatus(getApplication())
    }

    fun toggleBridge() {
        val ctx = getApplication<Application>()
        if (isBridgeRunning.value) {
            TripperBridgeService.stopBridge(ctx)
        } else {
            val s = settings.value
            TripperBridgeService.startBridge(ctx, s.bondedMac, s.bondedName)
        }
    }

    fun startScan(filterTripperOnly: Boolean) {
        container.bleScanner.startScan(filterTripperOnly)
    }

    fun stopScan() {
        container.bleScanner.stopScan()
    }

    fun selectAndConnectPod(mac: String, advertisedName: String) {
        container.bleScanner.stopScan()
        viewModelScope.launch {
            container.preferences.saveBondedDevice(mac, advertisedName)
            val existingNick = settings.value.savedPods.firstOrNull { it.mac == mac }?.displayName
            TripperBridgeService.startBridge(getApplication(), mac, existingNick ?: advertisedName)
        }
    }

    fun renamePod(mac: String, nickname: String) {
        viewModelScope.launch {
            container.preferences.renamePod(mac, nickname)
        }
    }

    fun selectSavedPod(mac: String) {
        viewModelScope.launch {
            container.preferences.selectActivePod(mac)
            val pod = settings.value.savedPods.firstOrNull { it.mac == mac } ?: return@launch
            if (isBridgeRunning.value) {
                TripperBridgeService.startBridge(getApplication(), pod.mac, pod.displayName)
            }
        }
    }

    fun disconnectPod() {
        container.gattClient.disconnect()
        if (isBridgeRunning.value) {
            TripperBridgeService.stopBridge(getApplication())
        }
    }

    fun requestBond() {
        container.gattClient.requestBond()
    }

    fun forgetPod(mac: String) {
        viewModelScope.launch {
            val wasActive = settings.value.bondedMac == mac
            container.preferences.forgetPod(mac)
            if (wasActive) {
                container.gattClient.disconnect()
                if (isBridgeRunning.value) {
                    TripperBridgeService.stopBridge(getApplication())
                }
            }
        }
    }

    fun clearBondedPod() {
        viewModelScope.launch {
            container.preferences.clearBondedDevice()
            container.gattClient.disconnect()
            TripperBridgeService.stopBridge(getApplication())
        }
    }

    fun sendRawHex(hex: String, targetCharUuid: UUID = TripperProtocolSpec.NAV_WRITE_CHAR_UUID): Boolean {
        val bytes = TripperProtocolEncoder.parseHexString(hex) ?: return false
        viewModelScope.launch {
            container.gattClient.writePayload(bytes, targetCharUuid, note = "Manual Hex TX")
        }
        return true
    }

    fun sendProbePreset(preset: String, targetCharUuid: UUID = TripperProtocolSpec.NAV_WRITE_CHAR_UUID) {
        val mode = settings.value.checksumMode
        val bytes = when (preset) {
            "handshake" -> TripperProtocolEncoder.encodeHandshake(checksumMode = mode)
            "left" -> TripperProtocolEncoder.encodeNavigation(
                NavigationState(
                    isNavigating = true,
                    maneuver = ManeuverType.LEFT,
                    distanceValueTenths = 1000,
                    distanceUnit = DistanceUnit.METERS,
                    instructionText = "Test Turn Left",
                    etaMinutes = 8
                ),
                sequence = 1,
                checksumMode = mode
            )
            "call" -> TripperProtocolEncoder.encodeAlert(
                PodAlertOverlay.IncomingCall("Aarav Sharma"),
                sequence = 2,
                checksumMode = mode
            )
            "notif" -> TripperProtocolEncoder.encodeAlert(
                PodAlertOverlay.PhoneNotification("com.whatsapp", "WhatsApp", "Fuel stop?"),
                sequence = 3,
                checksumMode = mode
            )
            "night" -> TripperProtocolEncoder.encodeTheme(isNight = true, checksumMode = mode)
            else -> TripperProtocolEncoder.encodeClear(sequence = 4, checksumMode = mode)
        }
        viewModelScope.launch {
            container.gattClient.writePayload(bytes, targetCharUuid, note = "Probe: $preset")
        }
    }

    fun clearPacketLogs() {
        _packetLogs.value = emptyList()
    }

    fun togglePodThemeQuick() {
        viewModelScope.launch {
            val next = if (isNightPod.value) PodThemeMode.ALWAYS_DAY else PodThemeMode.ALWAYS_NIGHT
            container.preferences.setPodThemeMode(next)
        }
    }

    fun setPodThemeMode(mode: PodThemeMode) {
        viewModelScope.launch { container.preferences.setPodThemeMode(mode) }
    }

    fun setAutoConnect(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setAutoConnect(enabled) }
    }

    fun setThrottleEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setThrottleEnabled(enabled) }
    }

    fun setLowBatteryAlert(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setLowBatteryAlert(enabled) }
    }

    fun setCallAlert(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setCallAlert(enabled) }
    }

    fun setNotifMirror(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setNotifMirror(enabled) }
    }

    fun setAllowedPackages(rawCsv: String) {
        val parsed = rawCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        viewModelScope.launch { container.preferences.setAllowedPackages(parsed) }
    }

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = InstalledAppsProvider.loadInstalledApps(
                context = getApplication(),
                currentlyAllowed = settings.value.allowedNotifPackages
            )
            _installedApps.value = loaded
        }
    }

    fun toggleAllowedPackage(packageName: String) {
        viewModelScope.launch { container.preferences.toggleAllowedPackage(packageName) }
    }

    fun clearAllowedPackages() {
        viewModelScope.launch { container.preferences.setAllowedPackages(emptySet()) }
    }

    fun setChecksumMode(mode: ChecksumMode) {
        viewModelScope.launch { container.preferences.setChecksumMode(mode) }
    }

    fun deleteRide(id: Long) {
        viewModelScope.launch { container.rideLogger.deleteRide(id) }
    }

    fun clearRides() {
        viewModelScope.launch { container.rideLogger.clearAll() }
    }

    fun shareRidesCsv() {
        val ctx = getApplication<Application>()
        val csv = container.rideLogger.buildCsvExport(rides.value)
        val exportDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, "tripperbridge-rides.csv").apply { writeText(csv) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(shareIntent, "Export Ride Log CSV").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun checkForOtaUpdate() {
        if (!container.updateChecker.isSupported) return
        viewModelScope.launch {
            _otaState.value = OtaCheckState.Checking
            _otaState.value = container.updateChecker.checkForUpdate(BuildConfig.VERSION_CODE)
        }
    }

    fun clearNetworkCalls() {
        NetworkCallMonitor.clear()
    }

    fun installOtaUpdate(info: OtaUpdateInfo) {
        container.updateChecker.openReleaseInBrowser(getApplication(), info).onFailure { err ->
            _otaState.value = OtaCheckState.Error(err.message ?: "Unable to open browser")
        }
    }
}
