@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal const val PaymentBackgroundPreference = "payment_background_shape"

internal enum class PaymentBackground(val label: Int, val polygon: RoundedPolygon? = null) {
    Standard(R.string.shape_rounded),
    Circle(R.string.shape_circle, MaterialShapes.Circle),
    Arch(R.string.shape_arch, MaterialShapes.Arch),
    Cookie6(R.string.shape_cookie6, MaterialShapes.Cookie6Sided),
    Cookie9(R.string.shape_cookie9, MaterialShapes.Cookie9Sided),
    SoftBurst(R.string.shape_burst, MaterialShapes.SoftBurst);

    @Composable
    fun outline(cornerRadius: Dp = PaymentIslandOptions.DEFAULT_CORNER_RADIUS_DP.dp): Shape =
        polygon?.toShape() ?: RoundedCornerShape(cornerRadius)

    companion object {
        fun fromId(id: String?): PaymentBackground = entries.firstOrNull { it.name == id } ?: Standard
    }
}

internal data class PaymentIslandOptions(
    val shape: PaymentBackground = PaymentBackground.Standard,
    val sizeDp: Float = DEFAULT_SIZE_DP,
    val cornerRadiusDp: Float = DEFAULT_CORNER_RADIUS_DP,
    val offsetXDp: Float = DEFAULT_OFFSET_X_DP,
    val offsetYDp: Float = DEFAULT_OFFSET_Y_DP,
) {
    val effectiveCornerRadiusDp: Float
        get() = effectiveCornerRadiusDp(sizeDp)

    fun effectiveCornerRadiusDp(actualSideDp: Float): Float =
        cornerRadiusDp.coerceIn(0f, (actualSideDp / 2f).coerceAtLeast(0f))

    fun safeContentWidthFraction(actualSideDp: Float): Float = when (shape) {
        PaymentBackground.Standard -> {
            val roundness = (effectiveCornerRadiusDp(actualSideDp) / (actualSideDp / 2f).coerceAtLeast(1f))
                .coerceIn(0f, 1f)
            0.86f - 0.08f * roundness
        }
        PaymentBackground.Circle, PaymentBackground.Arch -> 0.78f
        PaymentBackground.Cookie6, PaymentBackground.Cookie9, PaymentBackground.SoftBurst -> 0.72f
    }

    val isDefault: Boolean
        get() = shape == PaymentBackground.Standard &&
            sizeDp.roundToInt() == DEFAULT_SIZE_DP.roundToInt() &&
            cornerRadiusDp.roundToInt() == DEFAULT_CORNER_RADIUS_DP.roundToInt() &&
            offsetXDp.roundToInt() == DEFAULT_OFFSET_X_DP.roundToInt() &&
            offsetYDp.roundToInt() == DEFAULT_OFFSET_Y_DP.roundToInt()

    @Composable
    fun outline(actualSideDp: Float = sizeDp): Shape =
        shape.outline(effectiveCornerRadiusDp(actualSideDp).dp)

    companion object {
        const val KEY_SHAPE = PaymentBackgroundPreference
        const val KEY_SIZE = "payment_background_size"
        const val KEY_CORNER_RADIUS = "payment_background_corner_radius"
        const val KEY_OFFSET_X = "payment_background_offset_x"
        const val KEY_OFFSET_Y = "payment_background_offset_y"

        const val DEFAULT_SIZE_DP = 136f
        const val DEFAULT_CORNER_RADIUS_DP = 29f
        const val DEFAULT_OFFSET_X_DP = 0f
        const val DEFAULT_OFFSET_Y_DP = 0f

        val SizeRange = 96f..220f
        val CornerRadiusRange = 0f..72f
        val OffsetXRange = -120f..120f
        val OffsetYRange = -80f..180f

        fun from(prefs: SharedPreferences): PaymentIslandOptions = PaymentIslandOptions(
            shape = PaymentBackground.fromId(prefs.getString(KEY_SHAPE, null)),
            sizeDp = prefs.getFloat(KEY_SIZE, DEFAULT_SIZE_DP).coerceIn(SizeRange),
            cornerRadiusDp = prefs.getFloat(KEY_CORNER_RADIUS, DEFAULT_CORNER_RADIUS_DP).coerceIn(CornerRadiusRange),
            offsetXDp = prefs.getFloat(KEY_OFFSET_X, DEFAULT_OFFSET_X_DP).coerceIn(OffsetXRange),
            offsetYDp = prefs.getFloat(KEY_OFFSET_Y, DEFAULT_OFFSET_Y_DP).coerceIn(OffsetYRange),
        )
    }
}

