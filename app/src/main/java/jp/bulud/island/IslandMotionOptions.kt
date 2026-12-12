package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class IslandMotionSlot(
    val id: String,
    val labelRes: Int,
    val defaultPreset: IslandMotionPreset,
) {
    IslandOpen("island_open", R.string.motion_slot_open, IslandMotionPreset.Standard),
    IslandClose("island_close", R.string.motion_slot_close, IslandMotionPreset.Standard),
    OpenHeight("open_height", R.string.open_height, IslandMotionPreset.Standard),
    CloseHeight("close_height", R.string.close_height, IslandMotionPreset.Standard),
    ActivityTransition("activity_transition", R.string.motion_slot_transition, IslandMotionPreset.SpringExpressive),
    ControlsAndShapes("controls_shapes", R.string.motion_slot_controls, IslandMotionPreset.SpringExpressive);

    val prefKey: String get() = "island_motion_slot_$id"

    fun defaultConfig(): MotionCurveConfig = defaultPreset.defaultConfig()

    companion object {
        fun fromId(id: String?): IslandMotionSlot = entries.firstOrNull { it.id == id } ?: IslandOpen
    }
}

internal enum class IslandMotionPreset(
    val id: String,
    val labelRes: Int,
    val isSpring: Boolean,
) {
    Standard("standard", R.string.motion_preset_standard, false),
    Emphasized("emphasized", R.string.motion_preset_emphasized, false),
    Snappy("snappy", R.string.motion_preset_snappy, false),
    Smooth("smooth", R.string.motion_preset_smooth, false),
    Overshoot("overshoot", R.string.motion_preset_overshoot, false),
    Anticipate("anticipate", R.string.motion_preset_anticipate, false),
    SpringExpressive("spring_expressive", R.string.motion_preset_spring_expressive, true),
    SpringBouncy("spring_bouncy", R.string.motion_preset_spring_bouncy, true);

    fun defaultConfig(): MotionCurveConfig = when (this) {
        Standard -> MotionCurveConfig.Bezier(this, 0.20f, 0.00f, 0.00f, 1.00f, 1.00f)
        Emphasized -> MotionCurveConfig.Bezier(this, 0.05f, 0.70f, 0.10f, 1.00f, 1.15f)
        Snappy -> MotionCurveConfig.Bezier(this, 0.14f, 0.00f, 0.00f, 1.00f, 0.72f)
        Smooth -> MotionCurveConfig.Bezier(this, 0.34f, 0.00f, 0.18f, 1.00f, 1.28f)
        Overshoot -> MotionCurveConfig.Bezier(this, 0.22f, 1.24f, 0.36f, 1.00f, 1.05f)
        Anticipate -> MotionCurveConfig.Bezier(this, 0.38f, -0.26f, 0.18f, 1.20f, 1.15f)
        SpringExpressive -> MotionCurveConfig.SpringPhysics(this, dampingRatio = 0.64f, stiffness = 460f)
        SpringBouncy -> MotionCurveConfig.SpringPhysics(this, dampingRatio = 0.48f, stiffness = 360f)
    }

    companion object {
        fun fromId(id: String?): IslandMotionPreset? = entries.firstOrNull { it.id == id }
    }
}

internal sealed interface MotionCurveConfig {
    val basePreset: IslandMotionPreset
    val isCustomized: Boolean

    data class Bezier(
        override val basePreset: IslandMotionPreset,
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val durationScale: Float = 1f,
    ) : MotionCurveConfig {
        fun clamped(): Bezier = Bezier(
            basePreset = basePreset,
            x1 = x1.coerceIn(0f, 1f),
            y1 = y1.coerceIn(-0.45f, 1.55f),
            x2 = x2.coerceIn(0f, 1f),
            y2 = y2.coerceIn(-0.45f, 1.55f),
            durationScale = durationScale.coerceIn(0.4f, 2.0f),
        )

        override val isCustomized: Boolean
            get() {
                val def = basePreset.defaultConfig() as? Bezier ?: return true
                val c = clamped()
                return abs(c.x1 - def.x1) >= 0.01f ||
                    abs(c.y1 - def.y1) >= 0.01f ||
                    abs(c.x2 - def.x2) >= 0.01f ||
                    abs(c.y2 - def.y2) >= 0.01f ||
                    abs(c.durationScale - def.durationScale) >= 0.02f
            }

        val hasOvershoot: Boolean
            get() = y1 > 1.01f || y2 > 1.01f || y1 < -0.01f || y2 < -0.01f

        fun summary(): String {
            val c = clamped()
            return String.format(
                Locale.US,
                "cubic-bezier(%.2f, %.2f, %.2f, %.2f) · %.2fx",
                c.x1, c.y1, c.x2, c.y2, c.durationScale,
            )
        }
    }

