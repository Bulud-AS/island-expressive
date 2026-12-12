package jp.bulud.island

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.os.Build
import android.os.SystemClock
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val BluetoothNoticeDurationMs = 3_500L
private const val BluetoothRecentNoticeDedupMs = 6_000L
private const val BluetoothDeferredWindowMs = 20_000L
private val EarSeriesPattern = Regex("""\bear\s*\(""")

data class BluetoothNotice(
    val name: String,
    val batteryPercent: Int? = null,
    val kind: BluetoothKind = BluetoothKind.Other,
    val startedAtMs: Long = SystemClock.elapsedRealtime(),
    val details: BluetoothDeviceDetails? = null,
) {
    internal val expiresAtMs get() = startedAtMs + BluetoothNoticeDurationMs
}

data class BluetoothDeviceDetails(
    val earbuds: Boolean = false,
    val battery: Int? = null,
    val left: Int? = null,
    val right: Int? = null,
)

enum class BluetoothKind(internal val label: String, internal val labelRes: Int) {
    Earbuds("イヤホン", R.string.bt_earbuds),
    Headphones("ヘッドフォン", R.string.bt_headphones),
    Speaker("スピーカー", R.string.bt_speaker),
    Audio("Bluetoothオーディオ", R.string.bt_audio),
    Other("Bluetooth機器", R.string.bt_device),
}

internal fun bluetoothKind(name: String, fallback: BluetoothKind): BluetoothKind {
    if (fallback == BluetoothKind.Speaker) return fallback
    val normalized = name.lowercase(Locale.ROOT)
    return when {
        "airpods max" in normalized || "headphone" in normalized || "ヘッドホン" in name ||
            "ヘッドフォン" in name || "wh-" in normalized -> BluetoothKind.Headphones
        "airpods" in normalized || "earbud" in normalized || "earphone" in normalized ||
            "イヤホン" in name || "buds" in normalized || "earfun" in normalized ||
            "nothing ear" in normalized || EarSeriesPattern.containsMatchIn(normalized) ||
            "wf-" in normalized || "eah-az" in normalized || "tws" in normalized -> BluetoothKind.Earbuds
        "speaker" in normalized || "スピーカー" in name || "soundlink" in normalized ||
            "soundcore" in normalized || "srs-" in normalized || "megaboom" in normalized ||
            "wonderboom" in normalized || "boombox" in normalized || "homepod" in normalized ||
            "jbl flip" in normalized || "jbl charge" in normalized || "jbl clip" in normalized ||
            "jbl go" in normalized || "jbl pulse" in normalized || "jbl xtreme" in normalized -> BluetoothKind.Speaker
        else -> fallback
    }
}

internal fun IslandState.withBluetoothNotice(notice: BluetoothNotice): IslandState {
    if (nfc != null || call?.phase == CallPhase.Ringing || preview?.call?.phase == CallPhase.Ringing) return this
    return copy(bluetoothNotice = notice)
}

internal fun hasBluetoothConnectionPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

internal class BluetoothConnectionSignals {
    private val signals = mutableMapOf<String, MutableSet<String>>()
    private val audioSignals = mutableMapOf<String, MutableSet<String>>()

    fun add(device: String, signal: String, audio: Boolean = false): Boolean {
        val current = signals.getOrPut(device) { mutableSetOf() }
        val isNew = current.isEmpty()
        current.add(signal)
        if (audio) {
            audioSignals.getOrPut(device) { mutableSetOf() }.add(signal)
        }
        return isNew
    }

    fun addAudio(device: String, signal: String): Boolean {
        val currentAudio = audioSignals.getOrPut(device) { mutableSetOf() }
        val isNewAudio = currentAudio.isEmpty()
        currentAudio.add(signal)
        signals.getOrPut(device) { mutableSetOf() }.add(signal)
        return isNewAudio
    }

    fun hasAny(device: String): Boolean = !signals[device].isNullOrEmpty()

    fun hasAudio(device: String): Boolean = !audioSignals[device].isNullOrEmpty()

    fun remove(device: String, signal: String): Boolean {
        audioSignals[device]?.let { audio ->
            audio.remove(signal)
            if (audio.isEmpty()) audioSignals.remove(device)
        }
        val current = signals[device] ?: return false
        if (!current.remove(signal) || current.isNotEmpty()) return false
        signals.remove(device)
        return true
    }