internal fun snapPaymentHorizontalOffset(raw: Float): Float {
    val clamped = raw.coerceIn(PaymentIslandOptions.OffsetXRange)
    return if (abs(clamped) <= 1.5f) 0f else clamped
}

internal fun snapPaymentVerticalOffset(raw: Float): Float {
    val clamped = raw.coerceIn(PaymentIslandOptions.OffsetYRange)
    return if (abs(clamped) <= 1.5f) 0f else clamped
}

internal fun formatPaymentHorizontalOffset(offsetXDp: Float): String {
    val value = offsetXDp.roundToInt()
    return when {
        value == 0 -> "中央"
        value < 0 -> "左 ${-value} dp"
        else -> "右 $value dp"
    }
}

internal fun formatPaymentVerticalOffset(offsetYDp: Float): String {
    val value = offsetYDp.roundToInt()
    return when {
        value == 0 -> "標準"
        value < 0 -> "$value dp"
        else -> "+$value dp"
    }
}

internal data class PaymentIslandPlacement(
    val sidePx: Int,
    val centerXPx: Float,
    val topPx: Int,
    val origin: Offset,
    val seedScale: Offset,
    val exitOrigin: Offset,
    val exitScale: Offset,
    val cameraClearancePx: Int,
)

internal fun resolvePaymentPlacement(
    options: PaymentIslandOptions,
    screenWidthPx: Int,
    maxWidthPx: Int,
    maxHeightPx: Int,
    density: Float,
    anchorXPx: Float,
    anchorYPx: Float,
    windowTopPx: Int,
    baseTopOffsetPx: Int = 0,
    compactHeightPx: Int,
    cameraGapPx: Int,
    cameraLeftPx: Int? = null,
    cameraTopPx: Int? = null,
    cameraRightPx: Int? = null,
    cameraBottomPx: Int? = null,
): PaymentIslandPlacement {
    val horizontalMarginPx = (10f * density).roundToInt()
    val desiredSidePx = (options.sizeDp * density).roundToInt()
    val sidePx = minOf(desiredSidePx, maxWidthPx - horizontalMarginPx * 2, maxHeightPx).coerceAtLeast(1)

    val minCenter = sidePx / 2f + horizontalMarginPx
    val maxCenter = (screenWidthPx - sidePx / 2f - horizontalMarginPx).coerceAtLeast(minCenter)
    val centerXPx = (anchorXPx + options.offsetXDp * density).coerceIn(minCenter, maxCenter)

    val minVisibleHeightPx = min(sidePx, (72f * density).roundToInt())
    val minTopPx = -(sidePx - minVisibleHeightPx)
    val maxTopPx = (maxHeightPx - sidePx).coerceAtLeast(minTopPx)
    val desiredTopPx = baseTopOffsetPx + (options.offsetYDp * density).roundToInt()
    val topPx = desiredTopPx.coerceIn(minTopPx, maxTopPx)

    val cameraWidthPx = if (cameraLeftPx != null && cameraRightPx != null) {
        (cameraRightPx - cameraLeftPx).coerceAtLeast(0)
    } else 0
    val seedWidth = max((58f * density).roundToInt(), cameraWidthPx + (18f * density).roundToInt()).coerceAtMost(sidePx)
    val seedHeight = compactHeightPx.coerceAtMost(sidePx)
    val originY = (anchorYPx - topPx - seedHeight / 2f).coerceAtLeast(-topPx.toFloat())
    val origin = Offset(anchorXPx - centerXPx, originY)
    val seedScale = Offset(seedWidth / sidePx.toFloat(), seedHeight / sidePx.toFloat())

    // Physical punch-hole pill sits inside [baseTopOffsetPx .. min(cameraBottom - windowTop, baseTopOffsetPx + compactHeightPx)].
    // Using boundingRectTop.exactCenterY() directly aims too high because Android's top cutout rect always starts at y = 0.
    val holeTopPx = baseTopOffsetPx.toFloat()
    val holeBottomPx = if (cameraBottomPx != null) {
        val cutoutBottomLocal = (cameraBottomPx - windowTopPx).toFloat()
        min(cutoutBottomLocal, holeTopPx + compactHeightPx.toFloat()).coerceAtLeast(holeTopPx + 18f * density)
    } else {
        holeTopPx + compactHeightPx.toFloat()
    }
    val holeHeightPx = (holeBottomPx - holeTopPx).coerceAtLeast(18f * density)
    val holeWidthPx = if (cameraWidthPx > 0) min(cameraWidthPx.toFloat(), holeHeightPx * 1.15f) else holeHeightPx
    val holeCenterYPx = holeTopPx + holeHeightPx / 2f

    val targetHoleWidthPx = (holeWidthPx * 0.62f).coerceAtLeast(14f * density)
    val targetHoleHeightPx = (holeHeightPx * 0.62f).coerceAtLeast(14f * density)
    val exitScaleX = (targetHoleWidthPx / sidePx.toFloat()).coerceIn(0.06f, 0.24f)
    val exitScaleY = (targetHoleHeightPx / sidePx.toFloat()).coerceIn(0.06f, 0.24f)
    val exitScale = Offset(exitScaleX, exitScaleY)
    val exitOrigin = Offset(
        x = anchorXPx - centerXPx,
        y = holeCenterYPx - topPx - (sidePx * exitScaleY) / 2f,
    )

    val islandLeft = centerXPx - sidePx / 2f
    val islandRight = centerXPx + sidePx / 2f
    val islandScreenTop = windowTopPx + topPx
    val overlapsCameraHorizontally = cameraLeftPx != null && cameraRightPx != null &&
        islandLeft < cameraRightPx && islandRight > cameraLeftPx
    val cameraClearancePx = if (overlapsCameraHorizontally && cameraBottomPx != null) {
        (cameraBottomPx - islandScreenTop + cameraGapPx)
            .coerceIn(0, (sidePx - (64f * density).roundToInt()).coerceAtLeast(0))
    } else 0

    return PaymentIslandPlacement(
        sidePx = sidePx,
        centerXPx = centerXPx,
        topPx = topPx,
        origin = origin,
        seedScale = seedScale,
        exitOrigin = exitOrigin,
        exitScale = exitScale,
        cameraClearancePx = cameraClearancePx,
    )
}