    data class SpringPhysics(
        override val basePreset: IslandMotionPreset,
        val dampingRatio: Float,
        val stiffness: Float,
    ) : MotionCurveConfig {
        fun clamped(): SpringPhysics = SpringPhysics(
            basePreset = basePreset,
            dampingRatio = dampingRatio.coerceIn(0.36f, 1.0f),
            stiffness = stiffness.coerceIn(140f, 1200f),
        )

        override val isCustomized: Boolean
            get() {
                val def = basePreset.defaultConfig() as? SpringPhysics ?: return true
                val c = clamped()
                return abs(c.dampingRatio - def.dampingRatio) >= 0.01f ||
                    abs(c.stiffness - def.stiffness) >= 5f
            }

        fun summary(): String {
            val c = clamped()
            return String.format(
                Locale.US,
                "spring(damping = %.2f, stiffness = %d)",
                c.dampingRatio, c.stiffness.roundToInt(),
            )
        }
    }

    fun hasPossibleOvershoot(): Boolean = when (this) {
        is Bezier -> clamped().hasOvershoot
        is SpringPhysics -> clamped().dampingRatio < 0.98f
    }

    fun <T> toSpatialSpec(baseDurationMs: Int = 280, reduced: Boolean = false): FiniteAnimationSpec<T> {
        if (reduced) return snap()
        return when (this) {
            is Bezier -> {
                val c = clamped()
                val duration = (baseDurationMs * c.durationScale).roundToInt().coerceIn(80, 1200)
                tween(durationMillis = duration, easing = CubicBezierEasing(c.x1, c.y1, c.x2, c.y2))
            }
            is SpringPhysics -> {
                val c = clamped()
                spring(dampingRatio = c.dampingRatio, stiffness = c.stiffness)
            }
        }
    }

    /**
     * Non-overshooting animation spec safe for colors, alphas, and bounded progress values.
     */
    fun <T> toEffectsSpec(baseDurationMs: Int = 220, reduced: Boolean = false): FiniteAnimationSpec<T> {
        if (reduced) return snap()
        return when (this) {
            is Bezier -> {
                val c = clamped()
                val duration = (baseDurationMs * c.durationScale).roundToInt().coerceIn(70, 900)
                tween(
                    durationMillis = duration,
                    easing = CubicBezierEasing(c.x1, c.y1.coerceIn(0f, 1f), c.x2, c.y2.coerceIn(0f, 1f)),
                )
            }
            is SpringPhysics -> {
                val c = clamped()
                spring(dampingRatio = 1f, stiffness = (c.stiffness * 1.15f).coerceIn(220f, 1600f))
            }
        }
    }

    fun evaluateAt(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return when (this) {
            is Bezier -> {
                val c = clamped()
                evaluateCubicBezier(t, c.x1, c.y1, c.x2, c.y2)
            }
            is SpringPhysics -> {
                val c = clamped()
                evaluateSpringResponse(t, c.dampingRatio, c.stiffness)
            }
        }
    }

    fun serialize(): String = when (this) {
        is Bezier -> {
            val c = clamped()
            String.format(
                Locale.US,
                "bezier:%s|%.3f,%.3f,%.3f,%.3f,%.3f",
                c.basePreset.id, c.x1, c.y1, c.x2, c.y2, c.durationScale,
            )
        }
        is SpringPhysics -> {
            val c = clamped()
            String.format(
                Locale.US,
                "spring:%s|%.3f,%.1f",
                c.basePreset.id, c.dampingRatio, c.stiffness,
            )
        }
    }

