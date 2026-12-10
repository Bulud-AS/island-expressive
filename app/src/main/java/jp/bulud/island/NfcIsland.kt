@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import android.animation.ValueAnimator
import android.content.Context
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

private const val NfcNoticeMillis = 2_300L
private const val WalletAmountNoticeMillis = 3_200L
internal const val CameraIslandExitMillis = 380f
internal const val NfcIslandHandoffMillis = 170L
internal const val NfcCardExitStartMillis = 1_000f
internal const val NfcCardExitMillis = 320f
internal const val NfcAmountRevealStartMillis = 1_060f
internal const val NfcAmountRevealMillis = 300f
internal const val NfcReducedTimeMillis = NfcAmountRevealStartMillis + NfcAmountRevealMillis
private val NfcExpansionEasing = CubicBezierEasing(0.14f, 0.50f, 0.26f, 1f)
private val CameraSuctionEasing = CubicBezierEasing(0.42f, 0f, 0.24f, 1f)
private val NfcCardExitEasing = CubicBezierEasing(0.32f, 0f, 0.20f, 1f)
private val NfcAmountRevealEasing = CubicBezierEasing(0.16f, 1f, 0.30f, 1f)

internal data class CameraIslandExitState(
    val progress: Float,
    val scaleX: Float,
    val scaleY: Float,
    val translationX: Float,
    val translationY: Float,
    val containerAlpha: Float,
    val contentAlpha: Float,
    val contentScale: Float,
    val blurFraction: Float,
    val cornerMorph: Float,
    val rotationX: Float,
)

internal fun cameraIslandExitState(
    elapsed: Float,
    exitStart: Float,
    exitMillis: Float,
    exitOrigin: Offset,
    exitScale: Offset,
    containerFadeStart: Float = 0.76f,
): CameraIslandExitState {
    val raw = ((elapsed - exitStart) / exitMillis).coerceIn(0f, 1f)
    if (raw <= 0f) {
        return CameraIslandExitState(
            progress = 0f,
            scaleX = 1f,
            scaleY = 1f,
            translationX = 0f,
            translationY = 0f,
            containerAlpha = 1f,
            contentAlpha = 1f,
            contentScale = 1f,
            blurFraction = 0f,
            cornerMorph = 0f,
            rotationX = 0f,
        )
    }
    val suction = CameraSuctionEasing.transform(raw)
    val pop = (-suction).coerceAtLeast(0f)
    val pull = suction.coerceAtLeast(0f)
    val pinchX = pull.pow(0.86f)
    val pullY = pull.pow(1.04f)
    val containerFade = ((raw - containerFadeStart) / (1f - containerFadeStart)).coerceIn(0f, 1f).pow(1.5f)
    val contentFade = FastOutSlowInEasing.transform(((raw - 0.08f) / 0.38f).coerceIn(0f, 1f))
    return CameraIslandExitState(
        progress = pull,
        scaleX = if (suction < 0f) 1f + pop * 0.65f else 1f + (exitScale.x - 1f) * pinchX,
        scaleY = if (suction < 0f) 1f + pop * 0.40f else 1f + (exitScale.y - 1f) * pullY,
        translationX = exitOrigin.x * pull,
        translationY = if (suction < 0f) pop * 18f else exitOrigin.y * pull,
        containerAlpha = 1f - containerFade,
        contentAlpha = 1f - contentFade,
        contentScale = 1f - 0.16f * contentFade,
        blurFraction = ((raw - 0.42f) / 0.58f).coerceIn(0f, 1f).pow(1.1f),
        cornerMorph = pull.pow(0.75f),
        rotationX = if (suction < 0f) -pop * 35f else 0f,
    )
}

@Composable
internal fun rememberExitBlurLadder(enabled: Boolean): List<BlurEffect> {
    val density = LocalDensity.current.density
    return remember(enabled, density) {
        if (enabled) List(10) { index ->
            val radius = (index + 1) * density * 0.52f
            BlurEffect(radiusX = radius, radiusY = radius * 0.90f, edgeTreatment = TileMode.Decal)
        } else emptyList()
    }
}

