@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val SquareMinY = -0.45f
private const val SquareMaxY = 1.55f

@Composable
internal fun MotionEasingSettingsPanel(
    prefs: SharedPreferences,
    reduced: Boolean,
) {
    val options by IslandMotionPreferences.options.collectAsState()
    var selectedSlotId by rememberSaveable { mutableStateOf(IslandMotionSlot.IslandOpen.id) }
    val selectedSlot = IslandMotionSlot.fromId(selectedSlotId)
    val currentConfig = options.configFor(selectedSlot)
    var replayTrigger by remember { mutableIntStateOf(0) }
    var previousConfig by remember(selectedSlot) { mutableStateOf<MotionCurveConfig?>(null) }
    var showNumericSliders by rememberSaveable { mutableStateOf(false) }

    fun commitConfig(next: MotionCurveConfig, triggerReplay: Boolean = true) {
        if (next != currentConfig) {
            previousConfig = currentConfig
            IslandMotionPreferences.setSlotConfig(prefs, selectedSlot, next)
        }
        if (triggerReplay) replayTrigger++
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Target animation slot strip
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = stringResource(R.string.motion_target_title),
                trailing = {
                    TextButton(
                        onClick = {
                            previousConfig = currentConfig
                            selectedSlotId = IslandMotionSlot.IslandOpen.id
                            IslandMotionPreferences.resetDefaults(prefs)
                            replayTrigger++
                        },
                        enabled = options.hasAnyOverride,
                    ) {
                        Text(stringResource(R.string.reset_defaults))
                    }
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SegmentedSwitchItem(
                    stringResource(R.string.drop_in), "", options.dropIn,
                    { prefs.edit().putBoolean("island_motion_drop_in", it).apply() }, 0, 3, Symbols.Layers,
                )
                SegmentedSwitchItem(
                    stringResource(R.string.motion_perspective), "", options.perspective,
                    { prefs.edit().putBoolean("island_motion_perspective", it).apply() }, 1, 3, Symbols.Smartphone,
                )
                SegmentedSwitchItem(
                    stringResource(R.string.separate_height), "", options.separateHeight,
                    {
                        if (!it) selectedSlotId = IslandMotionSlot.IslandOpen.id
                        prefs.edit().putBoolean("island_motion_separate_height", it).apply()
                    }, 2, 3, Symbols.Smartphone,
                )
            }
            MotionSlotStrip(
                selected = selectedSlot,
                options = options,
                onSelect = {
                    selectedSlotId = it.id
                    replayTrigger++
                },
            )
        }

        // 2. Unified Mobile Curve Editor Card (Live Island + Linear Race + 1:1 Square Touch Canvas + Presets)
        MobileCurveEditorCard(
            prefs = prefs,
            config = currentConfig,
            previousConfig = previousConfig,
            slot = selectedSlot,
            reduced = reduced,
            replayTrigger = replayTrigger,
            onReplay = { replayTrigger++ },
            onCommit = { next -> commitConfig(next, triggerReplay = true) },
            onSelectPreset = { preset ->
                previousConfig = currentConfig
                IslandMotionPreferences.selectPreset(prefs, selectedSlot, preset)
                replayTrigger++
            },
            onUndo = {
                previousConfig?.let { prev ->
                    previousConfig = null
                    IslandMotionPreferences.setSlotConfig(prefs, selectedSlot, prev)
                    replayTrigger++
                }
            },
            onApplyToAll = {
                IslandMotionPreferences.applyToAll(prefs, currentConfig)
                replayTrigger++
            },
        )

        // 3. Optional numeric precision sliders tucked cleanly underneath
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = if (showNumericSliders) segmentedShape(0, 2) else RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showNumericSliders = !showNumericSliders }
                    .heightIn(min = 54.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.motion_custom_curve_title),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                    )
                    Text(
                        when (currentConfig) {
                            is MotionCurveConfig.Bezier -> currentConfig.summary()
                            is MotionCurveConfig.SpringPhysics -> currentConfig.summary()
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    if (showNumericSliders) Symbols.ExpandLess else Symbols.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AnimatedVisibility(
            visible = showNumericSliders,
            enter = fadeIn(expressiveEffectsSpec()) + expandVertically(),
            exit = fadeOut(expressiveEffectsSpec()) + shrinkVertically(),
        ) {
            MotionParameterEditor(
                config = currentConfig,
                onUpdate = { next ->
                    IslandMotionPreferences.setSlotConfig(prefs, selectedSlot, next)
                },
                onResetPreset = {
                    previousConfig = currentConfig
                    IslandMotionPreferences.resetSlotToPreset(prefs, selectedSlot)
                    replayTrigger++
                },
            )
        }
    }
}