internal object PaymentBackgroundPreferences {
    private val mutable = MutableStateFlow(PaymentIslandOptions())
    val options: StateFlow<PaymentIslandOptions> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, _ ->
        mutable.value = PaymentIslandOptions.from(shared)
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = PaymentIslandOptions.from(shared)
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun update(shared: SharedPreferences, transform: (PaymentIslandOptions) -> PaymentIslandOptions) {
        val next = transform(PaymentIslandOptions.from(shared))
        shared.edit()
            .putString(PaymentIslandOptions.KEY_SHAPE, next.shape.name)
            .putFloat(PaymentIslandOptions.KEY_SIZE, next.sizeDp.coerceIn(PaymentIslandOptions.SizeRange))
            .putFloat(PaymentIslandOptions.KEY_CORNER_RADIUS, next.cornerRadiusDp.coerceIn(PaymentIslandOptions.CornerRadiusRange))
            .putFloat(PaymentIslandOptions.KEY_OFFSET_X, next.offsetXDp.coerceIn(PaymentIslandOptions.OffsetXRange))
            .putFloat(PaymentIslandOptions.KEY_OFFSET_Y, next.offsetYDp.coerceIn(PaymentIslandOptions.OffsetYRange))
            .apply()
        mutable.value = next
    }

    fun reset(shared: SharedPreferences) {
        val defaults = PaymentIslandOptions()
        shared.edit()
            .putString(PaymentIslandOptions.KEY_SHAPE, defaults.shape.name)
            .putFloat(PaymentIslandOptions.KEY_SIZE, defaults.sizeDp)
            .putFloat(PaymentIslandOptions.KEY_CORNER_RADIUS, defaults.cornerRadiusDp)
            .putFloat(PaymentIslandOptions.KEY_OFFSET_X, defaults.offsetXDp)
            .putFloat(PaymentIslandOptions.KEY_OFFSET_Y, defaults.offsetYDp)
            .apply()
        mutable.value = defaults
    }
}

