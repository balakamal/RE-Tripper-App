package com.tripperbridge.nav

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.createBitmap
import com.tripperbridge.data.preferences.TripperPreferences
import com.tripperbridge.data.preferences.TripperSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MapNotificationListener : NotificationListenerService() {

    companion object {
        const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var preferences: TripperPreferences
    @Volatile
    private var settings = TripperSettings()

    override fun onCreate() {
        super.onCreate()
        preferences = TripperPreferences(applicationContext)
        scope.launch {
            preferences.settings.collectLatest { settings = it }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        when {
            sbn.packageName == GOOGLE_MAPS_PACKAGE -> handleGoogleMapsNotification(notification)
            notification.category == Notification.CATEGORY_CALL && settings.callAlertEnabled -> {
                handleCallNotification(notification)
            }
            settings.notifMirrorEnabled && sbn.packageName in settings.allowedNotifPackages -> {
                handleAllowlistedNotification(sbn.packageName, notification)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        when {
            sbn.packageName == GOOGLE_MAPS_PACKAGE &&
                (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 -> {
                NavigationStateHolder.clearNavigation()
            }
            notification.category == Notification.CATEGORY_CALL -> {
                NavigationStateHolder.clearCallAlert()
            }
        }
    }

    private fun handleGoogleMapsNotification(notification: Notification) {
        val isOngoingNav = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            notification.category == Notification.CATEGORY_NAVIGATION
        if (!isOngoingNav) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()

        val parsedDistance = DistanceParser.parseDistance(title.ifEmpty { bigText })
        val etaSource = subText.ifEmpty { bigText }
        val etaMinutes = DistanceParser.parseEtaMinutes(etaSource)

        val instruction = text.ifEmpty { title }
        val iconBitmap = extractLargeIconBitmap(notification)
        val classification = if (iconBitmap != null) {
            TurnIconClassifier.classifyBitmap(iconBitmap, instruction).also {
                iconBitmap.recycle()
            }
        } else {
            val hint = TurnIconClassifier.parseInstructionHint(instruction) ?: ManeuverType.UNKNOWN
            ClassificationResult(hint, if (hint != ManeuverType.UNKNOWN) 0.7f else 0f, "")
        }

        NavigationStateHolder.updateNavigation(
            NavigationState(
                isNavigating = true,
                maneuver = classification.maneuver,
                distanceText = parsedDistance.raw,
                distanceValueTenths = parsedDistance.valueTenths,
                distanceUnit = parsedDistance.unit,
                instructionText = instruction,
                etaText = etaSource,
                etaMinutes = etaMinutes,
                classifierConfidence = classification.confidence,
                iconHashHex = classification.dHashHex,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun handleCallNotification(notification: Notification) {
        val extras = notification.extras ?: return
        val callerName = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if (callerName.isNotBlank()) {
            NavigationStateHolder.postAlert(
                PodAlertOverlay.IncomingCall(
                    callerName = callerName,
                    isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
                )
            )
        }
    }

    private fun handleAllowlistedNotification(packageName: String, notification: Notification) {
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && body.isBlank()) return

        NavigationStateHolder.postAlert(
            PodAlertOverlay.PhoneNotification(
                packageName = packageName,
                senderOrTitle = title,
                snippet = body
            )
        )
    }

    private fun extractLargeIconBitmap(notification: Notification): Bitmap? {
        val icon: Icon? = notification.getLargeIcon()
        if (icon != null) {
            val drawable = runCatching { icon.loadDrawable(applicationContext) }.getOrNull()
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                return drawable.bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            if (drawable != null) {
                val w = drawable.intrinsicWidth.coerceIn(32, 128)
                val h = drawable.intrinsicHeight.coerceIn(32, 128)
                val bmp = createBitmap(w, h)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, w, h)
                drawable.draw(canvas)
                return bmp
            }
        }
        return null
    }
}
