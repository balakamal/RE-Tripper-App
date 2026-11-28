package com.tripperbridge.nav

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.createBitmap
import com.tripperbridge.data.apps.InstalledAppsProvider
import com.tripperbridge.data.preferences.TripperPreferences
import com.tripperbridge.data.preferences.TripperSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

enum class NotificationDecision {
    IGNORE,
    GOOGLE_MAPS_NAV,
    INCOMING_CALL,
    ALLOWED_APP_MESSAGE
}

object NotificationFilterPolicy {
    private val IGNORED_CATEGORIES = setOf(
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_TRANSPORT
    )

    fun classify(
        selfPackageName: String,
        sbnPackageName: String,
        flags: Int,
        category: String?,
        hasProgressBar: Boolean,
        isNativeDialer: Boolean,
        settings: TripperSettings
    ): NotificationDecision {
        if (sbnPackageName == selfPackageName) return NotificationDecision.IGNORE
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return NotificationDecision.IGNORE
        if (sbnPackageName == MapNotificationListener.GOOGLE_MAPS_PACKAGE) {
            return NotificationDecision.GOOGLE_MAPS_NAV
        }

        if (category == Notification.CATEGORY_CALL) {
            val allowedCall = settings.callAlertEnabled &&
                (isNativeDialer || sbnPackageName in settings.allowedNotifPackages)
            return if (allowedCall) NotificationDecision.INCOMING_CALL else NotificationDecision.IGNORE
        }

        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return NotificationDecision.IGNORE
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return NotificationDecision.IGNORE
        if (hasProgressBar || category in IGNORED_CATEGORIES) return NotificationDecision.IGNORE

        return if (settings.notifMirrorEnabled && sbnPackageName in settings.allowedNotifPackages) {
            NotificationDecision.ALLOWED_APP_MESSAGE
        } else {
            NotificationDecision.IGNORE
        }
    }
}

class MapNotificationListener : NotificationListenerService() {

    companion object {
        const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
        private const val ALERT_DEDUP_WINDOW_MS = 3_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var preferences: TripperPreferences
    private val appLabelCache = ConcurrentHashMap<String, String>()

    @Volatile
    private var settings = TripperSettings()

    @Volatile
    private var lastAlertSignature: String = ""

    @Volatile
    private var lastAlertPostedAtMs: Long = 0L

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
        val extras = notification.extras
        val hasProgress = extras != null && extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0
        val isNativeDialer = notification.category == Notification.CATEGORY_CALL &&
            InstalledAppsProvider.isNativeDialerPackage(applicationContext, sbn.packageName)

        when (
            NotificationFilterPolicy.classify(
                selfPackageName = packageName,
                sbnPackageName = sbn.packageName,
                flags = notification.flags,
                category = notification.category,
                hasProgressBar = hasProgress,
                isNativeDialer = isNativeDialer,
                settings = settings
            )
        ) {
            NotificationDecision.GOOGLE_MAPS_NAV -> handleGoogleMapsNotification(notification)
            NotificationDecision.INCOMING_CALL -> handleCallNotification(sbn.packageName, notification)
            NotificationDecision.ALLOWED_APP_MESSAGE -> handleAllowlistedNotification(sbn.packageName, notification)
            NotificationDecision.IGNORE -> Unit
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
                NavigationStateHolder.clearCallAlert(sbn.packageName)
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
        val subCharSeq = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
        val bigCharSeq = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
        val subText = subCharSeq?.toString()?.trim().orEmpty()
        val bigText = bigCharSeq?.toString()?.trim().orEmpty()

        val parsedDistance = DistanceParser.parseDistance(title.ifEmpty { bigText })
        val etaSource = subText.ifEmpty { bigText }
        val etaMinutes = DistanceParser.parseEtaMinutes(etaSource)
        val remainingDistanceText = DistanceParser.parseRemainingDistance(etaSource)
        val trafficResult = TrafficStatusParser.parseFromNotification(
            subText = subCharSeq,
            bigText = bigCharSeq,
            notificationColor = notification.color
        )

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
                remainingDistanceText = remainingDistanceText,
                etaText = etaSource,
                etaMinutes = etaMinutes,
                trafficLevel = trafficResult.level,
                trafficDebugHint = trafficResult.debugHint,
                classifierConfidence = classification.confidence,
                iconHashHex = classification.dHashHex,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun handleCallNotification(pkg: String, notification: Notification) {
        val extras = notification.extras ?: return
        val callerName = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if (callerName.isNotBlank()) {
            NavigationStateHolder.postAlert(
                PodAlertOverlay.IncomingCall(
                    callerName = callerName,
                    packageName = pkg,
                    isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
                )
            )
        }
    }

    private fun handleAllowlistedNotification(pkg: String, notification: Notification) {
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && body.isBlank()) return

        val now = System.currentTimeMillis()
        val signature = "$pkg|$title|$body"
        if (signature == lastAlertSignature && now - lastAlertPostedAtMs < ALERT_DEDUP_WINDOW_MS) {
            return
        }
        lastAlertSignature = signature
        lastAlertPostedAtMs = now

        val appLabel = appLabelCache.getOrPut(pkg) {
            InstalledAppsProvider.resolveAppLabel(applicationContext, pkg)
        }

        NavigationStateHolder.postAlert(
            PodAlertOverlay.PhoneNotification(
                packageName = pkg,
                senderOrTitle = title,
                snippet = body,
                appLabel = appLabel,
                expiresAtMs = now + 5_000L,
                createdAtMs = now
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