@Composable
internal fun PaymentBackgroundSettings(
    prefs: SharedPreferences,
    onPreview: () -> Unit,
) {
    val options by PaymentBackgroundPreferences.options.collectAsState()
    val colors = MaterialTheme.colorScheme
    val isStandard = options.shape == PaymentBackground.Standard
    val itemCount = 5

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = stringResource(R.string.payment_shape),
            trailing = {
                TextButton(
                    onClick = { PaymentBackgroundPreferences.reset(prefs) },
                    enabled = !options.isDefault,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(stringResource(R.string.reset_defaults), style = MaterialTheme.typography.labelMediumEmphasized)
                }
            },
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedSurface(index = 0, count = itemCount) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PaymentBackground.entries.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { background ->
                                val checked = options.shape == background
                                val tileBg by animateColorAsState(
                                    if (checked) colors.primary else colors.surfaceContainerHigh,
                                    animationSpec = expressiveEffectsSpec(),
                                    label = "paymentShapeBg",
                                )
                                val tileFg by animateColorAsState(
                                    if (checked) colors.onPrimary else colors.onSurface,
                                    animationSpec = expressiveEffectsSpec(),
                                    label = "paymentShapeFg",
                                )
                                val tileCorner by animateDpAsState(
                                    if (checked) 18.dp else 14.dp,
                                    animationSpec = expressiveSpatialSpec(),
                                    label = "paymentShapeCorner",
                                )
                                val glyphRadius = if (background == PaymentBackground.Standard) {
                                    (26f * (options.effectiveCornerRadiusDp / options.sizeDp)).coerceIn(0f, 13f).dp
                                } else 7.dp
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(tileCorner),
                                    color = tileBg,
                                    contentColor = tileFg,
                                ) {
                                    Column(
                                        Modifier
                                            .selectable(checked, role = Role.RadioButton) {
                                                PaymentBackgroundPreferences.update(prefs) { it.copy(shape = background) }
                                            }
                                            .heightIn(min = 58.dp)
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(26.dp)
                                                .background(
                                                    if (checked) colors.onPrimary else colors.onSurfaceVariant.copy(alpha = 0.78f),
                                                    background.outline(glyphRadius),
                                                ),
                                        )
                                        Text(
                                            stringResource(background.label),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SegmentedSliderItem(
                label = stringResource(R.string.size),
                value = options.sizeDp,
                range = PaymentIslandOptions.SizeRange,
                onValueChange = { value ->
                    PaymentBackgroundPreferences.update(prefs) { it.copy(sizeDp = value) }
                },
                index = 1,
                count = itemCount,
                valueLabel = "${options.sizeDp.roundToInt()} dp",
            )

            val cornerClamped = isStandard && options.cornerRadiusDp > options.sizeDp / 2f + 0.5f
            SegmentedSliderItem(
                label = stringResource(R.string.corner_radius),
                value = options.cornerRadiusDp,
                range = PaymentIslandOptions.CornerRadiusRange,
                onValueChange = { value ->
                    PaymentBackgroundPreferences.update(prefs) { it.copy(cornerRadiusDp = value) }
                },
                index = 2,
                count = itemCount,
                valueLabel = if (isStandard) "${options.effectiveCornerRadiusDp.roundToInt()} dp" else stringResource(R.string.not_applicable),
                enabled = isStandard,
                supportingText = when {
                    !isStandard -> stringResource(R.string.rounded_shape_only)
                    cornerClamped -> stringResource(R.string.corner_limit, (options.sizeDp / 2f).roundToInt())
                    else -> null
                },
            )

            val offsetXValue = options.offsetXDp.roundToInt()
            SegmentedSliderItem(
                label = stringResource(R.string.horizontal_position),
                value = options.offsetXDp,
                range = PaymentIslandOptions.OffsetXRange,
                onValueChange = { value ->
                    val snapped = snapPaymentHorizontalOffset(value)
                    PaymentBackgroundPreferences.update(prefs) { it.copy(offsetXDp = snapped) }
                },
                index = 3,
                count = itemCount,
                valueLabel = when {
                    offsetXValue == 0 -> stringResource(R.string.center)
                    offsetXValue < 0 -> stringResource(R.string.offset_left, -offsetXValue)
                    else -> stringResource(R.string.offset_right, offsetXValue)
                },
            )

            val offsetYValue = options.offsetYDp.roundToInt()
            SegmentedSliderItem(
                label = stringResource(R.string.vertical_position),
                value = options.offsetYDp,
                range = PaymentIslandOptions.OffsetYRange,
                onValueChange = { value ->
                    val snapped = snapPaymentVerticalOffset(value)
                    PaymentBackgroundPreferences.update(prefs) { it.copy(offsetYDp = snapped) }
                },
                index = 4,
                count = itemCount,
                valueLabel = when {
                    offsetYValue == 0 -> stringResource(R.string.standard)
                    offsetYValue < 0 -> "$offsetYValue dp"
                    else -> "+$offsetYValue dp"
                },
            )
        }

        SettingsPress(PressKind.FilledTonalButton,
            onClick = onPreview,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.show_payment_demo))
        }
    }
}
