package jp.bulud.island

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.*
import java.io.FileDescriptor
import java.io.PrintWriter

/** Keeps the one-time wireless ADB pairing notification active while Android Settings is open. */
class LocalAdbService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        const val PAIR = "island.ADB_PAIR"
        const val CANCEL = "island.ADB_CANCEL"
        const val CODE = "pairing_code"
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("adb_pairing", IslandLanguage.text(this, R.string.adb_pairing_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        showNotification(LocalAdb.state.value)
        LocalAdb.prepare(this)
        var prevComplete = LocalAdb.state.value.complete
        scope.launch {
            LocalAdb.state.collect { state ->
                if (!prevComplete && state.complete) stopSelf() else showNotification(state)
                prevComplete = state.complete
            }
        }
    }

    private fun showNotification(state: LocalAdbState) {
        val replyIntent = PendingIntent.getService(
            this,
            20,
            Intent(this, javaClass).setAction(PAIR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            21,
            Intent(this, javaClass).setAction(CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val messageText = state.message.ifBlank { IslandLanguage.text(this, R.string.not_connected) }
        val builder = Notification.Builder(this, "adb_pairing")
            .setSmallIcon(R.drawable.ic_notification_island)
            .setContentTitle(IslandLanguage.text(this, R.string.adb_pairing_notification_title))
            .setContentText(messageText)
            .setStyle(Notification.BigTextStyle().bigText(messageText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (!state.busy) {
            val actionLabel = IslandLanguage.text(
                this,
                if (state.pairingPort != null) R.string.adb_enter_code_action else R.string.adb_enter_port_code_action,
            )
            val inputLabel = IslandLanguage.text(
                this,
                if (state.pairingPort != null) R.string.adb_six_digit_pairing_code else R.string.adb_port_code_hint,
            )
            builder.addAction(
                Notification.Action.Builder(null, actionLabel, replyIntent)
                    .addRemoteInput(RemoteInput.Builder(CODE).setLabel(inputLabel).build())
                    .build(),
            )
        }
        builder.addAction(Notification.Action.Builder(null, IslandLanguage.text(this, R.string.end), stopIntent).build())
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(20, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(20, builder.build())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CANCEL -> {
                LocalAdb.cancel(this)
                stopSelf()
            }
            PAIR -> {
                val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString().orEmpty()
                val input = parsePairingReply(reply, LocalAdb.state.value.pairingPort)
                if (input == null) LocalAdb.invalidReply(this)
                else LocalAdb.pair(this, input.code, input.port) { success -> if (success) stopSelf() }
            }
            else -> LocalAdb.discoverPairing(this)
        }
        return START_NOT_STICKY
    }

    override fun dump(fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        val state = LocalAdb.state.value
        writer.println("identityReady=${LocalAdb.identityReady} portDetected=${state.pairingPort != null} busy=${state.busy} paired=${state.paired} complete=${state.complete} error=${state.errorType}")
        writer.println("phase=${state.message}")
    }

    override fun onDestroy() {
        LocalAdb.stopDiscovery()
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