    companion object {
        fun parse(raw: String?, fallbackSlot: IslandMotionSlot): MotionCurveConfig {
            if (raw.isNullOrBlank()) return fallbackSlot.defaultConfig()
            if (raw.startsWith("bezier:")) {
                val payload = raw.removePrefix("bezier:")
                val sep = payload.indexOf('|')
                val presetId = if (sep >= 0) payload.substring(0, sep) else payload
                val preset = IslandMotionPreset.fromId(presetId)?.takeIf { !it.isSpring }
                    ?: IslandMotionPreset.Standard
                if (sep < 0) return preset.defaultConfig()
                val parts = payload.substring(sep + 1).split(',')
                if (parts.size < 5) return preset.defaultConfig()
                val def = preset.defaultConfig() as Bezier
                return Bezier(
                    basePreset = preset,
                    x1 = parts[0].toFloatOrNull() ?: def.x1,
                    y1 = parts[1].toFloatOrNull() ?: def.y1,
                    x2 = parts[2].toFloatOrNull() ?: def.x2,
                    y2 = parts[3].toFloatOrNull() ?: def.y2,
                    durationScale = parts[4].toFloatOrNull() ?: def.durationScale,
                ).clamped()
            }
            if (raw.startsWith("spring:")) {
                val payload = raw.removePrefix("spring:")
                val sep = payload.indexOf('|')
                val presetId = if (sep >= 0) payload.substring(0, sep) else payload
                val preset = IslandMotionPreset.fromId(presetId)?.takeIf { it.isSpring }
                    ?: IslandMotionPreset.SpringExpressive
                if (sep < 0) return preset.defaultConfig()
                val parts = payload.substring(sep + 1).split(',')
                if (parts.size < 2) return preset.defaultConfig()
                val def = preset.defaultConfig() as SpringPhysics
                return SpringPhysics(
                    basePreset = preset,
                    dampingRatio = parts[0].toFloatOrNull() ?: def.dampingRatio,
                    stiffness = parts[1].toFloatOrNull() ?: def.stiffness,
                ).clamped()
            }
            return fallbackSlot.defaultConfig()
        }
    }
}

/**
 * Evaluates a standard CSS/Compose cubic-bezier(x1, y1, x2, y2) curve for x = [t] in 0..1.
 */
internal fun evaluateCubicBezier(t: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
    val x = t.coerceIn(0f, 1f)
    if (x <= 0f) return 0f
    if (x >= 1f) return 1f
    var lo = 0f
    var hi = 1f
    var u = x
    repeat(18) {
        val bx = sampleBezierAxis(u, x1, x2)
        if (bx < x) lo = u else hi = u
        u = (lo + hi) * 0.5f
    }
    return sampleBezierAxis(u, y1, y2)
}

private fun sampleBezierAxis(u: Float, p1: Float, p2: Float): Float {
    val inv = 1f - u
    return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
}

/**
 * Maps a vertical midpoint/intensity control value [targetMidY] in -0.20..1.40
 * smoothly and monotonically onto CubicBezier (y1, y2) while keeping x1/x2 intact:
 * - 0.50 -> neutral standard (y1 = 0.00, y2 = 1.00)
 * - > 0.50 -> stronger initial punch -> overshoot bounce above 1.00
 * - < 0.50 -> gentler ease-in -> anticipation dip below 0.00
 */
internal fun applyBezierVerticalIntensity(
    bezier: MotionCurveConfig.Bezier,
    targetMidY: Float,
): MotionCurveConfig.Bezier {
    val m = targetMidY.coerceIn(-0.20f, 1.40f)
    val (y1, y2) = when {
        m >= 1.00f -> {
            val k = ((m - 1.00f) / 0.40f).coerceIn(0f, 1f)
            (0.85f + 0.65f * k) to (1.00f + 0.24f * k)
        }
        m >= 0.50f -> {
            val k = ((m - 0.50f) / 0.50f).coerceIn(0f, 1f)
            (0.85f * k) to 1.00f
        }
        m >= 0.15f -> {
            val k = ((m - 0.15f) / 0.35f).coerceIn(0f, 1f)
            0.00f to (0.15f + 0.85f * k)
        }
        else -> {
            val k = ((0.15f - m) / 0.35f).coerceIn(0f, 1f)
            (-0.42f * k) to (0.15f * (1f - k))
        }
    }
    return bezier.copy(
        y1 = (y1 * 100f).roundToInt() / 100f,
        y2 = (y2 * 100f).roundToInt() / 100f,
    ).clamped()
}

