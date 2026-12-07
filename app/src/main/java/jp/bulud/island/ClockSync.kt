package jp.bulud.island

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale

enum class ClockKind(val label: String, val labelRes: Int) {
    Timer("タイマー", R.string.timer),
    Stopwatch("ストップウォッチ", R.string.stopwatch),
}

data class ClockAction(val label: String, val intent: PendingIntent)

internal enum class ClockControl(val primary: Boolean = false) {
    Pause(true), Resume(true), Stop(true), AddMinute, Lap, Reset, Other,
}

internal fun clockControlFor(label: String): ClockControl = when (label.lowercase(Locale.ROOT).filterNot(Char::isWhitespace)) {
    "pause", "一時停止" -> ClockControl.Pause
    "start", "resume", "continue", "開始", "再開" -> ClockControl.Resume
    "stop", "dismiss", "停止", "終了", "アラームを停止", "タイマーを停止" -> ClockControl.Stop
    "add1minute", "add1min", "addaminute", "+1minute", "+1min", "+1:00", "+1分", "1分追加", "1分を追加" -> ClockControl.AddMinute
    "lap", "recordlap", "ラップ", "ラップを記録" -> ClockControl.Lap
    "reset", "リセット" -> ClockControl.Reset
    else -> ClockControl.Other
}

data class ClockActivity(
    val kind: ClockKind,
    val key: String,
    val running: Boolean,
    val valueMs: Long?,
    val sampledAtMs: Long,
    val totalMs: Long? = null,
    val finished: Boolean = false,
    val actions: List<ClockAction> = emptyList(),
    val open: PendingIntent? = null,
    val demo: Boolean = false,
    val hasHundredths: Boolean = true,
    val demoLapCount: Int = 0,
    val demoLapSplits: List<Long> = emptyList(),
) {
    fun reading(now: Long = SystemClock.elapsedRealtime()): Long? = valueMs?.let {
        val elapsed = if (running) (now - sampledAtMs).coerceAtLeast(0) else 0L
        if (kind == ClockKind.Timer) (it - elapsed).coerceAtLeast(0) else it + elapsed
    }

    fun text(now: Long = SystemClock.elapsedRealtime(), precise: Boolean = false): String {
        val millis = reading(now) ?: return "—"
        val seconds = if (kind == ClockKind.Timer && running) (millis + 999) / 1000 else millis / 1000
        val clock = if (seconds >= 3_600) {
            "${seconds / 3_600}:${(seconds / 60 % 60).twoDigits()}:${(seconds % 60).twoDigits()}"
        } else "${(seconds / 60).twoDigits()}:${(seconds % 60).twoDigits()}"
        return if (precise && kind == ClockKind.Stopwatch && hasHundredths) "$clock.${(millis / 10 % 100).twoDigits()}" else clock
    }

    private fun Long.twoDigits() = toString().padStart(2, '0')

    companion object {
        fun sample(kind: ClockKind) = ClockActivity(
            kind, "demo-${kind.name}", true,
            if (kind == ClockKind.Timer) 192_000L else 166_000L,
            SystemClock.elapsedRealtime(),
            totalMs = if (kind == ClockKind.Timer) 300_000L else null,
            demo = true,
        )
    }
}

internal fun ClockActivity.demoControls(): List<ClockControl> = when {
    finished -> listOf(ClockControl.Stop, ClockControl.AddMinute)
    !running -> listOf(ClockControl.Resume, ClockControl.Reset)
    kind == ClockKind.Timer -> listOf(ClockControl.Pause, ClockControl.AddMinute)
    else -> listOf(ClockControl.Pause, ClockControl.Lap)
}

internal fun ClockActivity.applyDemoControl(control: ClockControl, now: Long): ClockActivity {
    if (!demo || control !in demoControls()) return this
    val current = reading(now) ?: return this
    return when (control) {
        ClockControl.Pause -> copy(running = false, valueMs = current, sampledAtMs = now)
        ClockControl.Resume -> copy(running = true, valueMs = current, sampledAtMs = now)
        ClockControl.AddMinute -> copy(
            running = true, valueMs = current + 60_000L, sampledAtMs = now,
            totalMs = totalMs?.plus(60_000L), finished = false,
        )
        ClockControl.Lap -> copy(
            demoLapCount = demoLapCount + 1,
            demoLapSplits = (demoLapSplits + current).takeLast(12),
        )
        ClockControl.Reset -> copy(
            running = false, valueMs = if (kind == ClockKind.Timer) totalMs else 0L,
            sampledAtMs = now, finished = false, demoLapCount = 0, demoLapSplits = emptyList(),
        )
        ClockControl.Stop, ClockControl.Other -> this
    }
}

internal object ClockNotification {
    const val PACKAGE = "com.google.android.deskclock"
    private val timerChannel = Regex("""^Timers?(?: v\d+)?$""", RegexOption.IGNORE_CASE)
    private val stopwatchChannel = Regex("""^Stopwatch(?: v\d+)?$""", RegexOption.IGNORE_CASE)
    private val time = Regex("""^([\p{Nd}]{1,5}):([\p{Nd}]{2})(?::([\p{Nd}]{2}))?(?:[.,．٫]([\p{Nd}]{1,3}))?$""")

