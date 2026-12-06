package jp.bulud.island

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings

internal data class ForegroundEvent(val packageName: String, val timestampMs: Long)

internal data class ForegroundResult(val packageName: String, val wallTimeMs: Long, val uptimeMs: Long)

internal object ForegroundEventSelector {
    fun latestAfter(
        events: List<ForegroundEvent>,
        afterMs: Long,
        ignoredPackages: Set<String> = emptySet(),
    ): ForegroundEvent? {
        var latest: ForegroundEvent? = null
        for (event in events) {
            if (event.packageName.isBlank() || event.packageName in ignoredPackages) continue
            if (event.timestampMs > afterMs && (latest == null || event.timestampMs > latest.timestampMs)) {
                latest = event
            }
        }
        return latest
    }

    fun exitFromPayment(
        events: List<ForegroundEvent>,
        suspendedAtMs: Long,
        paymentPackage: String = DisplayPolicy.PAYPAY,
        ignoredPackages: Set<String> = emptySet(),
    ): ForegroundEvent? {
        var gate = suspendedAtMs
        for (event in events) {
            if (event.packageName == paymentPackage && event.timestampMs > gate) {
                gate = event.timestampMs
            }
        }
        var latest: ForegroundEvent? = null
        for (event in events) {
            val pkg = event.packageName
            if (pkg.isBlank() || pkg == paymentPackage || pkg in ignoredPackages) continue
            if (event.timestampMs > gate && (latest == null || event.timestampMs > latest.timestampMs)) {
                latest = event
            }
        }
        return latest
    }
}

/**
 * ADB-free foreground tracking via Android Usage Access (`PACKAGE_USAGE_STATS`).
 * Used to detect when the user leaves PayPay (or switches apps when Accessibility is off).
 */
internal object ForegroundMonitor {
    private var lastScannedWallMs = 0L

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettings(context: Context) {
        val specific = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(specific) }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun isScreenInteractive(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun ignoredPackages(context: Context): Set<String> {
        val ime = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
            ?.takeIf { it.isNotBlank() }
        return if (ime != null) setOf("com.android.systemui", ime) else setOf("com.android.systemui")
    }

    private fun queryResumedEvents(context: Context, startMs: Long, endMs: Long): List<ForegroundEvent> {
        if (endMs <= startMs) return emptyList()
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val usageEvents = runCatching { usm.queryEvents(startMs, endMs) }.getOrNull() ?: return emptyList()
        val event = UsageEvents.Event()
        val list = ArrayList<ForegroundEvent>()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            @Suppress("DEPRECATION")
            val resumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (resumed && !event.packageName.isNullOrBlank()) {
                list += ForegroundEvent(event.packageName, event.timeStamp)
            }
        }
        return list
    }

    private fun toResult(event: ForegroundEvent, nowWallMs: Long): ForegroundResult {
        val ageMs = (nowWallMs - event.timestampMs).coerceAtLeast(0L)
        val uptimeMs = (SystemClock.uptimeMillis() - ageMs).coerceAtLeast(0L)
        return ForegroundResult(event.packageName, event.timestampMs, uptimeMs)
    }

    fun detectExitFromPayPay(context: Context, suspendedAtWallMs: Long): ForegroundResult? {
        if (!hasUsageAccess(context) || !isScreenInteractive(context)) return null
        val nowWallMs = System.currentTimeMillis()
        val startMs = maxOf(suspendedAtWallMs - 2000L, nowWallMs - 60_000L)
        val events = queryResumedEvents(context, startMs, nowWallMs)
        val exit = ForegroundEventSelector.exitFromPayment(
            events = events,
            suspendedAtMs = suspendedAtWallMs,
            ignoredPackages = ignoredPackages(context),
        ) ?: return null
        lastScannedWallMs = maxOf(lastScannedWallMs, exit.timestampMs)
        return toResult(exit, nowWallMs)
    }

    fun pollForeground(context: Context): ForegroundResult? {
        if (!hasUsageAccess(context) || !isScreenInteractive(context)) return null
        val nowWallMs = System.currentTimeMillis()
        val startMs = if (lastScannedWallMs > 0L) maxOf(lastScannedWallMs - 1000L, nowWallMs - 10_000L) else nowWallMs - 5000L
        val events = queryResumedEvents(context, startMs, nowWallMs)
        val latest = ForegroundEventSelector.latestAfter(
            events = events,
            afterMs = lastScannedWallMs,
            ignoredPackages = ignoredPackages(context),
        ) ?: return null
        lastScannedWallMs = latest.timestampMs
        return toResult(latest, nowWallMs)
    }
}
