package jp.bulud.island

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.createBitmap
import java.util.Calendar

enum class NavigationLegType {
    WalkToStation,
    TransitRide,
    TurnByTurn,
}

enum class NavigationTransportMode {
    Car,
    Walk,
    Train,
    Shinkansen,
    Flight,
}

enum class NavigationManeuver {
    TurnLeft,
    TurnRight,
    SlightLeft,
    SlightRight,
    UTurn,
    Straight,
    Walk,
    Transit,
    Destination,
    Generic,
}

data class DrivingDistances(val next: String = "", val destination: String = "")

data class NavigationState(
    val active: Boolean = false,
    val packageName: String = "",
    val appLabel: String = "マップ",
    val legType: NavigationLegType = NavigationLegType.TurnByTurn,
    val transportMode: NavigationTransportMode = NavigationTransportMode.Car,
    val compactPrimary: String = "",   // Always fixed top line: duration or stops (e.g. "21分", "1時間25分", "あと3駅")
    val compactSecondary: String = "", // Always fixed bottom line: distance (e.g. "1.4km", "200m")
    val headline: String = "",         // Expanded hero metric: e.g. "徒歩 21 分", "12 分", "あと 3 駅"
    val secondaryMetric: String = "",  // Expanded fixed companion: e.g. "1.4 km", "200 m · 4.2 km"
    val placeName: String = "",        // Station / road: e.g. "渋谷駅", "左折 · 明治通り"
    val departureTime: String = "",    // e.g. "4:55 発"
    val arrivalTime: String = "",      // e.g. "8:58 着"
    val progress: Float = 0f,          // 0f..1f real live progress
    val hasExplicitProgress: Boolean = false,
    val departureMinutes: Int? = null,
    val arrivalMinutes: Int? = null,
    val remainingMeters: Float? = null,
    val remainingMinutes: Float? = null,
    val remainingStops: Int? = null,
    val initialMinutes: Float? = null,
    val updatedAtMs: Long = 0L,
    val maneuver: NavigationManeuver = NavigationManeuver.Generic,
    val directionIcon: Bitmap? = null,
    val demo: Boolean = false,
    val demoVariant: Int = 0,
    val routeBadge: NavigationRouteBadge? = null,
    val drivingDistances: DrivingDistances = DrivingDistances(),
) {
    val compactText: String
        get() = listOf(compactPrimary, compactSecondary).filter { it.isNotBlank() }.joinToString(" ")

    internal val compactDescription: String
        get() = listOfNotNull(maneuver.directionLabel, routeBadge?.label, compactText, headline)
            .filter { it.isNotBlank() }.distinct().joinToString(" ") + "。タップして詳細を表示"
}

/**
 * Tracks initial leg totals (distance, duration, stops) across notification updates
 * so the progress bar reflects genuine travel progression even when a map app does not
 * publish Android EXTRA_PROGRESS.
 */
internal class NavigationProgressTracker {
    private var sessionKey: String = ""
    private var initialMeters: Float? = null
    private var initialMinutes: Float? = null
    private var initialStops: Int? = null

    fun reset() {
        sessionKey = ""
        initialMeters = null
        initialMinutes = null
        initialStops = null
    }

    fun compute(
        key: String,
        explicitProgress: Float?,
        departureMin: Int?,
        arrivalMin: Int?,
        nowMin: Float,
        remainingMeters: Float?,
        remainingMinutes: Float?,
        remainingStops: Int?,
    ): Pair<Float, Float?> {
        if (key != sessionKey) {
            sessionKey = key
            initialMeters = remainingMeters
            initialMinutes = remainingMinutes
            initialStops = remainingStops
        } else {
            if (remainingMeters != null) {
                val base = initialMeters
                if (base == null || remainingMeters > base * 1.15f) initialMeters = remainingMeters
            }
            if (remainingMinutes != null) {
                val base = initialMinutes
                if (base == null || remainingMinutes > base * 1.15f) initialMinutes = remainingMinutes
            }
            if (remainingStops != null) {
                val base = initialStops
                if (base == null || remainingStops > base) initialStops = remainingStops
            }
        }

        if (explicitProgress != null) {
            return explicitProgress.coerceIn(0f, 1f) to initialMinutes
        }

        if (departureMin != null && arrivalMin != null) {
            val clockProgress = computeClockProgress(departureMin, arrivalMin, nowMin)
            if (clockProgress != null) return clockProgress to initialMinutes
        }

        val initStops = initialStops
        if (remainingStops != null && initStops != null && initStops > 0) {
            val ratio = (1f - remainingStops.toFloat() / initStops.toFloat()).coerceIn(0.05f, 0.98f)
            return ratio to initialMinutes
        }

        val initMeters = initialMeters
        if (remainingMeters != null && initMeters != null && initMeters > 10f) {
            val ratio = (1f - remainingMeters / initMeters).coerceIn(0.04f, 0.98f)
            return ratio to initialMinutes
        }

        val initMin = initialMinutes
        if (remainingMinutes != null && initMin != null && initMin > 0.5f) {
            val ratio = (1f - remainingMinutes / initMin).coerceIn(0.04f, 0.98f)
            return ratio to initMin
        }

        return 0.04f to initialMinutes
    }

