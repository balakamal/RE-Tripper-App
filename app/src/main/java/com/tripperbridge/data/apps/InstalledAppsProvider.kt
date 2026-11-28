package com.tripperbridge.data.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.telecom.TelecomManager
import com.tripperbridge.nav.MapNotificationListener

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val shortTag: String
)

object InstalledAppsProvider {

    private val NATIVE_DIALER_PACKAGES = setOf(
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.server.telecom",
        "com.android.phone"
    )

    private val KNOWN_TAGS = mapOf(
        "com.whatsapp" to "WA",
        "com.whatsapp.w4b" to "WAB",
        "com.google.android.apps.messaging" to "MSG",
        "com.samsung.android.messaging" to "MSG",
        "org.telegram.messenger" to "TG",
        "org.telegram.messenger.web" to "TG",
        "org.thoughtcrime.securesms" to "SIG",
        "com.google.android.gm" to "MAIL",
        "com.microsoft.office.outlook" to "MAIL",
        "com.microsoft.teams" to "TEAM",
        "com.Slack" to "SLK",
        "com.discord" to "DSC",
        "com.instagram.android" to "IG",
        "com.ubercab" to "UBER",
        "com.olacabs.customer" to "OLA",
        "in.swiggy.android" to "SWIG",
        "com.application.zomato" to "ZOM"
    )

    fun isNativeDialerPackage(context: Context, packageName: String): Boolean {
        if (packageName in NATIVE_DIALER_PACKAGES) return true
        val defaultDialer = runCatching {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        }.getOrNull()
        return !defaultDialer.isNullOrBlank() && defaultDialer == packageName
    }

    fun resolveAppLabel(context: Context, packageName: String): String {
        val pm = context.packageManager
        val fromPm = runCatching {
            val info = pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            pm.getApplicationLabel(info).toString().trim()
        }.getOrNull()
        if (!fromPm.isNullOrBlank()) return fromPm
        return packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    fun resolveShortTag(packageName: String, appLabel: String = ""): String {
        KNOWN_TAGS[packageName]?.let { return it }
        val cleaned = appLabel
            .ifBlank { packageName.substringAfterLast('.') }
            .replace(Regex("[^A-Za-z0-9 ]"), "")
            .trim()
        if (cleaned.isEmpty()) return "APP"
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.size >= 2) {
            words.take(4).joinToString("") { it.first().uppercase() }
        } else {
            words.first().take(4).uppercase()
        }
    }

    fun loadInstalledApps(context: Context, currentlyAllowed: Set<String>): List<InstalledAppInfo> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        }.getOrDefault(emptyList())

        val byPkg = linkedMapOf<String, InstalledAppInfo>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || pkg == MapNotificationListener.GOOGLE_MAPS_PACKAGE) continue
            if (byPkg.containsKey(pkg)) continue
            val label = runCatching { info.loadLabel(pm).toString().trim() }
                .getOrNull()
                ?.ifBlank { null }
                ?: resolveAppLabel(context, pkg)
            byPkg[pkg] = InstalledAppInfo(
                packageName = pkg,
                appName = label,
                shortTag = resolveShortTag(pkg, label)
            )
        }

        // Preserve any already-saved packages that may not have a launcher activity
        for (pkg in currentlyAllowed) {
            if (pkg.isBlank() || pkg == context.packageName || pkg == MapNotificationListener.GOOGLE_MAPS_PACKAGE) continue
            if (!byPkg.containsKey(pkg)) {
                val label = resolveAppLabel(context, pkg)
                byPkg[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    appName = label,
                    shortTag = resolveShortTag(pkg, label)
                )
            }
        }

        return byPkg.values.sortedBy { it.appName.lowercase() }
    }

    fun loadAppIconDrawable(context: Context, packageName: String): Drawable? =
        runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
}
