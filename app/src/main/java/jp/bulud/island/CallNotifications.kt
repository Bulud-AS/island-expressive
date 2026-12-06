package jp.bulud.island

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Parcelable
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager

internal class CallNotifications(private val context: Context, private val handler: Handler) {
    private val entries = LinkedHashMap<String, CallActivity>()
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private var current: CallActivity? = null
    private var pendingEnd: Runnable? = null
    private var submitted: Pair<String, CallPhase>? = null
    private var hangUpRequestedFor: String? = null

    fun initialize(notifications: Array<out StatusBarNotification>) {
        val dialer = telecom?.defaultDialerPackage
        notifications.filter { it.packageName == dialer }.forEach { notification ->
            read(notification, null)?.let { entries[it.key] = it }
        }
        publishBest()
    }

    fun update(notification: StatusBarNotification) {
        if (notification.packageName != telecom?.defaultDialerPackage) return
        val previous = entries[notification.key] ?: current
        val call = read(notification, previous)
        if (call == null) {
            remove(notification.key, mayHaveEnded = true)
            return
        }
        entries[call.key] = call
        publishBest()
    }

    fun remove(key: String, mayHaveEnded: Boolean) {
        val removed = entries.remove(key) ?: return
        if (publishBest() || current?.key != key) return
        if (!mayHaveEnded) {
            publish(null)
            return
        }
        // The phone app can replace the ringing notification with a new key when answered.
        val endedAt = SystemClock.elapsedRealtime()
        val outsideIsland = hangUpRequestedFor != removed.key
        val confirmation = Runnable {
            pendingEnd = null
            if (entries.isEmpty() && current?.key == key) {
                publish(removed.finish(endedAt, SystemClock.elapsedRealtime(), outsideIsland = outsideIsland))
            }
        }
        pendingEnd = confirmation
        handler.postDelayed(confirmation, 340L)
    }

    fun clear() {
        entries.clear()
        cancelEnd()
        publish(null)
    }

    fun perform(call: CallActivity, control: CallControl): Boolean {
        val latest = entries[call.key] ?: return false
        val identity = latest.key to latest.phase
        val phaseControl = control != CallControl.Open && control != CallControl.Speaker
        if (current?.key != latest.key || latest.phase != call.phase || !latest.supports(control) ||
            (submitted == identity && phaseControl) || latest.sourcePackage != telecom?.defaultDialerPackage
        ) return false
        val intent = latest.action(control) ?: return false
        if (!sendNotificationIntent(intent)) return false
        if (control == CallControl.HangUp) hangUpRequestedFor = latest.key
        if (phaseControl) {
            submitted = identity
            handler.postDelayed({ if (submitted == identity) submitted = null }, 1_000L)
        }
        return true
    }

    private fun publishBest(): Boolean {
        val next = entries.values.maxWithOrNull(compareBy<CallActivity>(
            { it.phase == CallPhase.Ringing },
            { it.key == current?.key },
        )) ?: return false
        cancelEnd()
        publish(next)
        return true
    }

    private fun cancelEnd() {
        pendingEnd?.let(handler::removeCallbacks)
        pendingEnd = null
    }

    private fun publish(call: CallActivity?) {
        if (call?.key != current?.key || call?.phase != current?.phase) submitted = null
        if (call?.phase != CallPhase.Ongoing || call.key != hangUpRequestedFor) hangUpRequestedFor = null
        current = call
        IslandBus.update { state ->
            state.copy(
                call = call,
                chargingBanner = state.chargingBanner.takeUnless { call?.phase == CallPhase.Ringing },
            )
        }
    }

    private fun read(sbn: StatusBarNotification, previous: CallActivity?): CallActivity? = runCatching {
        val notification = sbn.notification
        if (Build.VERSION.SDK_INT < 31 || sbn.user != android.os.Process.myUserHandle()) return null
        val extras = notification.extras
        if (extras.getString(Notification.EXTRA_TEMPLATE) != Notification.CallStyle::class.java.name) return null
        val phase = when (extras.getInt(Notification.EXTRA_CALL_TYPE)) {
            Notification.CallStyle.CALL_TYPE_INCOMING -> CallPhase.Ringing
            Notification.CallStyle.CALL_TYPE_ONGOING -> CallPhase.Ongoing
            else -> return null
        }
        val caller = extras.readParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
            ?.name?.toString()?.lineSequence()?.firstOrNull()?.trim()?.take(160).orEmpty()
        val now = SystemClock.elapsedRealtime()
        val age = System.currentTimeMillis() - notification.`when`
        val continuing = previous?.takeIf {
            it.endedAtMs == null && it.sourcePackage == sbn.packageName &&
                (it.key == sbn.key || it.caller.isNotEmpty() && it.caller == caller && it.key !in entries)
        }
        val connectedAt = when {
            phase != CallPhase.Ongoing -> null
            extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
                !extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) &&
                notification.`when` > 0L && age in 0L..now -> now - age
            continuing?.phase == CallPhase.Ongoing -> continuing.connectedAtMs
            continuing?.phase == CallPhase.Ringing -> now
            else -> null
        }
        fun trusted(intent: PendingIntent?) = intent?.takeIf { it.creatorPackage == sbn.packageName }
        fun action(extra: String) = trusted(extras.readParcelable(extra, PendingIntent::class.java))
        val speaker = if (phase == CallPhase.Ongoing) notification.actions.orEmpty().firstNotNullOfOrNull {
            val intent = trusted(it.actionIntent)?.takeUnless { pending -> pending.isActivity }
            val type = CallSpeakerAction.fromTitle(it.title)
            if (intent != null && type != null) intent to type.currentlyOn else null
        } else null
        CallActivity(
            key = sbn.key,
            phase = phase,
            caller = caller,
            sourcePackage = sbn.packageName,
            connectedAtMs = connectedAt,
            answer = action(Notification.EXTRA_ANSWER_INTENT).takeIf { phase == CallPhase.Ringing },
            decline = action(Notification.EXTRA_DECLINE_INTENT).takeIf { phase == CallPhase.Ringing },
            hangUp = action(Notification.EXTRA_HANG_UP_INTENT).takeIf { phase == CallPhase.Ongoing },
            open = trusted(notification.contentIntent),
            speaker = speaker?.first,
            speakerEnabled = speaker?.second,
        )
    }.getOrNull()

    private fun <T : Parcelable> Bundle.readParcelable(key: String, type: Class<T>): T? =
        if (Build.VERSION.SDK_INT >= 33) getParcelable(key, type)
        else @Suppress("DEPRECATION") (getParcelable<Parcelable>(key)?.takeIf(type::isInstance)?.let(type::cast))
}