    fun removeMatching(device: String, prefix: String): Boolean {
        audioSignals[device]?.let { audio ->
            audio.removeAll { it.startsWith(prefix) }
            if (audio.isEmpty()) audioSignals.remove(device)
        }
        val current = signals[device] ?: return false
        val removed = current.removeAll { it.startsWith(prefix) }
        if (!removed || current.isNotEmpty()) return false
        signals.remove(device)
        return true
    }

    fun snapshot(): String = signals.entries.joinToString(",") { "${it.key}[${it.value.size}]" }.ifEmpty { "none" }
}

internal class BluetoothConnections(
    private val context: Context,
    private val scope: CoroutineScope,
    private val canPresent: () -> Boolean,
) : BroadcastReceiver() {
    // Android's Bluetooth service reports battery updates through this protected broadcast.
    // Devices and OEMs that omit it still get a connection notice.
    private companion object {
        const val BatteryAction = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val BatteryExtra = "android.bluetooth.device.extra.BATTERY_LEVEL"
        const val TransportExtra = "android.bluetooth.device.extra.TRANSPORT"
        const val ZeroAddress = "00:00:00:00:00:00"
    }

    private val signals = BluetoothConnectionSignals()
    private val batteryLevels = mutableMapOf<String, Int>()
    private val audioOutputs = mutableMapOf<Int, String>()
    private val presentedAtMs = mutableMapOf<String, Long>()
    private var lastNotice: Pair<String, BluetoothNotice>? = null
    private var pendingNotice: Pair<String, Job>? = null
    private data class RecentPresentation(val address: String, val name: String, val timeMs: Long)
    private var recentPresentation: RecentPresentation? = null
    private data class DeferredNotice(val address: String, val notice: BluetoothNotice, val recordedAtMs: Long)
    private var deferredNotice: DeferredNotice? = null
    @Volatile private var lastEventSummary = "none"

    fun register() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            addAction(BatteryAction)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(this, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(this, filter)
        }
    }

    fun onScreenReady() {
        val pending = deferredNotice ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - pending.recordedAtMs > BluetoothDeferredWindowMs || !signals.hasAny(pending.address)) {
            deferredNotice = null
            return
        }
        if (!canPresent()) return
        deferredNotice = null
        present(pending.address, pending.notice.copy(
            batteryPercent = batteryLevels[pending.address] ?: pending.notice.batteryPercent,
            startedAtMs = now,
        ))
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!hasBluetoothConnectionPermission(context)) return
        val device = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        } ?: return
        // Permission can be revoked between delivery and the device property reads.
        try {
            val address = device.address.uppercase(Locale.ROOT)
            val transport = intent.getIntExtra(TransportExtra, 0)
            val acl = "acl:$transport"
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    lastEventSummary = "acl_in:$address:$transport"
                    if (device.bondState == BluetoothDevice.BOND_BONDED) {
                        deviceConnected(device, acl, audio = false)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    lastEventSummary = "acl_out:$address:$transport"
                    if (transport == 0) {
                        val fullyDisconnected = signals.removeMatching(address, "acl:")
                        if (fullyDisconnected) clearDeviceState(address)
                    } else {
                        signalDisconnected(address, acl)
                    }
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                    val signal = intent.action ?: return
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    lastEventSummary = "${signal.substringAfterLast('.')}:$address:$state"
                    when (state) {
                        BluetoothProfile.STATE_CONNECTED -> deviceConnected(
                            device, signal, audio = true,
                        )
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            signalDisconnected(address, signal, audio = true)
                        }
                    }
                }
                BatteryAction -> {
                    val level = intent.getIntExtra(BatteryExtra, -1).takeIf { it in 0..100 }
                    if (level == null) {
                        batteryLevels.remove(address)
                        return
                    }
                    val previousLevel = batteryLevels.put(address, level)
                    deferredNotice?.takeIf { it.address == address }?.let { pending ->
                        deferredNotice = pending.copy(notice = pending.notice.copy(batteryPercent = level))
                    }
                    val (activeAddress, notice) = lastNotice ?: return
                    if (activeAddress == address && notice.kind == BluetoothKind.Earbuds &&
                        previousLevel != null && previousLevel > 20 && level <= 20 &&
                        context.getSharedPreferences("island", 0).getBoolean("live_low", false) && canPresent()) {
                        publish(address, notice.copy(batteryPercent = level, startedAtMs = SystemClock.elapsedRealtime(), details = null))
                        return
                    }
                    if (activeAddress != address || notice.expiresAtMs <= SystemClock.elapsedRealtime()) return
                    val updated = notice.copy(batteryPercent = level)
                    IslandBus.update { if (it.bluetoothNotice == notice) it.copy(bluetoothNotice = updated) else it }
                    lastNotice = address to updated
                }
            }
        } catch (_: SecurityException) {
            // The next audio connection can use the permission-free output callback.
        }
    }

    private fun deviceConnected(
        device: BluetoothDevice,
        signal: String,
        audio: Boolean = false,
        showConnected: Boolean = false,
    ) {
        val address = device.address.uppercase(Locale.ROOT)
        val name = device.name.orEmpty()
        val deviceClass = deviceClassKind(device, audio)
        val kind = bluetoothKind(name, deviceClass)
        val firstAudio = if (audio) signals.addAudio(address, signal) else false
        val firstSignal = if (audio) false else signals.add(address, signal, audio = false)
        val shouldTrigger = showConnected || firstAudio || firstSignal
        if (shouldTrigger) {
            val now = SystemClock.elapsedRealtime()
            if (isRecentlyPresented(address, name, now)) {
                improveKind(address, kind)
                return
            }
            if (showConnected && lastNotice?.let { it.first == address && it.second.expiresAtMs > now } == true) return
            present(address, BluetoothNotice(name.ifBlank { IslandLanguage.text(context, kind.labelRes) }, batteryLevels[address], kind))
        } else {
            improveKind(address, kind)
        }
    }

    fun showAlreadyConnectedAudio() {
        if (!hasBluetoothConnectionPermission(context)) return
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val profiles = if (Build.VERSION.SDK_INT >= 33) {
            listOf(BluetoothProfile.LE_AUDIO to BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED,
                BluetoothProfile.A2DP to BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        } else listOf(BluetoothProfile.A2DP to BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        for ((profile, signal) in profiles) {
            try {
                adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(id: Int, proxy: BluetoothProfile) {
                        try {
                            for (device in proxy.connectedDevices) {
                                deviceConnected(device, signal, audio = true, showConnected = true)
                            }
                        } catch (_: SecurityException) {
                            // The permission may have changed while opening the profile.
                        } finally {
                            adapter.closeProfileProxy(id, proxy)
                        }
                    }
                    override fun onServiceDisconnected(id: Int) = Unit
                }, profile)
            } catch (_: SecurityException) {
                // The permission may have changed before opening the profile.
            }
        }
    }

    private fun isRecentlyPresented(address: String, name: String, nowMs: Long): Boolean {
        val lastForAddress = presentedAtMs[address]
        if (lastForAddress != null && nowMs - lastForAddress < BluetoothRecentNoticeDedupMs) return true
        val recent = recentPresentation
        if (recent != null && nowMs - recent.timeMs < BluetoothRecentNoticeDedupMs) {
            if (recent.address == address) return true
            if (name.isNotBlank() && recent.name.equals(name, ignoreCase = true)) return true
        }
        return false
    }

    private fun improveKind(key: String, kind: BluetoothKind) {
        if (kind == BluetoothKind.Other) return
        val (address, notice) = lastNotice ?: return
        if (address != key || notice.kind == kind || notice.kind !in listOf(BluetoothKind.Audio, BluetoothKind.Other)) return
        val updated = notice.copy(kind = kind)
        IslandBus.update { if (it.bluetoothNotice == notice) it.copy(bluetoothNotice = updated) else it }
        lastNotice = address to updated
    }

    private fun signalDisconnected(address: String, signal: String, audio: Boolean = false) {
        val hadAudio = signals.hasAudio(address)
        val fullyDisconnected = signals.remove(address, signal)
        if (audio && hadAudio && !signals.hasAudio(address)) {
            // Allow the next audio reconnection to present even if a background BLE link stayed up.
            presentedAtMs.remove(address)
            if (recentPresentation?.address == address) recentPresentation = null
            if (deferredNotice?.address == address) deferredNotice = null
        }
        if (fullyDisconnected) {
            clearDeviceState(address)
        }
    }

    private fun clearDeviceState(address: String) {
        batteryLevels.remove(address)
        presentedAtMs.remove(address)
        if (recentPresentation?.address == address) recentPresentation = null
        if (deferredNotice?.address == address) deferredNotice = null
        pendingNotice?.takeIf { it.first == address }?.let {
            it.second.cancel()
            pendingNotice = null
        }
    }

    private fun deviceClassKind(device: BluetoothDevice?, audio: Boolean): BluetoothKind =
        when (device?.bluetoothClass?.deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES -> BluetoothKind.Headphones
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER -> BluetoothKind.Speaker
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> BluetoothKind.Audio
            else -> if (audio) BluetoothKind.Audio else BluetoothKind.Other
        }

    private fun findBondedDevice(address: String, rawName: String): BluetoothDevice? {
        if (!hasBluetoothConnectionPermission(context)) return null
        return runCatching {
            val bonded = context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            if (BluetoothAdapter.checkBluetoothAddress(address) && address != ZeroAddress) {
                bonded.firstOrNull { it.address.equals(address, ignoreCase = true) }
            } else if (rawName.isNotBlank()) {
                bonded.firstOrNull { it.name.equals(rawName, ignoreCase = true) }
            } else {
                null
            }
        }.getOrNull()
    }

    private fun resolveAudioRoute(device: AudioDeviceInfo, rawName: String, fallbackName: String): Pair<String, BluetoothDevice?> {
        val reported = device.address.uppercase(Locale.ROOT)
        val bonded = findBondedDevice(reported, rawName)
        if (BluetoothAdapter.checkBluetoothAddress(reported) && reported != ZeroAddress) {
            return reported to bonded
        }
        bonded?.address?.uppercase(Locale.ROOT)?.let { return it to bonded }
        return fallbackName to null
    }

    fun audioAdded(devices: Array<out AudioDeviceInfo>, reportConnections: Boolean) {
        for (device in devices) {
            if (!device.isSink) continue
            val routeKind = when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID -> BluetoothKind.Audio
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> BluetoothKind.Speaker
                else -> continue
            }
            val rawName = device.productName.toString().trim()
            val (key, bonded) = resolveAudioRoute(device, rawName, rawName.ifBlank { IslandLanguage.text(context, routeKind.labelRes) })
            val fallbackKind = if (routeKind == BluetoothKind.Speaker) BluetoothKind.Speaker else deviceClassKind(bonded, audio = true)
            val kind = bluetoothKind(rawName, fallbackKind)
            val name = rawName.ifBlank { IslandLanguage.text(context, kind.labelRes) }
            audioOutputs[device.id] = key
            val firstAudio = signals.addAudio(key, "output:${device.id}")
            if (reportConnections) {
                lastEventSummary = "audio_in:$key:${device.type}"
            }
            if (firstAudio && reportConnections) {
                val now = SystemClock.elapsedRealtime()
                if (!isRecentlyPresented(key, name, now)) {
                    present(key, BluetoothNotice(name, batteryLevels[key], kind))
                } else {
                    improveKind(key, kind)
                }
            } else if (reportConnections) {
                improveKind(key, kind)
            }
        }
    }

    fun audioRemoved(devices: Array<out AudioDeviceInfo>) {
        for (device in devices) {
            val key = audioOutputs.remove(device.id) ?: continue
            lastEventSummary = "audio_out:$key:${device.type}"
            signalDisconnected(key, "output:${device.id}", audio = true)
        }
    }

    private fun present(address: String, notice: BluetoothNotice) {
        val now = SystemClock.elapsedRealtime()
        if (!canPresent()) {
            deferredNotice = DeferredNotice(address, notice, now)
            return
        }
        deferredNotice = null
        presentedAtMs[address] = now
        recentPresentation = RecentPresentation(address, notice.name, now)
        pendingNotice?.second?.cancel()
        pendingNotice = null
        if (StatusBarControl.hasBluetoothMetadataBridge && BluetoothAdapter.checkBluetoothAddress(address)) {
            val lookup = scope.async(Dispatchers.IO) {
                StatusBarControl.bluetoothDetails(address, notice.kind == BluetoothKind.Earbuds)
            }
            pendingNotice = address to scope.launch {
                val details = withTimeoutOrNull(450L) { lookup.await() }
                pendingNotice = null
                if (canPresent()) publish(address, notice.copy(
                    kind = if (details?.earbuds == true) BluetoothKind.Earbuds else notice.kind,
                    batteryPercent = details?.battery ?: batteryLevels[address] ?: notice.batteryPercent,
                    startedAtMs = SystemClock.elapsedRealtime(),
                    details = details,
                ))
            }
            return
        }
        publish(address, notice)
    }

    private fun publish(address: String, notice: BluetoothNotice) {
        val now = SystemClock.elapsedRealtime()
        presentedAtMs[address] = now
        recentPresentation = RecentPresentation(address, notice.name, now)
        lastNotice = address to notice
        IslandBus.update { it.withBluetoothNotice(notice) }
    }

    fun diagnostics(): String =
        "btPerm=${hasBluetoothConnectionPermission(context)} btSignals=${signals.snapshot()} btLast=$lastEventSummary btDeferred=${deferredNotice?.address ?: "none"}"
}
