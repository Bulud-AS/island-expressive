@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

private const val ResultStartMillis = 520f
internal const val BluetoothModelSpinMillis = 1_100f
private const val BluetoothModelArrivalMillis = 260f
internal const val BluetoothModelAtlasColumns = 12
internal const val BluetoothModelAtlasRows = 12
internal const val BluetoothModelAtlasFrames = BluetoothModelAtlasColumns * BluetoothModelAtlasRows
private const val BluetoothModelSpinExponent = 1.85f

private object BluetoothModelAtlasCache {
    private val cache = LruCache<Int, ImageBitmap>(3)
    private val allResources = intArrayOf(
        R.drawable.bluetooth_model_earbuds,
        R.drawable.bluetooth_model_headphones,
        R.drawable.bluetooth_model_speaker,
    )

    @Synchronized
    fun get(resId: Int): ImageBitmap? = cache.get(resId)

    @Synchronized
    fun put(resId: Int, bitmap: ImageBitmap) {
        cache.put(resId, bitmap)
    }

    suspend fun load(resources: android.content.res.Resources, resId: Int): ImageBitmap? {
        get(resId)?.let { return it }
        val decoded = withContext(Dispatchers.IO) {
            BitmapFactory.decodeResource(resources, resId)?.asImageBitmap()
        } ?: return null
        put(resId, decoded)
        return decoded
    }

    suspend fun prewarmOthers(resources: android.content.res.Resources, excludeResId: Int?) {
        for (resId in allResources) {
            if (resId == excludeResId || get(resId) != null) continue
            load(resources, resId)
        }
    }
}

internal fun bluetoothModelContinuousFrame(timeMs: Float, frames: Int = BluetoothModelAtlasFrames): Float {
    val u = (timeMs / BluetoothModelSpinMillis).coerceIn(0f, 1f)
    val remaining = (1f - u).pow(BluetoothModelSpinExponent)
    return remaining * frames
}

@Composable
internal fun BluetoothConnectionIsland(
    notice: BluetoothNotice,
    placement: PaymentIslandPlacement,
    motionAllowed: Boolean,
    blurEnabled: Boolean,
    cameraSafeForeground: @Composable (State<Float>) -> Modifier,
) {
    val elapsed = remember(notice.startedAtMs, motionAllowed) {
        Animatable(if (motionAllowed) -150f else BluetoothModelSpinMillis)
    }
    LaunchedEffect(notice.startedAtMs, motionAllowed) {
        if (!motionAllowed) return@LaunchedEffect
        val entranceAt = notice.startedAtMs + 150L
        val now = SystemClock.elapsedRealtime()
        elapsed.snapTo((now - entranceAt).toFloat())
        elapsed.animateTo(
            (notice.expiresAtMs - entranceAt).toFloat(),
            tween((notice.expiresAtMs - now).coerceAtLeast(1).toInt(), easing = LinearEasing),
        )
    }
    val time = elapsed.asState()
    val density = LocalDensity.current.density
    val side = (placement.sidePx / density).dp
    val cameraClearance = (placement.cameraClearancePx / density).dp
    val blur = remember(blurEnabled, density) {
        if (blurEnabled) List(8) {
            val radius = (it + 1) * density * 0.56f
            BlurEffect(radiusX = radius, radiusY = radius * 0.78f, edgeTreatment = TileMode.Decal)
        } else emptyList()
    }
    val exitBlur = rememberExitBlurLadder(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && motionAllowed)
    val details = notice.details
    val left = details?.left
    val right = details?.right
    val connectedText = stringResource(R.string.bt_connected_announcement, notice.name)
    val leftText = left?.let { stringResource(R.string.bt_left_percent, it) }
    val rightText = right?.let { stringResource(R.string.bt_right_percent, it) }
    val batteryText = notice.batteryPercent?.let { stringResource(R.string.bt_battery_percent, it) }
    val announcement = buildString {
        append(connectedText)
        if (left != null || right != null) {
            leftText?.let { append(it) }
            rightText?.let { append(it) }
        } else batteryText?.let { append(it) }
    }
    val exitAt = (notice.expiresAtMs - notice.startedAtMs - 150L).toFloat() - CameraIslandExitMillis
    val baseCornerPercent = (38f / side.value.coerceAtLeast(1f) * 100f).coerceIn(0f, 50f)
    Surface(
        modifier = Modifier.fillMaxSize().cameraIslandMotion(
            time, placement, exitAt, CameraIslandExitMillis, exitBlur, baseCornerPercent,
        ).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = announcement
        },
        shape = RoundedCornerShape(38.dp),
        color = Color.Black,
        contentColor = Color(0xFFF2F4FA),
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(start = side * 0.08f, end = side * 0.08f, top = cameraClearance, bottom = 12.dp)
                .then(cameraSafeForeground(time))
                .cameraIslandExitContentFade(time, exitAt, CameraIslandExitMillis)
                .clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().weight(1f).heightIn(min = 52.dp),
                contentAlignment = Alignment.Center,
            ) {
                BluetoothModel(
                    notice.kind, time,
                    Modifier.size(minOf(maxWidth, maxHeight, side * 0.60f)).graphicsLayer {
                        val settled = FastOutSlowInEasing.transform((time.value / BluetoothModelArrivalMillis).coerceIn(0f, 1f))
                        val remaining = 1f - settled
                        alpha = settled
                        scaleX = 0.84f + 0.16f * settled
                        scaleY = scaleX
                        val blurLevel = (blur.size * remaining * remaining).roundToInt()
                        renderEffect = blur.getOrNull(blurLevel - 1)
                    },
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    val reveal = FastOutSlowInEasing.transform(((time.value - ResultStartMillis) / 290f).coerceIn(0f, 1f))
                    alpha = reveal
                    translationY = 7.dp.toPx() * (1f - reveal)
                    renderEffect = blur.getOrNull((blur.size * (1f - reveal)).roundToInt() - 1)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = notice.name,
                    style = IslandTypography.labelMedium,
                    color = Color(0xFFC7CDE0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (left != null || right != null) {
                    val items = buildList {
                        left?.let { add("L" to it) }
                        right?.let { add("R" to it) }
                    }
                    AdaptiveBatteryRow(items = items)
                } else if (notice.batteryPercent != null) {
                    AdaptiveBatteryRow(items = listOf(null to notice.batteryPercent))
                } else {
                    Icon(Symbols.CheckCircle, null, Modifier.size(19.dp), tint = Color(0xFFCED4E2))
                }
            }
        }
    }
}

