package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max
import kotlin.math.roundToInt

enum class PerformanceMode(
    val id: String,
    val labelRes: Int,
    val descriptionRes: Int,
    val maxFftFps: Int,
    val targetCaptureSize: Int,
    val allowAurora: Boolean,
    val allowBlur: Boolean,
    val maxArtworkPx: Int,
) {
    Lightweight(
        id = "lightweight",
        labelRes = R.string.performance_lightweight,
        descriptionRes = R.string.performance_lightweight_description,
        maxFftFps = 18,
        targetCaptureSize = 512,
        allowAurora = false,
        allowBlur = false,
        maxArtworkPx = 192,
    ),
    Standard(
        id = "standard",
        labelRes = R.string.performance_standard,
        descriptionRes = R.string.performance_standard_description,
        maxFftFps = 30,
        targetCaptureSize = 1024,
        allowAurora = true,
        allowBlur = true,
        maxArtworkPx = 320,
    ),
    HighQuality(
        id = "high_quality",
        labelRes = R.string.performance_high_quality,
        descriptionRes = R.string.performance_high_quality_description,
        maxFftFps = 60,
        targetCaptureSize = 1024,
        allowAurora = true,
        allowBlur = true,
        maxArtworkPx = 512,
    );

    val minFrameIntervalMs: Long get() = (1000L / maxFftFps.coerceAtLeast(1)).coerceAtLeast(16L)

    companion object {
        fun fromId(id: String?): PerformanceMode =
            entries.firstOrNull { it.id == id } ?: Standard
    }
}

internal object PerformancePreferences {
    const val KEY_MODE = "performance_mode"
    private val mutable = MutableStateFlow(PerformanceMode.Standard)
    val mode: StateFlow<PerformanceMode> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key == KEY_MODE) {
            mutable.value = PerformanceMode.fromId(shared.getString(KEY_MODE, null))
        }
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = PerformanceMode.fromId(shared.getString(KEY_MODE, null))
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setMode(context: Context, next: PerformanceMode) {
        context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, next.id)
            .apply()
        mutable.value = next
    }
}

internal fun scaleArtworkIfNeeded(bitmap: Bitmap?, maxPx: Int): Bitmap? {
    if (bitmap == null || maxPx <= 0) return bitmap
    val w = bitmap.width
    val h = bitmap.height
    val longest = max(w, h)
    if (longest <= maxPx || w <= 0 || h <= 0) return bitmap
    val scale = maxPx.toFloat() / longest.toFloat()
    val targetW = (w * scale).roundToInt().coerceAtLeast(1)
    val targetH = (h * scale).roundToInt().coerceAtLeast(1)
    return runCatching { Bitmap.createScaledBitmap(bitmap, targetW, targetH, true) }.getOrDefault(bitmap)
}

@Composable
internal fun PerformanceModeSettingsPanel() {
    val context = LocalContext.current
    val current by PerformancePreferences.mode.collectAsState()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsHeading(stringResource(R.string.performance_mode))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PerformanceMode.entries.forEach { option ->
                    FilterChip(
                        selected = current == option,
                        onClick = { PerformancePreferences.setMode(context, option) },
                        label = { Text(stringResource(option.labelRes)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            Text(
                stringResource(current.descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
