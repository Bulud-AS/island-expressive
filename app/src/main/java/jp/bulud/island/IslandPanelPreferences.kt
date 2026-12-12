package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.min

internal const val DefaultIslandRoundness = 100f
internal val IslandRoundnessRange = 0f..150f
internal data class IslandRoundness(val compact: Float = DefaultIslandRoundness, val expanded: Float = DefaultIslandRoundness, val continuous: Boolean = false) {
    fun atExpansion(progress: Float): Float = compact + (expanded - compact) * progress.coerceIn(0f, 1f)
}
internal fun resolveIslandRoundness(legacy: Float, compact: Float?, expanded: Float?) =
    IslandRoundness(clampIslandRoundness(compact ?: legacy), clampIslandRoundness(expanded ?: legacy))
internal enum class MusicAccessory { Output, Queue }

internal fun clampIslandRoundness(value: Float): Float =
    if (value.isFinite()) value.coerceIn(IslandRoundnessRange) else DefaultIslandRoundness

internal fun entranceDiameter(cutoutWidth: Int, availableDepth: Int, height: Int, width: Int): Int =
    minOf(cutoutWidth, availableDepth, height, width).coerceAtLeast(1)

internal fun islandPanelRadius(width: Float, height: Float, baseRadius: Float, roundness: Float): Float =
    (baseRadius * clampIslandRoundness(roundness) / 100f).coerceIn(0f, min(width, height).coerceAtLeast(0f) / 2f)

internal fun visibleMusicAccessories(
    configured: Set<MusicAccessory>, queueAvailable: Boolean,
): List<MusicAccessory> = MusicAccessory.entries.filter {
    it in configured && when (it) {
        MusicAccessory.Output -> true
        MusicAccessory.Queue -> queueAvailable
    }
}

internal fun musicAccessoryHeight(contentWidthDp: Float, panels: List<MusicAccessory>, outputCount: Int): Float {
    if (panels.isEmpty()) return 64f
    val output = if (MusicAccessory.Output in panels) when (outputCount) {
        0, 1 -> 132f
        2 -> 188f
        else -> 244f
    } else 0f
    val queue = if (MusicAccessory.Queue in panels) 224f else 0f
    val main = if (output > 0f && queue > 0f && canSplitMusicAccessoryPanel(contentWidthDp, 2)) {
        maxOf(output, queue)
    } else output + queue
    return main
}

internal object IslandPanelPreferences {
    const val Continuous = "island_continuous_corners"
    private const val LegacyRadius = "island_roundness"
    private const val CompactRadius = "island_roundness_compact"
    private const val ExpandedRadius = "island_roundness_expanded"
    const val Panels = "music_accessory_panels"
    private val defaults = MusicAccessory.entries.toSet()
    private val roundnessState = MutableStateFlow(IslandRoundness())
    private val musicPanelsState = MutableStateFlow(defaults)
    val roundness: StateFlow<IslandRoundness> = roundnessState
    val musicPanels: StateFlow<Set<MusicAccessory>> = musicPanelsState
    private var bound: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == Continuous || key == LegacyRadius || key == CompactRadius || key == ExpandedRadius || key == Panels) read(prefs)
    }

    fun bind(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        if (prefs === bound) return
        bound?.unregisterOnSharedPreferenceChangeListener(listener)
        bound = prefs
        prefs.registerOnSharedPreferenceChangeListener(listener)
        read(prefs)
    }

    private fun read(prefs: SharedPreferences) {
        roundnessState.value = resolveIslandRoundness(
            prefs.getFloat(LegacyRadius, DefaultIslandRoundness),
            CompactRadius.takeIf(prefs::contains)?.let { prefs.getFloat(it, DefaultIslandRoundness) },
            ExpandedRadius.takeIf(prefs::contains)?.let { prefs.getFloat(it, DefaultIslandRoundness) },
        ).copy(continuous = prefs.getBoolean(Continuous, false))
        val stored = prefs.getStringSet(Panels, null)
        musicPanelsState.value = if (stored == null) defaults else MusicAccessory.entries.filter { it.name in stored }.toSet()
    }

    fun setRoundness(prefs: SharedPreferences, expanded: Boolean, value: Float) {
        prefs.edit().putFloat(if (expanded) ExpandedRadius else CompactRadius, clampIslandRoundness(value)).apply()
        read(prefs)
    }

    fun resetRoundness(prefs: SharedPreferences) {
        prefs.edit().remove(Continuous).remove(LegacyRadius).remove(CompactRadius).remove(ExpandedRadius).apply()
        read(prefs)
    }

    fun setPanel(prefs: SharedPreferences, panel: MusicAccessory, enabled: Boolean) {
        val next = if (enabled) musicPanels.value + panel else musicPanels.value - panel
        prefs.edit().putStringSet(Panels, next.map { it.name }.toSet()).apply()
        read(prefs)
    }
}