internal fun Modifier.cameraIslandMotion(
    time: State<Float>,
    placement: PaymentIslandPlacement,
    exitStart: Float,
    exitMillis: Float = CameraIslandExitMillis,
    exitBlur: List<BlurEffect> = emptyList(),
    morphToCircleCornerPercent: Float? = null,
): Modifier = graphicsLayer {
    val elapsed = time.value
    transformOrigin = TransformOrigin(0.5f, 0f)
    cameraDistance = size.height * 2.0f
    if (elapsed >= exitStart) {
        val exit = cameraIslandExitState(elapsed, exitStart, exitMillis, placement.exitOrigin, placement.exitScale)
        alpha = exit.containerAlpha
        scaleX = exit.scaleX
        scaleY = exit.scaleY
        translationX = exit.translationX
        translationY = exit.translationY
        rotationX = exit.rotationX
        if (morphToCircleCornerPercent != null && exit.cornerMorph > 0.01f) {
            val pct = (morphToCircleCornerPercent + (50f - morphToCircleCornerPercent) * exit.cornerMorph)
                .roundToInt().coerceIn(0, 50)
            shape = RoundedCornerShape(pct)
            clip = true
        }
        if (exitBlur.isNotEmpty()) {
            val level = (exitBlur.size * exit.blurFraction).roundToInt()
            renderEffect = exitBlur.getOrNull(level - 1)
        }
    } else {
        val entrance = NfcExpansionEasing.transform((elapsed / 315f).coerceIn(0f, 1f))
        alpha = (elapsed / 100f).coerceIn(0f, 1f)
        scaleX = placement.seedScale.x + (1f - placement.seedScale.x) * entrance
        scaleY = placement.seedScale.y + (1f - placement.seedScale.y) * entrance
        translationX = placement.origin.x * (1f - entrance)
        translationY = placement.origin.y * (1f - entrance)
        rotationX = -12f * (1f - entrance)
        renderEffect = null
    }
}

internal fun Modifier.cameraIslandExitContentFade(
    time: State<Float>,
    exitStart: Float,
    exitMillis: Float = CameraIslandExitMillis,
): Modifier = graphicsLayer {
    val raw = ((time.value - exitStart) / exitMillis).coerceIn(0f, 1f)
    if (raw > 0f) {
        val fade = FastOutSlowInEasing.transform(((raw - 0.08f) / 0.38f).coerceIn(0f, 1f))
        alpha = 1f - fade
        val s = 1f - 0.16f * fade
        scaleX = s
        scaleY = s
    }
}

internal data class NfcCardExitVisual(
    val translationY: Float,
    val scale: Float,
    val alpha: Float,
    val blurFraction: Float,
)

internal fun nfcCardExitProgress(time: Float): Float =
    NfcCardExitEasing.transform(((time - NfcCardExitStartMillis) / NfcCardExitMillis).coerceIn(0f, 1f))

internal fun nfcCardExitVisual(time: Float, travelPx: Float): NfcCardExitVisual {
    val exit = nfcCardExitProgress(time)
    val fade = FastOutSlowInEasing.transform(
        ((time - NfcCardExitStartMillis) / (NfcCardExitMillis * 0.92f)).coerceIn(0f, 1f),
    )
    return NfcCardExitVisual(
        translationY = -travelPx * exit,
        scale = 1f - 0.44f * exit,
        alpha = 1f - fade,
        blurFraction = exit.pow(0.8f),
    )
}

internal fun nfcAmountRevealProgress(time: Float): Float =
    NfcAmountRevealEasing.transform(((time - NfcAmountRevealStartMillis) / NfcAmountRevealMillis).coerceIn(0f, 1f))

class NfcNotice private constructor(
    val label: String,
    val demo: Boolean,
    private val startedAtMs: Long,
    internal val handoffMillis: Long = 0L,
    internal val amountYen: Long? = null,
) {
    internal val durationMillis = if (amountYen == null) NfcNoticeMillis else WalletAmountNoticeMillis
    internal val expiresAtMs = startedAtMs + handoffMillis + durationMillis
    internal val isWalletPurchase = !demo && amountYen != null

    internal fun interruptingIsland() =
        NfcNotice(label, demo, startedAtMs, NfcIslandHandoffMillis, amountYen)

    companion object {
        internal fun demo(nowMs: Long = SystemClock.elapsedRealtime(), amountYen: Long? = null, context: Context? = null) =
            NfcNotice("Demo card", demo = true, nowMs, amountYen = amountYen)

        internal fun walletPurchase(amountYen: Long, context: Context? = null) =
            NfcNotice(context?.let { IslandLanguage.text(it, R.string.nfc_google_wallet) } ?: "Google ウォレット", demo = false, SystemClock.elapsedRealtime(), amountYen = amountYen)

        internal fun fromTag(tag: Tag, context: Context? = null): NfcNotice {
            val tech = tag.techList
            val label = when {
                NfcF::class.java.name in tech -> "NFC-F"
                IsoDep::class.java.name in tech -> "ISO-DEP"
                Ndef::class.java.name in tech -> context?.let { IslandLanguage.text(it, R.string.nfc_ndef_tag) } ?: "NDEFタグ"
                NfcA::class.java.name in tech -> "NFC-A"
                NfcB::class.java.name in tech -> "NFC-B"
                NfcV::class.java.name in tech -> "NFC-V"
                else -> context?.let { IslandLanguage.text(it, R.string.nfc_tag) } ?: "NFCタグ"
            }
            return NfcNotice(label, demo = false, SystemClock.elapsedRealtime())
        }
    }
}

