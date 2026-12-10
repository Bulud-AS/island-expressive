@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal const val ClockExpandedHeightPreference = "clock_expanded_height"
internal const val DefaultClockExpandedHeightDp = 108f
internal val ClockExpandedHeightRange = 92f..148f
private const val ClockCapsuleMarginDp = 12f
private const val ClockCutoutInlineAllowanceDp = 42f
private const val TimerUrgentThresholdMs = 10_000L
private val TimerFinishShape by lazy {
    Morph(MaterialShapes.Cookie9Sided.normalized(), MaterialShapes.SoftBurst.normalized())
}

internal fun clockCompactIconSizeDp(compactHeight: Float): Float = (compactHeight * 0.57f).coerceIn(12f, 28f)

/**
 * Normal punch-hole cameras (<= 42dp) sit cleanly in the open center breathing space
 * between the left concentric controls and the right numerals, avoiding an awkward
 * top "forehead" gap (WWDC23 10194). Only unusually tall cutouts add top clearance.
 */
internal fun clockHeaderHeightDp(fontScale: Float, cutoutDepthDp: Float): Float =
    maxOf(0f, cutoutDepthDp - ClockCutoutInlineAllowanceDp)

internal fun clockPanelHeightDp(
    preferredHeight: Float,
    headerHeight: Float,
    fontScale: Float,
    hasDial: Boolean,
    hasActions: Boolean,
): Float {
    val contentMin = maxOf(ClockExpandedHeightRange.start, 44f * fontScale + 44f)
    val minimumHeight = contentMin + headerHeight
    return maxOf(preferredHeight.coerceIn(ClockExpandedHeightRange), minimumHeight)
}

internal fun clockAccent(kind: ClockKind?) = when (kind) {
    ClockKind.Timer -> Color(0xFFFFB56B)
    ClockKind.Stopwatch -> Color(0xFFBCB2FF)
    null -> Color.White
}

internal fun clockBackgroundGlow(clock: ClockActivity?): Color {
    if (clock == null) return Color.Black
    return if (clock.finished) lerp(Color.Black, Color(0xFFFF4D43), 0.18f) else Color.Black
}

@Composable
internal fun ClockGlyph(kind: ClockKind, modifier: Modifier = Modifier, color: Color = clockAccent(kind)) {
    Canvas(modifier) {
        val size = this.size.minDimension
        val origin = center - Offset(size / 2, size / 2)
        fun point(x: Float, y: Float) = origin + Offset(size * x, size * y)
        fun line(x: Float, y: Float, endX: Float, endY: Float) =
            drawLine(color, point(x, y), point(endX, endY), size * 0.11f, StrokeCap.Round)
        if (kind == ClockKind.Timer) {
            line(0.25f, 0.11f, 0.75f, 0.11f)
            line(0.25f, 0.89f, 0.75f, 0.89f)
            line(0.30f, 0.12f, 0.30f, 0.28f)
            line(0.70f, 0.12f, 0.70f, 0.28f)
            line(0.30f, 0.28f, 0.50f, 0.50f)
            line(0.70f, 0.28f, 0.50f, 0.50f)
            line(0.50f, 0.50f, 0.30f, 0.72f)
            line(0.50f, 0.50f, 0.70f, 0.72f)
            line(0.30f, 0.72f, 0.30f, 0.88f)
            line(0.70f, 0.72f, 0.70f, 0.88f)
        } else {
            line(0.36f, 0.09f, 0.64f, 0.09f)
            line(0.50f, 0.09f, 0.50f, 0.22f)
            line(0.76f, 0.26f, 0.86f, 0.16f)
            drawCircle(color, size * 0.34f, point(0.50f, 0.59f), style = Stroke(size * 0.11f))
            line(0.50f, 0.59f, 0.50f, 0.38f)
            line(0.50f, 0.59f, 0.64f, 0.65f)
        }
    }
}

@Composable
private fun rememberClockSpin(running: Boolean, speedDegPerSec: Float, animate: Boolean): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running, speedDegPerSec, animate) {
        if (!running || !animate || speedDegPerSec <= 0f) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    angle.floatValue = (angle.floatValue + speedDegPerSec * dt) % 360f
                }
                lastNanos = now
            }
        }
    }
    return angle
}

