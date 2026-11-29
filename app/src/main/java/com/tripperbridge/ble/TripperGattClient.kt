package com.tripperbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.tripperbridge.permissions.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

sealed interface BleConnectionState {
    data object Disconnected : BleConnectionState
    data class Connecting(val mac: String, val name: String) : BleConnectionState
    data class DiscoveringServices(val mac: String, val name: String) : BleConnectionState
    data class Connected(val mac: String, val name: String, val rssi: Int?, val mtu: Int) : BleConnectionState
    data class Reconnecting(val mac: String, val name: String, val reason: String) : BleConnectionState
    data class Error(val message: String) : BleConnectionState
}

data class DiscoveredCharacteristicInfo(
    val uuid: UUID,
    val properties: Int,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canWriteNoResponse: Boolean,
    val canNotify: Boolean,
    val canIndicate: Boolean
)

data class DiscoveredServiceInfo(
    val uuid: UUID,
    val characteristics: List<DiscoveredCharacteristicInfo>
)

data class PacketLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val direction: Direction,
    val characteristicUuid: UUID?,
    val payload: ByteArray,
    val note: String = ""
) {
    enum class Direction { TX, RX, SYS }

    val hexString: String
        get() = payload.joinToString(" ") { "%02X".format(it) }
}

class TripperGattClient(
    private val context: Context,
    private val writeQueue: GattWriteQueue = GattWriteQueue()
) {
    companion object {
        private const val DIRECT_CONNECT_TIMEOUT_MS = 12_000L
        private const val MTU_TIMEOUT_MS = 2_000L
        private const val RECONNECT_DELAY_MS = 2_500L
        private const val GATT_CLOSE_SETTLE_MS = 300L
        private const val MAX_DIRECT_RETRIES = 2
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _bondState = MutableStateFlow(BluetoothDevice.BOND_NONE)
    val bondState: StateFlow<Int> = _bondState.asStateFlow()

    private val _discoveredServices = MutableStateFlow<List<DiscoveredServiceInfo>>(emptyList())
    val discoveredServices: StateFlow<List<DiscoveredServiceInfo>> = _discoveredServices.asStateFlow()

    private val _packetLogs = MutableSharedFlow<PacketLogEntry>(replay = 100, extraBufferCapacity = 256)
    val packetLogs: SharedFlow<PacketLogEntry> = _packetLogs.asSharedFlow()

    private var gatt: BluetoothGatt? = null
    private var gattServer: BluetoothGattServer? = null
    private var gattServerReady = false
    private var currentMac: String? = null
    private var currentName: String = TripperProtocolSpec.DEVICE_NAME_PREFIX
    private var currentMtu: Int = 23
    private var currentRssi: Int? = null
    private var wantAutoConnect: Boolean = true
    private var userRequestedDisconnect = false
    private var hasConnectedOnce = false
    private var directRetryCount = 0

    private var connectTimeoutJob: Job? = null
    private var mtuFallbackJob: Job? = null
    private var reconnectJob: Job? = null
    private val discoveryStarted = AtomicBoolean(false)
    private var bondReceiverRegistered = false
    private var bondAttemptedForCurrentConnection = false

    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_PAIRING_REQUEST -> {
                    val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        ?: return
                    if (device.address != currentMac) return
                    val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
                    val variantName = pairingVariantName(variant)
                    val key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, -1)
                    emitSysLog("PAIRING_REQUEST for ${device.address}: variant=$variantName($variant)" +
                        if (key >= 0) " key=$key" else "")
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        ?: return
                    if (device.address != currentMac) return

                    val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                    _bondState.value = bondState
                    val prevState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                    val reason = intent.getIntExtra("android.bluetooth.device.extra.REASON", -1)
                    val reasonText = if (reason >= 0) " reason=${unbondReasonName(reason)}($reason)" else ""
                    emitSysLog("PAIRING bondState ${bondStateName(prevState)}($prevState) -> ${bondStateName(bondState)}($bondState)$reasonText")

                    when (bondState) {
                        BluetoothDevice.BOND_BONDING -> {
                            connectTimeoutJob?.cancel()
                            emitSysLog("PAIRING in progress — enter 6-digit PIN shown on Tripper Pod")
                        }
                        BluetoothDevice.BOND_BONDED -> {
                            val activeGatt = gatt
                            if (activeGatt != null && _connectionState.value is BleConnectionState.Connected && PermissionHelper.hasBlePermissions(context)) {
                                scope.launch {
                                    enablePodNotifications(activeGatt)
                                }
                            } else if (!userRequestedDisconnect && currentMac != null && gatt == null) {
                                scope.launch {
                                    delay(GATT_CLOSE_SETTLE_MS)
                                    if (!userRequestedDisconnect && currentMac == device.address) {
                                        connectInternal(device.address, currentName, useAutoConnect = false)
                                    }
                                }
                            }
                        }
                        BluetoothDevice.BOND_NONE -> {
                            if (prevState == BluetoothDevice.BOND_BONDING && !userRequestedDisconnect) {
                                if (gatt == null) {
                                    emitSysLog("PAIRING failed/rejected ($reasonText); attempting direct GATT connect without bond")
                                    scope.launch {
                                        delay(GATT_CLOSE_SETTLE_MS)
                                        if (!userRequestedDisconnect && currentMac == device.address && gatt == null) {
                                            connectInternal(device.address, currentName, useAutoConnect = false)
                                        }
                                    }
                                } else {
                                    emitSysLog("PAIRING failed/rejected ($reasonText); keeping active GATT link open")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            gattServerReady = (status == BluetoothGatt.GATT_SUCCESS)
            emitSysLog("Local Wireless UART GATT server ready (status=$status, svc=${service.uuid})")
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (device.address == currentMac) {
                emitSysLog("GATT server link ${device.address}: status=$status state=$newState")
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            val bytes = value?.copyOf() ?: byteArrayOf()
            _packetLogs.tryEmit(
                PacketLogEntry(
                    direction = PacketLogEntry.Direction.RX,
                    characteristicUuid = characteristic.uuid,
                    payload = bytes,
                    note = "Pod RX (${device.address})"
                )
            )
            if (responseNeeded && PermissionHelper.hasBlePermissions(context)) {
                runCatching {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, bytes)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) {
            if (PermissionHelper.hasBlePermissions(context)) {
                runCatching {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                }
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== this@TripperGattClient.gatt) {
                closeGattSilently(gatt)
                return
            }
            val mac = gatt.device.address
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectTimeoutJob?.cancel()
                reconnectJob?.cancel()
                directRetryCount = 0
                hasConnectedOnce = true
                userRequestedDisconnect = false
                discoveryStarted.set(false)
                currentMtu = 23

                _connectionState.value = BleConnectionState.DiscoveringServices(mac, currentName)
                _bondState.value = gatt.device.bondState
                emitSysLog("Connected to $mac (status=$status), bondState=${gatt.device.bondState}")

                if (!PermissionHelper.hasBlePermissions(context)) {
                    _connectionState.value = BleConnectionState.Error("Missing Bluetooth permissions")
                    return
                }

                // Android BLE allows only ONE async GATT operation at a time:
                // request MTU first, then discoverServices() inside onMtuChanged (with fallback timer).
                val mtuRequested = runCatching {
                    gatt.requestMtu(TripperProtocolSpec.DEFAULT_MTU)
                }.getOrDefault(false)

                if (mtuRequested) {
                    mtuFallbackJob?.cancel()
                    mtuFallbackJob = scope.launch {
                        delay(MTU_TIMEOUT_MS)
                        if (discoveryStarted.compareAndSet(false, true)) {
                            emitSysLog("MTU callback timed out; starting service discovery")
                            runCatching { gatt.discoverServices() }
                        }
                    }
                } else if (discoveryStarted.compareAndSet(false, true)) {
                    emitSysLog("MTU request rejected; starting service discovery directly")
                    runCatching { gatt.discoverServices() }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                connectTimeoutJob?.cancel()
                mtuFallbackJob?.cancel()
                writeQueue.reset()
                _discoveredServices.value = emptyList()

                if (userRequestedDisconnect) {
                    emitSysLog("Disconnected from $mac by user")
                    _connectionState.value = BleConnectionState.Disconnected
                    return
                }

                // Close dead GATT handle (especially required on status=133 / 8 / 19 / 22)
                closeGattSilently(gatt)
                if (this@TripperGattClient.gatt === gatt) {
                    this@TripperGattClient.gatt = null
                }

                if (wantAutoConnect && directRetryCount < MAX_DIRECT_RETRIES) {
                    directRetryCount++
                    emitSysLog("Link lost ($mac, status=$status); retrying direct connect ($directRetryCount/$MAX_DIRECT_RETRIES)")
                    _connectionState.value = BleConnectionState.Reconnecting(mac, currentName, "GATT status $status")
                    scheduleReconnect(mac, currentName, useAutoConnect = false)
                } else if (wantAutoConnect && hasConnectedOnce) {
                    val isBonded = runCatching {
                        bluetoothManager?.adapter?.getRemoteDevice(mac)?.bondState == BluetoothDevice.BOND_BONDED
                    }.getOrDefault(false)
                    emitSysLog("Link lost ($mac, status=$status); reconnecting (autoConnect=$isBonded)")
                    _connectionState.value = BleConnectionState.Reconnecting(mac, currentName, "Waiting for pod (status $status)")
                    scheduleReconnect(mac, currentName, useAutoConnect = isBonded)
                } else if (wantAutoConnect) {
                    emitSysLog("Connection failed ($mac, status=$status); cycle ignition & retry")
                    _connectionState.value = BleConnectionState.Error("Pod link dropped (status $status) — cycle ignition & retry")
                } else {
                    emitSysLog("Disconnected ($mac, status=$status)")
                    _connectionState.value = BleConnectionState.Error("BLE link failed (GATT status $status)")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mtuFallbackJob?.cancel()
            if (status == BluetoothGatt.GATT_SUCCESS) {
                currentMtu = mtu
                emitSysLog("MTU negotiated: $mtu bytes")
                val state = _connectionState.value
                if (state is BleConnectionState.Connected) {
                    _connectionState.value = state.copy(mtu = mtu)
                }
            } else {
                emitSysLog("MTU negotiation failed (status=$status), continuing with MTU=$currentMtu")
            }

            if (PermissionHelper.hasBlePermissions(context) && discoveryStarted.compareAndSet(false, true)) {
                val started = runCatching { gatt.discoverServices() }.getOrDefault(false)
                if (!started) {
                    emitSysLog("discoverServices() returned false")
                    _connectionState.value = BleConnectionState.Error("Unable to start GATT service discovery")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val mac = gatt.device.address
            if (status != BluetoothGatt.GATT_SUCCESS) {
                emitSysLog("Service discovery failed (status=$status)")
                _connectionState.value = BleConnectionState.Error("Service discovery failed: $status")
                return
            }

            val services = gatt.services.map { service ->
                DiscoveredServiceInfo(
                    uuid = service.uuid,
                    characteristics = service.characteristics.map { ch ->
                        val props = ch.properties
                        DiscoveredCharacteristicInfo(
                            uuid = ch.uuid,
                            properties = props,
                            canRead = (props and BluetoothGattCharacteristic.PROPERTY_READ) != 0,
                            canWrite = (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0,
                            canWriteNoResponse = (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0,
                            canNotify = (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0,
                            canIndicate = (props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        )
                    }
                )
            }
            _discoveredServices.value = services
            _connectionState.value = BleConnectionState.Connected(mac, currentName, currentRssi, currentMtu)
            emitSysLog("Discovered ${services.size} GATT services on $mac")
            services.forEach { svc ->
                emitSysLog("  SVC ${svc.uuid}")
                svc.characteristics.forEach { ch ->
                    val props = buildList {
                        if (ch.canRead) add("R")
                        if (ch.canWrite) add("W")
                        if (ch.canWriteNoResponse) add("W_NR")
                        if (ch.canNotify) add("N")
                        if (ch.canIndicate) add("I")
                    }.joinToString("/")
                    emitSysLog("    CHAR ${ch.uuid} [$props]")
                }
            }

            if (PermissionHelper.hasBlePermissions(context)) {
                runCatching { gatt.readRemoteRssi() }
                scope.launch { enablePodNotifications(gatt) }
                if (gatt.device.bondState == BluetoothDevice.BOND_NONE && !bondAttemptedForCurrentConnection) {
                    bondAttemptedForCurrentConnection = true
                    val initiated = runCatching { gatt.device.createBond() }.getOrDefault(false)
                    emitSysLog("Device unbonded (BOND_NONE); createBond() initiated=$initiated")
                }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                currentRssi = rssi
                val state = _connectionState.value
                if (state is BleConnectionState.Connected) {
                    _connectionState.value = state.copy(rssi = rssi)
                }
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                emitSysLog("onCharacteristicWrite error status=$status on ${characteristic.uuid}")
            }
            writeQueue.onOperationComplete(status)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                emitSysLog("onDescriptorWrite error status=$status on ${descriptor.characteristic.uuid}")
            }
            writeQueue.onOperationComplete(status)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            _packetLogs.tryEmit(
                PacketLogEntry(
                    direction = PacketLogEntry.Direction.RX,
                    characteristicUuid = characteristic.uuid,
                    payload = value.copyOf(),
                    note = "Notify"
                )
            )
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            _packetLogs.tryEmit(
                PacketLogEntry(
                    direction = PacketLogEntry.Direction.RX,
                    characteristicUuid = characteristic.uuid,
                    payload = value.copyOf(),
                    note = "Read (status=$status)"
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(mac: String, name: String, autoConnect: Boolean = true) {
        if (!PermissionHelper.hasBlePermissions(context)) {
            _connectionState.value = BleConnectionState.Error("Missing Bluetooth permissions")
            return
        }
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = BleConnectionState.Error("Bluetooth adapter is disabled")
            return
        }

        ensureBondReceiverRegistered()
        ensureWirelessUartGattServer()
        wantAutoConnect = autoConnect
        directRetryCount = 0
        hasConnectedOnce = false
        userRequestedDisconnect = false
        bondAttemptedForCurrentConnection = false
        reconnectJob?.cancel()

        currentMac = mac
        currentName = name

        val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull()
        if (device == null) {
            _connectionState.value = BleConnectionState.Error("Invalid MAC address: $mac")
            return
        }

        // Always start with direct connect (autoConnect=false) so an explicit Connect / Start Bridge
        // connects immediately instead of hanging in passive scan ("Linking").
        scope.launch {
            connectInternal(mac, name, useAutoConnect = false)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectInternal(mac: String, name: String, useAutoConnect: Boolean) {
        val adapter = bluetoothManager?.adapter ?: return
        val hadExistingGatt = gatt != null
        disconnectInternal()
        currentMac = mac
        currentName = name
        discoveryStarted.set(false)
        _connectionState.value = BleConnectionState.Connecting(mac, name)

        val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull()
        if (device == null) {
            _connectionState.value = BleConnectionState.Error("Invalid MAC address: $mac")
            return
        }

        if (hadExistingGatt) {
            runCatching { Thread.sleep(GATT_CLOSE_SETTLE_MS) }
        }

        emitSysLog("Connecting to $name ($mac) autoConnect=$useAutoConnect bondState=${device.bondState}")
        _bondState.value = device.bondState
        val newGatt = device.connectGatt(context, useAutoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (newGatt == null) {
            _connectionState.value = BleConnectionState.Error("connectGatt returned null")
            return
        }
        gatt = newGatt

        connectTimeoutJob?.cancel()
        if (!useAutoConnect) {
            connectTimeoutJob = scope.launch {
                delay(DIRECT_CONNECT_TIMEOUT_MS)
                val state = _connectionState.value
                if (state is BleConnectionState.Connecting && !userRequestedDisconnect) {
                    emitSysLog("Direct connect timed out after ${DIRECT_CONNECT_TIMEOUT_MS / 1000}s for $mac")
                    closeGattSilently(newGatt)
                    if (gatt === newGatt) gatt = null
                    if (wantAutoConnect) {
                        val isBonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                        _connectionState.value = BleConnectionState.Reconnecting(mac, name, "Pod not responding")
                        scheduleReconnect(mac, name, useAutoConnect = isBonded)
                    } else {
                        _connectionState.value = BleConnectionState.Error("Connection timed out — ensure ignition is ON")
                    }
                }
            }
        }
    }

    private fun scheduleReconnect(mac: String, name: String, useAutoConnect: Boolean) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(RECONNECT_DELAY_MS)
            if (!userRequestedDisconnect && currentMac == mac) {
                connectInternal(mac, name, useAutoConnect)
            }
        }
    }

    fun disconnect() {
        userRequestedDisconnect = true
        bondAttemptedForCurrentConnection = false
        connectTimeoutJob?.cancel()
        mtuFallbackJob?.cancel()
        reconnectJob?.cancel()
        disconnectInternal()
        _bondState.value = BluetoothDevice.BOND_NONE
        _connectionState.value = BleConnectionState.Disconnected
    }

    @SuppressLint("MissingPermission")
    fun requestBond(): Boolean {
        if (!PermissionHelper.hasBlePermissions(context)) {
            emitSysLog("Bond skipped: missing BLE permissions")
            return false
        }
        val device = gatt?.device ?: currentMac?.let { mac ->
            runCatching { bluetoothManager?.adapter?.getRemoteDevice(mac) }.getOrNull()
        }
        if (device == null) {
            emitSysLog("Bond skipped: no target pod selected")
            return false
        }
        _bondState.value = device.bondState
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            emitSysLog("Pod ${device.address} is already bonded")
            return true
        }
        if (device.bondState == BluetoothDevice.BOND_BONDING) {
            emitSysLog("Pairing already in progress for ${device.address}")
            return true
        }
        val initiated = runCatching { device.createBond() }.getOrDefault(false)
        emitSysLog("Manual createBond() initiated=$initiated for ${device.address}")
        return initiated
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal() {
        connectTimeoutJob?.cancel()
        mtuFallbackJob?.cancel()
        writeQueue.reset()
        val existing = gatt
        gatt = null
        if (existing != null) {
            closeGattSilently(existing)
        }
        _discoveredServices.value = emptyList()
    }

    @SuppressLint("MissingPermission")
    private fun closeGattSilently(target: BluetoothGatt) {
        if (PermissionHelper.hasBlePermissions(context)) {
            runCatching { target.disconnect() }
            runCatching { target.close() }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun writePayload(
        payload: ByteArray,
        characteristicUuid: UUID = TripperProtocolSpec.NAV_WRITE_CHAR_UUID,
        note: String = ""
    ): Boolean {
        val activeGatt = gatt
        if (activeGatt == null) {
            emitSysLog("Write skipped ($note): pod not connected")
            return false
        }
        if (!PermissionHelper.hasBlePermissions(context)) {
            emitSysLog("Write skipped ($note): missing BLE permissions")
            return false
        }
        if (_connectionState.value !is BleConnectionState.Connected) {
            emitSysLog("Write skipped ($note): GATT not ready (${_connectionState.value::class.simpleName})")
            return false
        }

        val char = findCharacteristic(activeGatt, characteristicUuid)
            ?: findFirstWritableCharacteristic(activeGatt)?.also { fallback ->
                emitSysLog("Char $characteristicUuid not on pod; using ${fallback.uuid}")
            }
            ?: run {
                emitSysLog("Write skipped ($note): no writable GATT characteristic found")
                return false
            }

        val writeType = if ((char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        var writeStatusCode = -1
        val ok = writeQueue.enqueue {
            writeStatusCode = activeGatt.writeCharacteristic(char, payload, writeType)
            if (writeStatusCode != BluetoothStatusCodes.SUCCESS) {
                emitSysLog("writeCharacteristic failed (code=$writeStatusCode) on ${char.uuid}")
            }
            writeStatusCode == BluetoothStatusCodes.SUCCESS
        }
        _packetLogs.tryEmit(
            PacketLogEntry(
                direction = PacketLogEntry.Direction.TX,
                characteristicUuid = char.uuid,
                payload = payload.copyOf(),
                note = if (ok) note else "FAILED $note"
            )
        )
        return ok
    }

    @SuppressLint("MissingPermission")
    fun refreshRssi() {
        val activeGatt = gatt ?: return
        if (PermissionHelper.hasBlePermissions(context)) {
            runCatching { activeGatt.readRemoteRssi() }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun enablePodNotifications(activeGatt: BluetoothGatt) {
        val serviceChangedUuid = UUID.fromString("00002a05-0000-1000-8000-00805f9b34fb")
        val notifyChars = activeGatt.services.flatMap { it.characteristics }.filter {
            it.uuid != serviceChangedUuid &&
                ((it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                    (it.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)
        }
        if (notifyChars.isEmpty()) {
            emitSysLog("No custom notify/indicate characteristics on pod (using local Wireless UART GATT server for RX)")
            return
        }

        // Prioritize POD_NOTIFY_CHAR_UUID first, then enable any remaining notify/indicate chars
        val ordered = notifyChars.sortedByDescending { it.uuid == TripperProtocolSpec.POD_NOTIFY_CHAR_UUID }
        for (notifyChar in ordered) {
            activeGatt.setCharacteristicNotification(notifyChar, true)
            val cccd = notifyChar.getDescriptor(TripperProtocolSpec.CCCD_UUID) ?: continue
            val value = if ((notifyChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            }
            val enabled = writeQueue.enqueue {
                activeGatt.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            }
            emitSysLog("CCCD notify ${if (enabled) "enabled" else "failed"} on ${notifyChar.uuid}")
        }
    }

    private fun findCharacteristic(activeGatt: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? =
        activeGatt.services.asSequence()
            .flatMap { it.characteristics.asSequence() }
            .firstOrNull { it.uuid == uuid }

    private fun findFirstWritableCharacteristic(activeGatt: BluetoothGatt): BluetoothGattCharacteristic? =
        activeGatt.services.asSequence()
            .flatMap { it.characteristics.asSequence() }
            .firstOrNull {
                (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            }

    @SuppressLint("MissingPermission")
    private fun ensureWirelessUartGattServer() {
        if (gattServer != null && gattServerReady) return
        if (!PermissionHelper.hasBlePermissions(context)) return
        val manager = bluetoothManager ?: return
        runCatching {
            val server = gattServer ?: manager.openGattServer(context, gattServerCallback) ?: return
            gattServer = server
            if (server.getService(TripperProtocolSpec.TRIPPER_SERVICE_UUID) == null) {
                val service = BluetoothGattService(
                    TripperProtocolSpec.TRIPPER_SERVICE_UUID,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY
                )
                val uartChar = BluetoothGattCharacteristic(
                    TripperProtocolSpec.NAV_WRITE_CHAR_UUID,
                    BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                    BluetoothGattCharacteristic.PERMISSION_WRITE
                )
                service.addCharacteristic(uartChar)
                server.addService(service)
            } else {
                gattServerReady = true
            }
        }.onFailure { err ->
            emitSysLog("Failed to start local Wireless UART GATT server: ${err.message}")
        }
    }

    private fun ensureBondReceiverRegistered() {
        if (bondReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
        }
        runCatching {
            context.registerReceiver(bondReceiver, filter, Context.RECEIVER_EXPORTED)
            bondReceiverRegistered = true
        }
    }

    private fun bondStateName(state: Int): String = when (state) {
        BluetoothDevice.BOND_NONE -> "BOND_NONE"
        BluetoothDevice.BOND_BONDING -> "BOND_BONDING"
        BluetoothDevice.BOND_BONDED -> "BOND_BONDED"
        else -> "UNKNOWN"
    }

    private fun unbondReasonName(reason: Int): String = when (reason) {
        1 -> "AUTH_FAILED"
        2 -> "AUTH_REJECTED"
        3 -> "AUTH_CANCELED"
        4 -> "REMOTE_DEVICE_DOWN"
        5 -> "DISCOVERY_IN_PROGRESS"
        6 -> "AUTH_TIMEOUT"
        7 -> "REPEATED_ATTEMPTS"
        8 -> "REMOTE_AUTH_CANCELED"
        9 -> "REMOVED"
        else -> "OTHER"
    }

    private fun pairingVariantName(variant: Int): String = when (variant) {
        BluetoothDevice.PAIRING_VARIANT_PIN -> "PIN"
        BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION -> "PASSKEY_CONFIRMATION"
        3 -> "CONSENT"
        4 -> "DISPLAY_PASSKEY"
        5 -> "DISPLAY_PIN"
        else -> "VARIANT_$variant"
    }

    private fun emitSysLog(message: String) {
        _packetLogs.tryEmit(
            PacketLogEntry(
                direction = PacketLogEntry.Direction.SYS,
                characteristicUuid = null,
                payload = byteArrayOf(),
                note = message
            )
        )
    }
}