internal fun computeBatteryTextScale(availableTextPx: Float, measuredTextPx: Float): Float {
    if (measuredTextPx <= 0f || availableTextPx <= 0f) return 1f
    return (availableTextPx / measuredTextPx).coerceIn(0.42f, 1f)
}

@Composable
private fun AdaptiveBatteryRow(items: List<Pair<String?, Int>>) {
    val fontOptions by FontStylePreferences.options.collectAsState()
    val bluetoothFont = IslandActivityFonts.bluetoothReadout(fontOptions)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val dual = items.size > 1
    val itemGapDp = if (dual) 6.dp else 0.dp
    val pillPadHorizontalDp = if (dual) 7.dp else 11.dp
    val dotSizeDp = if (dual) 5.dp else 6.dp
    val innerGapDp = if (dual) 3.dp else 5.dp

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val maxRowPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val basePercentStyle = (if (dual) IslandTypography.titleMedium else IslandTypography.titleLarge).copy(
            fontFamily = bluetoothFont,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
        )
        val baseSideStyle = IslandTypography.labelMediumEmphasized

        // Compute total chrome width (gaps, pill padding, indicator dots) and exact measured text width
        // using the active custom/variable FontFamily so wide fonts never clip off-screen.
        val chromePerItemPx = with(density) {
            (pillPadHorizontalDp * 2 + dotSizeDp + innerGapDp).toPx()
        }
        val extraSideGapPx = with(density) { innerGapDp.toPx() }
        val totalGapsPx = with(density) { (itemGapDp * (items.size - 1)).toPx() }
        val totalChromePx = totalGapsPx + items.sumOf { (side, _) ->
            (chromePerItemPx + if (side != null) extraSideGapPx else 0f).toDouble()
        }.toFloat()
        val measuredTextPx = items.sumOf { (side, percent) ->
            val sideW = side?.let {
                measurer.measure(it, baseSideStyle, maxLines = 1, softWrap = false).size.width
            } ?: 0
            val pctW = measurer.measure("$percent%", basePercentStyle, maxLines = 1, softWrap = false).size.width
            (sideW + pctW).toDouble()
        }.toFloat()
        val availableTextPx = (maxRowPx - totalChromePx - with(density) { 4.dp.toPx() }).coerceAtLeast(1f)
        val scale = computeBatteryTextScale(availableTextPx, measuredTextPx)

        val percentStyle = if (scale < 0.99f) {
            basePercentStyle.copy(
                fontSize = basePercentStyle.fontSize * scale,
                lineHeight = basePercentStyle.lineHeight * scale,
            )
        } else basePercentStyle
        val sideStyle = if (scale < 0.99f) {
            baseSideStyle.copy(
                fontSize = (baseSideStyle.fontSize.value * (0.72f + 0.28f * scale)).sp,
                lineHeight = (baseSideStyle.lineHeight.value * (0.72f + 0.28f * scale)).sp,
            )
        } else baseSideStyle

        Row(
            horizontalArrangement = Arrangement.spacedBy(itemGapDp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (side, percent) ->
                BatteryReadoutPill(
                    percent = percent,
                    side = side,
                    percentStyle = percentStyle,
                    sideStyle = sideStyle,
                    padHorizontal = pillPadHorizontalDp,
                    dotSize = dotSizeDp,
                    innerGap = innerGapDp,
                )
            }
        }
    }
}

