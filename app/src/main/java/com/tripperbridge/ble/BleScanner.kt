package com.tripperbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.tripperbridge.permissions.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScannedPodDevice(
    val mac: String,
    val name: String,
    val rssi: Int,
    val lastSeenMs: Long
)

class BleScanner(private val context: Context) {

    companion object {
        private const val SCAN_TIMEOUT_MS = 15_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val _devices = MutableStateFlow<List<ScannedPodDevice>>(emptyList())
    val devices: StateFlow<List<ScannedPodDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var activeCallback: ScanCallback? = null
    private var scanTimeoutJob: Job? = null

    @SuppressLint("MissingPermission")
    fun startScan(filterByTripperPrefix: Boolean = true) {
        if (!PermissionHelper.hasBlePermissions(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return

        stopScan()
        _devices.value = emptyList()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val deviceName = runCatching { result.device.name }.getOrNull()
                    ?: result.scanRecord?.deviceName
                    ?: "Unknown BLE"
                if (filterByTripperPrefix && !deviceName.startsWith(TripperProtocolSpec.DEVICE_NAME_PREFIX, ignoreCase = true)) {
                    return
                }
                val entry = ScannedPodDevice(
                    mac = result.device.address,
                    name = deviceName,
                    rssi = result.rssi,
                    lastSeenMs = System.currentTimeMillis()
                )
                _devices.update { current ->
                    val filtered = current.filterNot { it.mac == entry.mac }
                    (filtered + entry).sortedByDescending { it.rssi }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                _isScanning.value = false
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val filters = if (filterByTripperPrefix) {
            emptyList<ScanFilter>() // Filter in callback so prefix matches reliably across Samsung BLE stacks
        } else {
            emptyList()
        }

        activeCallback = callback
        _isScanning.value = true
        runCatching {
            scanner.startScan(filters, settings, callback)
        }.onSuccess {
            scanTimeoutJob?.cancel()
            scanTimeoutJob = scope.launch {
                delay(SCAN_TIMEOUT_MS)
                stopScan()
            }
        }.onFailure {
            _isScanning.value = false
            activeCallback = null
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        val cb = activeCallback ?: return
        activeCallback = null
        _isScanning.value = false
        if (!PermissionHelper.hasBlePermissions(context)) return
        runCatching {
            bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(cb)
        }
    }
}
