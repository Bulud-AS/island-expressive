package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.content.SharedPreferences
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val ManualPunchHole = "punch_hole_manual"
private const val PunchHoleWidth = "punch_hole_width"
private const val PunchHoleDepth = "punch_hole_depth"
private const val PunchHoleOffset = "punch_hole_offset"

internal fun resolvePunchHole(prefs: SharedPreferences, system: Rect?, screenWidth: Int, density: Float): Rect? {
    if (!prefs.getBoolean(ManualPunchHole, false) || screenWidth <= 0) return system
    val width = (prefs.getFloat(PunchHoleWidth, 32f).coerceIn(12f, 96f) * density).roundToInt().coerceIn(1, screenWidth)
    val depth = (prefs.getFloat(PunchHoleDepth, 36f).coerceIn(8f, 100f) * density).roundToInt()
    val center = screenWidth / 2f + prefs.getFloat(PunchHoleOffset, 0f).coerceIn(-180f, 180f) * density
    val left = (center - width / 2f).roundToInt().coerceIn(0, screenWidth - width)
    return Rect(left, 0, left + width, depth)
}

@Composable
internal fun PunchHoleSettings(prefs: SharedPreferences, overlayRunning: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current.density
    val configuration = LocalConfiguration.current
    val screen = if (Build.VERSION.SDK_INT >= 30) context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width()
        else (configuration.screenWidthDp * density).roundToInt()
    val system = if (Build.VERSION.SDK_INT >= 30) {
        context.getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets.displayCutout?.boundingRectTop
    } else view.rootWindowInsets?.displayCutout?.boundingRectTop
    val detected = system?.takeUnless { it.isEmpty }
    var manual by rememberSaveable { mutableStateOf(prefs.getBoolean(ManualPunchHole, false)) }
    var width by rememberSaveable { mutableFloatStateOf(prefs.getFloat(PunchHoleWidth, (detected?.width()?.div(density) ?: 32f).coerceIn(12f, 96f))) }
    var depth by rememberSaveable { mutableFloatStateOf(prefs.getFloat(PunchHoleDepth, (detected?.bottom?.div(density) ?: 36f).coerceIn(8f, 100f))) }
    var offset by rememberSaveable {
        mutableFloatStateOf(prefs.getFloat(PunchHoleOffset, ((detected?.exactCenterX() ?: screen / 2f) - screen / 2f) / density)
            .coerceIn(-180f, 180f))
    }
    fun save() {
        prefs.edit().putBoolean(ManualPunchHole, manual)
            .putFloat(PunchHoleWidth, width).putFloat(PunchHoleDepth, depth).putFloat(PunchHoleOffset, offset).apply()
        if (overlayRunning) IslandService.send(context, IslandService.POSITION)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.cutout_clearance))
        ExpressiveToggleTile(
            title = stringResource(R.string.adjust_manually),
            checked = manual,
            onCheckedChange = { manual = it; save() },
            icon = Symbols.Smartphone,
            modifier = Modifier.fillMaxWidth(),
        )
        val area = if (manual) {
            // Read the editable values as Compose state so the preview follows each slider.
            remember(width, depth, offset, screen, density) { resolvePunchHole(prefs, detected, screen, density) }
        } else detected
        Text(
            if (manual) stringResource(R.string.cutout_manual_description)
            else if (area != null) stringResource(R.string.using_detected_cutout) else stringResource(R.string.cutout_unavailable),
            style = MaterialTheme.typography.bodySmall,
        )
        val scheme = MaterialTheme.colorScheme
        val previewDescription = if (area == null) {
            stringResource(R.string.no_cutout_clearance)
        } else {
            stringResource(
                R.string.cutout_clearance_preview,
                (area.width() / density).roundToInt(),
                (area.bottom / density).roundToInt(),
            )
        }
        val drag = if (!manual) Modifier else Modifier.pointerInput(screen, density) {
            detectDragGestures { change, delta ->
                change.consume()
                val dpPerPixel = screen / ((size.width - 20.dp.toPx()).coerceAtLeast(1f) * density)
                val limit = (screen / density - width).coerceIn(0f, 360f) / 2f
                offset = (offset + delta.x * dpPerPixel).coerceIn(-limit, limit)
                depth = (depth + delta.y * dpPerPixel).coerceIn(8f, 100f)
                save()
            }
        }
        Canvas(Modifier.fillMaxWidth().height(104.dp).then(drag).semantics { contentDescription = previewDescription }) {
            drawRoundRect(scheme.surfaceContainerHighest, cornerRadius = CornerRadius(14.dp.toPx()))
            if (area != null && screen > 0) {
                val scale = (size.width - 20.dp.toPx()) / screen
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(10.dp.toPx() + area.left * scale, 6.dp.toPx()),
                    size = Size(area.width() * scale, (area.bottom * scale).coerceAtMost(size.height - 12.dp.toPx())),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
            }
        }
        if (manual) {
            Text(stringResource(R.string.drag_cutout), style = MaterialTheme.typography.bodySmall)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedSliderItem(stringResource(R.string.width), width, 12f..96f, { width = it; save() }, 0, 3)
                SegmentedSliderItem(stringResource(R.string.depth_from_top), depth, 8f..100f, { depth = it; save() }, 1, 3)
                SegmentedSliderItem(stringResource(R.string.offset_from_center), offset, -180f..180f, { offset = it; save() }, 2, 3)
            }
        }
    }
}