@Composable
private fun rememberTimerFinishProgress(finished: Boolean, animate: Boolean): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(finished, animate) {
        progress.snapTo(if (finished && !animate) 1f else 0f)
        if (finished && animate) progress.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
    }
    return progress.asState()
}

@Composable
private fun TimerFinishRipple(progress: State<Float>, color: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val phase = progress.value
        if (phase < 1f) {
            drawCircle(
                color = color.copy(alpha = (1f - phase) * 0.82f),
                radius = size.minDimension * (0.33f + 0.145f * phase),
                style = Stroke(width = size.minDimension * 0.038f),
            )
        }
    }
}

@Composable
private fun clockTime(clock: ClockActivity, detailed: Boolean): State<Long> {
    return produceState(SystemClock.elapsedRealtime(), clock, detailed) {
        value = SystemClock.elapsedRealtime()
        if (!clock.running || clock.valueMs == null) return@produceState
        while (isActive && (clock.kind == ClockKind.Stopwatch || (clock.reading(value) ?: 0L) > 0L)) {
            val millis = clock.reading(value) ?: break
            val interval = when {
                detailed && clock.kind == ClockKind.Stopwatch -> 32L
                detailed && clock.kind == ClockKind.Timer -> 50L
                clock.kind == ClockKind.Timer -> ((millis - 1L) % 1_000L) + 1L
                else -> 1_000L - millis % 1_000L
            }
            delay(interval.coerceAtLeast(16L))
            value = SystemClock.elapsedRealtime()
        }
    }
}

