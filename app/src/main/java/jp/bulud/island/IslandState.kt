package jp.bulud.island

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow

data class IslandState(
    val title: String = "",
    val localizedTrackTitle: String = "",
    val lyricAlternateTitle: String = "",
    val appleCatalogId: String? = null,
    val lyricClock: LyricClock? = null,
    val albumTitle: String = "",
    val artist: String = "",
    val composer: String = "",
    val playing: Boolean = false,
    val artwork: Bitmap? = null,
    val levels: List<Float> = List(9) { 0f },
    val overlay: Boolean = false,
    val capture: Boolean = false,
    val source: String = "",
    val message: String = "",
    val position: Long = 0,
    val duration: Long = 0,
    val local: Boolean = false,
    val statusBarConnected: Boolean = false,
    val analysisFps: Float = 0f,
    val sourcePackage: String = "",
    val mediaRevision: Long = 0,
    val spectrumTrackChangedAtMs: Long = 0,
    val foregroundPackage: String = "",
    val canSeek: Boolean = false,
    val canSkipPrevious: Boolean = false,
    val canSkipNext: Boolean = false,
    val charging: Boolean = false,
    val batteryLevel: Int = 0,
    val chargingBanner: ChargingBanner? = null,
    val expanded: Boolean = false,
    val navigation: NavigationState = NavigationState(),
    val clocks: List<ClockActivity> = emptyList(),
    val call: CallActivity? = null,
    val preview: IslandPreview? = null,
    val live: List<LiveItem> = emptyList(),
    val tools: List<LiveItem> = emptyList(),
    val priority: List<String> = emptyList(),
    val nfc: NfcNotice? = null,
    val bluetoothNotice: BluetoothNotice? = null,
) {
    val trackTitleForDisplay: String
        get() = if (preview?.music == null && !local && sourcePackage == MusicListener.AppleMusicPackage) {
            localizedTrackTitle.ifBlank { title }
        } else title
}

object IslandBus {
    val state = MutableStateFlow(IslandState())
    val zeroLevels = List(9) { 0f }
    val levels = MutableStateFlow(zeroLevels)
    val analysisFps = MutableStateFlow(0f)
    internal val collapseRequests = MutableSharedFlow<DismissRequest>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val foregroundTimeline = ForegroundTimeline()
    val foregroundEventTime get() = foregroundTimeline.latestTime
    @Synchronized fun update(transform: (IslandState) -> IslandState) {
        var shouldClearLevels = false
        state.update { old ->
            val next = transform(old)
            if (next.spectrumTrackChangedAtMs != old.spectrumTrackChangedAtMs) shouldClearLevels = true
            if (next.playing) next else {
                if (!next.capture) shouldClearLevels = true
                next.copy(levels = zeroLevels)
            }
        }
        if (shouldClearLevels && levels.value != zeroLevels) {
            levels.value = zeroLevels
        }
    }
    @Synchronized fun updateLevels(next: List<Float>, expectedTrackChangeMs: Long? = null) {
        val current = state.value
        if (expectedTrackChangeMs != null && current.spectrumTrackChangedAtMs != expectedTrackChangeMs) return
        levels.value = if (current.playing || current.capture) next else zeroLevels
    }
    fun updateAnalysisFps(fps: Float) {
        analysisFps.value = fps.coerceAtLeast(0f)
    }
    fun silence() {
        levels.value = zeroLevels
        analysisFps.value = 0f
    }
    @Synchronized fun foreground(packageName: String, eventTime: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        if (!foregroundTimeline.accept(packageName, eventTime)) return false
        if (packageName == state.value.foregroundPackage) return true
        update { it.copy(foregroundPackage = packageName) }
        collapseRequests.tryEmit(DismissRequest(eventTime))
        return true
    }
}