@Composable
private fun BatteryReadoutPill(
    percent: Int,
    side: String?,
    percentStyle: TextStyle,
    sideStyle: TextStyle,
    padHorizontal: androidx.compose.ui.unit.Dp,
    dotSize: androidx.compose.ui.unit.Dp,
    innerGap: androidx.compose.ui.unit.Dp,
) {
    val dotColor = when {
        percent <= 20 -> Color(0xFFFFB4AB)
        percent <= 45 -> Color(0xFFFFD88D)
        else -> Color(0xFF9DF0B8)
    }
    Row(
        modifier = Modifier
            .background(Color(0xFF1F2330), CircleShape)
            .padding(horizontal = padHorizontal, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(innerGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(dotSize).background(dotColor, CircleShape))
        side?.let {
            Text(
                it,
                style = sideStyle,
                color = Color(0xFFCED4E2),
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            "$percent%",
            style = percentStyle,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BluetoothModel(kind: BluetoothKind, time: State<Float>, modifier: Modifier) {
    val resource = when (kind) {
        BluetoothKind.Earbuds -> R.drawable.bluetooth_model_earbuds
        BluetoothKind.Headphones -> R.drawable.bluetooth_model_headphones
        BluetoothKind.Speaker -> R.drawable.bluetooth_model_speaker
        BluetoothKind.Audio, BluetoothKind.Other -> null
    }
    val resources = LocalContext.current.resources
    val sheet by produceState<ImageBitmap?>(
        initialValue = resource?.let { BluetoothModelAtlasCache.get(it) },
        key1 = resource,
        key2 = resources,
    ) {
        if (resource == null) {
            value = null
            return@produceState
        }
        val cached = BluetoothModelAtlasCache.get(resource)
        if (cached != null) {
            value = cached
        } else {
            value = null
            value = BluetoothModelAtlasCache.load(resources, resource)
        }
        BluetoothModelAtlasCache.prewarmOthers(resources, excludeResId = resource)
    }
    val image = sheet
    if (resource == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                if (kind == BluetoothKind.Audio) Symbols.Headphones else Symbols.Bluetooth,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(0.48f),
                tint = Color(0xFFA9C7FF),
            )
        }
        return
    }
    if (image == null) {
        Box(modifier)
        return
    }
    Canvas(modifier) {
        // Each atlas contains one full 360° turntable across 144 frames (2.5° per frame).
        val columns = BluetoothModelAtlasColumns
        val rows = BluetoothModelAtlasRows
        val frameSize = IntSize(image.width / columns, image.height / rows)
        val frames = columns * rows
        val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        val exact = bluetoothModelContinuousFrame(time.value, frames)
        if (exact >= 12f || exact <= 0.01f) {
            val single = exact.roundToInt().mod(frames)
            drawImage(
                image,
                srcOffset = IntOffset(single % columns * frameSize.width, single / columns * frameSize.height),
                srcSize = frameSize,
                dstSize = dstSize,
                filterQuality = FilterQuality.Medium,
            )
        } else {
            val base = floor(exact)
            val frac = exact - base
            val frameA = base.toInt().mod(frames)
            if (frac <= 0.02f || frac >= 0.98f) {
                val single = if (frac >= 0.98f) (frameA + 1).mod(frames) else frameA
                drawImage(
                    image,
                    srcOffset = IntOffset(single % columns * frameSize.width, single / columns * frameSize.height),
                    srcSize = frameSize,
                    dstSize = dstSize,
                    filterQuality = FilterQuality.Medium,
                )
            } else {
                val frameB = (frameA + 1).mod(frames)
                drawImage(
                    image,
                    srcOffset = IntOffset(frameA % columns * frameSize.width, frameA / columns * frameSize.height),
                    srcSize = frameSize,
                    dstSize = dstSize,
                    alpha = 1f - frac * frac,
                    filterQuality = FilterQuality.Medium,
                )
                drawImage(
                    image,
                    srcOffset = IntOffset(frameB % columns * frameSize.width, frameB / columns * frameSize.height),
                    srcSize = frameSize,
                    dstSize = dstSize,
                    alpha = frac,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}
