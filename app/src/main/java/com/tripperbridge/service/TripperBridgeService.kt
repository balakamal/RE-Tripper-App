package com.tripperbridge.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.tripperbridge.MainActivity
import com.tripperbridge.R
import com.tripperbridge.TripperApplication
import com.tripperbridge.alerts.PodAlertMonitor
import com.tripperbridge.ble.BleConnectionState
import com.tripperbridge.ble.TripperProtocolSpec
import com.tripperbridge.data.preferences.TripperSettings
import com.tripperbridge.nav.NavigationStateHolder
import com.tripperbridge.nav.NotificationTickerFormatter
import com.tripperbridge.permissions.PermissionHelper
import com.tripperbridge.protocol.PacketThrottler
import com.tripperbridge.protocol.TripperProtocolEncoder
import com.tripperbridge.tile.TripperTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class TripperBridgeService : Service() {

    companion object {
        const val ACTION_START = "com.tripperbridge.action.START"
        const val ACTION_STOP = "com.tripperbridge.action.STOP"
        const val EXTRA_MAC = "extra_mac"
        const val EXTRA_NAME = "extra_name"

        private const val CHANNEL_ID = "tripper_bridge_ble"
        private const val NOTIFICATION_ID = 3501

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startBridge(context: Context, mac: String? = null, name: String? = null) {
            val intent = Intent(context, TripperBridgeService::class.java).apply {
                action = ACTION_START
                if (mac != null) putExtra(EXTRA_MAC, mac)
                if (name != null) putExtra(EXTRA_NAME, name)
            }
            context.startForegroundService(intent)
        }

        fun stopBridge(context: Context) {
            val intent = Intent(context, TripperBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val throttler = PacketThrottler()
    private lateinit var alertMonitor: PodAlertMonitor
    private var seq = 0
    private var currentSettings = TripperSettings()
    private var wasConnected = false
    private var activeExplicitMac: String? = null
    private var activeExplicitName: String? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        alertMonitor = PodAlertMonitor(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdownBridge()
            return START_NOT_STICKY
        }

        if (!PermissionHelper.hasBlePermissions(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildNotification("Initializing TripperBridge…")
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            initialNotification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )

        if (!_isRunning.value) {
            _isRunning.value = true
            activeExplicitMac = intent?.getStringExtra(EXTRA_MAC)
            activeExplicitName = intent?.getStringExtra(EXTRA_NAME)
            startBridgeLoops()
            requestTileRefresh()
        } else {
            val mac = intent?.getStringExtra(EXTRA_MAC)
            val name = intent?.getStringExtra(EXTRA_NAME)
            if (!mac.isNullOrBlank()) {
                activeExplicitMac = mac
                activeExplicitName = name
                val app = application as TripperApplication
                app.container.gattClient.connect(
                    mac = mac,
                    name = name ?: TripperProtocolSpec.DEVICE_NAME_PREFIX,
                    autoConnect = currentSettings.autoConnect
                )
            }
        }

        return START_STICKY
    }

    private fun startBridgeLoops() {
        val container = (application as TripperApplication).container
        alertMonitor.start()

        // Settings & target pod connection observer
        scope.launch {
            container.preferences.settings.collectLatest { settings ->
                currentSettings = settings
                alertMonitor.enabled = settings.lowBatteryAlertEnabled
                container.themeController.start(settings.podThemeMode)

                val targetMac = activeExplicitMac ?: settings.bondedMac
                val targetName = activeExplicitName ?: settings.bondedName ?: TripperProtocolSpec.DEVICE_NAME_PREFIX
                if (!targetMac.isNullOrBlank() &&
                    container.gattClient.connectionState.value is BleConnectionState.Disconnected
                ) {
                    container.gattClient.connect(targetMac, targetName, settings.autoConnect)
                }
            }
        }

        // Connection state -> Notification, Handshake, RideLogger, Quick Settings Tile
        scope.launch {
            container.gattClient.connectionState.collectLatest { state ->
                val text = when (state) {
                    is BleConnectionState.Connected -> "Connected to ${state.name} (${state.mac})"
                    is BleConnectionState.Connecting -> "Connecting to ${state.name}…"
                    is BleConnectionState.DiscoveringServices -> "Discovering GATT services…"
                    is BleConnectionState.Reconnecting -> "Reconnecting to ${state.name}…"
                    is BleConnectionState.Error -> "BLE issue: ${state.message}"
                    BleConnectionState.Disconnected -> "Waiting for Tripper Pod"
                }
                updateNotification(text)
                requestTileRefresh()

                if (state is BleConnectionState.Connected && !wasConnected) {
                    wasConnected = true
                    throttler.reset()
                    container.rideLogger.onPodConnected(state.mac, state.name, state.rssi)
                } else if (state !is BleConnectionState.Connected && state !is BleConnectionState.DiscoveringServices && wasConnected) {
                    wasConnected = false
                    container.rideLogger.onPodDisconnected()
                }
            }
        }

        // Theme switching observer (Day/Night pod dial)
        scope.launch {
            container.themeController.isNightPod.collectLatest { isNight ->
                if (container.gattClient.connectionState.value is BleConnectionState.Connected &&
                    NavigationStateHolder.navigationState.value.isNavigating
                ) {
                    val frame = TripperProtocolEncoder.encodeTheme(isNight, currentSettings.checksumMode)
                    container.gattClient.writePayload(
                        payload = frame,
                        characteristicUuid = TripperProtocolSpec.NAV_WRITE_CHAR_UUID,
                        note = if (isNight) "Pod Theme: Night" else "Pod Theme: Day"
                    )
                }
            }
        }

        val tickerStep = MutableStateFlow(0)

        // Periodic overlay expiry check & 1 Hz BLE ticker window step
        scope.launch {
            var lastAlertCreatedAt = Long.MIN_VALUE
            while (true) {
                delay(1_000L)
                NavigationStateHolder.clearExpiredAlert()
                val active = NavigationStateHolder.activeAlert.value
                if (active == null) {
                    lastAlertCreatedAt = Long.MIN_VALUE
                    tickerStep.value = 0
                } else if (active.createdAtMs != lastAlertCreatedAt) {
                    lastAlertCreatedAt = active.createdAtMs
                    tickerStep.value = 0
                } else {
                    tickerStep.value = tickerStep.value + 1
                }
            }
        }

        // Navigation + 1 Hz Sliding Ticker -> Throttler -> BLE GATT Write Queue
        scope.launch {
            var wasShowingIdleAlert = false
            var lastIdleAlertWindow: String? = null
            var wasNavigating = false
            combine(
                NavigationStateHolder.navigationState,
                NavigationStateHolder.activeAlert,
                container.gattClient.connectionState,
                tickerStep
            ) { nav, alert, conn, step ->
                listOf(nav, alert, conn, step)
            }.collectLatest { values ->
                val nav = values[0] as com.tripperbridge.nav.NavigationState
                val alert = values[1] as com.tripperbridge.nav.PodAlertOverlay?
                val conn = values[2] as BleConnectionState
                val step = values[3] as Int
                if (conn !is BleConnectionState.Connected) return@collectLatest

                // Only use CMD_ALERT (0x04) when navigation is idle; during active navigation
                // alerts slide inside CMD_NAV_MANEUVER's 24-byte text ticker without breaking turns.
                if (alert != null && !nav.isNavigating) {
                    val window = NotificationTickerFormatter.formatTickerText(
                        alert = alert,
                        maxLength = NotificationTickerFormatter.IDLE_ALERT_TEXT_LIMIT,
                        stepIndex = step
                    )
                    if (!wasShowingIdleAlert || window != lastIdleAlertWindow) {
                        wasShowingIdleAlert = true
                        lastIdleAlertWindow = window
                        val frame = TripperProtocolEncoder.encodeAlert(
                            alert = alert,
                            sequence = ++seq,
                            checksumMode = currentSettings.checksumMode,
                            overrideBody = window
                        )
                        container.gattClient.writePayload(frame, note = "Alert: $window")
                    }
                    return@collectLatest
                }

                if (wasShowingIdleAlert) {
                    wasShowingIdleAlert = false
                    lastIdleAlertWindow = null
                    throttler.reset()
                }

                val effectiveNav = NotificationTickerFormatter.applyToNavigation(nav, alert, step)
                // Do not send unsolicited Clear Pod frames on initial idle connect;
                // only transmit when actively navigating or when transitioning out of navigation.
                if (!effectiveNav.isNavigating && !wasNavigating) {
                    return@collectLatest
                }
                wasNavigating = effectiveNav.isNavigating

                val shouldSend = if (currentSettings.throttleEnabled) {
                    throttler.shouldSend(effectiveNav)
                } else {
                    true
                }

                if (shouldSend) {
                    val frame = TripperProtocolEncoder.encodeNavigation(
                        state = effectiveNav,
                        sequence = ++seq,
                        checksumMode = currentSettings.checksumMode
                    )
                    val note = when {
                        effectiveNav.isNavigating && alert != null ->
                            "${effectiveNav.maneuver.label} ${effectiveNav.distanceText} | ${effectiveNav.instructionText}"
                        effectiveNav.isNavigating ->
                            "${effectiveNav.maneuver.label} ${effectiveNav.distanceText}"
                        else -> "Clear Pod"
                    }
                    val ok = container.gattClient.writePayload(
                        payload = frame,
                        note = note
                    )
                    if (ok && effectiveNav.isNavigating) {
                        container.rideLogger.onManeuverTransmitted(conn.rssi)
                    }
                }
            }
        }
    }

    private fun shutdownBridge() {
        val container = (application as TripperApplication).container
        scope.launch {
            if (wasConnected) {
                wasConnected = false
                container.rideLogger.onPodDisconnected()
            }
            container.gattClient.disconnect()
            container.themeController.stop()
            alertMonitor.stop()
            _isRunning.value = false
            requestTileRefresh()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        runCatching { alertMonitor.stop() }
        _isRunning.value = false
        requestTileRefresh()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "TripperBridge BLE Link",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Maintains background BLE turn-by-turn streaming to Royal Enfield Tripper Pod"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, TripperBridgeService::class.java).apply { action = ACTION_STOP }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_notification)
            .setContentTitle("TripperBridge Active")
            .setContentText(statusText)
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .addAction(0, "Stop", pendingStop)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun requestTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, TripperTileService::class.java)
            )
        }
    }
}
