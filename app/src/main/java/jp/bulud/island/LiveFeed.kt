package jp.bulud.island

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

enum class LiveKind(val mark: String) {
    Transfer("↓"), Delivery("▣"), Sports("⚑"), Recorder("●"), Weather("☀"),
    Hotspot("◎"), Screen("◉"), Finance("¥"), Torch("ϟ"), Shortcut("↗");
    val key get() = "live_$name"
    val textKey get() = "live_text_$name"
    val supportsText get() = this != Finance && this != Torch && this != Shortcut
}

data class LiveItem(
    val kind: LiveKind,
    val source: String,
    val text: String = "",
    val percent: Int? = null,
    val action: PendingIntent? = null,
    val camera: String? = null,
)

private val rules = listOf(
    LiveKind.Screen to Regex("画面録画|画面収録|スクリーンレコード|screen ?record|录屏|grabando pantalla"),
    LiveKind.Recorder to Regex("録音中|音声録音|voice recorder|recording audio|audio recording|正在录音|grabando audio"),
    LiveKind.Hotspot to Regex("テザリング|アクセス ポイント|hotspot|tethering|个人热点|zona wi-fi"),
    LiveKind.Delivery to Regex("配達中|配送中|お届け予定|配達予定|out for delivery|arriving today|on the way|派送中|en reparto"),
    LiveKind.Sports to Regex("試合速報|試合中|前半終了|後半開始|回表|回裏|live score|half.time|比分|marcador"),
    LiveKind.Weather to Regex("天気|気温|降水確率|weather|forecast|天气|pronóstico|[-+]?\\d+\\s*°[cf]"),
)
private val financial = Regex("銀行|証券|カード利用|お支払い|入出金|決済|株価|口座|bank|payment|transaction|stock price|金融|支付|tarjeta|pago")
private val temperature = Regex("[-+]?\\d{1,3}°[cf]?", RegexOption.IGNORE_CASE)
private val score = Regex("\\b\\d{1,3}\\s*[-–:]\\s*\\d{1,3}\\b")

internal fun LiveKind.displayText(body: String, showText: Boolean): String {
    if (!supportsText) return ""
    val reading = when (this) {
        LiveKind.Weather -> temperature.find(body)?.value
        LiveKind.Sports -> score.find(body)?.value
        else -> null
    }
    return reading ?: if (showText) body.take(120) else ""
}

internal class LiveFeed(private val listener: MusicListener) : SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = listener.getSharedPreferences("island", 0)
    private var enabled = false
    private val entries = linkedMapOf<String, LiveItem>()

    fun start(all: Array<out StatusBarNotification>) {
        prefs.registerOnSharedPreferenceChangeListener(this)
        enabled = LiveKind.values().any { it != LiveKind.Shortcut && it != LiveKind.Torch && prefs.getBoolean(it.key, false) }
        entries.clear()
        if (enabled) all.sortedBy { it.postTime }.forEach { update(it) }
        publish()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == null || key.startsWith("live_")) {
            start(runCatching { listener.activeNotifications.orEmpty() }.getOrDefault(emptyArray()))
        }
    }

    fun stop() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        enabled = false
        entries.clear()
        publish()
    }

    fun post(sbn: StatusBarNotification) {
        if (enabled && update(sbn)) publish()
    }

    private fun update(sbn: StatusBarNotification): Boolean {
        val item = runCatching { parse(sbn) }.getOrNull()
        if (item == entries[sbn.key]) return false
        entries.remove(sbn.key)
        if (item != null) entries[sbn.key] = item
        return true
    }

    fun remove(key: String) {
        if (entries.remove(key) != null) publish()
    }

    private fun publish() {
        val items = entries.values.toList().asReversed().sortedBy { it.kind.ordinal }
        IslandBus.update { it.copy(live = items) }
    }

    private fun parse(sbn: StatusBarNotification): LiveItem? {
        val pkg = sbn.packageName
        val n = sbn.notification
        if (pkg == listener.packageName || pkg in prefs.getStringSet("live_block", emptySet()).orEmpty() ||
            n.isGroupSummaryCompat() || n.visibility == Notification.VISIBILITY_SECRET ||
            n.category in listOf(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL, Notification.CATEGORY_CALL,
                Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_ALARM)) return null
        val extras = n.extras
        val body = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.take(180)?.toString() }.distinct().joinToString(" ")
        val lower = body.lowercase()
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val value = extras.getInt(Notification.EXTRA_PROGRESS)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        if (pkg == WalletPurchase.PACKAGE && n.channelId == WalletPurchase.CHANNEL) return null
        val kind = when {
            pkg == WalletPurchase.PACKAGE || financial.containsMatchIn("$pkg $lower") -> LiveKind.Finance
            else -> rules.firstOrNull { it.second.containsMatchIn(lower) }?.first
                ?: if (indeterminate || (max > 0 && value in 0 until max)) LiveKind.Transfer else return null
        }
        if (!prefs.getBoolean(kind.key, false)) return null
        if (kind in listOf(LiveKind.Screen, LiveKind.Recorder, LiveKind.Hotspot) && !sbn.isOngoing) return null
        val percent = if (kind == LiveKind.Transfer && max > 0 && !indeterminate)
            (value * 100L / max).toInt().coerceIn(0, 100) else null
        val text = kind.displayText(body, prefs.getBoolean(kind.textKey, false))
        return LiveItem(kind, pkg, text, percent, n.contentIntent)
    }

    private fun Notification.isGroupSummaryCompat() = flags and Notification.FLAG_GROUP_SUMMARY != 0
}

internal class LiveTools(private val context: Context) : SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = context.getSharedPreferences("island", 0)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private var callback: CameraManager.TorchCallback? = null
    private val lit = mutableSetOf<String>()
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            val selected = prefs.getStringSet("tools_apps", emptySet()).orEmpty()
            if (pkg !in selected) return
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED) {
                if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                prefs.edit().putStringSet("tools_apps", selected - pkg).apply()
            } else publish()
        }
    }

    fun start() {
        context.registerReceiver(packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        prefs.registerOnSharedPreferenceChangeListener(this)
        refresh()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == null || key.startsWith("tools_") || key == LiveKind.Torch.key) refresh()
    }

    private fun refresh() {
        if (!prefs.getBoolean(LiveKind.Torch.key, false)) unregister()
        else if (callback == null) {
            val watcher = object : CameraManager.TorchCallback() {
                override fun onTorchModeUnavailable(cameraId: String) = onTorchModeChanged(cameraId, false)
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (callback !== this) return
                    if (enabled) lit.add(cameraId) else lit.remove(cameraId)
                    publish()
                }
            }
            runCatching {
                cameras.registerTorchCallback(watcher, Handler(Looper.getMainLooper()))
                callback = watcher
            }
        }
        publish()
    }

    private fun publish() {
        val tools = lit.map { LiveItem(LiveKind.Torch, "", camera = it) } +
            prefs.getStringSet("tools_apps", emptySet()).orEmpty().sorted().mapNotNull {
                context.packageManager.getLaunchIntentForPackage(it) ?: return@mapNotNull null
                LiveItem(LiveKind.Shortcut, it)
            }
        val priority = prefs.getString("tools_order", "").orEmpty().split(",").filter { it.isNotBlank() }
        IslandBus.update { it.copy(tools = tools, priority = priority) }
    }

    private fun unregister() {
        callback?.let { cameras.unregisterTorchCallback(it) }
        callback = null
        lit.clear()
    }

    fun stop() {
        context.unregisterReceiver(packages)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        unregister()
        IslandBus.update { it.copy(tools = emptyList()) }
    }
}
