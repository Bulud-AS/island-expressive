package jp.bulud.island

import android.content.*
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSession
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.util.Base64
import java.util.concurrent.Executors

data class AudioOutputRoute(val id: String, val name: String, val type: Int, val selected: Boolean, val connected: Boolean)

/** Fixed HIDE/SHOW Binder messages to the ADB shell helper; no periodic process launches. */
class StatusBarControl(private val context: Context) {
    init { restore(context); desired = MODE_SHOW }
    fun sync(overlay: Boolean, hideAll: Boolean = false) {
        val hideIcons = context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("hide_status_icons", true)
        val next = when {
            !overlay -> MODE_SHOW
            hideAll -> MODE_HIDE_ALL
            hideIcons -> MODE_TRIM
            else -> MODE_SHOW
        }
        if (desired != next) { desired = next; dispatch(context) }
    }
    fun close() { desired = MODE_SHOW; dispatch(context); restore(context) }
    companion object {
        const val MODE_SHOW = 0
        const val MODE_TRIM = 1
        const val MODE_HIDE_ALL = 2
        @Volatile var desired = MODE_SHOW
        @Volatile var heartbeat = 0L
        @Volatile var latencyMs = 0.0
        @Volatile var requestedAt = 0L
        private var remote: IBinder? = null
        @Volatile private var protocol = 0
        internal val hasMediaBridge get() = IslandBus.state.value.statusBarConnected && protocol >= 2
        internal val hasBluetoothMetadataBridge get() = IslandBus.state.value.statusBarConnected && protocol >= 3
        private var sent: Int? = null
        private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "Island-statusbar") }
        fun reveal(context: Context) { desired = MODE_SHOW; dispatch(context); restore(context) }
        fun audioRoutes(context: Context, targetPackage: String): List<AudioOutputRoute> {
            val binder = remote
            if (binder != null) {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                    data.writeString(targetPackage)
                    if (binder.transact(3, data, reply, 0)) {
                        reply.readException()
                        val count = reply.readInt()
                        val list = ArrayList<AudioOutputRoute>(count)
                        for (i in 0 until count) {
                            list += AudioOutputRoute(
                                id = reply.readString() ?: "",
                                name = reply.readString() ?: "",
                                type = reply.readInt(),
                                selected = reply.readInt() != 0,
                                connected = reply.readInt() != 0,
                            )
                        }
                        if (list.isNotEmpty()) {
                            return list.sortedWith(compareByDescending<AudioOutputRoute> { it.selected }.thenByDescending { it.connected }.thenBy { it.type == 2 })
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }
            val audio = context.getSystemService(AudioManager::class.java) ?: return emptyList()
            val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val seen = HashSet<String>()
            val fallback = ArrayList<AudioOutputRoute>()
            for (d in devices) {
                val kind = when (d.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 2
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> 3
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 8
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> 22
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> 26
                    else -> continue
                }
                val label = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: when (kind) {
                    2 -> "スマートフォン"
                    3 -> "有線イヤホン"
                    22 -> "USBオーディオ"
                    else -> "Bluetoothデバイス"
                }
                if (seen.add("$kind:$label")) {
                    fallback += AudioOutputRoute("local:${d.id}", label, kind, selected = false, connected = true)
                }
            }
            return fallback
        }
        fun selectAudioRoute(targetPackage: String, routeId: String): Boolean {
            val binder = remote ?: return false
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                data.writeString(targetPackage)
                data.writeString(routeId)
                if (!binder.transact(4, data, reply, 0)) return false
                reply.readException()
                reply.readInt() != 0
            } catch (_: Exception) {
                false
            } finally {
                data.recycle()
                reply.recycle()
            }
        }
        internal fun controlAppleMusic(token: MediaSession.Token, command: String, position: Long): Boolean {
            if (!hasMediaBridge) return false
            val binder = remote ?: return false
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                data.writeTypedObject(token, 0)
                data.writeString(command)
                data.writeLong(position)
                if (!binder.transact(5, data, reply, 0)) return false
                reply.readException()
                reply.readInt() != 0
            } catch (_: Exception) {
                false
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        internal fun bluetoothDetails(address: String, earbuds: Boolean): BluetoothDeviceDetails? {
            if (!hasBluetoothMetadataBridge) return null
            val binder = remote ?: return null
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                data.writeString(address)
                data.writeInt(if (earbuds) 1 else 0)
                if (!binder.transact(6, data, reply, 0)) return null
                reply.readException()
                val values = reply.readBundle() ?: return null
                fun level(key: String) = values.getInt(key, -1).takeIf { it in 0..100 }
                BluetoothDeviceDetails(
                    earbuds = values.getBoolean("earbuds"),
                    battery = level("battery"),
                    left = level("left"),
                    right = level("right"),
                )
            } catch (_: Exception) {
                null
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        @Synchronized fun attach(context: Context, binder: IBinder, version: Int) {
            heartbeat = SystemClock.elapsedRealtime()
            protocol = version
            if (remote != binder) {
                remote = binder; sent = null
                binder.linkToDeath({ synchronized(this) { if (remote == binder) { remote = null; protocol = 0; sent = null; restore(context); IslandBus.update { it.copy(statusBarConnected = false) } } } }, 0)
                dispatch(context, true)
            }
            if (!IslandBus.state.value.statusBarConnected) IslandBus.update { it.copy(statusBarConnected = true) }
        }
        fun dispatch(context: Context, force: Boolean = false) {
            executor.execute {
                val binder = remote ?: return@execute
                val mode = desired
                if (!force && sent == mode) return@execute
                val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
                if (mode != MODE_SHOW && !prefs.getBoolean("status_applied", false)) {
                    val baseline = Settings.Secure.getString(context.contentResolver, "icon_blacklist")
                    prefs.edit().putBoolean("status_applied", true).putBoolean("status_original_null", baseline == null).putString("status_original", baseline ?: "").commit()
                }
                val baseline = if (prefs.getBoolean("status_original_null", true)) null else prefs.getString("status_original", "")
                val parcel = Parcel.obtain()
                try {
                    parcel.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                    parcel.writeInt(mode); parcel.writeString(baseline)
                    requestedAt = SystemClock.elapsedRealtimeNanos()
                    check(binder.transact(1, parcel, null, IBinder.FLAG_ONEWAY))
                    sent = mode
                    if (mode == MODE_SHOW) restore(context)
                } catch (_: Exception) { sent = null; IslandBus.update { it.copy(statusBarConnected = false) } }
                finally { parcel.recycle() }
            }
        }
        fun restore(context: Context) {
            val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("status_applied", false)) return
            runCatching {
                val baseline = if (prefs.getBoolean("status_original_null", false)) null else prefs.getString("status_original", "")
                Settings.Secure.putString(context.contentResolver, "icon_blacklist", baseline)
                prefs.edit().putBoolean("status_applied", false).commit()
            }
        }
    }
}
class StatusBarProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "vnd.android.cursor.item/island-statusbar"
    private fun shellOnly() { check(Binder.getCallingUid() == 2000) { "Only the ADB shell helper may access this endpoint" } }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        shellOnly()
        val context = requireNotNull(context)
        when (method) {
            "attach" -> StatusBarControl.attach(context, requireNotNull(extras?.getBinder("bridge")), extras?.getInt("protocol") ?: 0)
            "applied" -> StatusBarControl.latencyMs = (SystemClock.elapsedRealtimeNanos() - StatusBarControl.requestedAt) / 1e6
            else -> throw UnsupportedOperationException()
        }
        return Bundle.EMPTY
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        shellOnly(); require(uri.path == "/control")
        val context = requireNotNull(context)
        val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
        val mode = StatusBarControl.desired
        if (mode != StatusBarControl.MODE_SHOW && !prefs.getBoolean("status_applied", false)) {
            val baseline = Settings.Secure.getString(context.contentResolver, "icon_blacklist")
            prefs.edit().putBoolean("status_applied", true).putBoolean("status_original_null", baseline == null).putString("status_original", baseline ?: "").commit()
        }
        val baseline = if (prefs.getBoolean("status_original_null", true)) "NULL" else Base64.encodeToString((prefs.getString("status_original", "") ?: "").toByteArray(), Base64.NO_WRAP)
        StatusBarControl.heartbeat = SystemClock.elapsedRealtime()
        return MatrixCursor(arrayOf("hide", "baseline")).apply { addRow(arrayOf(mode, baseline)) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()
}
class RestoreStatusBarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        StatusBarControl.restore(context)
    }
}