    companion object {
        fun computeClockProgress(departureMin: Int, arrivalMin: Int, nowMin: Float): Float? {
            var span = arrivalMin - departureMin
            if (span <= 0) span += 24 * 60
            if (span !in 1..(18 * 60)) return null
            var elapsed = nowMin - departureMin
            if (elapsed < -60f) elapsed += 24f * 60f
            if (elapsed < 0f) return 0f
            return (elapsed / span.toFloat()).coerceIn(0f, 1f)
        }

        fun liveProgress(state: NavigationState, nowMs: Long = System.currentTimeMillis()): Float {
            if (state.demo) {
                val elapsedSec = ((nowMs - state.updatedAtMs).coerceAtLeast(0L) / 1000f)
                val base = state.progress.coerceIn(0.05f, 0.9f)
                return ((base + elapsedSec / 90f) % 1f).coerceIn(0.04f, 0.98f)
            }
            if (state.hasExplicitProgress) return state.progress.coerceIn(0f, 1f)
            val dep = state.departureMinutes
            val arr = state.arrivalMinutes
            if (dep != null && arr != null) {
                val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
                val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60f + cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
                val clock = computeClockProgress(dep, arr, nowMin)
                if (clock != null) return clock
            }
            val initMin = state.initialMinutes
            val remMin = state.remainingMinutes
            if (initMin != null && remMin != null && initMin > 0.5f && state.updatedAtMs > 0L) {
                val elapsedMin = ((nowMs - state.updatedAtMs).coerceAtLeast(0L) / 60_000f).coerceAtMost(remMin)
                val estRem = (remMin - elapsedMin).coerceAtLeast(0f)
                return (1f - estRem / initMin).coerceIn(0.04f, 0.98f)
            }
            return state.progress.coerceIn(0f, 1f)
        }
    }
}

internal object MapSyncPreferences {
    const val KEY_ENABLED = "map_sync_enabled"
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}

internal fun sendNotificationIntent(intent: PendingIntent): Boolean = runCatching {
    if (Build.VERSION.SDK_INT >= 34 && intent.isActivity) {
        val opts = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
        intent.send(null, 0, null, null, null, null, opts)
    } else {
        intent.send()
    }
    true
}.recoverCatching {
    intent.send()
    true
}.getOrDefault(false)

internal object NavigationIntentHolder {
    @Volatile var activeKey: String? = null
    @Volatile var packageName: String = ""
    @Volatile var pendingIntent: PendingIntent? = null
    @Volatile var exitIntent: PendingIntent? = null
    @Volatile var deleteIntent: PendingIntent? = null
    @Volatile var bigContentView: RemoteViews? = null
    @Volatile var contentView: RemoteViews? = null
    @Volatile var headsUpContentView: RemoteViews? = null

    fun clear() {
        activeKey = null
        packageName = ""
        pendingIntent = null
        exitIntent = null
        deleteIntent = null
        bigContentView = null
        contentView = null
        headsUpContentView = null
    }

    private fun inflateForClick(context: Context, rv: RemoteViews, targetPackage: String): View? {
        val appCtx = context.applicationContext
        // Prefer RemoteViews.apply(appCtx, ...) so startIntentSender uses our own valid UID/package
        // while RemoteViews internally loads resources from the target application.
        runCatching { return rv.apply(appCtx, FrameLayout(appCtx)) }
        if (targetPackage.isBlank()) return null
        return runCatching {
            val pkgCtx = appCtx.createPackageContext(targetPackage, Context.CONTEXT_IGNORE_SECURITY)
            val hybrid = object : ContextWrapper(appCtx) {
                override fun getResources(): Resources = pkgCtx.resources
                override fun getAssets(): AssetManager = pkgCtx.assets
                override fun getTheme(): Resources.Theme = pkgCtx.theme
                override fun getClassLoader(): ClassLoader = pkgCtx.classLoader
            }
            rv.apply(hybrid, FrameLayout(hybrid))
        }.getOrNull()
    }

