@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.delay

internal val CallAccent = Color(0xFFB9F6CD)
private val AnswerInk = Color(0xFF0F2E1E)
private val ConnectedAccent = Color(0xFFC6D1FF)
private val EndedAccent = Color(0xFFE6C0E0)
private val RejectAccent = Color(0xFFFF8A80)
private val RejectInk = Color(0xFF3E0A09)
private val OpenContainer = Color(0xFF2B303D)
private val OpenInk = Color(0xFFE4E9F7)
private val PrimaryTextColor = Color(0xFFF7F9F8)

private const val CallHeroMinHeight = 52f
private const val CallBodyInset = 6f
private const val CallBottomPadding = 14f
private const val CallActionGap = 12f
private const val CallButtonMinHeight = 50f

private val CallPhase.accent: Color get() = when (this) {
    CallPhase.Ringing -> CallAccent
    CallPhase.Ongoing -> ConnectedAccent
    CallPhase.Ended, CallPhase.RingingEnded -> EndedAccent
}

private val CallPhase.badgeSurface: Color get() = when (this) {
    CallPhase.Ringing -> Color(0xFF1C3326)
    CallPhase.Ongoing -> Color(0xFF232C47)
    CallPhase.Ended, CallPhase.RingingEnded -> Color(0xFF34243A)
}

internal fun callCompactIconSizeDp(height: Float): Float = (height * .52f).coerceIn(12f, 26f)

@Composable
private fun callPulse(call: CallActivity, reduced: Boolean): State<Float> =
    if (call.phase == CallPhase.Ringing && !reduced) rememberInfiniteTransition(label = "incomingCall").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "callPulse",
    ) else rememberUpdatedState(0f)

@Composable
internal fun CompactCallIcon(call: CallActivity, size: Dp, reduced: Boolean) {
    val pulse = callPulse(call, reduced)
    Icon(
        Symbols.Call, null,
        Modifier.size(size).graphicsLayer {
            scaleX = 1f + pulse.value * .06f
            scaleY = scaleX
        },
        tint = call.phase.accent,
    )
}

@Composable
private fun CallBadge(call: CallActivity, reduced: Boolean, modifier: Modifier = Modifier) {
    val pulse = callPulse(call, reduced)
    val scheme = MaterialTheme.motionScheme
    val surface by animateColorAsState(
        call.phase.badgeSurface, if (reduced) snap() else scheme.fastEffectsSpec(), label = "callBadgeSurface",
    )
    val ink by animateColorAsState(
        call.phase.accent, if (reduced) snap() else scheme.fastEffectsSpec(), label = "callBadgeInk",
    )
    val corner by animateDpAsState(
        targetValue = if (call.endedAtMs != null) 14.dp else 23.dp,
        animationSpec = if (reduced) snap() else scheme.fastSpatialSpec(),
        label = "callBadgeCorner",
    )
    val handsetAngle by animateFloatAsState(
        targetValue = if (call.endedAtMs != null) 135f else 0f,
        animationSpec = if (reduced) snap() else scheme.fastSpatialSpec(),
        label = "callHandsetAngle",
    )
    val ringingFactor = if (call.phase == CallPhase.Ringing) 1f else 0f
    Box(
        modifier
            .size(46.dp)
            .clip(RoundedCornerShape(corner))
            .background(surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Symbols.Call,
            null,
            Modifier.size(23.dp).graphicsLayer {
                val sway = (1f - abs(2f * pulse.value - 1f)) * 6f * ringingFactor
                rotationZ = handsetAngle + sway
                scaleX = 1f + pulse.value * .03f * ringingFactor
                scaleY = scaleX
            },
            tint = ink,
        )
    }
}

@Composable
private fun rememberCallTime(call: CallActivity): State<Long> =
    produceState(SystemClock.elapsedRealtime(), call.key, call.phase, call.connectedAtMs) {
        val start = call.connectedAtMs
        value = SystemClock.elapsedRealtime()
        if (start != null && call.phase == CallPhase.Ongoing) {
            while (true) {
                delay(1_000L - ((value - start).coerceAtLeast(0L) % 1_000L))
                value = SystemClock.elapsedRealtime()
            }
        }
    }