@Composable
private fun MobileCurveEditorCard(
    prefs: SharedPreferences,
    config: MotionCurveConfig,
    previousConfig: MotionCurveConfig?,
    slot: IslandMotionSlot,
    reduced: Boolean,
    replayTrigger: Int,
    onReplay: () -> Unit,
    onCommit: (MotionCurveConfig) -> Unit,
    onSelectPreset: (IslandMotionPreset) -> Unit,
    onUndo: () -> Unit,
    onApplyToAll: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val timeProgress = remember { Animatable(0f) }
    val pillProgress = remember { Animatable(0f) }
    var activeHandle by remember { mutableIntStateOf(0) } // 0 = idle, 1 = P1 / SpringPeak, 2 = P2
    var draftConfig by remember { mutableStateOf(config) }
    LaunchedEffect(config) {
        if (activeHandle == 0) draftConfig = config
    }
    val displayed: MotionCurveConfig = if (activeHandle != 0) draftConfig else config
    val displayedState by rememberUpdatedState(displayed)
    val onCommitState by rememberUpdatedState(onCommit)
    val isClosing = slot == IslandMotionSlot.IslandClose || slot == IslandMotionSlot.CloseHeight
    val editingHeight = slot == IslandMotionSlot.OpenHeight || slot == IslandMotionSlot.CloseHeight
    val options by IslandMotionPreferences.options.collectAsState()
    val otherProgress = remember { Animatable(0f) }
    val otherSlot = when (slot) {
        IslandMotionSlot.OpenHeight -> IslandMotionSlot.IslandOpen
        IslandMotionSlot.CloseHeight -> IslandMotionSlot.IslandClose
        IslandMotionSlot.IslandOpen -> IslandMotionSlot.OpenHeight
        IslandMotionSlot.IslandClose -> IslandMotionSlot.CloseHeight
        else -> null
    }
    val otherCurve = otherSlot?.takeIf { options.separateHeight }?.let { options.configFor(it) }
    val duration = when {
        isClosing -> 240
        slot == IslandMotionSlot.ActivityTransition -> 260
        slot == IslandMotionSlot.ControlsAndShapes -> 280
        else -> 300
    }
    val still = reduced || LocalReducedMotion.current

    // Continuously loop preview while dragging so the user immediately sees the live motion,
    // and play cleanly once when settled or tapped to replay.
    LaunchedEffect(config, replayTrigger, still, activeHandle != 0, slot, otherCurve) {
        val dragging = activeHandle != 0
        val startVal = if (isClosing) 1f else 0f
        val endVal = if (isClosing) 0f else 1f
        if (still) {
            otherProgress.snapTo(endVal)
            timeProgress.snapTo(1f)
            pillProgress.snapTo(endVal)
            return@LaunchedEffect
        }
        suspend fun playOnce(curve: MotionCurveConfig) {
            timeProgress.snapTo(0f)
            pillProgress.snapTo(startVal)
            otherProgress.snapTo(startVal)
            val graphDurationMs = when (curve) {
                is MotionCurveConfig.Bezier -> (duration * curve.durationScale).roundToInt().coerceIn(80, 1200)
                is MotionCurveConfig.SpringPhysics -> 680
            }
            val animJob = launch {
                pillProgress.animateTo(endVal, curve.toSpatialSpec(baseDurationMs = duration, reduced = false))
            }
            val otherJob = otherCurve?.let { other ->
                launch { otherProgress.animateTo(endVal, other.toSpatialSpec(baseDurationMs = duration)) }
            }
            timeProgress.animateTo(1f, tween(durationMillis = graphDurationMs, easing = { it }))
            animJob.join()
            otherJob?.join()
        }
        if (dragging) {
            while (true) {
                playOnce(displayedState)
                delay(260)
            }
        } else {
            pillProgress.snapTo(startVal)
            otherProgress.snapTo(startVal)
            timeProgress.snapTo(0f)
            delay(120)
            playOnce(config)
        }
    }

    val previewDesc = stringResource(
        R.string.motion_graph_description,
        stringResource(slot.labelRes),
        stringResource(displayed.basePreset.labelRes),
    )

    Surface(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = previewDesc },
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- TOP STAGE: Live Island Pill + Linear Comparison Race Track ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(scheme.secondaryContainer.copy(alpha = 0.55f))
                    .clickable(onClick = onReplay)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MotionIslandPreview(
                    prefs = prefs, slot = slot, reduced = still,
                    progress = { pillProgress.value },
                    otherProgress = { if (otherCurve == null) pillProgress.value else otherProgress.value },
                    editingHeight = editingHeight,
                )
                // cubic-bezier.com style comparison race: Your curve dot vs Linear ghost dot
                Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                    val pad = 8.dp.toPx()
                    val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
                    val cy = size.height / 2f
                    drawLine(
                        scheme.onSecondaryContainer.copy(alpha = 0.16f),
                        Offset(pad, cy),
                        Offset(pad + trackW, cy),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    val linearT = if (isClosing) 1f - timeProgress.value else timeProgress.value
                    val linearX = pad + linearT.coerceIn(0f, 1f) * trackW
                    drawCircle(
                        scheme.onSecondaryContainer.copy(alpha = 0.34f),
                        radius = 4.5.dp.toPx(),
                        center = Offset(linearX, cy),
                    )
                    val easedX = (pad + pillProgress.value * trackW).coerceIn(pad * 0.4f, size.width - pad * 0.4f)
                    drawCircle(scheme.primary, radius = 6.dp.toPx(), center = Offset(easedX, cy))
                }
            }

            // --- HEADER BAR: Mode toggle (Bezier / Spring) + Live readout + Undo / Replay ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val isSpring = displayed is MotionCurveConfig.SpringPhysics
                    SettingsChip(
                        selected = !isSpring,
                        onClick = {
                            if (isSpring) onSelectPreset(IslandMotionPreset.Standard)
                        },
                        label = { Text(stringResource(R.string.motion_mode_bezier)) },
                        modifier = Modifier.heightIn(min = 40.dp),
                    )
                    SettingsChip(
                        selected = isSpring,
                        onClick = {
                            if (!isSpring) onSelectPreset(IslandMotionPreset.SpringExpressive)
                        },
                        label = { Text(stringResource(R.string.motion_mode_spring)) },
                        modifier = Modifier.heightIn(min = 40.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (previousConfig != null) {
                        TextButton(onClick = onUndo, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(stringResource(R.string.motion_undo), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(onClick = onReplay, modifier = Modifier.size(40.dp)) {
                        Icon(Symbols.Replay, stringResource(R.string.motion_replay), Modifier.size(20.dp))
                    }
                }
            }

            // --- MIDDLE ZONE: True 1:1 Square Touch Curve Canvas (Alight Motion / Chrome DevTools style) ---
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val canvasSide = minOf(maxWidth, 300.dp)
                Box(
                    modifier = Modifier
                        .size(canvasSide)
                        .clip(RoundedCornerShape(22.dp))
                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.55f))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                // Leave ordinary swipes to the surrounding settings scroll view.
                                val first = awaitFirstDown()
                                val down = awaitLongPressOrCancellation(first.id) ?: return@awaitEachGesture
                                if (down.id != first.id || currentEvent.changes.size != 1) return@awaitEachGesture
                                val cur = displayedState
                                val pad = 26.dp.toPx()
                                val plotSide = (size.width - pad * 2f).coerceAtLeast(1f)
                                val innerSpanY = SquareMaxY - SquareMinY
                                fun toScreen(x: Float, y: Float): Offset = Offset(
                                    x = pad + x * plotSide,
                                    y = pad + (SquareMaxY - y) / innerSpanY * plotSide,
                                )

                                val grabbed: Int
                                val grabOffset: Offset
                                when (cur) {
                                    is MotionCurveConfig.Bezier -> {
                                        val p1 = toScreen(cur.x1, cur.y1)
                                        val p2 = toScreen(cur.x2, cur.y2)
                                        val d1 = hypot((down.position.x - p1.x).toDouble(), (down.position.y - p1.y).toDouble())
                                        val d2 = hypot((down.position.x - p2.x).toDouble(), (down.position.y - p2.y).toDouble())
                                        grabbed = if (d1 <= d2) 1 else 2
                                        val targetScreen = if (grabbed == 1) p1 else p2
                                        grabOffset = down.position - targetScreen
                                    }
                                    is MotionCurveConfig.SpringPhysics -> {
                                        grabbed = 1
                                        val sx = ((1200f - cur.stiffness) / (1200f - 140f)).coerceIn(0f, 1f)
                                        val sy = ((1.00f - cur.dampingRatio) / (1.00f - 0.36f)).coerceIn(0f, 1f)
                                        val knob = toScreen(0.15f + sx * 0.70f, 0.20f + sy * 0.95f)
                                        grabOffset = down.position - knob
                                    }
                                }
                                draftConfig = cur
                                activeHandle = grabbed

                                var latest = cur
                                fun applyFinger(pos: Offset) {
                                    val effective = pos - grabOffset
                                    val nx = ((effective.x - pad) / plotSide).coerceIn(0f, 1f)
                                    val ny = (SquareMaxY - ((effective.y - pad) / plotSide) * innerSpanY).coerceIn(SquareMinY, SquareMaxY)
                                    latest = when (val c = latest) {
                                        is MotionCurveConfig.Bezier -> {
                                            val rx = (nx * 100f).roundToInt() / 100f
                                            val ry = (ny * 100f).roundToInt() / 100f
                                            if (grabbed == 1) c.copy(x1 = rx, y1 = ry).clamped()
                                            else c.copy(x2 = rx, y2 = ry).clamped()
                                        }
                                        is MotionCurveConfig.SpringPhysics -> {
                                            val normX = ((nx - 0.15f) / 0.70f).coerceIn(0f, 1f)
                                            val normY = ((ny - 0.20f) / 0.95f).coerceIn(0f, 1f)
                                            val stiff = 1200f - normX * (1200f - 140f)
                                            val damp = 1.00f - normY * (1.00f - 0.36f)
                                            c.copy(
                                                stiffness = (stiff / 10f).roundToInt() * 10f,
                                                dampingRatio = (damp * 100f).roundToInt() / 100f,
                                            ).clamped()
                                        }
                                    }
                                    draftConfig = latest
                                }
                                var moved = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.singleOrNull() ?: break
                                        if (change.id != down.id || change.isConsumed) break
                                        change.consume()
                                        if (!change.pressed) {
                                            if (moved && latest != cur) onCommitState(latest)
                                            break
                                        }
                                        if (!moved && (change.position - down.position).getDistance() <= viewConfiguration.touchSlop) continue
                                        moved = true
                                        applyFinger(change.position)
                                    }
                                } finally {
                                    activeHandle = 0
                                }
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val pad = 26.dp.toPx()
                        val plotSide = (size.width - pad * 2f).coerceAtLeast(1f)
                        val spanY = SquareMaxY - SquareMinY
                        fun pt(x: Float, y: Float): Offset = Offset(
                            x = pad + x * plotSide,
                            y = pad + (SquareMaxY - y) / spanY * plotSide,
                        )

                        val top1 = pt(0f, 1f).y
                        val bot0 = pt(0f, 0f).y
                        val dash = PathEffect.dashPathEffect(floatArrayOf(7f, 7f))

                        // Inner 0..1 crisp bounding box (separating normal range from overshoot zones)
                        drawRoundRect(
                            color = scheme.surface.copy(alpha = 0.65f),
                            topLeft = Offset(pad, top1),
                            size = Size(plotSide, bot0 - top1),
                            cornerRadius = CornerRadius(10.dp.toPx()),
                        )

                        // 4x4 internal grid inside 0..1 box
                        for (i in 1..3) {
                            val f = i / 4f
                            val gx = pt(f, 0f).x
                            val gy = pt(0f, f).y
                            drawLine(scheme.outlineVariant.copy(alpha = 0.32f), Offset(gx, top1), Offset(gx, bot0), strokeWidth = 1.dp.toPx())
                            drawLine(scheme.outlineVariant.copy(alpha = 0.32f), Offset(pad, gy), Offset(pad + plotSide, gy), strokeWidth = 1.dp.toPx())
                        }
                        // Crisp 0% and 100% boundary lines
                        drawLine(scheme.outlineVariant.copy(alpha = 0.85f), Offset(pad, top1), Offset(pad + plotSide, top1), strokeWidth = 1.3.dp.toPx())
                        drawLine(scheme.outlineVariant.copy(alpha = 0.85f), Offset(pad, bot0), Offset(pad + plotSide, bot0), strokeWidth = 1.3.dp.toPx())
                        // Diagonal linear ghost reference
                        drawLine(scheme.outlineVariant.copy(alpha = 0.45f), pt(0f, 0f), pt(1f, 1f), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)

                        // Previous curve ghost for visual comparison (when undo exists)
                        if (previousConfig != null) {
                            val ghostPath = Path()
                            for (i in 0..48) {
                                val t = i / 48f
                                val gp = pt(t, previousConfig.evaluateAt(t))
                                if (i == 0) ghostPath.moveTo(gp.x, gp.y) else ghostPath.lineTo(gp.x, gp.y)
                            }
                            drawPath(
                                ghostPath,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.25f),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                            )
                        }

                        // Active curve + soft gradient fill
                        val steps = 72
                        val curvePath = Path()
                        val fillPath = Path()
                        for (i in 0..steps) {
                            val t = i.toFloat() / steps
                            val v = displayed.evaluateAt(t)
                            val p = pt(t, v)
                            if (i == 0) {
                                curvePath.moveTo(p.x, p.y)
                                fillPath.moveTo(p.x, bot0)
                                fillPath.lineTo(p.x, p.y)
                            } else {
                                curvePath.lineTo(p.x, p.y)
                                fillPath.lineTo(p.x, p.y)
                            }
                        }
                        fillPath.lineTo(pt(1f, 0f).x, bot0)
                        fillPath.close()
                        drawPath(
                            fillPath,
                            brush = Brush.verticalGradient(
                                0f to scheme.primary.copy(alpha = 0.22f),
                                1f to scheme.primary.copy(alpha = 0.02f),
                                startY = top1,
                                endY = bot0,
                            ),
                        )
                        drawPath(
                            curvePath,
                            color = scheme.primary,
                            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )

                        // Anchors at (0,0) and (1,1)
                        val p0 = pt(0f, 0f)
                        val p3 = pt(1f, 1f)
                        drawCircle(scheme.onSurface, radius = 4.dp.toPx(), center = p0)
                        drawCircle(scheme.onSurface, radius = 4.dp.toPx(), center = p3)

                        when (val c = displayed) {
                            is MotionCurveConfig.Bezier -> {
                                val cl = c.clamped()
                                val p1 = pt(cl.x1, cl.y1)
                                val p2 = pt(cl.x2, cl.y2)
                                // Tethered tangent arms
                                drawLine(scheme.tertiary, p0, p1, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                                drawLine(scheme.secondary, p3, p2, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)

                                // Handle P1 (Start tangent)
                                if (activeHandle == 1) {
                                    drawCircle(scheme.tertiary.copy(alpha = 0.24f), radius = 26.dp.toPx(), center = p1)
                                }
                                drawCircle(scheme.tertiary, radius = if (activeHandle == 1) 14.dp.toPx() else 11.dp.toPx(), center = p1)
                                drawCircle(scheme.surface, radius = 4.5.dp.toPx(), center = p1)

                                // Handle P2 (End tangent)
                                if (activeHandle == 2) {
                                    drawCircle(scheme.secondary.copy(alpha = 0.24f), radius = 26.dp.toPx(), center = p2)
                                }
                                drawCircle(scheme.secondary, radius = if (activeHandle == 2) 14.dp.toPx() else 11.dp.toPx(), center = p2)
                                drawCircle(scheme.surface, radius = 4.5.dp.toPx(), center = p2)
                            }
                            is MotionCurveConfig.SpringPhysics -> {
                                val cl = c.clamped()
                                val sx = ((1200f - cl.stiffness) / (1200f - 140f)).coerceIn(0f, 1f)
                                val sy = ((1.00f - cl.dampingRatio) / (1.00f - 0.36f)).coerceIn(0f, 1f)
                                val knob = pt(0.15f + sx * 0.70f, 0.20f + sy * 0.95f)
                                if (activeHandle == 1) {
                                    drawCircle(scheme.primary.copy(alpha = 0.24f), radius = 26.dp.toPx(), center = knob)
                                }
                                drawCircle(scheme.primary, radius = if (activeHandle == 1) 14.dp.toPx() else 11.dp.toPx(), center = knob)
                                drawCircle(scheme.surface, radius = 4.5.dp.toPx(), center = knob)
                            }
                        }

                        // Live playhead dot (keeps tracing continuously even while dragging!)
                        val headT = timeProgress.value.coerceIn(0f, 1f)
                        val headPos = pt(headT, displayed.evaluateAt(headT))
                        drawCircle(scheme.primary.copy(alpha = 0.24f), radius = 9.dp.toPx(), center = headPos)
                        drawCircle(scheme.primary, radius = 4.5.dp.toPx(), center = headPos)
                    }

                    // Corner axis hints
                    Text(
                        "100%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.70f),
                        modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 6.dp),
                    )
                    Text(
                        "0%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.70f),
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 6.dp),
                    )

                    // Floating live coordinate chip while dragging (never under finger!)
                    if (activeHandle != 0) {
                        val chipText = when (val c = displayed) {
                            is MotionCurveConfig.Bezier -> if (activeHandle == 1) {
                                String.format(Locale.US, "P1  %.2f, %.2f", c.x1, c.y1)
                            } else {
                                String.format(Locale.US, "P2  %.2f, %.2f", c.x2, c.y2)
                            }
                            is MotionCurveConfig.SpringPhysics -> String.format(
                                Locale.US,
                                "damping %.2f · stiffness %d",
                                c.dampingRatio,
                                c.stiffness.roundToInt(),
                            )
                        }
                        val chipColor = when {
                            displayed is MotionCurveConfig.SpringPhysics -> scheme.primary
                            activeHandle == 1 -> scheme.tertiary
                            else -> scheme.secondary
                        }
                        val chipInk = when {
                            displayed is MotionCurveConfig.SpringPhysics -> scheme.onPrimary
                            activeHandle == 1 -> scheme.onTertiary
                            else -> scheme.onSecondary
                        }
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                            shape = CircleShape,
                            color = chipColor,
                        ) {
                            Text(
                                chipText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                                color = chipInk,
                            )
                        }
                    }
                }
            }

            // --- COMPACT HORIZONTAL PRESET CAROUSEL (Right inside the editor card, Alight Motion / CapCut style!) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in IslandMotionPreset.entries) {
                    val selected = displayed.basePreset == preset
                    val curve = if (selected) displayed else preset.defaultConfig()
                    val bg by animateColorAsState(
                        if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh,
                        expressiveEffectsSpec<Color>(), label = "inlinePresetBg",
                    )
                    Column(
                        modifier = Modifier
                            .width(86.dp)
                            .clip(RoundedCornerShape(if (selected) 20.dp else 14.dp))
                            .background(bg)
                            .selectable(selected, role = Role.RadioButton, onClick = { onSelectPreset(preset) })
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Canvas(Modifier.size(width = 56.dp, height = 28.dp)) {
                            val pad = 3.dp.toPx()
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val path = Path()
                            for (i in 0..24) {
                                val t = i / 24f
                                val yv = curve.evaluateAt(t)
                                val px = pad + t * w
                                val py = pad + (SquareMaxY - yv) / (SquareMaxY - SquareMinY) * h
                                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawPath(
                                path,
                                color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                        Text(
                            stringResource(preset.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // --- FOOTER: Hint + Apply to all ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (displayed is MotionCurveConfig.Bezier) stringResource(R.string.motion_graph_drag_hint)
                    else stringResource(R.string.motion_graph_spring_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                SettingsPress(PressKind.FilledTonalButton,
                    onClick = onApplyToAll,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.font_apply_to_all), style = MaterialTheme.typography.labelMediumEmphasized, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MotionSlotStrip(
    selected: IslandMotionSlot,
    options: IslandMotionOptions,
    onSelect: (IslandMotionSlot) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (slot in IslandMotionSlot.entries) {
            if (!options.separateHeight && (slot == IslandMotionSlot.OpenHeight || slot == IslandMotionSlot.CloseHeight)) continue
            val isSelected = slot == selected
            val customized = options.isSlotCustomized(slot)
            val radius by animateDpAsState(if (isSelected) 22.dp else 13.dp, expressiveSpatialSpec<Dp>(), label = "motionSlotShape")
            val bg by animateColorAsState(
                if (isSelected) scheme.primary else scheme.surfaceContainerLow,
                expressiveEffectsSpec<Color>(), label = "motionSlotBg",
            )
            val fg by animateColorAsState(
                if (isSelected) scheme.onPrimary else scheme.onSurface,
                expressiveEffectsSpec<Color>(), label = "motionSlotFg",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radius))
                    .background(bg)
                    .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(slot) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (customized) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(if (isSelected) scheme.onPrimary else scheme.primary, CircleShape),
                    )
                }
                Text(
                    stringResource(slot.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MotionParameterEditor(
    config: MotionCurveConfig,
    onUpdate: (MotionCurveConfig) -> Unit,
    onResetPreset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onResetPreset, enabled = config.isCustomized) {
                Text(stringResource(R.string.font_reset_preset))
            }
        }
        when (config) {
            is MotionCurveConfig.Bezier -> {
                val c = config.clamped()
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_x1),
                    value = c.x1,
                    range = 0f..1f,
                    onValueChange = { v -> onUpdate(c.copy(x1 = (v * 100f).roundToInt() / 100f)) },
                    index = 0,
                    count = 5,
                    valueLabel = String.format(Locale.US, "%.2f", c.x1),
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_y1),
                    value = c.y1,
                    range = -0.45f..1.55f,
                    onValueChange = { v -> onUpdate(c.copy(y1 = (v * 100f).roundToInt() / 100f)) },
                    index = 1,
                    count = 5,
                    valueLabel = String.format(Locale.US, "%.2f", c.y1),
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_x2),
                    value = c.x2,
                    range = 0f..1f,
                    onValueChange = { v -> onUpdate(c.copy(x2 = (v * 100f).roundToInt() / 100f)) },
                    index = 2,
                    count = 5,
                    valueLabel = String.format(Locale.US, "%.2f", c.x2),
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_y2),
                    value = c.y2,
                    range = -0.45f..1.55f,
                    onValueChange = { v -> onUpdate(c.copy(y2 = (v * 100f).roundToInt() / 100f)) },
                    index = 3,
                    count = 5,
                    valueLabel = String.format(Locale.US, "%.2f", c.y2),
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_duration),
                    value = c.durationScale,
                    range = 0.4f..2.0f,
                    onValueChange = { v -> onUpdate(c.copy(durationScale = (v * 20f).roundToInt() / 20f)) },
                    index = 4,
                    count = 5,
                    valueLabel = String.format(Locale.US, "%.2fx", c.durationScale),
                )
            }
            is MotionCurveConfig.SpringPhysics -> {
                val c = config.clamped()
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_damping),
                    value = c.dampingRatio,
                    range = 0.36f..1.0f,
                    onValueChange = { v -> onUpdate(c.copy(dampingRatio = (v * 100f).roundToInt() / 100f)) },
                    index = 0,
                    count = 2,
                    valueLabel = String.format(Locale.US, "%.2f", c.dampingRatio),
                )
                SegmentedSliderItem(
                    label = stringResource(R.string.motion_axis_stiffness),
                    value = c.stiffness,
                    range = 140f..1200f,
                    onValueChange = { v -> onUpdate(c.copy(stiffness = (v / 10f).roundToInt() * 10f)) },
                    index = 1,
                    count = 2,
                    valueLabel = c.stiffness.roundToInt().toString(),
                )
            }
        }
    }
}