@Composable
internal fun CompactClockIcon(clock: ClockActivity, size: Dp, reduced: Boolean) {
    val animate = !reduced && ValueAnimator.areAnimatorsEnabled()
    val now by clockTime(clock, detailed = false)
    val accent by animateColorAsState(
        when {
            clock.finished -> Color(0xFFFFB4AB)
            clock.needsEmphasizedReading(now) -> Color(0xFFFF9666)
            clock.running -> clockAccent(clock.kind)
            clock.kind == ClockKind.Timer -> Color(0xFFE6CDA0)
            else -> Color(0xFFAEC8E6)
        },
        animationSpec = if (animate) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "compactClockAccent",
    )
    val pulse = if (clock.finished && animate) {
        rememberInfiniteTransition(label = "compactAlarm").animateFloat(
            initialValue = 0.90f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(tween(460, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "compactAlarmScale",
        )
    } else rememberUpdatedState(1f)
    ClockGlyph(
        clock.kind,
        Modifier.size(size).graphicsLayer { scaleX = pulse.value; scaleY = scaleX },
        accent,
    )
}

internal fun ClockActivity.needsEmphasizedReading(now: Long): Boolean = finished ||
    kind == ClockKind.Timer && running && (reading(now) ?: 0L) in 1L..TimerUrgentThresholdMs

internal fun compactClockReadingStyle(
    style: TextStyle,
    emphasized: Boolean,
    fontOptions: FontStyleOptions = FontStylePreferences.options.value,
): TextStyle = style.copy(
    fontFamily = IslandActivityFonts.compactClock(fontOptions, emphasized),
    fontFeatureSettings = "tnum",
    fontWeight = FontWeight.SemiBold,
)

@Composable
internal fun ClockReading(clock: ClockActivity, style: TextStyle) {
    val now by clockTime(clock, detailed = false)
    val fontOptions by FontStylePreferences.options.collectAsState()
    val emphasized = clock.needsEmphasizedReading(now)
    Text(
        clock.text(now),
        style = compactClockReadingStyle(style, emphasized, fontOptions),
        color = when {
            clock.finished -> Color(0xFFFFB4AB)
            emphasized -> Color(0xFFFF9B68)
            else -> Color.White
        },
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun ExpandedClock(
    clock: ClockActivity,
    headerHeight: Float,
    reduced: Boolean,
    onDemoControl: (ClockControl) -> Unit,
    anchors: IslandDetailAnchors? = null,
) {
    val animate = !reduced && ValueAnimator.areAnimatorsEnabled()
    val scheme = MaterialTheme.motionScheme
    val now by clockTime(clock, detailed = true)
    val readingMs = clock.reading(now)
    val urgent = clock.kind == ClockKind.Timer && !clock.finished && clock.running &&
        readingMs != null && readingMs in 1L..TimerUrgentThresholdMs

    // Keep the latest lap reading for live stopwatch notifications.
    var liveLapSplits by remember(clock.key) { mutableStateOf<List<Long>>(emptyList()) }
    var addMinutePulseCounter by remember(clock.key) { mutableIntStateOf(0) }

    val lapSplits = if (clock.demo) clock.demoLapSplits else liveLapSplits
    val lapCount = if (clock.demo) clock.demoLapCount else liveLapSplits.size

    val accent by animateColorAsState(
        when {
            clock.finished -> Color(0xFFFFB4AB)
            urgent -> Color(0xFFFF915E)
            clock.running -> clockAccent(clock.kind)
            clock.kind == ClockKind.Timer -> Color(0xFFE6CDA0)
            else -> Color(0xFFAEC8E6)
        },
        animationSpec = if (animate) scheme.fastEffectsSpec() else snap(),
        label = "clockStateAccent",
    )

    val actions = clockPanelActions(
        clock = clock,
        onDemoControl = onDemoControl,
        onActionTriggered = { control ->
            when (control) {
                ClockControl.Lap -> {
                    if (!clock.demo) {
                        val split = clock.reading(SystemClock.elapsedRealtime()) ?: 0L
                        liveLapSplits = (liveLapSplits + split).takeLast(12)
                    }
                }
                ClockControl.Reset -> {
                    liveLapSplits = emptyList()
                }
                ClockControl.AddMinute -> {
                    addMinutePulseCounter++
                }
                else -> Unit
            }
        },
    )

    // Concentric pill layout (WWDC23 10194):
    // Left cap holds concentric wavy dial + primary control & kinetic secondary button;
    // Right cap holds uncluttered Google Sans Flex hero numerals matching Compact's left/right spatial order.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = ClockCapsuleMarginDp.dp,
                top = (ClockCapsuleMarginDp + headerHeight).dp,
                bottom = ClockCapsuleMarginDp.dp,
                end = 22.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (maxWidth < 120.dp || maxHeight < 40.dp) return@BoxWithConstraints
        val dialSize = maxHeight.coerceIn(56.dp, 92.dp)
        val secondarySize = (dialSize * 0.68f).coerceIn(46.dp, 58.dp)

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val primaryAction = actions.firstOrNull()
            val secondaryActions = actions.drop(1)

            // Measure individual controls in a regular Row as the clock opens and closes.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val primaryInteraction = remember { MutableInteractionSource() }
                val timerProgress = if (clock.kind == ClockKind.Timer) {
                    when {
                        clock.finished -> 0f
                        clock.totalMs != null && clock.totalMs > 0L && readingMs != null ->
                            (readingMs.toFloat() / clock.totalMs).coerceIn(0f, 1f)
                        readingMs != null ->
                            ((readingMs % 60_000L).toFloat() / 60_000f).let { if (it == 0f && readingMs > 0L) 1f else it }
                        else -> 0f
                    }
                } else 0f

                ClockDialControl(
                    clock = clock,
                    timerProgress = timerProgress,
                    urgent = urgent,
                    addMinutePulse = addMinutePulseCounter,
                    primaryAction = primaryAction,
                    interactionSource = primaryInteraction,
                    accent = accent,
                    animate = animate,
                    diameter = dialSize,
                    anchors = anchors,
                )

                secondaryActions.forEach { action ->
                    val interaction = remember { MutableInteractionSource() }
                    SecondaryExpressiveClockButton(
                        action = action,
                        accent = accent,
                        animate = animate,
                        compact = secondaryActions.size > 1,
                        size = secondarySize,
                        interactionSource = interaction,
                    )
                }
            }

            // Right Concentric Numeral Cluster (tapping opens Google Clock when available)
            val openIntent = clock.open
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (openIntent != null) {
                            Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .clickable(onClickLabel = stringResource(R.string.open_in_clock)) { sendNotificationIntent(openIntent) }
                        } else Modifier
                    ),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center,
            ) {
                val caption = when {
                    clock.finished -> stringResource(R.string.end)
                    clock.kind == ClockKind.Stopwatch && lapCount > 0 -> {
                        val latest = lapSplits.lastOrNull()
                        if (latest != null) stringResource(R.string.lap_count_with_split, lapCount, formatCompactSplit(latest)) else stringResource(R.string.lap_count, lapCount)
                    }
                    else -> stringResource(clock.kind.labelRes)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (clock.finished || urgent) 0.22f else 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        AnimatedContent(
                            targetState = caption,
                            contentAlignment = Alignment.CenterEnd,
                            transitionSpec = {
                                if (animate) {
                                    (fadeIn(scheme.fastEffectsSpec()) + scaleIn(scheme.fastSpatialSpec(), initialScale = 0.94f)) togetherWith
                                        fadeOut(scheme.fastEffectsSpec())
                                } else fadeIn(snap()) togetherWith fadeOut(snap())
                            },
                            label = "clockCaption",
                        ) { text ->
                            Text(
                                text = text,
                                style = MaterialTheme.typography.labelSmallEmphasized.copy(fontFeatureSettings = "tnum"),
                                color = accent.copy(alpha = if (clock.finished || lapCount > 0) 0.98f else 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                HeroClockDigits(
                    clock = clock,
                    now = now,
                    urgent = urgent,
                    accent = accent,
                    animate = animate,
                    modifier = Modifier.fillMaxWidth(),
                    anchor = anchors?.trailingModifier ?: Modifier,
                )
            }
        }
    }
}

@Composable
private fun ClockDialControl(
    clock: ClockActivity,
    timerProgress: Float,
    urgent: Boolean,
    addMinutePulse: Int,
    primaryAction: ClockPanelAction?,
    interactionSource: MutableInteractionSource,
    accent: Color,
    animate: Boolean,
    diameter: Dp,
    anchors: IslandDetailAnchors?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val pressed by interactionSource.collectIsPressedAsState()

    val motionOptions by IslandMotionPreferences.options.collectAsState()
    val customSpatial = motionOptions.configFor(IslandMotionSlot.ControlsAndShapes).toSpatialSpec<Float>(baseDurationMs = 280, reduced = !animate)
    val shapeMorphProgress by animateFloatAsState(
        targetValue = if (clock.running || clock.finished) 1f else 0f,
        animationSpec = customSpatial,
        label = "dialCoreMorph",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.89f else 1f,
        animationSpec = customSpatial,
        label = "dialPressScale",
    )

    val boostScale = remember { Animatable(1f) }
    LaunchedEffect(addMinutePulse) {
        if (addMinutePulse > 0 && animate) {
            boostScale.snapTo(1.13f)
            boostScale.animateTo(1f, scheme.fastSpatialSpec())
        }
    }

    val alarmScale = if (clock.finished && animate) {
        rememberInfiniteTransition(label = "alarmCorePulse").animateFloat(
            initialValue = 0.93f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "alarmCoreScale",
        ).value
    } else 1f

    val baseMorph = remember(clock.kind) {
        val activeShape = if (clock.kind == ClockKind.Timer) MaterialShapes.Cookie9Sided else MaterialShapes.Clover4Leaf
        Morph(MaterialShapes.Circle.normalized(), activeShape.normalized())
    }
    val finish = rememberTimerFinishProgress(clock.finished, animate)
    val spin = rememberClockSpin(
        running = clock.running,
        speedDegPerSec = when {
            clock.kind == ClockKind.Stopwatch -> 22f
            urgent -> 24f
            else -> 12f
        },
        animate = animate,
    )

    val coreContainer by animateColorAsState(
        when {
            clock.finished -> MaterialTheme.colorScheme.errorContainer
            clock.running -> accent
            else -> lerp(Color(0xFF1E1D23), accent, 0.28f)
        },
        animationSpec = if (animate) scheme.fastEffectsSpec() else snap(),
        label = "dialCoreBg",
    )
    val coreInk by animateColorAsState(
        when {
            clock.finished -> MaterialTheme.colorScheme.onErrorContainer
            clock.running -> if (clock.kind == ClockKind.Timer) Color(0xFF281500) else Color(0xFF171033)
            else -> accent
        },
        animationSpec = if (animate) scheme.fastEffectsSpec() else snap(),
        label = "dialCoreInk",
    )

    val clickModifier = if (primaryAction != null) {
        Modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = primaryAction.label,
                onClick = primaryAction.onClick,
            )
            .semantics { contentDescription = primaryAction.label }
    } else Modifier

    Box(
        modifier = modifier
            .size(diameter)
            .then(if (clock.kind == ClockKind.Timer) anchors?.leadingModifier ?: Modifier else Modifier)
            .graphicsLayer {
                scaleX = boostScale.value
                scaleY = boostScale.value
            }
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (clock.kind == ClockKind.Timer) {
            val smoothProgress by animateFloatAsState(
                targetValue = timerProgress,
                animationSpec = if (animate) WavyProgressIndicatorDefaults.ProgressAnimationSpec else snap(),
                label = "dialProgress",
            )
            val wave = animate && clock.running && !clock.finished
            CircularWavyProgressIndicator(
                progress = { smoothProgress },
                modifier = Modifier.fillMaxSize(),
                color = accent,
                trackColor = accent.copy(alpha = if (clock.finished) 0.16f else 0.22f),
                stroke = Stroke(with(density) { 4.dp.toPx() }, cap = StrokeCap.Round),
                trackStroke = Stroke(with(density) { 3.2.dp.toPx() }, cap = StrokeCap.Round),
                gapSize = 4.dp,
                amplitude = { p -> if (wave && p in 0.02f..0.98f) 1f else 0f },
                wavelength = 15.dp,
                waveSpeed = if (!wave) 0.dp else if (urgent) 5.dp else 3.75.dp,
            )
            if (clock.finished && animate) TimerFinishRipple(finish, accent)
        }

        Box(
            modifier = Modifier
                .size(diameter * 0.68f)
                .then(if (clock.kind == ClockKind.Stopwatch) anchors?.leadingModifier ?: Modifier else Modifier)
                .graphicsLayer {
                    val s = pressScale * alarmScale
                    scaleX = s
                    scaleY = s
                    rotationZ = spin.value
                }
                .drawWithCache {
                    val outline = if (clock.finished) {
                        TimerFinishShape.toPath(if (animate) finish.value else 1f)
                    } else {
                        baseMorph.toPath(shapeMorphProgress.coerceIn(0f, 1f))
                    }
                    outline.transform(android.graphics.Matrix().apply { setScale(size.width, size.height) })
                    val path = outline.asComposePath()
                    onDrawBehind { drawPath(path, coreContainer) }
                },
            contentAlignment = Alignment.Center,
        ) {
            val control = primaryAction?.control
            CompositionLocalProvider(LocalContentColor provides coreInk) {
                AnimatedContent(
                    targetState = control,
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        if (animate) {
                            (fadeIn(scheme.fastEffectsSpec()) + scaleIn(scheme.fastSpatialSpec(), initialScale = 0.72f)) togetherWith
                                (fadeOut(scheme.fastEffectsSpec()) + scaleOut(scheme.fastSpatialSpec(), targetScale = 0.72f))
                        } else fadeIn(snap()) togetherWith fadeOut(snap())
                    },
                    label = "dialControlIcon",
                ) { activeControl ->
                    Box(
                        modifier = Modifier.graphicsLayer { rotationZ = -spin.value },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeControl != null) {
                            ClockActionIcon(activeControl, Modifier.size(diameter * 0.30f))
                        } else {
                            ClockGlyph(clock.kind, Modifier.size(diameter * 0.30f), coreInk)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecondaryExpressiveClockButton(
    action: ClockPanelAction,
    accent: Color,
    animate: Boolean,
    compact: Boolean,
    size: Dp,
    interactionSource: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    val pressed by interactionSource.collectIsPressedAsState()
    val restingShape = RoundedCornerShape(size / 2)
    val shapes = ButtonDefaults.shapes(
        shape = restingShape,
        pressedShape = if (animate) RoundedCornerShape(14.dp) else restingShape,
    )
    val baseWidth = when {
        action.control == ClockControl.AddMinute && !compact -> size * 1.18f
        else -> size
    }
    val animatedWidth by animateDpAsState(
        targetValue = if (pressed && animate) baseWidth + 8.dp else baseWidth,
        animationSpec = if (animate) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "clockSecondaryWidth",
    )
    val tonalColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = lerp(Color(0xFF1F1E25), accent, 0.22f),
        contentColor = accent,
    )
    val resetColors = ButtonDefaults.outlinedButtonColors(
        containerColor = Color(0xFF17161C),
        contentColor = accent.copy(alpha = 0.92f),
    )

    val itemModifier = modifier
        .width(animatedWidth)
        .height(size)
        .semantics { contentDescription = action.label }

    val fontOptions by FontStylePreferences.options.collectAsState()
    val content: @Composable RowScope.() -> Unit = {
        when (action.control) {
            ClockControl.AddMinute -> Text(
                "+1:00",
                modifier = Modifier.clearAndSetSemantics { contentDescription = action.label },
                style = MaterialTheme.typography.labelLargeEmphasized.copy(
                    fontFamily = ClockExpressiveFonts.fraction(fontOptions),
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
                softWrap = false,
            )
            ClockControl.Lap, ClockControl.Reset, ClockControl.Pause, ClockControl.Resume, ClockControl.Stop ->
                ClockActionIcon(action.control, Modifier.size((size * 0.40f).coerceIn(20.dp, 24.dp)))
            ClockControl.Other -> Text(
                action.label,
                style = MaterialTheme.typography.labelMediumEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (action.control == ClockControl.Reset) {
        OutlinedButton(
            onClick = action.onClick,
            interactionSource = interactionSource,
            shapes = shapes,
            modifier = itemModifier,
            colors = resetColors,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.34f)),
            contentPadding = PaddingValues(0.dp),
            content = content,
        )
    } else {
        FilledTonalButton(
            onClick = action.onClick,
            interactionSource = interactionSource,
            shapes = shapes,
            modifier = itemModifier,
            colors = tonalColors,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            content = content,
        )
    }
}

@Composable
private fun HeroClockDigits(
    clock: ClockActivity,
    now: Long,
    urgent: Boolean,
    accent: Color,
    animate: Boolean,
    modifier: Modifier = Modifier,
    anchor: Modifier = Modifier,
) {
    val fullReading = clock.text(now, precise = true)
    val dotIndex = if (clock.kind == ClockKind.Stopwatch) fullReading.lastIndexOf('.') else -1
    val mainPart = if (dotIndex > 0) fullReading.substring(0, dotIndex) else fullReading
    val fractionPart = if (dotIndex > 0) fullReading.substring(dotIndex) else ""

    val digitForm by animateFloatAsState(
        targetValue = when {
            clock.finished || urgent -> 2f
            clock.running -> 1f
            else -> 0f
        },
        animationSpec = if (animate) tween(280, easing = FastOutSlowInEasing) else snap(),
        label = "clockDigitForm",
    )
    val textColor by animateColorAsState(
        when {
            clock.finished -> Color(0xFFFFB4AB)
            urgent -> Color(0xFFFFA573)
            clock.running -> Color.White
            else -> Color(0xFFC8C6D0)
        },
        animationSpec = if (animate) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "clockDigitsColor",
    )

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val fontOptions by FontStylePreferences.options.collectAsState()

    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val maxPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val baseMainStyle = TextStyle(
            fontFamily = if (clock.kind == ClockKind.Timer) ClockExpressiveFonts.urgent(fontOptions) else ClockExpressiveFonts.running(fontOptions),
            fontSize = 44.sp,
            lineHeight = 46.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = "tnum",
        )
        val baseFracStyle = TextStyle(
            fontFamily = ClockExpressiveFonts.fraction(fontOptions),
            fontSize = 24.sp,
            lineHeight = 26.sp,
            fontFeatureSettings = "tnum",
        )
        val mainTemplate = mainPart.map { if (it.isDigit()) '0' else it }.joinToString("")
        val mainWidth = measurer.measure(mainTemplate, baseMainStyle, softWrap = false, maxLines = 1).size.width
        val fracWidth = if (fractionPart.isNotEmpty()) {
            val fracTemplate = fractionPart.map { if (it.isDigit()) '0' else it }.joinToString("")
            measurer.measure(fracTemplate, baseFracStyle, softWrap = false, maxLines = 1).size.width
        } else 0
        val totalWidth = (mainWidth + fracWidth).coerceAtLeast(1)
        val scale = (maxPx / totalWidth).coerceIn(0.38f, 1f)

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = mainPart,
                modifier = Modifier.alignByBaseline().then(anchor),
                style = baseMainStyle.copy(
                    fontFamily = ClockExpressiveFonts.digits(digitForm, fontOptions),
                    fontSize = baseMainStyle.fontSize * scale,
                    lineHeight = baseMainStyle.lineHeight * scale,
                ),
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            if (fractionPart.isNotEmpty()) {
                Text(
                    text = fractionPart,
                    modifier = Modifier.alignByBaseline(),
                    style = baseFracStyle.copy(
                        fontSize = baseFracStyle.fontSize * scale,
                        lineHeight = baseFracStyle.lineHeight * scale,
                    ),
                    color = accent.copy(alpha = 0.62f + 0.30f * digitForm.coerceIn(0f, 1f)),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

private data class ClockPanelAction(val control: ClockControl, val label: String, val onClick: () -> Unit)

@Composable
private fun clockPanelActions(
    clock: ClockActivity,
    onDemoControl: (ClockControl) -> Unit,
    onActionTriggered: (ClockControl) -> Unit,
): List<ClockPanelAction> =
    if (clock.demo) clock.demoControls().map { control ->
        val label = when (control) {
            ClockControl.Pause -> stringResource(R.string.pause)
            ClockControl.Resume -> if (clock.valueMs == 0L) stringResource(R.string.start) else stringResource(R.string.resume)
            ClockControl.Stop -> stringResource(R.string.stop)
            ClockControl.AddMinute -> stringResource(R.string.add_minute)
            ClockControl.Lap -> stringResource(R.string.lap)
            ClockControl.Reset -> stringResource(R.string.reset)
            ClockControl.Other -> ""
        }
        ClockPanelAction(control, label) {
            onActionTriggered(control)
            onDemoControl(control)
        }
    } else clock.actions.map { action ->
        val control = clockControlFor(action.label)
        val localizedLabel = when (control) {
            ClockControl.Pause -> stringResource(R.string.pause)
            ClockControl.Resume -> if (clock.valueMs == 0L) stringResource(R.string.start) else stringResource(R.string.resume)
            ClockControl.Stop -> stringResource(R.string.stop)
            ClockControl.AddMinute -> stringResource(R.string.add_minute)
            ClockControl.Lap -> stringResource(R.string.lap)
            ClockControl.Reset -> stringResource(R.string.reset)
            ClockControl.Other -> action.label
        }
        ClockPanelAction(control, localizedLabel) {
            onActionTriggered(control)
            sendNotificationIntent(action.intent)
        }
    }.sortedBy { !it.control.primary }.take(3)

@Composable
private fun ClockActionIcon(control: ClockControl, modifier: Modifier) {
    val tint = LocalContentColor.current
    when (control) {
        ClockControl.Pause -> Icon(Symbols.PauseFilled, null, modifier)
        ClockControl.Resume -> Icon(Symbols.PlayArrow, null, modifier)
        ClockControl.Stop -> Box(modifier, contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize(0.56f).background(tint, RoundedCornerShape(4.dp)))
        }
        ClockControl.AddMinute -> Canvas(modifier) {
            val s = size.minDimension
            val stroke = s * 0.14f
            drawLine(tint, Offset(s * 0.5f, s * 0.18f), Offset(s * 0.5f, s * 0.82f), stroke, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.18f, s * 0.5f), Offset(s * 0.82f, s * 0.5f), stroke, StrokeCap.Round)
        }
        ClockControl.Lap -> Canvas(modifier) {
            val s = size.minDimension
            val stroke = s * 0.12f
            drawLine(tint, Offset(s * 0.26f, s * 0.16f), Offset(s * 0.26f, s * 0.86f), stroke, StrokeCap.Round)
            val flag = Path().apply {
                moveTo(s * 0.26f, s * 0.20f)
                lineTo(s * 0.78f, s * 0.20f)
                lineTo(s * 0.65f, s * 0.39f)
                lineTo(s * 0.78f, s * 0.58f)
                lineTo(s * 0.26f, s * 0.58f)
                close()
            }
            drawPath(flag, tint)
        }
        ClockControl.Reset -> Icon(Symbols.RestartAlt, null, modifier)
        ClockControl.Other -> Unit
    }
}

private fun formatCompactSplit(millis: Long): String {
    val totalSecs = millis / 1000L
    val mins = totalSecs / 60L
    val secs = (totalSecs % 60L).toString().padStart(2, '0')
    val cs = ((millis / 10L) % 100L).toString().padStart(2, '0')
    return "$mins:$secs.$cs"
}
