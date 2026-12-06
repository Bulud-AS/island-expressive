package jp.bulud.island

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

internal object AccessibilityControl {
    internal const val PREF_SUSPENDED_FOR_PAYPAY = "a11y_suspended_for_paypay"
    private const val PREF_SUSPENDED_AT_WALL_MS = "a11y_suspended_at_wall_ms"

    private fun component(context: Context) = ComponentName(context, IslandAccessibilityService::class.java)

    fun canToggle(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun isEnabled(context: Context): Boolean {
        val ours = component(context)
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == ours } == true
    }

    fun isSuspendedForPayPay(context: Context): Boolean =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(PREF_SUSPENDED_FOR_PAYPAY, false)

    fun suspendedAtWallMs(context: Context): Long =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getLong(PREF_SUSPENDED_AT_WALL_MS, 0L)

    fun resumeAfterPayPay(context: Context) {
        if (isEnabled(context) || (canToggle(context) && setEnabled(context, true))) {
            setSuspendedForPayPay(context, false)
        }
    }

    fun setSuspendedForPayPay(context: Context, suspended: Boolean, wallMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences("island", Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_SUSPENDED_FOR_PAYPAY, suspended)
            .apply {
                if (suspended) putLong(PREF_SUSPENDED_AT_WALL_MS, wallMs)
                else remove(PREF_SUSPENDED_AT_WALL_MS)
            }
            .apply()
    }

    /** Stops accessibility immediately on PayPay foreground without requiring ADB. */
    fun suspendForPayPay(service: IslandAccessibilityService) {
        setSuspendedForPayPay(service, true)
        if (canToggle(service)) {
            setEnabled(service, false)
        }
        service.disableSelf()
    }

    fun setEnabled(context: Context, enable: Boolean): Boolean {
        val ours = component(context)
        if (!canToggle(context)) {
            if (!enable) {
                IslandAccessibilityService.current?.disableSelf()
                return true
            }
            return false
        }
        return runCatching {
            val currentList = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
                .filter { ComponentName.unflattenFromString(it) != ours }
                .toMutableList()
            if (enable) currentList.add(ours.flattenToString())
            val saved = Settings.Secure.putString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, currentList.joinToString(":"),
            )
            saved && (!enable || Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1))
        }.getOrDefault(false)
    }

    fun openSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, component(context))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/** Overlay + foreground package changes only. Never reads window content or event text. */
class IslandAccessibilityService : AccessibilityService() {
    companion object { var current: IslandAccessibilityService? = null; private set }

    override fun onServiceConnected() {
        current = this
        AccessibilityControl.setSuspendedForPayPay(this, false)
        LocalAdb.autoConnect(this)
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            notificationTimeout = 0
            flags = 0
        }
        IslandService.current?.onTopOverlayConnectionChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        // Our overlay can emit window events too; MainActivity reports its own foreground in onResume.
        if (app == packageName) return
        val keyboard = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        if (app == keyboard || app == "com.android.systemui") return
        val at = event.eventTime.takeIf { it > 0 } ?: android.os.SystemClock.uptimeMillis()
        if (DisplayPolicy.paymentForeground(app)) {
            IslandBus.foreground(app, at)
            AccessibilityControl.suspendForPayPay(this)
            return
        }
        // Pane/menu/PiP updates do not mean the application became the full-screen foreground.
        if (event.contentChangeTypes != 0 || !event.isFullScreen) return
        IslandBus.foreground(app, at)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (current === this) {
            current = null
            IslandService.current?.onTopOverlayConnectionChanged()
        }
        super.onDestroy()
    }
}