    private fun clickRemoteViewsExit(context: Context, rv: RemoteViews?, targetPackage: String): Boolean {
        if (rv == null) return false
        val inflated = inflateForClick(context, rv, targetPackage) ?: return false
        val matches = mutableListOf<View>()
        fun walk(v: View) {
            val text = (v as? TextView)?.text?.toString().orEmpty()
            val desc = v.contentDescription?.toString().orEmpty()
            if (NavigationParser.matchesExitLabel(text) || NavigationParser.matchesExitLabel(desc)) {
                matches += v
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(inflated)
        for (candidate in matches) {
            var cur: View? = candidate
            while (cur != null) {
                if (cur.hasOnClickListeners() || cur.isClickable) {
                    if (runCatching { cur.performClick() }.getOrDefault(false)) return true
                }
                cur = cur.parent as? View
            }
        }
        return false
    }

    fun open(context: Context, packageName: String): Boolean {
        val pending = pendingIntent
        if (pending != null && sendNotificationIntent(pending)) return true
        val pkg = packageName.ifBlank { this.packageName }
        if (pkg.isBlank()) return false
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                ?: return false
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    fun exit(context: Context): Boolean {
        val keyAtTap = activeKey
        val pkgAtTap = packageName
        var dispatched = false

        val actionIntent = exitIntent
        if (actionIntent != null && sendNotificationIntent(actionIntent)) {
            dispatched = true
        }
        if (!dispatched) {
            dispatched = clickRemoteViewsExit(context, bigContentView, pkgAtTap) ||
                clickRemoteViewsExit(context, contentView, pkgAtTap) ||
                clickRemoteViewsExit(context, headsUpContentView, pkgAtTap)
        }
        val delIntent = deleteIntent
        if (!dispatched && delIntent != null && sendNotificationIntent(delIntent)) {
            dispatched = true
        }
        if (!dispatched) {
            dispatched = MusicListener.cancelActiveNavigation()
        }

        if (keyAtTap != null) {
            val appCtx = context.applicationContext
            val handler = Handler(Looper.getMainLooper())
            handler.postDelayed({
                if (!MusicListener.isNavigationKeyActive(keyAtTap)) return@postDelayed
                delIntent?.let { sendNotificationIntent(it) }
                MusicListener.cancelActiveNavigation()
                handler.postDelayed({
                    if (MusicListener.isNavigationKeyActive(keyAtTap)) {
                        open(appCtx, pkgAtTap)
                    }
                }, 450L)
            }, 350L)
        }
        return dispatched
    }
}

internal object NavigationParser {
    private val tracker = NavigationProgressTracker()

    fun resetTracker() = tracker.reset()

    private val supportedApps = mapOf(
        "com.google.android.apps.maps" to "マップ",
        "jp.co.yahoo.android.apps.navi" to "カーナビ",
        "jp.co.yahoo.android.apps.map" to "マップ",
        "com.navitime.local.navitime" to "NAVITIME",
        "com.navitime.local.carnavitime" to "カーナビ",
    )

    private val distanceRegex = Regex("""(\d+(?:\.\d+)?)\s*(km|m|ft|mi|キロ|メートル)""", RegexOption.IGNORE_CASE)
    private val durationRegex = Regex("""(\d+)\s*(?:時間|hr)\s*(\d+)\s*(?:分|min)|(\d+)\s*(?:時間|hr)|(\d+)\s*(?:分|min)""", RegexOption.IGNORE_CASE)
    private val departureRegex = Regex("""(?:出発\s*(\d{1,2}:\d{2})|(\d{1,2}:\d{2})\s*発)""")
    private val arrivalRegex = Regex("""((?:\d{1,2}:\d{2}\s*(?:着|到着))|(?:到着\s*\d{1,2}:\d{2})|(?:\d{1,2}:\d{2}\s*(?:AM|PM)?\s*ETA))""", RegexOption.IGNORE_CASE)
    private val stopsJaRegex = Regex("""((?:あと\s*)?\d+\s*駅(?:\s*(?:通過|先|目))?|次で降車|次の駅)""")
    private val stopsEnRegex = Regex("""(\d+\s*stops?(?:\s*left)?|next\s*stop)""", RegexOption.IGNORE_CASE)
    private val walkHintRegex = Regex("""(徒歩|歩い|歩き|walk|walking|on\s*foot)""", RegexOption.IGNORE_CASE)
    private val flightHintRegex = Regex("""(飛行機|飛行中|航空便|フライト|\bflight\b|\bairplane\b)""", RegexOption.IGNORE_CASE)
    private val shinkansenHintRegex = Regex("""(新幹線|のぞみ|ひかり|こだま|はやぶさ|こまち|かがやき|はくたか|つばさ|みずほ|さくら|つばめ|とき|やまびこ|なすの|shinkansen|bullet\s*train)""", RegexOption.IGNORE_CASE)
    private val highwayCarHintRegex = Regex("""(高速|インター|JCT|IC|料金所|自動車道|expressway|highway|driving)""", RegexOption.IGNORE_CASE)
    private val etaHintRegex = Regex("""(到着|着|残り|時間|分|発|出発|ETA|\bmin\b|\bhr\b|\d{1,2}:\d{2})""", RegexOption.IGNORE_CASE)
    private val transitHintRegex = Regex("""(駅|線|電車|地下鉄|メトロ|バス|乗換|乗り換え|降車|ホーム|番線|特急|急行|快速|各停|train|subway|metro|bus|transit|stops?)""", RegexOption.IGNORE_CASE)
    private val exitActionRegex = Regex("""(終了|停止|中止|キャンセル|閉じ|解除|exit|end|stop|dismiss|cancel|close)""", RegexOption.IGNORE_CASE)
    private val nonExitActionRegex = Regex("""(ミュート|消音|音声|案内音|mute|unmute|sound|audio|share|共有|詳細|開く)""", RegexOption.IGNORE_CASE)
    fun matchesExitLabel(text: String): Boolean = text.isNotBlank() && exitActionRegex.containsMatchIn(text)
    private val nonNavKeywords = listOf(
        "位置情報を共有",
        "場所を共有",
        "オフラインマップ",
        "ダウンロード",
        "Location sharing",
        "Offline map",
        "Downloading",
        "口コミ",
        "レビュー",
    )

    fun isSupported(packageName: String): Boolean = packageName in supportedApps
    fun appLabel(packageName: String): String = supportedApps[packageName] ?: "マップ"

    fun detectTransportMode(
        text: String,
        legType: NavigationLegType,
        totalMeters: Float? = null,
        totalMinutes: Float? = null,
    ): NavigationTransportMode {
        if (legType == NavigationLegType.WalkToStation) return NavigationTransportMode.Walk
        if (flightHintRegex.containsMatchIn(text)) return NavigationTransportMode.Flight
        if (walkHintRegex.containsMatchIn(text)) return NavigationTransportMode.Walk
        if (shinkansenHintRegex.containsMatchIn(text)) return NavigationTransportMode.Shinkansen
        if (legType == NavigationLegType.TransitRide) return NavigationTransportMode.Train
        if (highwayCarHintRegex.containsMatchIn(text)) return NavigationTransportMode.Car
        // Walking turn-by-turn often omits "徒歩" while still showing road/turn text ("左折 · 明治通り").
        // Use average speed (totalMeters / totalMinutes): <= 135 m/min (~8.1 km/h) is walking!
        if (totalMeters != null && totalMinutes != null && totalMinutes >= 1f) {
            val metersPerMin = totalMeters / totalMinutes
            if (metersPerMin <= 135f) return NavigationTransportMode.Walk
            return NavigationTransportMode.Car
        }
        if (transitHintRegex.containsMatchIn(text)) return NavigationTransportMode.Train
        return NavigationTransportMode.Car
    }

    private val directions = listOf(
        NavigationManeuver.UTurn to Regex("""(Uターン|転回|u-?turn)""", RegexOption.IGNORE_CASE),
        NavigationManeuver.SlightLeft to Regex("""(斜め左|やや左|左寄り|slight\s*left|keep\s*left)""", RegexOption.IGNORE_CASE),
        NavigationManeuver.SlightRight to Regex("""(斜め右|やや右|右寄り|slight\s*right|keep\s*right)""", RegexOption.IGNORE_CASE),
        NavigationManeuver.TurnLeft to Regex("""(左折|左方向|左へ|左に曲が|turn\s*left)""", RegexOption.IGNORE_CASE),
        NavigationManeuver.TurnRight to Regex("""(右折|右方向|右へ|右に曲が|turn\s*right)""", RegexOption.IGNORE_CASE),
        NavigationManeuver.Straight to Regex("""(直進|まっすぐ|道なり|^(?:北東|北西|南東|南西|北|南|東|西)[へに](?:向か|進|歩)|continue straight|go straight|head straight|^\s*straight\s*$)""", RegexOption.IGNORE_CASE),
    )

    private fun explicitDirection(text: String): NavigationManeuver? =
        directions.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first

    fun detectManeuver(text: String, legType: NavigationLegType = NavigationLegType.TurnByTurn): NavigationManeuver = when {
        legType == NavigationLegType.TransitRide -> NavigationManeuver.Transit
        else -> explicitDirection(text) ?: when {
            legType == NavigationLegType.WalkToStation || walkHintRegex.containsMatchIn(text) -> NavigationManeuver.Walk
            transitHintRegex.containsMatchIn(text) || shinkansenHintRegex.containsMatchIn(text) -> NavigationManeuver.Transit
            Regex("""(目的地|到着します|destination|arrived)""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> NavigationManeuver.Destination
            else -> NavigationManeuver.Generic
        }
    }

    private fun parseTimeMinutes(raw: String): Int? {
        val m = Regex("""(\d{1,2}):(\d{2})""").find(raw) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    private fun parseMeters(match: MatchResult?): Float? {
        if (match == null) return null
        val num = match.groupValues[1].toFloatOrNull() ?: return null
        val unit = match.groupValues[2].lowercase()
        return when (unit) {
            "km", "キロ" -> num * 1000f
            "mi" -> num * 1609.34f
            "ft" -> num * 0.3048f
            else -> num
        }
    }

    private fun parseDurationMinutes(match: MatchResult?): Float? {
        if (match == null) return null
        val h1 = match.groupValues[1].toIntOrNull()
        val m1 = match.groupValues[2].toIntOrNull()
        if (h1 != null && m1 != null) return h1 * 60f + m1
        val hOnly = match.groupValues[3].toIntOrNull()
        if (hOnly != null) return hOnly * 60f
        val mOnly = match.groupValues[4].toIntOrNull()
        if (mOnly != null) return mOnly.toFloat()
        return null
    }

    private fun parseStopsInt(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        if (raw.contains("次で降車") || raw.contains("次の駅") || raw.equals("next stop", ignoreCase = true)) return 1
        return Regex("""\d+""").find(raw)?.value?.toIntOrNull()
    }

    private fun compactStopsLabel(raw: String): String {
        val cleaned = raw.replace(Regex("""\s+"""), " ").trim()
        val num = Regex("""\d+""").find(cleaned)?.value
        return when {
            cleaned.contains("次で降車") || cleaned.contains("次の駅") || cleaned.equals("next stop", ignoreCase = true) -> "次で降車"
            num != null && (cleaned.contains("駅") || cleaned.contains("stop", ignoreCase = true)) -> "あと${num}駅"
            else -> cleaned
        }
    }

    private fun compactSpacing(raw: String): String =
        raw.replace(Regex("""\s+"""), "").trim()

    private fun normalizeTimeLabel(raw: String, suffix: String): String {
        val time = Regex("""\d{1,2}:\d{2}""").find(raw)?.value ?: return raw.trim()
        return "$time $suffix"
    }

    private fun drivingDistances(
        packageName: String,
        title: String,
        subText: String,
        fields: List<String>,
        maneuver: NavigationManeuver,
    ): DrivingDistances {
        fun tagged(vararg tags: String): String? = fields.firstNotNullOfOrNull { field ->
            val distance = distanceRegex.find(field)?.takeIf { it.next() == null } ?: return@firstNotNullOfOrNull null
            distance.value.takeIf { tags.any { field.contains(it, ignoreCase = true) } }
        }
        val isGoogleMaps = packageName == "com.google.android.apps.maps"
        val next = tagged("次の案内まで", "次の曲がり角まで", "次の交差点まで", "右折まで", "左折まで", "next turn")
            ?: title.takeIf { isGoogleMaps && maneuver.directionLabel != null && distanceRegex.matches(title) }
        val destination = tagged("目的地まで", "到着までの距離", "to destination", "distance remaining")
            ?: subText.takeIf {
                isGoogleMaps && explicitDirection(it) == null &&
                    (arrivalRegex.containsMatchIn(it) || durationRegex.containsMatchIn(it))
            }?.let { summary ->
                distanceRegex.find(summary)?.takeIf { it.next() == null }?.value
            }
        return DrivingDistances(next.orEmpty(), destination.orEmpty())
    }

    fun parse(
        packageName: String,
        title: String,
        text: String,
        subText: String,
        bigText: String = "",
        extraTexts: List<String> = emptyList(),
        ongoing: Boolean = true,
        category: String? = null,
        explicitProgress: Float? = null,
        sessionKey: String = packageName,
        nowMs: Long = System.currentTimeMillis(),
        progressTracker: NavigationProgressTracker? = null,
        maneuverDescriptions: List<String> = emptyList(),
    ): NavigationState? {
        if (!isSupported(packageName)) return null
        if (!ongoing && category != Notification.CATEGORY_NAVIGATION) return null

        val cleanTitle = title.replace("\u200B", "").trim()
        val cleanText = text.replace("\u200B", "").trim()
        val cleanSub = subText.replace("\u200B", "").trim()
        val cleanBig = bigText.replace("\u200B", "").trim()
        val cleanExtras = extraTexts.map { it.replace("\u200B", "").trim() }.filter { it.isNotBlank() }
        val allFields = (listOf(cleanTitle, cleanText, cleanSub, cleanBig) + cleanExtras).filter { it.isNotBlank() }
        val combined = allFields.joinToString(" ")
        if (combined.isBlank()) return null
        if (nonNavKeywords.any { combined.contains(it, ignoreCase = true) }) return null

        val stopsMatch = allFields.firstNotNullOfOrNull { stopsJaRegex.find(it) }
            ?: allFields.firstNotNullOfOrNull { stopsEnRegex.find(it) }

        val allDistances = allFields.flatMap { distanceRegex.findAll(it).toList() }
        val allDurations = allFields.flatMap { durationRegex.findAll(it).toList() }

        // First distance is typically next maneuver or leg distance; max distance is total route distance.
        val maxDistanceMatch = allDistances.maxByOrNull { parseMeters(it) ?: 0f }
        val firstDistanceMatch = allDistances.firstOrNull()?.let {
            if (parseMeters(it) == 0f && (parseMeters(maxDistanceMatch) ?: 0f) > 0f) maxDistanceMatch else it
        }
        val durationMatch = allDurations.maxByOrNull { parseDurationMinutes(it) ?: 0f }

        val departureRaw = allFields.firstNotNullOfOrNull { departureRegex.find(it)?.value }.orEmpty()
        val arrivalRaw = allFields.firstNotNullOfOrNull { arrivalRegex.find(it)?.value }.orEmpty()

        val departureTime = if (departureRaw.isNotBlank()) normalizeTimeLabel(departureRaw, "発") else ""
        val arrivalTime = if (arrivalRaw.isNotBlank()) normalizeTimeLabel(arrivalRaw, "着") else ""
        val departureMin = parseTimeMinutes(departureRaw)
        val arrivalMin = parseTimeMinutes(arrivalRaw)

        val hasNavCategory = category == Notification.CATEGORY_NAVIGATION
        val hasEtaHint = etaHintRegex.containsMatchIn(combined)
        if (!hasNavCategory && allDistances.isEmpty() && stopsMatch == null && !hasEtaHint) return null

        val stopsMetric = stopsMatch?.groupValues?.get(1)?.let(::compactStopsLabel).orEmpty()
        val firstDistanceText = firstDistanceMatch?.value?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        val totalDistanceText = maxDistanceMatch?.value?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        val durationText = durationMatch?.value?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()

        val totalMeters = parseMeters(maxDistanceMatch)
        val remainingMinutes = parseDurationMinutes(durationMatch)
        val remainingStops = parseStopsInt(stopsMatch?.groupValues?.get(1))

        val hasWalk = walkHintRegex.containsMatchIn(combined)
        val hasShinkansen = shinkansenHintRegex.containsMatchIn(combined)
        val routeFields = listOf(cleanText, cleanTitle, cleanBig) + cleanExtras + cleanSub
        val numberedRoad = NavigationRouteBadges.findRoad(routeFields)
        val hasTransit = hasShinkansen || (numberedRoad == null && transitHintRegex.containsMatchIn(combined))

        val legType = when {
            flightHintRegex.containsMatchIn(combined) -> NavigationLegType.TransitRide
            hasWalk && (hasTransit || stopsMetric.isBlank()) -> NavigationLegType.WalkToStation
            stopsMetric.isNotBlank() || hasTransit -> NavigationLegType.TransitRide
            else -> NavigationLegType.TurnByTurn
        }

        val inferredMode = detectTransportMode(combined, legType, totalMeters, remainingMinutes)
        val transportMode = if (numberedRoad != null && legType == NavigationLegType.TurnByTurn &&
            inferredMode == NavigationTransportMode.Train
        ) NavigationTransportMode.Car else inferredMode
        val routeBadge = when (transportMode) {
            NavigationTransportMode.Train, NavigationTransportMode.Shinkansen -> NavigationRouteBadges.findRail(routeFields)
            NavigationTransportMode.Car -> numberedRoad
            else -> null
        }

        // Fixed dual compact display:
        // - Top line (compactPrimary): ALWAYS time (or transit stop count when riding)
        // - Bottom line (compactSecondary): ALWAYS distance (or duration when top is stop count)
        val compactPrimary = when (legType) {
            NavigationLegType.TransitRide -> when {
                stopsMetric.isNotBlank() -> stopsMetric
                durationText.isNotBlank() -> compactSpacing(durationText)
                transportMode == NavigationTransportMode.Flight -> "飛行機"
                else -> "乗車中"
            }
            else -> when {
                durationText.isNotBlank() -> compactSpacing(durationText)
                firstDistanceText.isNotBlank() -> compactSpacing(firstDistanceText)
                hasWalk -> "徒歩"
                else -> "経路"
            }
        }
        val compactSecondary = when (legType) {
            NavigationLegType.TransitRide -> when {
                stopsMetric.isNotBlank() && durationText.isNotBlank() -> compactSpacing(durationText)
                totalDistanceText.isNotBlank() && compactSpacing(totalDistanceText) != compactPrimary -> compactSpacing(totalDistanceText)
                else -> ""
            }
            else -> when {
                firstDistanceText.isNotBlank() && compactSpacing(firstDistanceText) != compactPrimary -> compactSpacing(firstDistanceText)
                totalDistanceText.isNotBlank() && compactSpacing(totalDistanceText) != compactPrimary -> compactSpacing(totalDistanceText)
                else -> ""
            }
        }

        val label = appLabel(packageName)

        // Fixed expanded headline (duration / stops) + fixed secondaryMetric (distance)
        val headline = when {
            legType == NavigationLegType.WalkToStation && durationText.isNotBlank() -> "徒歩 $durationText"
            legType == NavigationLegType.WalkToStation && totalDistanceText.isNotBlank() -> "徒歩 $totalDistanceText"
            legType == NavigationLegType.TransitRide && stopsMetric.isNotBlank() -> stopsMetric.replace(Regex("""あと(\d+)駅"""), "あと $1 駅")
            transportMode == NavigationTransportMode.Walk && durationText.isNotBlank() -> "徒歩 $durationText"
            durationText.isNotBlank() -> durationText
            firstDistanceText.isNotBlank() -> firstDistanceText
            else -> cleanTitle.ifBlank { compactPrimary }
        }

        val secondaryMetric = when {
            legType == NavigationLegType.TransitRide && stopsMetric.isNotBlank() -> {
                listOf(durationText, totalDistanceText).filter { it.isNotBlank() }.joinToString(" · ")
            }
            firstDistanceText.isNotBlank() && totalDistanceText.isNotBlank() && firstDistanceText != totalDistanceText -> {
                "$firstDistanceText · $totalDistanceText"
            }
            totalDistanceText.isNotBlank() && totalDistanceText != headline -> totalDistanceText
            firstDistanceText.isNotBlank() && firstDistanceText != headline -> firstDistanceText
            else -> ""
        }

        val rawPlace = when {
            cleanText.isNotBlank() && cleanText != cleanTitle -> cleanText
            cleanBig.isNotBlank() && cleanBig != cleanTitle -> cleanBig
            cleanTitle.isNotBlank() && cleanTitle != headline -> cleanTitle
            else -> ""
        }
        val placeName = rawPlace
            .let { if (departureRaw.isNotBlank()) it.replace(departureRaw, "") else it }
            .let { if (arrivalRaw.isNotBlank()) it.replace(arrivalRaw, "") else it }
            .replace(Regex("""[、,\s]*\d{1,2}:\d{2}"""), "")
            .trim(' ', '·', '・', '-', '　', '、', ',')
            .ifBlank { cleanTitle }

        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60f + cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
        val effectiveTracker = progressTracker ?: tracker
        val (computedProgress, initMin) = effectiveTracker.compute(
            key = "$sessionKey:${legType.name}",
            explicitProgress = explicitProgress,
            departureMin = departureMin,
            arrivalMin = arrivalMin,
            nowMin = nowMin,
            remainingMeters = totalMeters,
            remainingMinutes = remainingMinutes,
            remainingStops = remainingStops,
        )

        val maneuver = if (legType == NavigationLegType.TransitRide) NavigationManeuver.Transit else {
            (maneuverDescriptions + listOf(cleanText, cleanTitle, cleanBig, cleanSub) + cleanExtras)
                .firstNotNullOfOrNull(::explicitDirection) ?: detectManeuver(combined, legType)
        }

        val driving = if (transportMode == NavigationTransportMode.Car) {
            drivingDistances(packageName, cleanTitle, cleanSub, allFields, maneuver)
        } else DrivingDistances()

        return NavigationState(
            active = true,
            packageName = packageName,
            appLabel = label,
            legType = legType,
            transportMode = transportMode,
            compactPrimary = compactPrimary,
            compactSecondary = compactSecondary,
            headline = headline,
            secondaryMetric = secondaryMetric,
            placeName = placeName,
            departureTime = departureTime,
            arrivalTime = arrivalTime,
            progress = computedProgress,
            hasExplicitProgress = explicitProgress != null,
            departureMinutes = departureMin,
            arrivalMinutes = arrivalMin,
            remainingMeters = totalMeters,
            remainingMinutes = remainingMinutes,
            remainingStops = remainingStops,
            initialMinutes = initMin,
            updatedAtMs = nowMs,
            maneuver = maneuver,
            routeBadge = routeBadge,
            drivingDistances = driving,
        )
    }

    private data class NavigationViewContent(
        val texts: List<String> = emptyList(),
        val maneuverDescriptions: List<String> = emptyList(),
    )

    private fun extractRemoteViewsContent(context: Context, sbn: StatusBarNotification): NavigationViewContent = runCatching {
        val rv = sbn.notification.bigContentView ?: sbn.notification.contentView ?: return NavigationViewContent()
        val pkgCtx = context.createPackageContext(sbn.packageName, Context.CONTEXT_IGNORE_SECURITY)
        val root = FrameLayout(pkgCtx)
        val inflated = rv.apply(pkgCtx, root)
        val texts = mutableListOf<String>()
        val descriptions = mutableListOf<String>()
        fun walk(v: View) {
            if (v is TextView) {
                val t = v.text?.toString()?.replace("\u200B", "")?.trim().orEmpty()
                if (t.isNotEmpty() && t !in texts) texts += t
            } else if (v is ImageView) {
                val description = v.contentDescription?.toString().orEmpty()
                if (description.isNotBlank() && description !in descriptions) descriptions += description
            } else if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(inflated)
        NavigationViewContent(texts, descriptions)
    }.getOrDefault(NavigationViewContent())

    fun fromNotification(context: Context, sbn: StatusBarNotification): NavigationState? {
        if (!isSupported(sbn.packageName)) return null
        val notification = sbn.notification
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val remote = extractRemoteViewsContent(context, sbn)
        val ongoing = sbn.isOngoing || (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val maxProg = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val curProg = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val explicit = if (maxProg > 0) (curProg.toFloat() / maxProg.toFloat()).coerceIn(0f, 1f) else null

        val parsed = parse(
            packageName = sbn.packageName,
            title = title,
            text = text,
            subText = subText,
            bigText = bigText,
            extraTexts = remote.texts,
            ongoing = ongoing,
            category = notification.category,
            explicitProgress = explicit,
            sessionKey = sbn.key,
            maneuverDescriptions = remote.maneuverDescriptions,
        ) ?: return null

        val sameSession = NavigationIntentHolder.activeKey == sbn.key
        NavigationIntentHolder.activeKey = sbn.key
        NavigationIntentHolder.packageName = sbn.packageName
        NavigationIntentHolder.pendingIntent = notification.contentIntent
        NavigationIntentHolder.deleteIntent = notification.deleteIntent
        NavigationIntentHolder.bigContentView = notification.bigContentView
        NavigationIntentHolder.contentView = notification.contentView
        NavigationIntentHolder.headsUpContentView = notification.headsUpContentView
        val actions = notification.actions.orEmpty()
        val matchedExit = actions
            .firstOrNull { action -> matchesExitLabel(action.title?.toString().orEmpty()) }
            ?.actionIntent
            ?: actions.singleOrNull { action ->
                val t = action.title?.toString().orEmpty()
                t.isNotBlank() && !nonExitActionRegex.containsMatchIn(t)
            }?.actionIntent
        if (matchedExit != null || !sameSession) {
            NavigationIntentHolder.exitIntent = matchedExit
        }

        val icon = extractDirectionIcon(context, notification)
        return parsed.copy(directionIcon = icon)
    }

    private fun extractDirectionIcon(context: Context, notification: Notification): Bitmap? = runCatching {
        val icon: Icon = notification.getLargeIcon() ?: return null
        val drawable = icon.loadDrawable(context) ?: return null
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.coerceIn(32, 96)
        val h = drawable.intrinsicHeight.coerceIn(32, 96)
        val bitmap = createBitmap(w, h)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        bitmap
    }.getOrNull()

    fun demoState(variant: Int = 0): NavigationState {
        val now = System.currentTimeMillis()
        return when (variant) {
            1, 6 -> NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = "マップ",
                legType = NavigationLegType.TransitRide,
                transportMode = NavigationTransportMode.Train,
                compactPrimary = "あと3駅",
                compactSecondary = "9分",
                headline = "あと 3 駅",
                secondaryMetric = "9 分 · 5.4 km",
                placeName = if (variant == 1) "山手線 · 新宿駅で降車" else "銀座線 · 銀座駅で降車",
                routeBadge = NavigationRouteBadges.findRail(listOf(if (variant == 1) "山手線" else "銀座線")),
                departureTime = "9:03 発",
                arrivalTime = "9:12 着",
                progress = 0.35f,
                updatedAtMs = now,
                maneuver = NavigationManeuver.Transit,
                demo = true,
                demoVariant = variant,
            )
            2 -> NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = "マップ",
                legType = NavigationLegType.TransitRide,
                transportMode = NavigationTransportMode.Shinkansen,
                compactPrimary = "1時間25分",
                compactSecondary = "240km",
                headline = "1 時間 25 分",
                secondaryMetric = "240 km · のぞみ",
                placeName = "東京駅 16番線 · 新大阪方面",
                routeBadge = NavigationRouteBadges.findRail(listOf("東海道新幹線")),
                departureTime = "10:12 発",
                arrivalTime = "11:37 着",
                progress = 0.28f,
                updatedAtMs = now,
                maneuver = NavigationManeuver.Transit,
                demo = true,
                demoVariant = 2,
            )
            3, 5 -> NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = "マップ",
                legType = NavigationLegType.TurnByTurn,
                transportMode = NavigationTransportMode.Car,
                compactPrimary = "12分",
                compactSecondary = "200m",
                headline = "12 分",
                secondaryMetric = "200 m · 4.2 km",
                drivingDistances = DrivingDistances(next = "200 m", destination = "4.2 km"),
                placeName = if (variant == 3) "左折 · 国道20号（甲州街道）" else "左折 · 県道13号",
                routeBadge = NavigationRouteBadges.findRoad(
                    listOf(if (variant == 3) "国道20号" else "県道13号"),
                ),
                departureTime = "15:08 発",
                arrivalTime = "15:20 着",
                progress = 0.48f,
                updatedAtMs = now,
                maneuver = NavigationManeuver.TurnLeft,
                demo = true,
                demoVariant = variant,
            )
            4 -> NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                legType = NavigationLegType.TransitRide,
                transportMode = NavigationTransportMode.Flight,
                compactPrimary = "1時間15分",
                compactSecondary = "510km",
                headline = "1時間15分",
                secondaryMetric = "510 km",
                placeName = "成田空港 → 新千歳空港",
                departureTime = "14:00 発",
                arrivalTime = "15:35 着",
                progress = 0.42f,
                updatedAtMs = now,
                maneuver = NavigationManeuver.Transit,
                demo = true,
                demoVariant = 4,
            )
            else -> NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = "マップ",
                legType = NavigationLegType.WalkToStation,
                transportMode = NavigationTransportMode.Walk,
                compactPrimary = "21分",
                compactSecondary = "1.4km",
                headline = "徒歩 21 分",
                secondaryMetric = "1.4 km",
                placeName = "渋谷駅",
                departureTime = "4:55 発",
                arrivalTime = "8:58 着",
                progress = 0.22f,
                updatedAtMs = now,
                maneuver = NavigationManeuver.Walk,
                demo = true,
                demoVariant = 0,
            )
        }
    }
}
