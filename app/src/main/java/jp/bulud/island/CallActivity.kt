package jp.bulud.island

import android.app.PendingIntent
import android.content.Context
import java.util.Locale

enum class CallPhase(val label: String, val labelRes: Int) {
    Ringing("着信", R.string.call_ringing),
    Ongoing("通話中", R.string.call_ongoing),
    Ended("通話終了", R.string.call_ended),
    RingingEnded("着信終了", R.string.call_ringing_ended),
}

internal const val CallEndMillis = 1_500L
internal enum class CallControl { Answer, Decline, HangUp, Speaker, Open }

internal enum class CallSpeakerAction(val currentlyOn: Boolean?) {
    Enable(false), Disable(true), Toggle(null);

    companion object {
        fun fromTitle(title: CharSequence?): CallSpeakerAction? = when (title?.toString()?.trim()?.lowercase(Locale.ROOT)) {
            "スピーカーをオン", "スピーカーをオンにする", "スピーカーに切り替え",
            "turn on speaker", "turn speaker on", "speaker on" -> Enable
            "スピーカーをオフ", "スピーカーをオフにする", "受話口に切り替え",
            "turn off speaker", "turn speaker off", "speaker off" -> Disable
            "スピーカー", "speaker", "speakerphone" -> Toggle
            else -> null
        }
    }
}

data class CallActivity(
    val key: String,
    val phase: CallPhase,
    val caller: String = "",
    val sourcePackage: String = "",
    val connectedAtMs: Long? = null,
    val endedAtMs: Long? = null,
    val visibleUntilMs: Long? = null,
    val demo: Boolean = false,
    val answer: PendingIntent? = null,
    val decline: PendingIntent? = null,
    val hangUp: PendingIntent? = null,
    val open: PendingIntent? = null,
    val reserveActionsOnEnd: Boolean = false,
    val returnsThroughCamera: Boolean = false,
    val speaker: PendingIntent? = null,
    val speakerEnabled: Boolean? = null,
    val endedOutsideIsland: Boolean = false,
) {
    internal fun duration(now: Long): String? {
        val start = connectedAtMs ?: return null
        val seconds = ((endedAtMs ?: now) - start).coerceAtLeast(0L) / 1_000L
        return if (seconds >= 3_600L) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
        else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    }

    internal fun reading(now: Long, secondary: Boolean = false): String = when (phase) {
        CallPhase.Ringing -> if (secondary) phase.label else caller.ifBlank { phase.label }
        CallPhase.Ongoing -> duration(now) ?: phase.label
        CallPhase.Ended -> if (secondary) "終了" else duration(now)?.let { "終了 · $it" } ?: phase.label
        CallPhase.RingingEnded -> if (secondary) "終了" else phase.label
    }

    internal fun localizedReading(context: Context, now: Long, secondary: Boolean = false): String = when (phase) {
        CallPhase.Ringing -> if (secondary) IslandLanguage.text(context, phase.labelRes) else caller.ifBlank { IslandLanguage.text(context, phase.labelRes) }
        CallPhase.Ongoing -> duration(now) ?: IslandLanguage.text(context, phase.labelRes)
        CallPhase.Ended -> if (secondary) IslandLanguage.text(context, R.string.call_ended_short)
            else duration(now)?.let { IslandLanguage.text(context, R.string.call_ended_with_duration, it) } ?: IslandLanguage.text(context, phase.labelRes)
        CallPhase.RingingEnded -> if (secondary) IslandLanguage.text(context, R.string.call_ended_short) else IslandLanguage.text(context, phase.labelRes)
    }

    internal fun finish(now: Long, shownAt: Long = now, outsideIsland: Boolean = false) = copy(
        phase = if (phase == CallPhase.Ringing) CallPhase.RingingEnded else CallPhase.Ended,
        endedAtMs = now,
        visibleUntilMs = shownAt + CallEndMillis,
        reserveActionsOnEnd = CallControl.entries.any(::supports),
        returnsThroughCamera = outsideIsland && phase == CallPhase.Ongoing,
        endedOutsideIsland = outsideIsland,
        answer = null,
        decline = null,
        hangUp = null,
        open = null,
        speaker = null,
        speakerEnabled = null,
    )

    internal fun supports(control: CallControl): Boolean = when (control) {
        CallControl.Answer -> phase == CallPhase.Ringing && (demo || answer != null)
        CallControl.Decline -> phase == CallPhase.Ringing && (demo || decline != null)
        CallControl.HangUp -> phase == CallPhase.Ongoing && (demo || hangUp != null)
        CallControl.Speaker -> phase == CallPhase.Ongoing && (demo || speaker != null)
        CallControl.Open -> !demo && endedAtMs == null && open != null
    }

    internal fun action(control: CallControl): PendingIntent? = when (control) {
        CallControl.Answer -> answer
        CallControl.Decline -> decline
        CallControl.HangUp -> hangUp
        CallControl.Speaker -> speaker
        CallControl.Open -> open
    }

    companion object {
        internal fun sample(now: Long) = CallActivity("demo-call:$now", CallPhase.Ringing, "Misaki Sato", demo = true)
    }
}