@Composable
internal fun CallCompactReading(call: CallActivity, style: TextStyle, reduced: Boolean, secondary: Boolean = false) {
    val now by rememberCallTime(call)
    val context = LocalContext.current
    AnimatedContent(call, contentKey = { it.phase }, transitionSpec = {
        if (reduced) fadeIn(snap()) togetherWith fadeOut(snap())
        else (fadeIn(tween(180)) + slideInVertically(tween(210)) { it / 4 }) togetherWith fadeOut(tween(120))
    }, label = "callReading") { value ->
        Text(
            value.localizedReading(context, now, secondary),
            Modifier.widthIn(max = if (secondary) 68.dp else 108.dp),
            color = Color.White,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun callTopInsetDp(headerHeight: Float): Float =
    if (headerHeight > 0f) headerHeight + CallBodyInset else CallBottomPadding

internal fun callPanelHeightDp(call: CallActivity, headerHeight: Float, fontScale: Float): Float {
    val hasControls = call.reserveActionsOnEnd || CallControl.entries.any(call::supports)
    val heroHeight = maxOf(CallHeroMinHeight, 48f * fontScale + 6f)
    val actionsHeight = if (hasControls) CallActionGap + maxOf(CallButtonMinHeight, 32f * fontScale + 16f) else 0f
    return callTopInsetDp(headerHeight) + heroHeight + CallBottomPadding + actionsHeight
}

@Composable
internal fun ExpandedCall(
    call: CallActivity,
    headerHeight: Float,
    reduced: Boolean,
    anchors: IslandDetailAnchors?,
    onControl: (CallControl) -> Unit,
) {
    val now by rememberCallTime(call)
    val controls = when (call.phase) {
        CallPhase.Ringing -> listOf(CallControl.Decline, CallControl.Answer, CallControl.Open)
        CallPhase.Ongoing -> listOf(CallControl.Speaker, CallControl.Open, CallControl.HangUp)
        CallPhase.Ended, CallPhase.RingingEnded -> emptyList()
    }.filter(call::supports).let { actions ->
        if (CallControl.Answer in actions && CallControl.Decline in actions) actions - CallControl.Open else actions
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = callTopInsetDp(headerHeight).dp,
                bottom = CallBottomPadding.dp,
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = CallHeroMinHeight.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CallBadge(call, reduced, anchors?.leadingModifier ?: Modifier)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                CallHeroText(call, now, reduced, anchors)
            }
        }
        if (controls.isNotEmpty()) {
            Spacer(Modifier.height(CallActionGap.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val baseShapes = ButtonDefaults.shapes()
                val buttonShapes = if (reduced) baseShapes.copy(pressedShape = baseShapes.shape) else baseShapes
                controls.forEach { action ->
                    if (action == CallControl.Speaker) {
                        CallSpeakerButton(call.speakerEnabled, buttonShapes) { onControl(action) }
                    } else {
                        val width = if (controls.size == 1) Modifier.fillMaxWidth() else Modifier.weight(1f)
                        CallButton(action, width, buttonShapes) { onControl(action) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallHeroText(
    call: CallActivity,
    now: Long,
    reduced: Boolean,
    anchors: IslandDetailAnchors?,
) {
    val scheme = MaterialTheme.motionScheme
    AnimatedContent(call, contentKey = { it.phase }, transitionSpec = {
        if (reduced) fadeIn(snap()) togetherWith fadeOut(snap())
        else (fadeIn(tween(durationMillis = 135, delayMillis = 56)) +
            slideInVertically(scheme.fastSpatialSpec()) { it / 4 }) togetherWith
            (fadeOut(tween(durationMillis = 72)) + slideOutVertically(scheme.fastSpatialSpec()) { -it / 6 })
    }, label = "callHeroReading") { displayed ->
        val time = displayed.duration(now)
        val caller = displayed.caller
        val phaseLabel = stringResource(displayed.phase.labelRes)
        val value = if (displayed.phase == CallPhase.Ringing) caller.ifBlank { stringResource(R.string.unknown_caller) } else time ?: caller
        val caption = if (time != null && caller.isNotBlank()) "$phaseLabel · $caller" else phaseLabel
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (value.isNotBlank()) Text(
                    caption,
                    modifier = Modifier.weight(1f),
                    style = IslandTypography.labelMediumEmphasized,
                    color = displayed.phase.accent.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                ) else Spacer(Modifier.weight(1f))
            }
            val displayText = value.ifBlank { phaseLabel }
            val anchorModifier = if (displayed.phase == call.phase) anchors?.trailingModifier ?: Modifier else Modifier
            val isTimer = time != null
            val baseStyle = IslandTypography.headlineSmallEmphasized.copy(
                fontFamily = if (isTimer) ClockExpressiveFonts.Running else IslandTypography.headlineSmallEmphasized.fontFamily,
                fontWeight = if (isTimer) FontWeight(760) else FontWeight.Bold,
                fontSize = if (isTimer) 28.sp else 24.sp,
                lineHeight = if (isTimer) 32.sp else 28.sp,
                fontFeatureSettings = "tnum",
            )
            AdaptiveCallTitle(
                text = displayText,
                style = baseStyle,
                minScale = if (isTimer) 0.78f else 0.72f,
                modifier = Modifier.fillMaxWidth().then(anchorModifier),
            )
        }
    }
}

@Composable
private fun AdaptiveCallTitle(
    text: String,
    style: TextStyle,
    minScale: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val maxPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val measuredPx = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.coerceAtLeast(1)
        val scale = (maxPx / measuredPx).coerceIn(minScale, 1f)
        Text(
            text = text,
            color = PrimaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = if (scale < 0.99f) style.copy(
                fontSize = style.fontSize * scale,
                lineHeight = style.lineHeight * scale,
            ) else style,
        )
    }
}

@Composable
private fun CallSpeakerButton(enabled: Boolean?, shapes: ButtonShapes, onClick: () -> Unit) {
    val active = enabled == true
    val speakerLabel = stringResource(R.string.speaker)
    val speakerState = stringResource(if (active) R.string.on else R.string.off)
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 54.dp, height = CallButtonMinHeight.dp).semantics {
            contentDescription = speakerLabel
            if (enabled != null) stateDescription = speakerState
        },
        shapes = shapes,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) ConnectedAccent else OpenContainer,
            contentColor = if (active) Color(0xFF182348) else OpenInk,
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Icon(if (enabled == false) Symbols.VolumeOff else Symbols.VolumeUp, null, Modifier.size(22.dp))
    }
}

@Composable
private fun CallButton(action: CallControl, modifier: Modifier, shapes: ButtonShapes, onClick: () -> Unit) {
    val label = when (action) {
        CallControl.Answer -> stringResource(R.string.answer_call)
        CallControl.Decline -> stringResource(R.string.decline_call)
        CallControl.HangUp -> stringResource(R.string.end)
        CallControl.Open -> stringResource(R.string.open_call_screen)
        CallControl.Speaker -> stringResource(R.string.speaker)
    }
    val color = when (action) {
        CallControl.Answer -> CallAccent
        CallControl.Decline, CallControl.HangUp -> RejectAccent
        CallControl.Open, CallControl.Speaker -> OpenContainer
    }
    val ink = when (action) {
        CallControl.Answer -> AnswerInk
        CallControl.Decline, CallControl.HangUp -> RejectInk
        CallControl.Open, CallControl.Speaker -> OpenInk
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = CallButtonMinHeight.dp),
        shapes = shapes,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = ink),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(
            if (action == CallControl.Open) Symbols.ChevronRight else Symbols.Call,
            null,
            Modifier.size(18.dp).rotate(
                if (action == CallControl.Decline || action == CallControl.HangUp) 135f else 0f,
            ),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = IslandTypography.labelLargeEmphasized,
            textAlign = TextAlign.Center,
        )
    }
}