    fun duration(text: String): Long? {
        val fields = time.matchEntire(text.trim().removePrefix("−").removePrefix("-"))?.groupValues ?: return null
        fun digits(index: Int) = fields[index].fold(0L) { number, digit -> number * 10 + Character.digit(digit, 10) }
        val secs = if (fields[3].isEmpty()) digits(1) * 60 + digits(2)
            else digits(1) * 3600 + digits(2) * 60 + digits(3)
        val fraction = when (fields[4].length) {
            1 -> digits(4) * 100
            2 -> digits(4) * 10
            else -> digits(4)
        }
        return secs * 1000 + fraction
    }

    @Suppress("DEPRECATION")
    fun read(context: Context, sbn: StatusBarNotification, previous: ClockActivity?): ClockActivity? {
        if (sbn.packageName != PACKAGE) return null
        val notice = sbn.notification
        if ((notice.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
        val channel = notice.channelId.orEmpty()
        val timerSort = notice.sortKey.orEmpty().split('|')
        val timerPhase = timerSort.firstOrNull { it in setOf("RUNNING", "PAUSED", "EXPIRED", "MISSED", "RESET") }
        val kind = when {
            sbn.id == 2147483641 || timerChannel.matches(channel) || timerPhase != null -> ClockKind.Timer
            sbn.id == 2147483642 || stopwatchChannel.matches(channel) -> ClockKind.Stopwatch
            else -> return null
        }
        val actions = notice.actions.orEmpty().mapNotNull {
            val intent = it.actionIntent?.takeIf { pending -> pending.creatorPackage == PACKAGE } ?: return@mapNotNull null
            val label = it.title?.toString()?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            ClockAction(label, intent)
        }
        val now = SystemClock.elapsedRealtime()
        val postElapsed = now - (System.currentTimeMillis() - sbn.postTime).coerceAtLeast(0L)
        val view = sequenceOf(notice.contentView, notice.bigContentView).filterNotNull().mapNotNull { remote ->
            runCatching { remote.apply(context, FrameLayout(context)) }.recoverCatching {
                val app = context.createPackageContext(PACKAGE, 0)
                remote.apply(app, FrameLayout(app))
            }.getOrNull()
        }.firstOrNull()
        val visible = view?.visibleDescendants()?.toList().orEmpty()
        val chronometer = visible.filterIsInstance<Chronometer>().firstOrNull()
        val standardChronometer = notice.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val hasClockAnchor = chronometer != null || standardChronometer
        val finished = timerPhase == "EXPIRED" || timerPhase == "MISSED"
        val running = when (timerPhase) {
            "RUNNING" -> true
            "PAUSED", "EXPIRED", "MISSED", "RESET" -> false
            else -> hasClockAnchor
        }
        if (timerPhase == "RESET") return null
        val anchor = chronometer?.base ?: if (standardChronometer && notice.`when` > 0) {
            now + (notice.`when` - System.currentTimeMillis())
        } else null
        val remaining = timerSort.firstOrNull { it.startsWith("⏳") }?.let { duration(it.removePrefix("⏳")) }
        val total = timerSort.firstOrNull { it.startsWith("Σ") }?.let { duration(it.removePrefix("Σ")) }
        val frozenText = (visible.asSequence().flatMap {
            sequenceOf((it as? TextView)?.text, it.contentDescription)
        } + sequenceOf(notice.extras.getCharSequence(Notification.EXTRA_TEXT), notice.extras.getCharSequence(Notification.EXTRA_TITLE)))
            .filterNotNull().map(CharSequence::toString).firstOrNull { duration(it) != null }
        val frozen = frozenText?.let(::duration)
        val pausedFromLive = kind == ClockKind.Stopwatch && !running && previous?.hasHundredths == true
        val stoppedAt = if (notice.`when` in (sbn.postTime - 5_000)..sbn.postTime) {
            postElapsed - (sbn.postTime - notice.`when`)
        } else postElapsed
        val elapsedWhenPaused = if (pausedFromLive) previous?.reading(stoppedAt) else null
        val value = when {
            finished -> 0L
            running && anchor != null -> if (kind == ClockKind.Timer) anchor - now else now - anchor
            kind == ClockKind.Timer && remaining != null -> remaining
            elapsedWhenPaused != null && (frozen == null || elapsedWhenPaused / 1000 == frozen / 1000) -> elapsedWhenPaused
            else -> frozen
        }?.coerceAtLeast(0L)
        val hasHundredths = (running && anchor != null) ||
            (elapsedWhenPaused != null && value == elapsedWhenPaused) ||
            (frozenText != null && time.matchEntire(frozenText.trim())?.groupValues?.get(4)?.isNotBlank() == true)
        return ClockActivity(
            kind, sbn.key, running, value,
            if (running && anchor == null && remaining != null) postElapsed else now,
            total, finished, actions, notice.contentIntent?.takeIf { it.creatorPackage == PACKAGE },
            hasHundredths = hasHundredths,
        )
    }

    private fun View.visibleDescendants(): Sequence<View> = sequence {
        if (visibility != View.VISIBLE) return@sequence
        yield(this@visibleDescendants)
        if (this@visibleDescendants is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).visibleDescendants())
        }
    }
}
