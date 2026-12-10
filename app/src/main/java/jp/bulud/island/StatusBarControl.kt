package jp.bulud.island

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSession
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Base64
import java.util.concurrent.Executors

data class AudioOutputRoute(val id: String, val name: String, val type: Int, val selected: Boolean, val connected: Boolean)

/** Fixed HIDE/SHOW Binder messages to the ADB shell helper; no periodic process launches. */
class StatusBarControl(private val context: Context) {
    init { restore(context); desired = MODE_SHOW }
    fun sync(overlay: Boolean, hideAll: Boolean = false, overlapFlags: Int = 0) {
        val hideIcons = context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("hide_status_icons", true)
        val next = when {
            !overlay -> MODE_SHOW
            hideAll -> MODE_HIDE_ALL
            hideIcons -> MODE_TRIM or (overlapFlags and OVERLAP_FLAGS_MASK)
            else -> MODE_SHOW
        }
        if (desired != next) { desired = next; dispatch(context) }
    }
    fun close() { desired = MODE_SHOW; dispatch(context); restore(context) }
    companion object {
        const val MODE_SHOW = 0
        const val MODE_TRIM = 1
        const val MODE_HIDE_ALL = 2
        const val FLAG_HIDE_WIFI = 0x10
        const val FLAG_HIDE_MOBILE = 0x20
        const val FLAG_HIDE_BATTERY = 0x40
        const val FLAG_HIDE_CLOCK = 0x80
        private const val OVERLAP_FLAGS_MASK = FLAG_HIDE_WIFI or FLAG_HIDE_MOBILE or FLAG_HIDE_BATTERY or FLAG_HIDE_CLOCK
        @Volatile var desired = MODE_SHOW
        @Volatile var heartbeat = 0L
        @Volatile var latencyMs = 0.0
        @Volatile var requestedAt = 0L
        private var remote: IBinder? = null
        @Volatile private var protocol = 0
        internal val hasMediaBridge get() = IslandBus.state.value.statusBarConnected && protocol >= 2
        internal val hasBluetoothMetadataBridge get() = IslandBus.state.value.statusBarConnected && protocol >= 3
        internal val hasStatusBarSyncBridge get() = IslandBus.state.value.statusBarConnected && protocol >= 5
        private val fallbackKeep = setOf("clock", "wifi", "mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri", "battery")
        private val mobileSlots = listOf("mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri")

        internal fun overlapHideFlags(
            leftClearanceDp: Float,
            rightClearanceDp: Float,
            showClockSeconds: Boolean,
            showBatteryPercent: Boolean,
            hasCellularIcon: Boolean,
        ): Int {
            var flags = 0
            val clockThreshold = if (showClockSeconds) 88f else 70f
            if (leftClearanceDp < clockThreshold) flags = flags or FLAG_HIDE_CLOCK

            val batteryThreshold = 20f + if (showBatteryPercent) 44f else 24f
            val mobileThreshold = batteryThreshold + if (hasCellularIcon) 30f else 0f
            val wifiThreshold = mobileThreshold + 24f

            if (rightClearanceDp < wifiThreshold) flags = flags or FLAG_HIDE_WIFI
            if (hasCellularIcon && rightClearanceDp < mobileThreshold) flags = flags or FLAG_HIDE_MOBILE
            if (rightClearanceDp < batteryThreshold) flags = flags or FLAG_HIDE_BATTERY
            return flags
        }

        internal fun overlapHideFlagsFor(context: Context, leftClearanceDp: Float, rightClearanceDp: Float): Int {
            val resolver = context.contentResolver
            val clockSeconds = runCatching { Settings.Secure.getInt(resolver, "clock_seconds", 0) != 0 }.getOrDefault(false)
            val batteryPercent = runCatching { Settings.System.getInt(resolver, "status_bar_show_battery_percent", 0) != 0 }.getOrDefault(false)
            val airplane = runCatching { Settings.Global.getInt(resolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0 }.getOrDefault(false)
            val hasCellular = !airplane && runCatching {
                context.getSystemService(TelephonyManager::class.java)?.simState == TelephonyManager.SIM_STATE_READY
            }.getOrDefault(false)
            return overlapHideFlags(
                leftClearanceDp = leftClearanceDp,
                rightClearanceDp = rightClearanceDp,
                showClockSeconds = clockSeconds,
                showBatteryPercent = batteryPercent,
                hasCellularIcon = hasCellular,
            )
        }
        private val fallbackSlots = listOf(
            "alarm_clock", "alarm", "rotate", "headset", "earphone", "data_saver", "ime",
            "sync_failing", "sync_active", "nfc", "felica_lock", "tty", "speakerphone",
            "secure", "managed_profile", "cast", "vpn", "bluetooth", "camera", "microphone",
            "location", "mute", "vibrate", "volume", "zen", "network_speed", "networkspeed",
            "speed", "active_stylus", "ims", "volte", "vowifi", "hd", "5g", "signal",
            "ethernet", "hotspot", "airplane", "sensors_off", "eyes_protect", "eye_comfort",
            "power_saver", "do_not_disturb", "battery_percent",
            "clock", "wifi", "mobile", "phone_signal", "phone_evdo_signal", "data_connection", "cdma_eri", "battery",
        )
        internal fun shouldClearStatusApplied(putSucceeded: Boolean, baseline: String?, actualAfter: String?): Boolean =
            putSucceeded && (actualAfter == baseline || (baseline == null && actualAfter.isNullOrEmpty()))

        internal fun shutdownBridge(context: Context, revokePermission: Boolean): Pair<Boolean, Boolean> {
            val binder = synchronized(this) { remote }
            desired = MODE_SHOW
            if (binder == null) {
                restore(context)
                return Pair(false, false)
            }
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                data.writeInt(if (revokePermission) 1 else 0)
                val ok = binder.transact(7, data, reply, 0)
                if (!ok) return Pair(false, false)
                reply.readException()
                val revoked = reply.readInt() != 0
                synchronized(this) {
                    if (remote == binder) {
                        remote = null
                        protocol = 0
                        sent = null
                    }
                }
                IslandBus.update { it.copy(statusBarConnected = false) }
                verifyAndClearStatusApplied(context)
                Pair(true, revoked)
            } catch (_: Exception) {
                Pair(false, false)
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        private fun verifyAndClearStatusApplied(context: Context): Boolean {
            val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("status_applied", false)) return true
            val baseline = if (prefs.getBoolean("status_original_null", false)) null else prefs.getString("status_original", "")
            val actual = runCatching { Settings.Secure.getString(context.contentResolver, "icon_blacklist") }.getOrNull()
            if (shouldClearStatusApplied(true, baseline, actual)) {
                prefs.edit().putBoolean("status_applied", false).commit()
                return true
            }
            return false
        }

        fun onApplied(context: Context, mode: Int?) {
            latencyMs = (SystemClock.elapsedRealtimeNanos() - requestedAt) / 1e6
            if (mode == MODE_SHOW) verifyAndClearStatusApplied(context)
        }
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
                val label = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: IslandLanguage.text(
                    context,
                    when (kind) {
                        2 -> R.string.device_smartphone
                        3 -> R.string.device_wired_earphones
                        22 -> R.string.device_usb_audio
                        else -> R.string.bt_device
                    },
                )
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

        @Synchronized fun attach(context: Context, binder: IBinder, version: Int, reportedMode: Int? = null) {
            heartbeat = SystemClock.elapsedRealtime()
            protocol = version
            val wasConnected = IslandBus.state.value.statusBarConnected
            val binderChanged = remote != binder
            if (binderChanged) {
                remote = binder; sent = null
                binder.linkToDeath({
                    synchronized(this) {
                        if (remote == binder) {
                            remote = null; protocol = 0; sent = null
                            if (desired == MODE_SHOW) restore(context) else dispatch(context, true)
                            IslandBus.update { it.copy(statusBarConnected = false) }
                        }
                    }
                }, 0)
            }
            if (!wasConnected) IslandBus.update { it.copy(statusBarConnected = true) }
            val needsSync = binderChanged || !wasConnected || (reportedMode != null && reportedMode != desired) || sent != desired
            if (needsSync) dispatch(context, true)
        }
        private fun applyDirectIconBlacklist(context: Context, mode: Int, baseline: String?) {
            if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return
            runCatching {
                val baseMode = mode and 0x0F
                val extraFlags = mode and 0x0F.inv()
                if (baseMode == MODE_SHOW) {
                    restore(context)
                    return
                }
                val blocked = LinkedHashSet<String>()
                baseline?.split(',')?.forEach { part ->
                    val trimmed = part.trim()
                    if (trimmed.isNotEmpty()) blocked.add(trimmed)
                }
                blocked.addAll(fallbackSlots)
                if (baseMode == MODE_HIDE_ALL) {
                    blocked.addAll(fallbackKeep)
                } else {
                    blocked.removeAll(fallbackKeep)
                    if (extraFlags and FLAG_HIDE_WIFI != 0) blocked.add("wifi")
                    if (extraFlags and FLAG_HIDE_MOBILE != 0) blocked.addAll(mobileSlots)
                    if (extraFlags and FLAG_HIDE_BATTERY != 0) blocked.add("battery")
                    if (extraFlags and FLAG_HIDE_CLOCK != 0) blocked.add("clock")
                }
                Settings.Secure.putString(context.contentResolver, "icon_blacklist", blocked.joinToString(","))
                sent = mode
            }
        }
        fun dispatch(context: Context, force: Boolean = false) {
            executor.execute {
                val mode = desired
                val binder = remote
                val wireMode = if (binder != null && protocol < 5) (mode and 0x0F) else mode
                if (!force && sent == wireMode) return@execute
                val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
                if ((wireMode and 0x0F) != MODE_SHOW && !prefs.getBoolean("status_applied", false)) {
                    val baseline = Settings.Secure.getString(context.contentResolver, "icon_blacklist")
                    prefs.edit().putBoolean("status_applied", true).putBoolean("status_original_null", baseline == null).putString("status_original", baseline ?: "").commit()
                }
                val baseline = if (prefs.getBoolean("status_original_null", true)) null else prefs.getString("status_original", "")
                if (binder == null) {
                    applyDirectIconBlacklist(context, mode, baseline)
                    return@execute
                }
                val parcel = Parcel.obtain()
                try {
                    parcel.writeInterfaceToken("jp.bulud.island.STATUS_BAR")
                    parcel.writeInt(wireMode); parcel.writeString(baseline)
                    requestedAt = SystemClock.elapsedRealtimeNanos()
                    check(binder.transact(1, parcel, null, IBinder.FLAG_ONEWAY))
                    sent = wireMode
                } catch (_: Exception) {
                    sent = null
                    IslandBus.update { it.copy(statusBarConnected = false) }
                    applyDirectIconBlacklist(context, mode, baseline)
                } finally {
                    parcel.recycle()
                }
            }
        }
        fun restore(context: Context): Boolean {
            val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("status_applied", false)) return true
            val baseline = if (prefs.getBoolean("status_original_null", false)) null else prefs.getString("status_original", "")
            val alreadyRestored = runCatching {
                val current = Settings.Secure.getString(context.contentResolver, "icon_blacklist")
                shouldClearStatusApplied(true, baseline, current)
            }.getOrDefault(false)
            if (alreadyRestored) {
                prefs.edit().putBoolean("status_applied", false).commit()
                return true
            }
            if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
            return runCatching {
                val wrote = Settings.Secure.putString(context.contentResolver, "icon_blacklist", baseline)
                val actual = Settings.Secure.getString(context.contentResolver, "icon_blacklist")
                val verified = shouldClearStatusApplied(wrote, baseline, actual)
                if (verified) prefs.edit().putBoolean("status_applied", false).commit()
                verified
            }.getOrDefault(false)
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
            "attach" -> StatusBarControl.attach(
                context,
                requireNotNull(extras?.getBinder("bridge")),
                extras?.getInt("protocol") ?: 0,
                if (extras?.containsKey("mode") == true) extras.getInt("mode") else null,
            )
            "applied" -> StatusBarControl.onApplied(
                context,
                if (extras?.containsKey("mode") == true) extras.getInt("mode") else null,
            )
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
        MusicListener.rebindIfGranted(context)
        IslandService.restoreIfRequested(context)
    }
}