internal fun publishNfcNotice(context: Context, notice: NfcNotice) {
    val motion = ValueAnimator.areAnimatorsEnabled() &&
        !context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("reduce", false)
    IslandBus.update { current ->
        if (notice.isWalletPurchase && !current.overlay) return@update current
        val handoff = current.nfc == null && motion && DisplayPolicy.show(current.forDisplay())
        current.copy(nfc = if (handoff) notice.interruptingIsland() else notice, message = "")
    }
}

@Composable
internal fun rememberNfcTime(notice: NfcNotice, reduced: Boolean): State<Float> {
    val time = remember(notice) { Animatable(if (reduced) NfcReducedTimeMillis else -notice.handoffMillis.toFloat()) }
    LaunchedEffect(notice, reduced) {
        if (reduced) time.snapTo(NfcReducedTimeMillis)
        else {
            val remaining = (notice.expiresAtMs - SystemClock.elapsedRealtime())
                .coerceIn(1L, notice.handoffMillis + notice.durationMillis)
            time.snapTo((notice.durationMillis - remaining).toFloat())
            time.animateTo(notice.durationMillis.toFloat(), tween(remaining.toInt(), easing = LinearEasing))
        }
    }
    return time.asState()
}

@Composable
internal fun NfcIsland(
    notice: NfcNotice,
    time: State<Float>,
    placement: PaymentIslandPlacement,
    sideDp: Dp,
    cameraClearance: Dp,
    blurEnabled: Boolean,
    exitBlurEnabled: Boolean,
    cameraSafeForeground: Modifier,
    options: PaymentIslandOptions,
) {
    val localDensity = LocalDensity.current
    val density = localDensity.density
    val arrivalBlur = remember(blurEnabled, density) {
        if (blurEnabled) List(8) { index ->
            val radius = (index + 1) * density * 0.35f
            BlurEffect(radiusX = radius, radiusY = radius * 0.78f, edgeTreatment = TileMode.Decal)
        } else emptyList()
    }
    val exitBlur = rememberExitBlurLadder(exitBlurEnabled)
    val showCard by remember(time) { derivedStateOf { time.value < NfcCardExitStartMillis + NfcCardExitMillis } }
    val showResult by remember(time) { derivedStateOf { time.value >= NfcAmountRevealStartMillis } }
    val resultReadable by remember(time) {
        derivedStateOf { time.value >= NfcAmountRevealStartMillis + NfcAmountRevealMillis * 0.5f }
    }
    val amount = remember(notice.amountYen) {
        notice.amountYen?.let { "¥" + NumberFormat.getIntegerInstance(Locale.JAPAN).format(it) }
    }
    val amountLabel = if (notice.demo) "Demo" else stringResource(R.string.nfc_wallet_notification)
    val readCompleteLabel = stringResource(R.string.nfc_read_complete)
    val amountAnnouncement = notice.amountYen?.let { stringResource(R.string.nfc_amount_announcement, amountLabel, it) }
    val readCompleteAnnouncement = stringResource(R.string.nfc_read_complete_announcement, notice.label)
    val readingAnnouncement = stringResource(R.string.nfc_reading_announcement, notice.label)
    val roundnessRatio = if (options.shape == PaymentBackground.Standard) {
        (options.effectiveCornerRadiusDp / (sideDp.value / 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    } else 1f
    val rawCardWidth = sideDp * if (options.shape == PaymentBackground.Standard) {
        0.82f - 0.12f * roundnessRatio
    } else 0.69f
    val availableHeight = (sideDp - cameraClearance).coerceAtLeast(48.dp)
    val maxCardWidthForHeight = (availableHeight * 0.88f) * (112f / 91f)
    val cardWidth = minOf(rawCardWidth, maxCardWidthForHeight)
    val cardHeight = cardWidth * (91f / 112f)
    val exitTravelPx = with(localDensity) { (sideDp * 0.28f).toPx() }
    val safeContentWidth = sideDp * options.safeContentWidthFraction(sideDp.value)

    val exitStart = notice.durationMillis - CameraIslandExitMillis
    val standardCornerPercent = if (options.shape == PaymentBackground.Standard) {
        (options.effectiveCornerRadiusDp(sideDp.value) / sideDp.value.coerceAtLeast(1f) * 100f).coerceIn(0f, 50f)
    } else null
    Surface(
        modifier = Modifier.fillMaxSize().cameraIslandMotion(
            time, placement, exitStart, CameraIslandExitMillis, exitBlur, standardCornerPercent,
        ).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = when {
                amount != null && resultReadable -> amountAnnouncement ?: amountLabel
                amount != null -> amountLabel
                resultReadable -> readCompleteAnnouncement
                else -> readingAnnouncement
            }
        },
        shape = options.outline(sideDp.value),
        color = Color.Black,
    ) {
        Box(
            Modifier.fillMaxSize()
                .padding(top = cameraClearance)
                .then(cameraSafeForeground)
                .cameraIslandExitContentFade(time, exitStart, CameraIslandExitMillis),
            contentAlignment = Alignment.Center,
        ) {
            if (showCard) {
                Box(Modifier.graphicsLayer {
                    val elapsed = time.value
                    val exit = nfcCardExitVisual(elapsed, exitTravelPx)
                    translationY = exit.translationY
                    scaleX = exit.scale
                    scaleY = exit.scale
                    alpha = exit.alpha
                    renderEffect = when {
                        elapsed >= NfcCardExitStartMillis && exitBlur.isNotEmpty() -> {
                            val level = (exitBlur.size * exit.blurFraction).roundToInt()
                            exitBlur.getOrNull(level - 1)
                        }
                        arrivalBlur.isNotEmpty() -> {
                            val remaining = 1f - nfcCardArrival(elapsed)
                            val level = (arrivalBlur.size * remaining * remaining).roundToInt()
                            arrivalBlur.getOrNull(level - 1)
                        }
                        else -> null
                    }
                }) {
                    NfcMetalCard(time, Modifier.size(cardWidth, cardHeight))
                }
            }
            if (showResult) {
                NfcCenteredResult(
                    time = time,
                    primary = amount ?: notice.label,
                    secondary = if (amount != null) amountLabel else readCompleteLabel,
                    sideDp = sideDp,
                    maxWidth = safeContentWidth,
                    blur = exitBlur,
                )
            }
        }
    }
}

@Composable
private fun NfcCenteredResult(
    time: State<Float>,
    primary: String,
    secondary: String,
    sideDp: Dp,
    maxWidth: Dp,
    blur: List<BlurEffect>,
) {
    val liftPx = with(LocalDensity.current) { (sideDp * 0.08f).toPx() }
    val primaryMaxSp = (sideDp.value * 0.21f).coerceIn(18f, 34f).sp
    val secondaryMaxSp = (sideDp.value * 0.088f).coerceIn(10f, 14f).sp
    Column(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .graphicsLayer {
                val reveal = nfcAmountRevealProgress(time.value)
                alpha = reveal
                translationY = liftPx * (1f - reveal)
                scaleX = 0.88f + 0.12f * reveal
                scaleY = scaleX
                val blurLevel = (blur.size * (1f - reveal) * 0.6f).roundToInt()
                renderEffect = blur.getOrNull(blurLevel - 1)
            }
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        val fontOptions by FontStylePreferences.options.collectAsState()
        BasicText(
            text = primary,
            modifier = Modifier.fillMaxWidth().heightIn(max = (sideDp * 0.30f).coerceAtLeast(30.dp)),
            style = IslandTypography.headlineSmallEmphasized.copy(
                fontFamily = IslandActivityFonts.paymentAmount(fontOptions),
                color = Color(0xFFF6F0FF),
                lineHeight = TextUnit.Unspecified,
                fontFeatureSettings = "tnum",
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = primaryMaxSp),
        )
        BasicText(
            text = secondary,
            modifier = Modifier.fillMaxWidth().heightIn(max = (sideDp * 0.16f).coerceAtLeast(18.dp)),
            style = IslandTypography.labelMedium.copy(
                color = Color(0xFFD0C5E4),
                lineHeight = TextUnit.Unspecified,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = secondaryMaxSp),
        )
    }
}
