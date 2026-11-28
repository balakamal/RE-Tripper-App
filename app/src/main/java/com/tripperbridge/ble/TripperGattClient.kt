package com.tripperbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import com.tripperbridge.permissions.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _discoveredServices = MutableStateFlow<List<DiscoveredServiceInfo>>(emptyList())
    val discoveredServices: StateFlow<List<DiscoveredServiceInfo>> = _discoveredServices.asStateFlow()

    private val _packetLogs = MutableSharedFlow<PacketLogEntry>(replay = 100, extraBufferCapacity = 256)
    val packetLogs: SharedFlow<PacketLogEntry> = _packetLogs.asSharedFlow()

    private var gatt: BluetoothGatt? = null
    private var currentMac: String? = null
    private var currentName: String = TripperProtocolSpec.DEVICE_NAME_PREFIX
    private var currentMtu: Int = 23
    private var currentRssi: Int? = null
    private var userRequestedDisconnect = false

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val mac = gatt.device.address
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                userRequestedDisconnect = false
                _connectionState.value = BleConnectionState.DiscoveringServices(mac, currentName)
                emitSysLog("Connected to $mac (status=$status), requesting MTU ${TripperProtocolSpec.DEFAULT_MTU}")
                if (PermissionHelper.hasBlePermissions(context)) {
                    runCatching { gatt.requestMtu(TripperProtocolSpec.DEFAULT_MTU) }
                    runCatching { gatt.discoverServices() }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                writeQueue.reset()
                _discoveredServices.value = emptyList()
                if (userRequestedDisconnect) {
                    emitSysLog("Disconnected from $mac by user")
                    _connectionState.value = BleConnectionState.Disconnected
                } else {
                    emitSysLog("Link lost ($mac, status=$status); waiting for autoConnect")
                    _connectionState.value = BleConnectionState.Reconnecting(mac, currentName, "GATT status $status")
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                currentMtu = mtu
                emitSysLog("MTU negotiated: $mtu bytes")
                val state = _connectionState.value
                if (state is BleConnectionState.Connected) {
                    _connectionState.value = state.copy(mtu = mtu)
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

            if (PermissionHelper.hasBlePermissions(context)) {
                runCatching { gatt.readRemoteRssi() }
                scope.launch { enablePodNotifications(gatt) }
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
            writeQueue.onOperationComplete(status)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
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

        disconnectInternal(keepAutoReconnect = false)
        userRequestedDisconnect = false
        currentMac = mac
        currentName = name
        _connectionState.value = BleConnectionState.Connecting(mac, name)

        val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull()
        if (device == null) {
            _connectionState.value = BleConnectionState.Error("Invalid MAC address: $mac")
            return
        }

        emitSysLog("Connecting to $name ($mac) autoConnect=$autoConnect")
        gatt = device.connectGatt(context, autoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        userRequestedDisconnect = true
        disconnectInternal(keepAutoReconnect = false)
        _connectionState.value = BleConnectionState.Disconnected
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(keepAutoReconnect: Boolean) {
        writeQueue.reset()
        val existing = gatt
        gatt = null
        if (existing != null && PermissionHelper.hasBlePermissions(context)) {
            runCatching { existing.disconnect() }
            if (!keepAutoReconnect) {
                runCatching { existing.close() }
            }
        }
        _discoveredServices.value = emptyList()
    }

    @SuppressLint("MissingPermission")
    suspend fun writePayload(
        payload: ByteArray,
        characteristicUuid: UUID = TripperProtocolSpec.NAV_WRITE_CHAR_UUID,
        note: String = ""
    ): Boolean {
        val activeGatt = gatt ?: return false
        if (!PermissionHelper.hasBlePermissions(context)) return false
        val char = findCharacteristic(activeGatt, characteristicUuid) ?: run {
            emitSysLog("Write skipped: characteristic $characteristicUuid not found")
            return false
        }

        val writeType = if ((char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val ok = writeQueue.enqueue {
            activeGatt.writeCharacteristic(char, payload, writeType) == BluetoothStatusCodes.SUCCESS
        }
        _packetLogs.tryEmit(
            PacketLogEntry(
                direction = PacketLogEntry.Direction.TX,
                characteristicUuid = characteristicUuid,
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
        val notifyChar = findCharacteristic(activeGatt, TripperProtocolSpec.POD_NOTIFY_CHAR_UUID)
            ?: activeGatt.services.flatMap { it.characteristics }.firstOrNull {
                (it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                    (it.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            }
            ?: return

        activeGatt.setCharacteristicNotification(notifyChar, true)
        val cccd = notifyChar.getDescriptor(TripperProtocolSpec.CCCD_UUID) ?: return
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

    private fun findCharacteristic(activeGatt: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? =
        activeGatt.services.asSequence()
            .flatMap { it.characteristics.asSequence() }
            .firstOrNull { it.uuid == uuid }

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