/**
 * Evaluates a unit-step damped spring over a normalized 0..1 graph time window (~0.65s).
 */
internal fun evaluateSpringResponse(progress: Float, dampingRatio: Float, stiffness: Float): Float {
    val tNorm = progress.coerceIn(0f, 1f)
    if (tNorm <= 0f) return 0f
    val omega = sqrt(stiffness.coerceIn(100f, 2000f).toDouble())
    val zeta = dampingRatio.coerceIn(0.30f, 1.0f).toDouble()
    // Choose a window length where the spring visibly settles cleanly across the graph width.
    val horizonSec = (4.6 / (zeta * omega)).coerceIn(0.28, 0.85)
    val t = tNorm * horizonSec
    val value = if (zeta < 0.999) {
        val omegaD = omega * sqrt(1.0 - zeta * zeta)
        val decay = exp(-zeta * omega * t)
        1.0 - decay * (cos(omegaD * t) + (zeta / sqrt(1.0 - zeta * zeta)) * sin(omegaD * t))
    } else {
        1.0 - exp(-omega * t) * (1.0 + omega * t)
    }
    return value.toFloat()
}

internal data class IslandMotionOptions(
    val dropIn: Boolean = false,
    val perspective: Boolean = false,
    val separateHeight: Boolean = false,
    val slots: Map<IslandMotionSlot, MotionCurveConfig> = emptyMap(),
) {
    fun configFor(slot: IslandMotionSlot): MotionCurveConfig =
        slots[slot] ?: slot.defaultConfig()

    fun isSlotCustomized(slot: IslandMotionSlot): Boolean =
        configFor(slot) != slot.defaultConfig()

    val hasAnyOverride: Boolean
        get() = dropIn || perspective || separateHeight || IslandMotionSlot.entries.any { isSlotCustomized(it) }

    companion object {
        fun from(prefs: SharedPreferences): IslandMotionOptions = IslandMotionOptions(
            dropIn = prefs.getBoolean("island_motion_drop_in", false),
            perspective = prefs.getBoolean("island_motion_perspective", false),
            separateHeight = prefs.getBoolean("island_motion_separate_height", false),
            slots = IslandMotionSlot.entries.associateWith { slot ->
                MotionCurveConfig.parse(prefs.getString(slot.prefKey, null), slot)
            }
        )
    }
}

internal object IslandMotionPreferences {
    private val mutable = MutableStateFlow(IslandMotionOptions())
    val options: StateFlow<IslandMotionOptions> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key.startsWith("island_motion_")) {
            mutable.value = IslandMotionOptions.from(shared)
        }
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = IslandMotionOptions.from(shared)
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setSlotConfig(shared: SharedPreferences, slot: IslandMotionSlot, config: MotionCurveConfig) {
        shared.edit().putString(slot.prefKey, config.serialize()).apply()
        mutable.value = IslandMotionOptions.from(shared)
    }

    fun selectPreset(shared: SharedPreferences, slot: IslandMotionSlot, preset: IslandMotionPreset) {
        setSlotConfig(shared, slot, preset.defaultConfig())
    }

    fun applyToAll(shared: SharedPreferences, config: MotionCurveConfig) {
        val serialized = config.serialize()
        shared.edit().apply {
            for (slot in IslandMotionSlot.entries) {
                putString(slot.prefKey, serialized)
            }
        }.apply()
        mutable.value = IslandMotionOptions.from(shared)
    }

    fun resetSlotToPreset(shared: SharedPreferences, slot: IslandMotionSlot) {
        val current = IslandMotionOptions.from(shared).configFor(slot)
        setSlotConfig(shared, slot, current.basePreset.defaultConfig())
    }

    fun resetDefaults(shared: SharedPreferences) {
        shared.edit().apply {
            remove("island_motion_drop_in")
            remove("island_motion_perspective")
            remove("island_motion_separate_height")
            for (slot in IslandMotionSlot.entries) {
                remove(slot.prefKey)
            }
        }.apply()
        mutable.value = IslandMotionOptions.from(shared)
    }
}
