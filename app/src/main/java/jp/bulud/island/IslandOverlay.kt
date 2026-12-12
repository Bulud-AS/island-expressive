@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.view.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp as lerpFloat
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlin.math.*

private val ChargingBoltColor = Color(0xFFFFD88D)
private val NavigationAccent = Color(0xFF8FC5FF)
internal const val IslandAnimationBlurPreference = "island_animation_blur"
private const val CompactScreenInsetDp = 10f
private const val CompactCameraGapDp = 3f
private const val CompactCompanionGapDp = 4f
private const val CompactCompanionPaddingDp = 4f
private const val CompactCompanionContentGapDp = 3f
private const val NavigationIconGapDp = 3f
private const val NavigationReadoutGapDp = 7f
private const val ExpandedStatusHeaderHeightDp = 32f
private const val StackedSwapStiffness = 620f
private const val StackedClearancePhase = 0.42f
private val LocalCameraLayerScale = compositionLocalOf<() -> Float> { { 1f } }
private const val MusicReadoutInsetDp = 32f
private const val NavigationReadoutInsetDp = 30f
private val CompactNavPrimaryStyle = IslandTypography.labelMedium.copy(
    fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
)
private val CompactNavSecondaryStyle = IslandTypography.labelSmall.copy(
    fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum",
)
private val CompactNavSingleStyle = IslandTypography.titleSmall.copy(
    fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum",
)
private val CompactClockStyle = IslandTypography.titleSmall.copy(
    fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
)
private val NavigationState.compactReading: String
    get() = compactPrimary.ifBlank { compactSecondary }
private val NavigationState.compactDetail: String
    get() = if (compactPrimary.isNotBlank()) compactSecondary else ""

private fun islandGradient(bottom: Color, amount: Float = 1f, endY: Float = Float.POSITIVE_INFINITY) =
    Brush.verticalGradient(
        0f to Color.Black,
        0.22f to Color.Black,
        0.62f to lerp(Color.Black, bottom, 0.45f * amount),
        1f to lerp(Color.Black, bottom, amount),
        endY = endY,
    )

internal data class CompactContentBounds(
    val leadingStart: Int,
    val leadingEnd: Int,
    val trailingStart: Int,
    val trailingEnd: Int,
)

internal data class CompactSlotX(
    val leadingX: Int,
    val trailingX: Int,
)

internal fun compactSlotHorizontalPositions(
    bounds: CompactContentBounds,
    leadingWidth: Int,
    trailingWidth: Int,
): CompactSlotX = CompactSlotX(
    leadingX = bounds.leadingStart,
    trailingX = (bounds.trailingEnd - trailingWidth).coerceAtLeast(bounds.trailingStart),
)

internal fun compactContentBounds(
    start: Int,
    end: Int,
    excludedStart: Int,
    excludedEnd: Int,
): CompactContentBounds {
    if (excludedEnd <= start || excludedStart >= end) return CompactContentBounds(start, end, start, end)
    val leftEnd = excludedStart.coerceIn(start, end)
    val rightStart = excludedEnd.coerceIn(start, end)
    return CompactContentBounds(start, leftEnd, rightStart, end)
}

internal enum class CompactContentPlacement { Separated, Left, Right }

internal data class CompactFrame(
    val left: Float,
    val right: Float,
    val attachmentWidth: Float = 0f,
    val contentPlacement: CompactContentPlacement = CompactContentPlacement.Separated,
    val detached: HorizontalBounds? = null,
) {
    val width: Float get() = right - left
    val center: Float get() = (left + right) / 2f
}

internal data class HorizontalBounds(val left: Float, val right: Float)

internal fun balancedIslandPair(
    screenWidth: Float, inset: Float, gap: HorizontalBounds, desiredWidth: Float,
    minimumWidth: Float, mainOnLeft: Boolean,
    mainReadoutWidth: Float = desiredWidth,
    companionReadoutWidth: Float = desiredWidth,
): CompactFrame? {
    val availableLeft = gap.left - inset
    val availableRight = screenWidth - inset - gap.right
    val available = min(availableLeft, availableRight)
    if (available < minimumWidth) return null
    val width = desiredWidth.coerceIn(minimumWidth, available)
    val mainWidth = mainReadoutWidth.takeIf { it > desiredWidth } ?: width
    val companionWidth = companionReadoutWidth.takeIf { it > desiredWidth } ?: width
    val leftWidth = (if (mainOnLeft) mainWidth else companionWidth).coerceAtMost(availableLeft)
    val rightWidth = (if (mainOnLeft) companionWidth else mainWidth).coerceAtMost(availableRight)
    val left = HorizontalBounds(gap.left - leftWidth, gap.left)
    val right = HorizontalBounds(gap.right, gap.right + rightWidth)
    return if (mainOnLeft) {
        CompactFrame(left.left, left.right, contentPlacement = CompactContentPlacement.Left, detached = right)
    } else {
        CompactFrame(right.left, right.right, contentPlacement = CompactContentPlacement.Right, detached = left)
    }
}

private fun CompactFrame.detachedCompanionFrame(): CompactFrame? = detached?.let {
    val side = if (center < it.left) CompactContentPlacement.Right else CompactContentPlacement.Left
    CompactFrame(it.left, it.right, contentPlacement = side)
}

internal fun detachedIslandPair(
    screenWidth: Float, inset: Float, camera: HorizontalBounds, main: Float, companion: Float,
    mainMinimum: Float, preferLeft: Boolean,
): CompactFrame? {
    val leftEdge = camera.left - 6f
    val rightEdge = camera.right + 6f
    val leftSpace = leftEdge - inset
    val rightSpace = screenWidth - inset - rightEdge
    for (allowTrim in listOf(false, true)) {
        for (left in listOf(preferLeft, !preferLeft)) {
            val available = if (left) leftSpace else rightSpace
            val companionSpace = if (left) rightSpace else leftSpace
            if (companion > companionSpace || available < mainMinimum || (!allowTrim && main > available)) continue
            val width = main.coerceAtMost(available)
            return if (left) CompactFrame(
                leftEdge - width, leftEdge, contentPlacement = CompactContentPlacement.Left,
                detached = HorizontalBounds(rightEdge, rightEdge + companion),
            ) else CompactFrame(
                rightEdge, rightEdge + width, contentPlacement = CompactContentPlacement.Right,
                detached = HorizontalBounds(leftEdge - companion, leftEdge),
            )
        }
    }
    return null
}

internal fun stackedIslandFrame(compact: Rect, detail: Rect, expansion: Float): Rect {
    val progress = expansion.coerceIn(0f, 1f)
    return Rect(
        left = lerpFloat(compact.left, detail.left, progress),
        top = lerpFloat(compact.top, detail.top, progress),
        right = lerpFloat(compact.right, detail.right, progress),
        bottom = lerpFloat(compact.bottom, detail.bottom, progress),
    )
}

private fun smoothStep(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun stackedSpreadProgress(progress: Float): Float =
    smoothStep((progress - StackedClearancePhase) / (1f - StackedClearancePhase))

internal fun stackedPairPanelFrame(
    compact: Rect, target: Rect, progress: Float, detail: Boolean, clearanceTop: Float = target.top,
): Rect {
    val spread = stackedSpreadProgress(progress)
    if (!detail) return stackedIslandFrame(compact, target, spread)

    // Horizontal travel stays below the top row. Height keeps changing through the turn.
    val t = progress.coerceIn(0f, 1f)
    val descent = smoothStep(t / StackedClearancePhase)
    val top = lerpFloat(compact.top, clearanceTop, descent) + (target.top - clearanceTop) * t
    val height = lerpFloat(compact.height, target.height, lerpFloat(t, spread, 0.77f))
    return Rect(lerpFloat(compact.left, target.left, spread), top,
        lerpFloat(compact.right, target.right, spread), top + height)
}

internal fun centeredIslandFrame(
    screenWidth: Float,
    inset: Float,
    center: Float,
    minimumWidth: Float,
    leadingWidth: Float,
    trailingWidth: Float,
    cutoutWidth: Float = 0f,
    attachmentWidth: Float = 0f,
    keepStandaloneWidth: Boolean = true,
): CompactFrame {
    val anchor = center.coerceIn(inset, screenWidth - inset)
    val availableHalf = min(anchor - inset, screenWidth - inset - anchor)
    val standalone = if (cutoutWidth > 0f) cutoutWidth + 2f * (CompactCameraGapDp + max(leadingWidth, trailingWidth))
        else leadingWidth + trailingWidth + CompactCameraGapDp
    val mainWidth = if (cutoutWidth > 0f) {
        val shift = attachmentWidth / 2f
        val shifted = cutoutWidth + 2f * (CompactCameraGapDp + max(leadingWidth + shift, trailingWidth - shift))
        if (keepStandaloneWidth) max(standalone, shifted) else shifted
    } else standalone
    val groupHalf = (max(minimumWidth, mainWidth) + abs(attachmentWidth)) / 2f
    if (attachmentWidth != 0f && groupHalf <= availableHalf) {
        return CompactFrame(
            anchor - groupHalf + max(0f, attachmentWidth),
            anchor + groupHalf + min(0f, attachmentWidth),
            attachmentWidth,
        )
    }
    val half = (max(minimumWidth, standalone) / 2f).coerceAtMost(availableHalf)
    return CompactFrame(anchor - half, anchor + half)
}

internal fun compactFeaturePair(
    screenWidth: Float,
    inset: Float,
    center: Float,
    minimumWidth: Float,
    leadingWidth: Float,
    trailingWidth: Float,
    padding: Float,
    cutoutWidth: Float,
    attachmentWidth: Float,
    preferredPackedSide: CompactContentPlacement,
    contentGap: Float = CompactCameraGapDp,
): CompactFrame {
    fun frame(leading: Float, trailing: Float, attachment: Float) = centeredIslandFrame(
        screenWidth, inset, center, minimumWidth, leading, trailing, cutoutWidth, attachment, keepStandaloneWidth = false,
    )
    val split = frame(leadingWidth, trailingWidth, attachmentWidth)
    if (cutoutWidth <= 0f || attachmentWidth <= 0f) return split
    val joinedWidth = leadingWidth + trailingWidth - padding + contentGap
    val packedLeft = frame(joinedWidth, padding, -attachmentWidth).copy(contentPlacement = CompactContentPlacement.Left)
    val packedRight = frame(padding, joinedWidth, attachmentWidth).copy(contentPlacement = CompactContentPlacement.Right)
    val preferredPacked = if (preferredPackedSide == CompactContentPlacement.Left) packedLeft else packedRight
    val otherPacked = if (preferredPackedSide == CompactContentPlacement.Left) packedRight else packedLeft
    val best = sequenceOf(split, frame(leadingWidth, trailingWidth, -attachmentWidth), preferredPacked, otherPacked)
        .filter { it.attachmentWidth != 0f }
        .minByOrNull { it.width }
        ?: split
    return if (best.contentPlacement == CompactContentPlacement.Right) {
        frame(0f, joinedWidth, attachmentWidth).copy(contentPlacement = CompactContentPlacement.Right)
    } else best
}

internal fun compactMainOnLeft(
    feature: IslandFeature?,
    companion: IslandFeature,
    sides: Pair<IslandFeature, IslandFeature>?,
): Boolean = when {
    sides?.first == feature && sides?.second == companion -> true
    sides?.second == feature && sides?.first == companion -> false
    feature == IslandFeature.Charging && sides?.first == companion -> false
    feature == IslandFeature.Charging && sides?.second == companion -> true
    feature == IslandFeature.Music -> true
    companion == IslandFeature.Music -> false
    else -> feature == IslandFeature.Call
}

internal fun preserveChargingCompanionSlot(
    primary: IslandFeature?,
    companion: IslandFeature?,
    previousCompanion: IslandFeature?,
): Pair<IslandFeature, IslandFeature>? =
    if (previousCompanion != null && primary == previousCompanion && companion != null) {
        companion to previousCompanion
    } else null

internal class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()
    init { saved.performAttach(); saved.performRestore(null); registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE); registry.handleLifecycleEvent(Lifecycle.Event.ON_START); registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
    fun close() { registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE); registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP); registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY); viewModelStore.clear() }
}

class IslandOverlay(private val context: Context, val windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
    private data class Geometry(val width: Float, val height: Float, val morph: Float, val center: Float)
    private class LayoutRef {
        var coordinates: LayoutCoordinates? = null
        var screenOrigin: Offset = Offset.Unspecified
    }
    private data class IslandPlacement(val feature: IslandFeature?, val bounds: Rect, val expansion: Float)
    private data class CompactOpening(
        val main: IslandPlacement,
        val badge: IslandPlacement,
        val mainFrame: CompactFrame,
    )
    private var compactOpening by mutableStateOf<CompactOpening?>(null)
    private var compactPairSides: Pair<IslandFeature, IslandFeature>? = null
    private var placedCallNeighbor: IslandPlacement? = null
    private var drawnTop by mutableFloatStateOf(0f)
    private var regularTopInsetPx by mutableIntStateOf(0)
    private var overlayWindowTopPx by mutableIntStateOf(0)
    private val converter = TwoWayConverter<Geometry, AnimationVector4D>({ AnimationVector4D(it.width, it.height, it.morph, it.center) }, { Geometry(it.v1, it.v2, it.v3, it.v4) })
    private val motion = Animatable(
        Geometry(1f, 1f, 0f, 0f),
        converter,
        visibilityThreshold = Geometry(0.5f, 0.5f, 0.005f, 0.5f),
    )
    private val chargingGeometryMotion = MotionScheme.expressive().fastSpatialSpec<Geometry>()
    private val motionScope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private var motionJob: Job? = null
    private var swipeJob: Job? = null
    private var swipeOffset by mutableFloatStateOf(0f)
    private var chargingVisibilityJob: Job? = null
    private var chargingVisibility by mutableFloatStateOf(1f)
    private var pendingChargeDismissal: IslandState? = null
    private var generation = 0
    private val wm = context.getSystemService(WindowManager::class.java)
    @Suppress("DEPRECATION")
    private fun screenWidth() = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width() else wm.defaultDisplay.width
    @Suppress("DEPRECATION")
    private fun screenHeight() = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else wm.defaultDisplay.height
    private var screenWidthPx = screenWidth()
    private var screenHeightPx = screenHeight()
    private var landscape = screenWidthPx > screenHeightPx
    private var bottomInsetPx = 0
    private val screenLocation = IntArray(2)
    private var rootScreenLeft by mutableIntStateOf(0)
    private var placementScreenLeft = Int.MIN_VALUE
    private var placedCenter = 0f
    private var placedTarget = 0f
    private var hasPlacement = false
    private var maxCenterErrorPx = 0f
    private var geometrySamples = 0
    private val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
    private val owner = OverlayOwner()
    private val view = ComposeView(context)
    private val inputView = object : View(context) {
        override fun onTouchEvent(event: MotionEvent) = routeInput(event)
    }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setWillNotDraw(true) }
    private val visualLocation = IntArray(2)
    private var gestureDownTime = -1L
    private var compactGesture = false
    private var downX = 0f
    private var downY = 0f
    private var forwardingInput = false
    private data class SelectedFeatures(val primary: IslandFeature, val companion: IslandFeature?)
    private var preferredLive by mutableStateOf<SelectedFeatures?>(null)
    private var preferredPreview by mutableStateOf<SelectedFeatures?>(null)
    private var selectedFeatures: SelectedFeatures?
        get() = if (state.preview == null) preferredLive else preferredPreview
        set(value) {
            if (state.preview == null) preferredLive = value else preferredPreview = value
        }
    private var reopenAfterCharge = false
    private var callPromoted by mutableStateOf(false)
    private var callFormerPrimary by mutableStateOf<IslandFeature?>(null)
    private var callPromotionJob: Job? = null
    private var autoExpandedForCall = false
    private var pendingCallExpansion = false

    private fun clearCallPromotion() {
        callPromotionJob?.cancel()
        callPromotionJob = null
        callPromoted = false
        callFormerPrimary = null
        autoExpandedForCall = false
        pendingCallExpansion = false
    }

    private fun onCallChanged(previous: CallActivity?, previousPrimary: IslandFeature?, wasVisible: Boolean, isVisible: Boolean) {
        val call = state.call
        if (!isVisible || call == null || previous?.demo != call.demo) clearCallPromotion()
        if (!isVisible || call == null) return
        if (call.phase == CallPhase.Ringing &&
            (!wasVisible || previous?.phase != CallPhase.Ringing || previous.key != call.key || (!shown && !pendingCallExpansion))
        ) {
            clearCallPromotion()
            val underlying = state.activeFeatures().regular.firstOrNull { it != IslandFeature.Call }
            callFormerPrimary = previousPrimary?.takeUnless { it == IslandFeature.Call || it == IslandFeature.Charging } ?: underlying
            callPromoted = true
            reopenAfterCharge = false
            autoExpandedForCall = true
            if (shown) expand(true, "incomingCall") else pendingCallExpansion = true
        }
        if (previous?.phase == CallPhase.Ringing && call.phase == CallPhase.Ongoing && callPromoted) {
            // Answering selects the call before either an automatic or a manual collapse.
            selectedFeatures = SelectedFeatures(IslandFeature.Call, callFormerPrimary)
            callPromotionJob = motionScope.launch {
                delay(1_200L)
                if (state.call?.phase != CallPhase.Ongoing || !callPromoted) return@launch
                val collapseAfterAnswer = expanded && autoExpandedForCall
                callPromoted = false
                callFormerPrimary = null
                autoExpandedForCall = false
                callPromotionJob = null
                if (collapseAfterAnswer) expand(false)
                else if (shown && attached) animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = false)
            }
        }
    }

    private fun openFeature(feature: IslandFeature, reason: String) {
        val features = state.activeFeatures()
        if (features.charging || feature !in features.regular) return
        val previous = primary()
        if (expanded && feature == previous) return
        val opening = if (!expanded) captureCompactOpening(previous) else null
        if (opening != null && previous != null && opening.mainFrame.detached != null) {
            val badge = checkNotNull(opening.badge.feature)
            compactPairSides = if (opening.main.bounds.left < opening.badge.bounds.left) previous to badge else badge to previous
        }
        val oldTargetHeight = if (expanded) targetHeight() else 0
        if (feature != previous) {
            selectedFeatures = SelectedFeatures(feature, previous)
            clearCallPromotion()
        }
        if (expanded) {
            showOutputSwitcher = false
            val newHeight = targetHeight()
            if (newHeight != oldTargetHeight) {
                animateSize(targetWidth(), newHeight, drawnWidth, drawnHeight, opening = newHeight > drawnHeight)
            } else {
                syncInputFrame(width = targetWidth().toFloat(), height = newHeight.toFloat(), center = targetCenter())
            }
            IslandService.current?.syncStatusBarForOverlay()
        } else {
            val origin = opening?.let { if (feature == it.badge.feature) it.badge else it.main }
            expand(true, reason, from = origin, opening = opening)
        }
    }

    private fun captureCompactOpening(main: IslandFeature?): CompactOpening? {
        val badge = companionSlot(drawnWidth, drawnHeight, drawnCenter) ?: return null
        val width = drawnWidth.roundToInt()
        val left = (screenWidthPx / 2f + drawnCenter - width / 2f).roundToInt()
        val top = drawnTop.roundToInt()
        val bounds = Rect(left.toFloat(), top.toFloat(), (left + width).toFloat(),
            (top + drawnHeight.roundToInt()).toFloat())
        val badgeBounds = badge.bounds
        return CompactOpening(
            IslandPlacement(main, bounds, morph),
            IslandPlacement(badge.feature, Rect(badgeBounds.left.toFloat(), badgeBounds.top.toFloat(),
                badgeBounds.right.toFloat(), badgeBounds.bottom.toFloat()), 0f),
            compactFrame(includeCompanion = true),
        )
    }

    private fun expandFromCompact(x: Float, y: Float, reason: String) {
        if (state.chargingBanner != null) return
        val selected = companionSlot(drawnWidth, drawnHeight, drawnCenter)
            ?.takeIf { it.bounds.contains(x.toInt(), (y - params.y).toInt()) }?.feature
        if (selected == null && compactFrame().detached != null) {
            val mainCenter = screenWidthPx / 2f + drawnCenter
            if (x < mainCenter - drawnWidth / 2f || x > mainCenter + drawnWidth / 2f) return
        }
        val feature = selected ?: primary()
        if (feature != null) openFeature(feature, reason) else expand(true, reason)
    }
    private val compactDetector by lazy {
        GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent) = true
            override fun onSingleTapUp(event: MotionEvent): Boolean { expandFromCompact(event.rawX, event.rawY, "tap"); return true }
            override fun onLongPress(event: MotionEvent) { if (gestureDownTime >= 0 && shown) expandFromCompact(downX, downY, "longPress") }
        })
    }
    private val density get() = context.resources.displayMetrics.density
    private val compactTextMeasurer by lazy {
        TextMeasurer(createFontFamilyResolver(context), Density(context), LayoutDirection.Ltr)
    }
    private fun px(dp: Float) = (dp * density).roundToInt()
    private var state by mutableStateOf(
        IslandBus.state.value.copy(
            position = 0L,
            levels = IslandBus.zeroLevels,
            analysisFps = 0f,
            expanded = false,
            preview = IslandBus.state.value.preview?.let { p -> p.copy(music = p.music?.copy(position = 0L)) },
        ),
    )
    private var previewAudioLevels by mutableStateOf(IslandBus.zeroLevels)
    private var playbackPosition by mutableLongStateOf(IslandBus.state.value.position)
    private var regularReappearRevision by mutableIntStateOf(0)
    private var companionReappearTarget by mutableStateOf<IslandFeature?>(null)
    private var companionReappearRevision by mutableIntStateOf(0)
    private var expanded by mutableStateOf(false)
    private var showOutputSwitcher by mutableStateOf(false)
    private var outputDevices by mutableStateOf<List<AudioOutputRoute>>(emptyList())
    private var loadingOutputs by mutableStateOf(false)
    private var outputRefreshJob: Job? = null
    private var drawnWidth by mutableFloatStateOf(0f)
    private var drawnHeight by mutableFloatStateOf(0f)
    private var morph by mutableFloatStateOf(0f)
    private var drawnCenter by mutableFloatStateOf(0f)
    private var screenCorner by mutableStateOf(wm.topRadiusPx())
    private var systemCutout by mutableStateOf(
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.windowInsets.displayCutout
            ?.boundingRectTop?.takeUnless { it.isEmpty } else null,
    )
    private val cutout get() = if (landscape) systemCutout else resolvePunchHole(prefs, systemCutout, screenWidthPx, density)
    private var measuredDrawHz = 0f
    private var drawCount = 0
    private var lastDrawRate = android.os.SystemClock.elapsedRealtime()
    private var config by mutableIntStateOf(0)
    private var attached = false
    private var shown = false
    private var noMoveAnimation = false
    private var openCount = 0
    private var openedAt = -1L
    private var lastOpenReason = "none"
    private var lastDismissReason = "none"
    private val params = WindowManager.LayoutParams(0, 0, windowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        // Both windows use absolute screen coordinates, including while the status bar moves.
        if (Build.VERSION.SDK_INT >= 30 && windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
            setFitInsetsTypes(0)
        }
        title = "Island Expressive"
        windowAnimations = 0
        if (windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && Build.VERSION.SDK_INT >= 31) {
            alpha = context.getSystemService(android.hardware.input.InputManager::class.java).maximumObscuringOpacityForTouch
        }
        // Android otherwise animates the window's new left edge after our own size animation.
        noMoveAnimation = runCatching {
            val field = WindowManager.LayoutParams::class.java.getField("privateFlags")
            field.setInt(this, field.getInt(this) or 0x40)
        }.isSuccess
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        val mode = display.mode
        val sameSizeModes = display.supportedModes.filter {
            it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight
        }
        val peakHz = runCatching {
            Settings.System.getFloat(context.contentResolver, "peak_refresh_rate", 0f)
        }.getOrDefault(0f)
        preferredRefreshRate = if (peakHz >= 60f) {
            sameSizeModes.filter { it.refreshRate <= peakHz + 1f }.maxOfOrNull { it.refreshRate }
                ?: mode.refreshRate
        } else {
            sameSizeModes.maxOfOrNull { it.refreshRate } ?: mode.refreshRate
        }
    }
    private val inputParams by lazy {
        WindowManager.LayoutParams().apply {
            copyFrom(params)
            title = "Island Input"
            alpha = 1f
            flags = flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
    }
    init {
        view.setViewTreeLifecycleOwner(owner); view.setViewTreeViewModelStoreOwner(owner); view.setViewTreeSavedStateRegistryOwner(owner)
        if (Build.VERSION.SDK_INT >= 35) {
            view.requestedFrameRate = params.preferredRefreshRate
            inputView.requestedFrameRate = params.preferredRefreshRate
        }
        val localizedContext = IslandLanguage.localizedContext(context)
        view.setContent {
            if (localizedContext === context) {
                IslandContent()
            } else {
                CompositionLocalProvider(
                    LocalContext provides localizedContext,
                    LocalConfiguration provides localizedContext.resources.configuration,
                ) {
                    IslandContent()
                }
            }
        }
        view.setOnApplyWindowInsetsListener { _, insets ->
            screenCorner = wm.topRadiusPx()
            val actual = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.windowInsets.displayCutout else insets.displayCutout
            val topCutout = actual?.boundingRectTop?.takeUnless { it.isEmpty }
            if (systemCutout != topCutout) {
                systemCutout = topCutout
                if (attached) view.post { if (attached) reposition() }
            }
            insets
        }
        view.viewTreeObserver.addOnPreDrawListener {
            view.getLocationOnScreen(screenLocation)
            if (screenLocation[0] != placementScreenLeft) {
                // A native resize can move the frame after Compose has placed its children.
                // Hold that frame until placement uses the new origin; never present the
                // old origin with the new window frame, even for a single refresh.
                rootScreenLeft = screenLocation[0]
                view.requestLayout()
                view.invalidate()
                false
            } else true
        }
        view.viewTreeObserver.addOnDrawListener {
            drawCount++
            if (hasPlacement) {
                view.getLocationOnScreen(screenLocation)
                maxCenterErrorPx = max(maxCenterErrorPx, abs(screenLocation[0] + placedCenter - placedTarget))
                geometrySamples++
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastDrawRate >= 1000) { measuredDrawHz = drawCount * 1000f / (now - lastDrawRate); drawCount = 0; lastDrawRate = now }
        }
        view.visibility = View.GONE
        inputView.visibility = View.GONE
        reposition(); syncInputFrame(force = true)
        try {
            wm.addView(view, params)
            wm.addView(inputView, inputParams)
            attached = true
        } catch (e: WindowManager.BadTokenException) {
            owner.close()
            runCatching { wm.removeViewImmediate(view) }
            throw e
        }
    }
    private fun syncInputFrame(force: Boolean = false, width: Float = drawnWidth, height: Float = drawnHeight, center: Float = drawnCenter) {
        if (!force && (!shown || !attached)) return
        screenWidthPx = screenWidth()
        val upper = if (expanded) stackedCompanion()?.let { compactFrame(it, includeCompanion = false) } else null
        val frame = islandTouchFrame(screenWidthPx, center, params.y, width, height + (if (upper != null) stackedOffsetPx() else 0), px(48f))
        val slot = if (state.chargingBanner == null) companionSlot(width, height, center)?.bounds else null
        val lowerCompact = if (upper != null) compactFrame(primary(), includeCompanion = false) else null
        val left = minOf(frame.left, slot?.left ?: frame.left, upper?.let { px(it.left) } ?: frame.left,
            lowerCompact?.let { px(it.left) } ?: frame.left)
        val right = maxOf(frame.left + frame.width, slot?.right ?: frame.left, upper?.let { px(it.right) } ?: frame.left,
            lowerCompact?.let { px(it.right) } ?: frame.left)
        val inputWidth = right - left
        val inputHeight = frame.height
        val x = left - (screenWidthPx - inputWidth) / 2
        val changed = inputParams.x != x || inputParams.y != frame.top || inputParams.width != inputWidth || inputParams.height != inputHeight
        inputParams.x = x; inputParams.y = frame.top; inputParams.width = inputWidth; inputParams.height = inputHeight
        if (changed && attached) wm.updateViewLayout(inputView, inputParams)
    }
    private fun forwardInput(event: MotionEvent): Boolean {
        val translated = MotionEvent.obtain(event)
        view.getLocationOnScreen(visualLocation)
        translated.offsetLocation(event.rawX - event.x - visualLocation[0], event.rawY - event.y - visualLocation[1])
        return try { forwardingInput = true; view.dispatchTouchEvent(translated) } finally { forwardingInput = false; translated.recycle() }
    }
    private fun routeInput(event: MotionEvent): Boolean {
        if (!shown) return false
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) { collapse("outside", event.eventTime); return true }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gestureDownTime = event.downTime; compactGesture = !expanded; downX = event.rawX; downY = event.rawY
        } else if (gestureDownTime < 0 || event.downTime != gestureDownTime) return false
        if (compactGesture) {
            compactDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && !expanded) {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                val active = state.activeFeatures()
                val list = active.regular
                if (kotlin.math.abs(dx) > maxOf(px(32f).toFloat(), kotlin.math.abs(dy) * 1.5f)) {
                    if (!active.charging && list.size > 1 && state.call?.phase != CallPhase.Ringing) {
                        swipeFeature(list, if (dx < 0) 1 else -1)
                    }
                } else if (dy > px(24f)) expandFromCompact(downX, downY, "drag")
            }
        } else forwardInput(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) gestureDownTime = -1
        return true
    }
    private fun resetSwipe() {
        swipeJob?.cancel()
        swipeJob = null
        swipeOffset = 0f
    }

    private fun swipeFeature(list: List<IslandFeature>, step: Int) {
        val previous = primary() ?: return
        val next = list[(list.indexOf(previous) + list.size + step) % list.size]
        fun switch() {
            selectedFeatures = SelectedFeatures(next, previous)
            clearCallPromotion()
            animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = false)
            IslandService.current?.syncStatusBarForOverlay()
        }
        resetSwipe()
        if (prefs.getBoolean("reduce", false) || !ValueAnimator.areAnimatorsEnabled()) {
            switch()
            return
        }
        swipeJob = motionScope.launch {
            animate(0f, -step.toFloat(), animationSpec = tween(80, easing = FastOutLinearInEasing)) { value, _ ->
                swipeOffset = value
            }
            if (!shown || expanded || primary() != previous || next !in state.activeFeatures().regular ||
                state.call?.phase == CallPhase.Ringing) {
                swipeOffset = 0f
                return@launch
            }
            switch()
            swipeOffset = step.toFloat()
            animate(swipeOffset, 0f, animationSpec = tween(175, easing = LinearOutSlowInEasing)) { value, _ ->
                swipeOffset = value
            }
        }
    }

    internal fun cancelInputGesture() {
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        compactDetector.onTouchEvent(cancel)
        if (gestureDownTime >= 0 && !compactGesture && !forwardingInput) forwardInput(cancel)
        gestureDownTime = -1
        cancel.recycle()
    }
    private fun stackedCompanion(): IslandFeature? =
        if (state.chargingBanner == null) companionFeature()
        else null

    private fun stackedOffsetPx(): Int = max(px(compactHeightDp()), (cutout?.bottom ?: params.y) - params.y) + px(4f)

    private fun primary(s: IslandState = state): IslandFeature? =
        s.activeFeatures().primary(if (callPromoted) IslandFeature.Call else selectedFeatures?.primary)
    private fun clock(feature: IslandFeature?) = state.clocks.firstOrNull { it.kind == feature?.clock }

    private data class CompanionSlot(val feature: IslandFeature, val bounds: android.graphics.Rect)
    private data class CompactMotion(
        val width: Int,
        val height: Int,
        val progress: () -> Float,
        val anchors: IslandDetailAnchors?,
        val pairedFrame: CompactFrame? = null,
        val pairedProgress: () -> Float = { 1f },
    )

    private fun companionFeature(): IslandFeature? =
        if (callPromoted) state.activeFeatures().companion(IslandFeature.Call, callFormerPrimary)
        else state.activeFeatures().companion(selectedFeatures?.primary, selectedFeatures?.companion)

    internal fun hasCompanion(): Boolean = companionFeature() != null

    private fun compactEdgePadding(height: Float) = (height * 0.18f).coerceIn(4.5f, 10f)
    private fun musicEdgePadding(height: Float) = (height * 0.19f).coerceIn(4f, 10f)
    private fun companionIconWidth() = min(13f, compactHeightDp() * 0.62f)
    private fun companionIconOnlyWidth() = max(24f, compactHeightDp())
    private fun companionAlbumSize() = min(19f, compactHeightDp() * 0.70f)
    private fun companionSpectrumWidth() = (compactHeightDp() * 0.88f).coerceIn(16f, 26f)

    private fun companionContentWidth(feature: IslandFeature): Float {
        val iconOnly = companionIconOnlyWidth()
        if (feature == IslandFeature.Music) return max(
            iconOnly, companionAlbumSize() + companionSpectrumWidth() +
                2f * CompactCompanionPaddingDp + CompactCompanionContentGapDp,
        )
        if (feature == IslandFeature.Live) return iconOnly
        val readingWidth = when (feature) {
            IslandFeature.Navigation -> {
                val nav = state.navigation
                val text = if (nav.demo) nav.compactReading else localizeNavigationText(context, nav.compactReading, compact = true)
                val fontOptions = FontStylePreferences.options.value
                compactTextWidth(text.ifBlank { IslandLanguage.text(context, R.string.route) }, CompactNavPrimaryStyle.copy(fontFamily = IslandActivityFonts.compactNavigation(fontOptions, nav.transportMode)))
            }
            IslandFeature.Call -> state.call?.let {
                val fontOptions = FontStylePreferences.options.value
                compactTextWidth(it.localizedReading(context, android.os.SystemClock.elapsedRealtime(), secondary = true), CompactNavPrimaryStyle.copy(fontFamily = IslandActivityFonts.callReadout(fontOptions)))
                    .coerceAtMost(68f)
            } ?: 0f
            else -> compactClockReadingWidth(clock(feature), CompactClockStyle)
        }
        val paddingAndIcon = 2f * CompactCompanionPaddingDp + companionIconWidth() + CompactCompanionContentGapDp
        return max(iconOnly, readingWidth + paddingAndIcon)
    }

    private fun companionSlot(primaryWidth: Float, height: Float, center: Float): CompanionSlot? {
        if (expanded) return null
        val feature = companionFeature() ?: return null
        val frame = compactFrame(includeCompanion = true)
        val bounds = companionBounds(primaryWidth, height, center, frame) ?: return null
        if (frame.detached != null && morph > 0.01f) {
            val mainCenter = screenWidthPx / 2f + center
            if (bounds.left < mainCenter + primaryWidth / 2f && bounds.right > mainCenter - primaryWidth / 2f) return null
        }
        return CompanionSlot(feature, bounds)
    }

    private fun companionBounds(
        primaryWidth: Float, height: Float, center: Float,
        frame: CompactFrame = compactFrame(includeCompanion = true),
    ): android.graphics.Rect? {
        val heightPx = min(height.roundToInt(), px(compactHeightDp())).coerceAtLeast(1)
        frame.detached?.let {
            return android.graphics.Rect(px(it.left), 0, px(it.right), heightPx)
        }
        val gap = px(CompactCompanionGapDp)
        val absoluteCenter = screenWidthPx / 2f + center
        val anchor = preferredCenterDp(screenWidthPx / density) * density
        val delta = absoluteCenter - anchor
        val width = (2f * abs(delta) - gap).roundToInt()
        if (width < px(22f)) return null
        val mainLeft = (absoluteCenter - primaryWidth / 2f).roundToInt()
        val left = if (delta > 0f) mainLeft - gap - width else mainLeft + primaryWidth.roundToInt() + gap
        return android.graphics.Rect(left, 0, left + width, heightPx)
    }

    private fun compactCutout() = cutout?.takeIf {
        it.bottom > params.y && it.top < params.y + px(compactHeightDp())
    }

    private fun compactReadoutWidths(
        feature: IslandFeature?,
        height: Float,
        includeCallEnd: Boolean = true,
    ): Pair<Float, Float> {
        val s = state
        val padding = if (feature == IslandFeature.Music || feature == null) musicEdgePadding(height) else compactEdgePadding(height)
        return when (feature) {
            IslandFeature.Live -> (18f + padding) to (52f + padding)
            IslandFeature.Charging -> {
                val charge = s.chargingBanner
                val reading = charge?.text(s.batteryLevel, power = charge.showWatts && charge.watts != null).orEmpty()
                chargingIconSizeDp(height) + padding to compactTextWidth(reading, chargingTextStyle(height)) + padding
            }
            IslandFeature.Navigation -> {
                val nav = s.navigation
                val fontOptions = FontStylePreferences.options.value
                val navFont = IslandActivityFonts.compactNavigation(fontOptions, nav.transportMode)
                val detail = if (nav.demo) nav.compactDetail else localizeNavigationText(context, nav.compactDetail, compact = true)
                val primaryText = if (nav.demo) nav.compactReading else localizeNavigationText(context, nav.compactReading, compact = true)
                val main = compactTextWidth(primaryText.ifBlank { IslandLanguage.text(context, R.string.route) }, (if (detail.isBlank()) CompactNavSingleStyle else CompactNavPrimaryStyle).copy(fontFamily = navFont))
                val second = compactTextWidth(detail, CompactNavSecondaryStyle)
                navigationIconWidthDp(nav, height) + padding to max(main, second) + padding
            }
            IslandFeature.Timer, IslandFeature.Stopwatch -> {
                clockCompactIconSizeDp(height) + padding to compactClockReadingWidth(clock(feature), CompactClockStyle) + padding
            }
            IslandFeature.Call -> {
                val call = s.call
                val fontOptions = FontStylePreferences.options.value
                val now = android.os.SystemClock.elapsedRealtime()
                val reading = when {
                    call == null -> ""
                    includeCallEnd -> call.localizedReading(context, now)
                    call.phase == CallPhase.Ended -> call.duration(now) ?: IslandLanguage.text(context, CallPhase.Ongoing.labelRes)
                    call.phase == CallPhase.RingingEnded -> call.caller.ifBlank { IslandLanguage.text(context, CallPhase.Ringing.labelRes) }
                    else -> call.localizedReading(context, now)
                }
                callCompactIconSizeDp(height) + padding to compactTextWidth(reading, CompactClockStyle.copy(fontFamily = IslandActivityFonts.callReadout(fontOptions))).coerceAtMost(108f) + padding
            }
            else -> {
                val musicSize = musicCompactContentSize(height)
                musicSize + padding to musicSize * 1.55f + padding
            }
        }
    }

    private fun compactFrame(
        feature: IslandFeature? = primary(),
        includeCompanion: Boolean = !expanded,
    ): CompactFrame {
        val screen = screenWidth() / density
        val height = compactHeightDp()
        val padding = if (feature == IslandFeature.Music || feature == null) musicEdgePadding(height) else compactEdgePadding(height)
        val (leading, trailing) = compactReadoutWidths(feature, height)
        val cameraWidth = (compactCutout()?.width() ?: 0) / density
        val contentGap = if (feature == IslandFeature.Navigation) NavigationReadoutGapDp else CompactCameraGapDp
        val center = preferredCenterDp(screen)
        val minimumWidth = if (feature == null) baseCompactWidthDp() else height
        val measuredTrailing = if (cameraWidth == 0f) trailing + contentGap - CompactCameraGapDp else trailing
        val standalone = centeredIslandFrame(screen, CompactScreenInsetDp, center, minimumWidth, leading, measuredTrailing, cameraWidth)
        val companion = if (includeCompanion) companionFeature() else null
        if (companion != null) {
            val rowInset = if (cameraWidth > 0f) min(68f, screen * 0.20f) else CompactScreenInsetDp
            val mainOnLeft = compactMainOnLeft(feature, companion, compactPairSides)
            val preferredSide = if (mainOnLeft) CompactContentPlacement.Left else CompactContentPlacement.Right
            val widths = listOf(companionContentWidth(companion), companionIconOnlyWidth()).distinct()
            val camera = compactCutout()
            if (feature != IslandFeature.Charging) {
                val (badgeLeading, badgeTrailing) = compactReadoutWidths(companion, height)
                val badgeGap = if (companion == IslandFeature.Navigation) NavigationReadoutGapDp else CompactCameraGapDp
                val mainWidth = leading + trailing + contentGap
                val companionWidth = badgeLeading + badgeTrailing + badgeGap
                val callEnded = state.call?.endedAtMs != null
                val mainBaseWidth = if (callEnded && feature == IslandFeature.Call) {
                    val (start, end) = compactReadoutWidths(feature, height, includeCallEnd = false)
                    start + end + contentGap
                } else mainWidth
                val companionBaseWidth = if (callEnded && companion == IslandFeature.Call) {
                    val (start, end) = compactReadoutWidths(companion, height, includeCallEnd = false)
                    start + end + badgeGap
                } else companionWidth
                val width = max(mainBaseWidth, companionBaseWidth)
                val gap = if (camera != null) HorizontalBounds(camera.left / density - 6f, camera.right / density + 6f)
                    else HorizontalBounds(center - CompactCompanionGapDp / 2f, center + CompactCompanionGapDp / 2f)
                balancedIslandPair(screen, CompactScreenInsetDp, gap, width, height, mainOnLeft, mainWidth, companionWidth)
                    ?.let { return it }
            } else if (camera != null) {
                for (width in widths) {
                    detachedIslandPair(
                        screen, CompactScreenInsetDp,
                        HorizontalBounds(camera.left / density, camera.right / density),
                        max(minimumWidth, leading + trailing + contentGap), width,
                        minimumWidth, preferredSide == CompactContentPlacement.Left,
                    )?.let { return it }
                }
            }
            for (width in widths) {
                val attachmentWidth = width + CompactCompanionGapDp
                val pair = if (feature == IslandFeature.Charging) {
                    // Keep the badge on the same side of the cutout during the morph.
                    centeredIslandFrame(screen, rowInset, center, minimumWidth, leading, trailing, cameraWidth, attachmentWidth)
                } else {
                    compactFeaturePair(
                        screen, rowInset, center, minimumWidth, leading, measuredTrailing, padding, cameraWidth,
                        attachmentWidth, preferredSide, contentGap,
                    )
                }
                if (pair.attachmentWidth != 0f && center in rowInset..(screen - rowInset)) return pair
            }
        }
        return standalone
    }

    private fun compactTextWidth(text: String, style: androidx.compose.ui.text.TextStyle): Float {
        if (text.isBlank()) return 0f
        val currentDensity = Density(context)
        val measured = compactTextMeasurer.measure(text, style, maxLines = 1, softWrap = false, density = currentDensity)
        return measured.size.width / currentDensity.density + 1f
    }

    private fun compactClockReadingWidth(clock: ClockActivity?, style: androidx.compose.ui.text.TextStyle): Float {
        if (clock == null) return 0f
        val now = android.os.SystemClock.elapsedRealtime()
        return compactTextWidth(clock.text(now), compactClockReadingStyle(style, clock.needsEmphasizedReading(now)))
    }

    private fun chargingTextStyle(
        height: Float,
        fontOptions: FontStyleOptions = FontStylePreferences.options.value,
    ) = IslandTypography.titleSmall.copy(
        fontFamily = IslandActivityFonts.charging(fontOptions),
        fontSize = (height * 0.67f).coerceIn(9f, 14f).sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    private fun chargingIconSizeDp(height: Float) = (height * 0.55f).coerceIn(12f, 28f)

    private fun preferredCenterDp(screen: Float) = cutout?.exactCenterX()?.div(density)
        ?: (screen / 2f + if (landscape) 0f else prefs.getFloat("horizontal", 0f))
    private fun musicCompactContentSize(height: Float) = height - height / 3f

    private fun baseCompactWidthDp(): Float =
        prefs.getFloat("width", 208f).coerceIn(64f, min(260f, screenWidth() / density - 112f))

    private fun navigationTransportSizeDp(height: Float) = (height * 0.48f).coerceAtMost(24f)
    private fun navigationDirectionSizeDp(height: Float) = (height * 0.58f).coerceAtMost(20f)
    private fun NavigationState.compactRouteBadge(height: Float) =
        routeBadge?.takeIf { height >= 24f && it.code.isNotBlank() }
    private fun navLeadSizeDp(nav: NavigationState, height: Float) =
        if (nav.compactRouteBadge(height) != null) (height * .72f).coerceIn(18f, 26f) else navigationTransportSizeDp(height)
    private fun navigationIconWidthDp(nav: NavigationState, height: Float): Float {
        val badge = nav.compactRouteBadge(height)
        val leadWidth = if (badge != null) {
            navigationRouteMarkWidth(badge, navLeadSizeDp(nav, height))
        } else {
            navLeadSizeDp(nav, height)
        }
        return leadWidth +
            if (nav.maneuver.directionLabel != null) NavigationIconGapDp + navigationDirectionSizeDp(height) else 0f
    }
    private fun expandedFrame(): CompactFrame {
        val screen = screenWidth() / density
        val center = cutout?.exactCenterX()?.div(density) ?: screen / 2f
        val width = if (landscape) min(420f, screen - 24f) else screen - 24f
        return centeredIslandFrame(screen, 12f, center, width, 0f, 0f)
    }
    private fun expandedWidthDp(): Float = expandedFrame().width
    private fun compactHeightDp(): Float = prefs.getFloat("height", DefaultIslandHeightDp).coerceIn(16f, 80f)
    private fun musicPanelHeightDp(): Float = prefs.getFloat("expanded_height", DefaultIslandExpandedHeightDp).coerceIn(158f, 340f)
    private fun cameraDepthDp(): Float = ((cutout?.bottom ?: params.y) - params.y).coerceAtLeast(0) / density
    private fun expandedReadoutInset(base: Float, stacked: Boolean): Float {
        val depth = cameraDepthDp()
        return if (stacked || depth == 0f) base else maxOf(base, depth + CompactCameraGapDp)
    }
    private fun clockHeaderHeight(): Float = clockHeaderHeightDp(
        context.resources.configuration.fontScale,
        cameraDepthDp(),
    )
    private fun callHeaderHeight(stacked: Boolean): Float {
        if (stacked) return 0f
        val statusHeight = if (hasCompanion()) 0f else ExpandedStatusHeaderHeightDp
        return maxOf(statusHeight, cameraDepthDp())
    }
    private fun expandedHeightDp(feature: IslandFeature? = primary()): Float {
        val full = fullPanelHeightDp(feature)
        if (!landscape) return full
        val stacked = if (stackedCompanion() != null) stackedOffsetPx() else 0
        val available = screenHeightPx - baseWindowTopPx() - stacked - bottomInsetPx - px(8f)
        return min(full, max(48f, available / density))
    }

    private fun fullPanelHeightDp(feature: IslandFeature?): Float {
        val stacked = stackedCompanion() != null
        val base = musicPanelHeightDp()
        if (feature == IslandFeature.Live) return 202f
        if (feature == IslandFeature.Navigation) {
            return max(base, 242f) + expandedReadoutInset(NavigationReadoutInsetDp, stacked) - NavigationReadoutInsetDp
        }
        val statusHeaderHeight = if (hasCompanion()) 0f else ExpandedStatusHeaderHeightDp
        if (feature == IslandFeature.Call) state.call?.let {
            return callPanelHeightDp(
                it,
                callHeaderHeight(stacked),
                context.resources.configuration.fontScale,
            )
        }
        clock(feature)?.let { clock ->
            return clockPanelHeightDp(
                prefs.getFloat(ClockExpandedHeightPreference, DefaultClockExpandedHeightDp),
                clockHeaderHeight(),
                context.resources.configuration.fontScale,
                hasDial = true,
                hasActions = clock.actions.isNotEmpty() || clock.demo,
            ) + statusHeaderHeight
        }
        val musicHeight = base + expandedReadoutInset(MusicReadoutInsetDp, stacked) - MusicReadoutInsetDp
        if (!showOutputSwitcher || feature != primary()) return musicHeight
        val queue = visibleMediaQueue(MusicListener.playQueue.value)
        val panels = visibleMusicAccessories(IslandPanelPreferences.musicPanels.value, queue != null)
        val extra = musicAccessoryHeight(expandedWidthDp() - 32f, panels, activeOutputDevices().size)
        return musicHeight + min(extra, musicAccessoryViewport(musicHeight))
    }
    private fun targetWidth(): Int = px(if (expanded) expandedWidthDp() else compactFrame().width)
    private fun targetHeight(): Int = px(if (expanded) expandedHeightDp() else compactHeightDp())
    private fun targetCenter(): Float {
        val frame = if (expanded) expandedFrame() else compactFrame()
        return frame.center * density - screenWidth() / 2f
    }
    private fun drawGeometry(value: Geometry) {
        drawnWidth = value.width.coerceAtLeast(1f)
        drawnHeight = value.height.coerceAtLeast(1f)
        morph = value.morph.coerceIn(0f, 1f)
        drawnCenter = value.center
    }
    private fun statusBarHeightPx(): Int {
        @Suppress("DiscouragedApi")
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else px(36f)
    }
    private fun baseWindowTopPx(): Int =
        max(minWindowTopPx(), px(if (landscape) 4f else prefs.getFloat("top", DefaultIslandTopDp)))
    private fun minWindowTopPx(): Int =
        if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) 0 else statusBarHeightPx()
    private fun desiredWindowTopPx(notice: NfcNotice? = state.nfc): Int {
        val baseTop = baseWindowTopPx()
        if (notice == null) return baseTop
        val opts = if (notice.isWalletPurchase || notice.demo) PaymentIslandOptions.from(prefs) else PaymentIslandOptions()
        val desired = baseTop + px(opts.offsetYDp)
        return min(baseTop, desired.coerceAtLeast(minWindowTopPx()))
    }
    private fun syncWindowFrameForNfc() {
        val baseTop = baseWindowTopPx()
        val targetTop = desiredWindowTopPx(state.nfc)
        val targetInset = (baseTop - targetTop).coerceAtLeast(0)
        val neededHeight = visualWindowHeight()
        val topChanged = params.y != targetTop
        val heightNeedsGrowth = state.nfc != null && params.height < neededHeight
        regularTopInsetPx = targetInset
        overlayWindowTopPx = targetTop
        if (topChanged || heightNeedsGrowth) {
            params.y = targetTop
            if (heightNeedsGrowth) params.height = neededHeight
            if (attached) wm.updateViewLayout(view, params)
            if (topChanged && shown && state.nfc == null) syncInputFrame(force = true)
        }
    }
    private fun visualWindowHeight(minHeight: Int = 0): Int {
        val baseExpanded = ceil(px(max(musicPanelHeightDp(), 324f)) * 1.04f).toInt()
        val stacked = stackedCompanion()
        val companionHeight = if (stacked != null) px(expandedHeightDp(stacked)) else 0
        val stackOffset = if (stacked != null) stackedOffsetPx() else 0
        val baseTop = baseWindowTopPx()
        val targetTop = desiredWindowTopPx(state.nfc)
        val inset = (baseTop - targetTop).coerceAtLeast(0)
        val desired = max(maxOf(targetHeight(), minHeight, companionHeight) + stackOffset + inset, px(48f))
        val nfcHeight = state.nfc?.let { notice ->
            val opts = if (notice.isWalletPurchase || notice.demo) PaymentIslandOptions.from(prefs) else PaymentIslandOptions()
            val localTop = (baseTop + px(opts.offsetYDp) - targetTop).coerceAtLeast(0)
            (localTop + px(opts.sizeDp + 16f)).coerceAtMost((screenHeight() - targetTop).coerceAtLeast(px(48f)))
        } ?: 0
        return maxOf(baseExpanded + inset, ceil(desired * 1.06f).toInt(), nfcHeight)
    }
    fun reposition() {
        config++; generation++
        motionJob?.cancel()
        resetSwipe()
        val wasLandscape = landscape
        screenWidthPx = screenWidth()
        screenHeightPx = screenHeight()
        landscape = screenWidthPx > screenHeightPx
        if (wasLandscape != landscape) {
            cancelInputGesture()
            compactOpening = null
            compactPairSides = null
            systemCutout = null
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = wm.currentWindowMetrics.windowInsets
            systemCutout = insets.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
            bottomInsetPx = insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
        } else {
            bottomInsetPx = view.rootWindowInsets?.stableInsetBottom ?: px(24f)
        }
        val baseTop = baseWindowTopPx()
        val targetTop = desiredWindowTopPx(state.nfc)
        params.y = targetTop
        overlayWindowTopPx = targetTop
        regularTopInsetPx = (baseTop - targetTop).coerceAtLeast(0)
        val width = targetWidth()
        val height = targetHeight()
        params.width = screenWidthPx
        params.height = visualWindowHeight(height)
        val geometry = Geometry(width.toFloat(), height.toFloat(), if (expanded) 1f else 0f, targetCenter())
        drawnTop = 0f
        drawGeometry(geometry); motionJob = motionScope.launch { motion.snapTo(geometry) }
        params.x = 0
        if (attached) wm.updateViewLayout(view, params)
        syncInputFrame(force = true)
        IslandService.current?.syncStatusBarForOverlay()
    }
    private fun expand(
        value: Boolean,
        reason: String = "accessibility",
        from: IslandPlacement? = null,
        opening: CompactOpening? = null,
    ) {
        if (expanded == value) return
        if (value && state.chargingBanner != null) return
        resetSwipe()
        compactOpening = opening
        expanded = value
        if (value) {
            openCount++; openedAt = android.os.SystemClock.uptimeMillis(); lastOpenReason = reason
            IslandBus.update { it.copy(expanded = true) }
        } else {
            showOutputSwitcher = false
            cancelInputGesture()
            IslandBus.update { it.copy(expanded = false) }
        }
        animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = value, from = from)
    }

    private fun animateSize(
        width: Int,
        height: Int,
        oldWidth: Float,
        oldHeight: Float,
        opening: Boolean,
        entering: Boolean = false,
        from: IslandPlacement? = null,
    ) {
        val request = ++generation
        motionJob?.cancel()
        val screenW = screenWidth()
        screenWidthPx = screenW
        val target = Geometry(width.toFloat(), height.toFloat(), if (expanded) 1f else 0f, targetCenter())
        val closingStack = !entering && !opening && !expanded && morph > 0f && stackedCompanion() != null
        val duration = if (closingStack) 280 else if (entering) 260 else if (opening) 300 else 240
        val motionOptions = IslandMotionPreferences.options.value
        val slot = if (opening || entering) IslandMotionSlot.IslandOpen else IslandMotionSlot.IslandClose
        val activeCurve = motionOptions.configFor(slot)
        val spatialMotion: FiniteAnimationSpec<Geometry> = if (!expanded && state.chargingBanner != null) {
            motionOptions.configFor(IslandMotionSlot.ActivityTransition).toSpatialSpec(baseDurationMs = 260)
        } else if (closingStack && !motionOptions.isSlotCustomized(IslandMotionSlot.IslandClose)) {
            tween(duration, easing = CubicBezierEasing(0.30f, 0f, 0.50f, 1f))
        } else {
            activeCurve.toSpatialSpec(baseDurationMs = duration)
        }
        val heightCurve = if (motionOptions.separateHeight && state.chargingBanner == null && (entering || expanded || morph > 0f)) {
            motionOptions.configFor(if (opening) IslandMotionSlot.OpenHeight else IslandMotionSlot.CloseHeight)
        } else null
        val topSpec: FiniteAnimationSpec<Float> = (heightCurve ?: activeCurve).toSpatialSpec(baseDurationMs = duration)
        val start = from?.let {
            Geometry(it.bounds.width, it.bounds.height, it.expansion, it.bounds.center.x - screenW / 2f)
        }
        if (from != null && start != null) {
            drawGeometry(start)
            drawnTop = from.bounds.top
        }
        val initialTop = drawnTop
        val baseNeededHeight = visualWindowHeight(max(height, oldHeight.roundToInt()))
        val neededHeight = if (activeCurve.hasPossibleOvershoot() || heightCurve?.hasPossibleOvershoot() == true) {
            (baseNeededHeight * 1.18f).roundToInt()
        } else {
            baseNeededHeight
        }
        if (params.width != screenW || params.x != 0 || params.height < neededHeight) {
            params.x = 0
            params.width = screenW
            params.height = max(params.height, neededHeight)
            if (attached) wm.updateViewLayout(view, params)
        }
        // Shrink the touch window immediately on collapse so a closing or interrupted animation
        // never leaves an oversized hitbox; when expanding, defer the IPC by one frame so the
        // first expansion frame starts without blocking on WindowManager.
        if (opening && expanded) {
            view.post {
                if (request == generation && attached) {
                    syncInputFrame(force = true, width = width.toFloat(), height = height.toFloat(), center = target.center)
                }
            }
        } else {
            syncInputFrame(force = true, width = width.toFloat(), height = height.toFloat(), center = target.center)
        }
        motionJob = motionScope.launch {
            if (start != null) motion.snapTo(start)
            else if (entering) motion.snapTo(Geometry(oldWidth, oldHeight, 0f, drawnCenter))
            if (prefs.getBoolean("reduce", false) || !ValueAnimator.areAnimatorsEnabled()) {
                motion.snapTo(target)
            } else {
                kotlinx.coroutines.coroutineScope {
                    if (initialTop != 0f) launch {
                        animate(initialTop, 0f, animationSpec = topSpec) { top, _ ->
                            if (request == generation) drawnTop = top
                        }
                    }
                    if (heightCurve != null) launch {
                        animate(drawnHeight, target.height, animationSpec = topSpec) { h, _ ->
                            if (request == generation) drawnHeight = h.coerceAtLeast(1f)
                        }
                    }
                    motion.animateTo(target, spatialMotion) {
                        if (request == generation) {
                            drawGeometry(if (heightCurve == null) value else value.copy(height = drawnHeight))
                        }
                    }
                }
            }
            if (request == generation && attached) {
                drawGeometry(target)
                drawnTop = 0f
                val settledHeight = visualWindowHeight(height)
                if (params.height < settledHeight) {
                    params.height = settledHeight
                    wm.updateViewLayout(view, params)
                }
                syncInputFrame(force = true)
            }
        }
    }
    fun collapse(reason: String = "appChanged", requestTime: Long = android.os.SystemClock.uptimeMillis()) {
        if (state.chargingBanner != null && reason != "outside") reopenAfterCharge = false
        if (!expanded || !shouldDismiss(requestTime, openedAt)) return
        lastDismissReason = reason
        val endingCall = state.call?.takeIf { it.visibleUntilMs != null && primary() == IslandFeature.Call }
        if (endingCall != null) {
            val deadline = android.os.SystemClock.elapsedRealtime() + 230L
            if (checkNotNull(endingCall.visibleUntilMs) > deadline) IslandBus.update { live ->
                if (endingCall.demo && live.preview?.call == endingCall) {
                    live.copy(preview = live.preview.copy(call = endingCall.copy(visibleUntilMs = deadline)))
                } else if (!endingCall.demo && live.call == endingCall) {
                    live.copy(call = endingCall.copy(visibleUntilMs = deadline))
                } else live
            }
            return
        }
        expand(false)
    }
    private val animateChargingMotion: Boolean
        get() = !prefs.getBoolean("reduce", false) && ValueAnimator.areAnimatorsEnabled()

    private fun animateChargingVisibility(target: Float, duration: Int, onEnd: () -> Unit = {}) {
        chargingVisibilityJob?.cancel()
        chargingVisibilityJob = motionScope.launch {
            animate(chargingVisibility, target, animationSpec = tween(duration, easing = LinearEasing)) { value, _ ->
                chargingVisibility = value
            }
            onEnd()
        }
    }

    private fun setVisible(visible: Boolean) {
        if (shown == visible) return
        shown = visible
        generation++
        expanded = false
        compactOpening = null
        showOutputSwitcher = false
        chargingVisibilityJob?.cancel()
        chargingVisibility = 1f
        if (!visible) {
            reopenAfterCharge = false
            IslandBus.update { if (it.expanded) it.copy(expanded = false) else it }
            cancelInputGesture()
            view.visibility = View.GONE
            inputView.visibility = View.GONE
            reposition()
        } else {
            val charging = primary() == IslandFeature.Charging
            val width = targetWidth(); val height = targetHeight()
            if (charging) {
                // Lay out the readout around the camera before revealing the charging pill.
                reposition()
                if (animateChargingMotion) {
                    chargingVisibility = 0f
                    animateChargingVisibility(1f, 320)
                }
            } else {
                val camera = compactCutout()
                if (IslandMotionPreferences.options.value.dropIn && !pendingCallExpansion &&
                    !prefs.getBoolean("reduce", false) && ValueAnimator.areAnimatorsEnabled()
                ) {
                    drawnWidth = width.toFloat()
                    drawnHeight = height.toFloat()
                    drawnCenter = targetCenter()
                    drawnTop = -drawnHeight
                } else if (camera != null) {
                    val diameter = entranceDiameter(camera.width(), camera.bottom - params.y, height, width)
                    drawnWidth = diameter.toFloat()
                    drawnHeight = drawnWidth
                    drawnCenter = camera.exactCenterX() - screenWidthPx / 2f
                    drawnTop = ((camera.bottom - params.y - diameter) / 2f).coerceAtLeast(0f)
                } else {
                    drawnWidth = min(height.toFloat(), width * 0.25f)
                    drawnHeight = height.toFloat()
                }
            }
            view.visibility = View.VISIBLE
            syncInputFrame(force = true); inputView.visibility = View.VISIBLE
            if (pendingCallExpansion) {
                pendingCallExpansion = false
                expand(true, "incomingCall")
            } else if (!charging) {
                animateSize(width, height, drawnWidth, drawnHeight, opening = true, entering = true)
            }
        }
    }
    fun render(display: IslandState, visible: Boolean) {
        if (swipeJob?.isActive == true && (!visible || display.call?.phase == CallPhase.Ringing ||
            display.chargingBanner != null || display.nfc != null || display.bluetoothNotice != null)) resetSwipe()
        if (!visible && shown && state.nfc == null && state.bluetoothNotice == null &&
            primary() == IslandFeature.Charging && animateChargingMotion && chargingVisibility > 0f
        ) {
            val closing = pendingChargeDismissal != null
            pendingChargeDismissal = display
            if (!closing) {
                // Keep the last charging readout until its pill has finished closing.
                cancelInputGesture()
                inputView.visibility = View.GONE
                animateChargingVisibility(0f, 260) {
                    val idle = checkNotNull(pendingChargeDismissal)
                    pendingChargeDismissal = null
                    chargingVisibilityJob = null
                    setVisible(false)
                    updateContent(idle)
                }
            }
            return
        }
        if (pendingChargeDismissal != null) {
            pendingChargeDismissal = null
            chargingVisibilityJob?.cancel()
            if (visible && display.activeFeatures().charging && animateChargingMotion) {
                animateChargingVisibility(1f, 320)
            } else {
                chargingVisibility = 1f
            }
            if (visible) inputView.visibility = View.VISIBLE
        }
        val blocksInput = display.nfc != null || display.bluetoothNotice != null
        if (blocksInput && state.nfc == null && state.bluetoothNotice == null) cancelInputGesture()
        updateContent(display)
        syncWindowFrameForNfc()
        setVisible(visible)
        if (shown) {
            if (!blocksInput && inputView.visibility != View.VISIBLE) {
                syncInputFrame(force = true, width = targetWidth().toFloat(), height = targetHeight().toFloat(), center = targetCenter())
            }
            inputView.visibility = if (blocksInput) View.GONE else View.VISIBLE
        }
    }

    private fun updateContent(display: IslandState) {
        val previousCall = state.call
        val wasCharging = state.chargingBanner != null
        val previousGeometry = Triple(targetWidth(), targetHeight(), targetCenter())
        val previousFeatures = state.activeFeatures()
        val previousPrimary = primary()
        val previousCompanion = companionFeature()
        val previousCompanionPlacement = if (!expanded) {
            companionSlot(drawnWidth, drawnHeight, drawnCenter)?.let { slot ->
                IslandPlacement(
                    slot.feature,
                    Rect(
                        slot.bounds.left.toFloat(),
                        slot.bounds.top.toFloat(),
                        slot.bounds.right.toFloat(),
                        slot.bounds.bottom.toFloat(),
                    ),
                    0f,
                )
            }
        } else null
        val callNeighbor = placedCallNeighbor
        if (state.priority != display.priority) preferredLive = null
        if (display.preview == null) preferredPreview = null
        if (display.preview?.music != null) previewAudioLevels = display.levels
        else if (previewAudioLevels !== IslandBus.zeroLevels) previewAudioLevels = IslandBus.zeroLevels
        playbackPosition = display.position
        state = display.copy(
            position = 0L,
            levels = IslandBus.zeroLevels,
            analysisFps = 0f,
            expanded = false,
            preview = display.preview?.let { p -> p.copy(music = p.music?.copy(position = 0L)) },
        )
        val nextFeatures = state.activeFeatures()
        if ((previousFeatures.regular != nextFeatures.regular) &&
            compactPairSides?.let { it.first !in nextFeatures.regular || it.second !in nextFeatures.regular } == true
        ) {
            compactPairSides = null
        }
        onCallChanged(
            previousCall, previousPrimary, IslandFeature.Call in previousFeatures.regular, IslandFeature.Call in nextFeatures.regular,
        )
        if (IslandFeature.Call !in nextFeatures.regular && selectedFeatures?.primary == IslandFeature.Call) {
            selectedFeatures = selectedFeatures?.companion?.takeIf { it in nextFeatures.regular }?.let {
                SelectedFeatures(it, null)
            }
        }
        if (shown && attached && previousCall?.endedAtMs != null && state.call == null &&
            previousPrimary == IslandFeature.Call && previousCompanion == null
        ) {
            // The solo call has already faded. Re-emerge the new row from the punch hole.
            if (primary() != null && previousCall.endedOutsideIsland) {
                regularReappearRevision++
            }
            val start = compactCallNeighbor(primary(), includeCompanion = true)
            if (expanded) expand(false, from = start)
            else animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = false, from = start)
            return
        }
        if (nextFeatures.charging && !wasCharging && expanded) {
            reopenAfterCharge = true
            expand(false)
            return
        }
        if (expanded && nextFeatures.regular.isEmpty()) {
            expand(false)
            return
        }
        if (wasCharging && !nextFeatures.charging && reopenAfterCharge) {
            reopenAfterCharge = false
            if (shown && nextFeatures.regular.isNotEmpty()) {
                expand(true, "chargingFinished")
                return
            }
        }
        if (wasCharging && !nextFeatures.charging && !expanded) {
            preserveChargingCompanionSlot(primary(), companionFeature(), previousCompanion)?.let { (returning, kept) ->
                selectedFeatures = SelectedFeatures(returning, kept)
            }
        }
        if (previousCall?.endedAtMs != null && state.call == null && previousCall.demo == (state.preview != null) && shown && attached) {
            val survivor = primary()
            val nextCompanion = companionFeature()
            if (previousCall.endedOutsideIsland && nextCompanion != null &&
                nextCompanion != previousPrimary && nextCompanion != previousCompanion
            ) {
                companionReappearTarget = nextCompanion
                companionReappearRevision++
            }
            if (survivor != null && previousPrimary == IslandFeature.Call && previousCompanion == survivor) {
                val start = if (previousCall.phase == CallPhase.RingingEnded && !previousCall.endedOutsideIsland) {
                    compactCallNeighbor(survivor, includeCompanion = true)
                } else {
                    callNeighbor?.takeIf { it.feature == survivor }?.let {
                        it.copy(bounds = it.bounds.translate(Offset(0f, -it.bounds.top)))
                    } ?: compactCallNeighbor(survivor)
                }
                if (expanded) expand(false, from = start)
                else animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = false, from = start)
                return
            }
            if (expanded && previousCompanion == IslandFeature.Call && previousPrimary == survivor &&
                stackedCompanion() == null && callNeighbor != null && callNeighbor.feature == survivor && callNeighbor.bounds.top > 0f
            ) {
                val aligned = callNeighbor.copy(bounds = callNeighbor.bounds.translate(Offset(0f, -callNeighbor.bounds.top)))
                animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = false, from = aligned)
                return
            }
        }
        if (expanded && primary() != IslandFeature.Call && (previousPrimary?.clock != null || previousPrimary == IslandFeature.Call || previousPrimary == IslandFeature.Live) &&
            previousPrimary !in nextFeatures.regular) {
            expand(false)
            return
        }
        if (expanded && previousPrimary != primary()) {
            showOutputSwitcher = false
        }
        if (shown && attached) {
            val (width, height, center) = Triple(targetWidth(), targetHeight(), targetCenter())
            if (previousGeometry != Triple(width, height, center) || previousFeatures != nextFeatures) {
                val chargeStart = if (nextFeatures.charging && !wasCharging && !expanded &&
                    previousPrimary != null && previousPrimary == companionFeature()
                ) previousCompanionPlacement else null
                animateSize(
                    width, height, drawnWidth, drawnHeight,
                    opening = width > previousGeometry.first || height > previousGeometry.second,
                    from = chargeStart,
                )
            }
        }
    }
    private fun compactCallNeighbor(feature: IslandFeature?, includeCompanion: Boolean = false): IslandPlacement {
        val frame = compactFrame(feature, includeCompanion)
        return IslandPlacement(feature, Rect(px(frame.left).toFloat(), 0f, px(frame.right).toFloat(), px(compactHeightDp()).toFloat()), 0f)
    }
    fun statusBarOverlapFlags(): Int {
        if (!shown) return 0
        if (params.y >= statusBarHeightPx()) return 0
        val screen = screenWidth() / density
        if (screen <= 0f) return 0
        if (state.nfc != null || state.bluetoothNotice != null) {
            val notice = state.nfc
            val options = if (notice != null && (notice.isWalletPurchase || notice.demo)) {
                PaymentIslandOptions.from(prefs)
            } else {
                PaymentIslandOptions()
            }
            val camera = cutout
            val anchorX = preferredCenterDp(screen) * density
            val anchorY = camera?.let { it.exactCenterY() - overlayWindowTopPx } ?: (regularTopInsetPx + px(compactHeightDp()) / 2f)
            val placement = resolvePaymentPlacement(
                options = options,
                screenWidthPx = screenWidthPx,
                maxWidthPx = screenWidthPx,
                maxHeightPx = params.height.coerceAtLeast(px(200f)),
                density = density,
                anchorXPx = anchorX,
                anchorYPx = anchorY,
                windowTopPx = overlayWindowTopPx,
                baseTopOffsetPx = regularTopInsetPx,
                compactHeightPx = px(compactHeightDp()),
                cameraGapPx = px(CompactCameraGapDp),
                cameraLeftPx = camera?.left,
                cameraTopPx = camera?.top,
                cameraRightPx = camera?.right,
                cameraBottomPx = camera?.bottom,
            )
            val leftDp = ((placement.centerXPx - placement.sidePx / 2f) / density).coerceIn(0f, screen)
            val rightDp = ((placement.centerXPx + placement.sidePx / 2f) / density).coerceIn(0f, screen)
            return StatusBarControl.overlapHideFlagsFor(context, leftDp, screen - rightDp)
        }
        val frame = if (expanded) {
            val stacked = stackedCompanion() ?: return 0
            compactFrame(stacked, includeCompanion = false)
        } else {
            compactFrame()
        }
        var minLeft = min(frame.left, frame.detached?.left ?: frame.left)
        var maxRight = max(frame.right, frame.detached?.right ?: frame.right)
        if (!expanded && frame.detached == null && companionFeature() != null) {
            val comp = companionBounds(px(frame.width).toFloat(), px(compactHeightDp()).toFloat(), frame.center * density - screenWidthPx / 2f, frame)
            if (comp != null) {
                minLeft = min(minLeft, comp.left / density)
                maxRight = max(maxRight, comp.right / density)
            }
        }
        return StatusBarControl.overlapHideFlagsFor(context, minLeft.coerceIn(0f, screen), screen - maxRight.coerceIn(0f, screen))
    }
    fun diagnostics(): String {
        val slot = companionSlot(drawnWidth, drawnHeight, drawnCenter)
        val companion = slot?.let {
            "${it.feature.name}@${it.bounds.centerX()},${params.y + it.bounds.centerY()}"
        } ?: "none"
        val panelCenter = screenWidthPx / 2f + drawnCenter
        val panelLeft = panelCenter - drawnWidth / 2f
        val panelRight = panelCenter + drawnWidth / 2f
        val rowCenter = slot?.let { (min(it.bounds.left.toFloat(), panelLeft) + max(it.bounds.right.toFloat(), panelRight)) / 2f } ?: panelCenter
        val placement = if (expanded) CompactContentPlacement.Separated else compactFrame().contentPlacement
        val stacked = if (expanded) stackedCompanion() else null
        val queueSize = visibleMediaQueue(MusicListener.playQueue.value)?.tracks?.size ?: 0
        val panels = visibleMusicAccessories(IslandPanelPreferences.musicPanels.value, queueSize > 1)
        val accessoryLayout = if (showOutputSwitcher) panels.joinToString("+") { it.name.lowercase() }.ifEmpty { "unavailable" } else "closed"
        return "musicAccessories=$accessoryLayout mediaQueueItems=$queueSize roundnessCompact=${IslandPanelPreferences.roundness.value.compact} roundnessExpanded=${IslandPanelPreferences.roundness.value.expanded} hardware=${view.isHardwareAccelerated} preferredHz=${params.preferredRefreshRate} drawHz=$measuredDrawHz visible=$shown expanded=$expanded noMoveAnimation=$noMoveAnimation widthDp=${drawnWidth / density} heightDp=${drawnHeight / density} opens=$openCount openReason=$lastOpenReason dismissed=$lastDismissReason centerErrorPx=$maxCenterErrorPx geometrySamples=$geometrySamples inputWidthDp=${inputParams.width / density} inputHeightDp=${inputParams.height / density} primary=${primary()?.name ?: "none"} placement=${placement.name} panelCenterPx=$panelCenter rowCenterPx=$rowCenter cutoutCenterPx=${cutout?.exactCenterX()} companions=$companion stackedCompanion=${stacked?.name ?: "none"} detailsOffsetDp=${if (stacked != null) stackedOffsetPx() / density else 0f}"
    }
    fun remove() {
        cancelInputGesture(); motionScope.cancel()
        if (attached) {
            attached = false
            inputView.visibility = View.GONE
            view.visibility = View.GONE
            owner.close()
            // A view can already be registered with WindowManager before its first attachment.
            runCatching { wm.removeViewImmediate(inputView) }
            runCatching { wm.removeViewImmediate(view) }
        }
        IslandBus.update { if (it.expanded) it.copy(expanded = false) else it }
    }
    private fun controlCall(call: CallActivity, control: CallControl) {
        if (!call.supports(control)) return
        if (!call.demo) {
            if (!MusicListener.controlCall(call, control)) {
                IslandBus.update { it.copy(message = IslandLanguage.text(context, R.string.call_control_failed)) }
            } else if (control == CallControl.Open) collapse("callSource")
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        IslandBus.update { live ->
            val preview = live.preview ?: return@update live
            val current = preview.call?.takeIf { it.key == call.key && it.phase == call.phase } ?: return@update live
            val next = when (control) {
                CallControl.Answer -> current.copy(phase = CallPhase.Ongoing, connectedAtMs = now, speakerEnabled = false)
                CallControl.Decline, CallControl.HangUp -> current.finish(now)
                CallControl.Speaker -> current.copy(speakerEnabled = current.speakerEnabled != true)
                CallControl.Open -> current
            }
            live.copy(preview = preview.copy(call = next))
        }
    }
    private fun action(action: String) {
        if (state.preview?.music == null) {
            IslandService.current?.controlMedia(action)
            return
        }
        IslandBus.update { live ->
            val preview = live.preview ?: return@update live
            val sample = preview.music ?: return@update live
            val updated = when (action) {
                IslandService.TOGGLE -> sample.toggle()
                IslandService.BACK_TEN -> sample.seekTo(sample.position - 10_000)
                IslandService.FORWARD_TEN -> sample.seekTo(sample.position + 10_000)
                IslandService.PREVIOUS -> sample.skip(-1)
                IslandService.NEXT -> sample.skip(1)
                else -> sample
            }
            live.copy(preview = preview.copy(music = updated))
        }
    }

    private fun seekTo(position: Long) {
        if (state.preview?.music != null) {
            IslandBus.update { live ->
                val preview = live.preview ?: return@update live
                val sample = preview.music ?: return@update live
                live.copy(preview = preview.copy(music = sample.seekTo(position)))
            }
        } else {
            IslandService.current?.controlMedia(IslandService.SEEK, position)
        }
    }
    private fun openSource() {
        if (state.preview?.music != null) return
        collapse("openSource")
        val controller = if (state.local) null else MusicListener.current
        val source = if (state.local) context.packageName else controller?.packageName ?: state.sourcePackage
        if (source.isBlank()) return
        val opened = runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.startIntentSender(context.packageManager.getLaunchIntentSenderForPackage(source), null, Intent.FLAG_ACTIVITY_NEW_TASK, Intent.FLAG_ACTIVITY_NEW_TASK, 0)
            else checkNotNull(context.packageManager.getLaunchIntentForPackage(source)).let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.isSuccess
        if (!opened && runCatching { checkNotNull(controller?.sessionActivity).send() }.isFailure) IslandBus.update { it.copy(message = IslandLanguage.text(context, R.string.open_source_failed)) }
    }
    private fun activeAudioPackage(): String {
        val controller = if (state.local) null else MusicListener.current
        return if (state.local) context.packageName else controller?.packageName ?: state.sourcePackage
    }
    private fun visibleMediaQueue(queue: MediaQueueSnapshot?): MediaQueueSnapshot? =
        queue?.takeIf { state.preview?.music == null && !state.local && it.token == MusicListener.current?.sessionToken }

    private fun musicAccessoryViewport(basePanelDp: Float): Float {
        @Suppress("DEPRECATION")
        val screenDp = (if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else wm.defaultDisplay.height) / density
        return (screenDp - basePanelDp - 96f).coerceAtLeast(120f)
    }

    private fun toggleOutputSwitcher() {
        if (IslandPanelPreferences.musicPanels.value.isEmpty()) return
        val next = !showOutputSwitcher
        showOutputSwitcher = next
        if (next && state.preview?.music == null) {
            if (MusicAccessory.Queue in IslandPanelPreferences.musicPanels.value) MusicListener.refreshPlayQueue()
            if (MusicAccessory.Output in IslandPanelPreferences.musicPanels.value) refreshOutputDevices(resizeAfter = true)
        }
        animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = next)
    }
    private fun activeOutputDevices(): List<AudioOutputRoute> {
        val sample = state.preview?.music ?: return outputDevices
        return listOf(
            AudioOutputRoute(IslandPreview.Music.Speaker, IslandLanguage.text(context, R.string.this_device), 2, sample.outputId == IslandPreview.Music.Speaker, true),
            AudioOutputRoute(IslandPreview.Music.Headphones, IslandLanguage.text(context, R.string.bluetooth_demo), 8, sample.outputId == IslandPreview.Music.Headphones, true),
        )
    }

    private fun refreshOutputDevices(resizeAfter: Boolean = false) {
        val pkg = activeAudioPackage()
        outputRefreshJob?.cancel()
        loadingOutputs = true
        outputRefreshJob = motionScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { StatusBarControl.audioRoutes(context, pkg) }.getOrDefault(emptyList()) }
            loadingOutputs = false
            if (state.preview?.music != null || pkg != activeAudioPackage()) return@launch
            outputDevices = loaded
            if (resizeAfter && expanded && showOutputSwitcher) {
                animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = true)
            }
        }
    }
    private fun selectOutputDevice(device: AudioOutputRoute) {
        if (state.preview?.music != null) {
            IslandBus.update { live ->
                val preview = live.preview ?: return@update live
                val music = preview.music ?: return@update live
                live.copy(preview = preview.copy(music = music.copy(outputId = device.id)))
            }
            return
        }
        if (device.id.startsWith("local:")) {
            openSystemOutputSwitcher()
            return
        }
        val pkg = activeAudioPackage()
        if (device.connected) {
            outputDevices = outputDevices.map { it.copy(selected = it.id == device.id) }
        }
        motionScope.launch {
            val ok = withContext(Dispatchers.IO) { StatusBarControl.selectAudioRoute(pkg, device.id) }
            if (!ok) {
                openSystemOutputSwitcher()
                return@launch
            }
            delay(if (device.id.startsWith("bt:")) 1400L else 350L)
            if (expanded && showOutputSwitcher) refreshOutputDevices(resizeAfter = true)
        }
    }
    private fun openSystemOutputSwitcher() {
        collapse("outputSwitcher")
        val shown = Build.VERSION.SDK_INT >= 34 && runCatching {
            MediaRouter2.getInstance(context).showSystemOutputSwitcher()
        }.getOrDefault(false)
        if (shown) return
        val openedPanel = runCatching {
            context.startActivity(Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!openedPanel && runCatching {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isFailure) {
            IslandBus.update { it.copy(message = IslandLanguage.text(context, R.string.open_audio_output_failed)) }
        }
    }

    @Composable private fun IslandContent() {
        val version = config
        val reduced = prefs.getBoolean("reduce", false)
        val motionAllowed = !reduced && ValueAnimator.areAnimatorsEnabled()
        val blurEnabled = remember(version) {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && prefs.getBoolean(IslandAnimationBlurPreference, false)
        }
        val notice = state.nfc
        val bluetooth = state.bluetoothNotice
        val nfcTime = notice?.let { rememberNfcTime(it, reduced = !motionAllowed) }
        val remoteCall = state.call?.takeIf {
            it.endedOutsideIsland && (it.returnsThroughCamera || it.phase == CallPhase.RingingEnded) &&
                IslandFeature.Call in state.activeFeatures().regular && notice == null && bluetooth == null
        }
        val ringingCameraExit = state.call?.takeIf {
            it.phase == CallPhase.RingingEnded && !it.endedOutsideIsland &&
                IslandFeature.Call in state.activeFeatures().regular &&
                notice == null && bluetooth == null
        }
        val remoteExit = remember { Animatable(1f) }
        val ringingExit = remember { Animatable(1f) }
        val regularReappear = remember { Animatable(1f) }
        var restoringAfterRinging by remember { mutableStateOf(false) }
        LaunchedEffect(regularReappearRevision, motionAllowed) {
            if (regularReappearRevision == 0 || !motionAllowed) {
                regularReappear.snapTo(1f)
            } else {
                regularReappear.snapTo(0f)
                val transitionSpec = IslandMotionPreferences.options.value
                    .configFor(IslandMotionSlot.ActivityTransition)
                    .toSpatialSpec<Float>(baseDurationMs = 260, reduced = reduced)
                regularReappear.animateTo(1f, transitionSpec)
            }
        }
        LaunchedEffect(remoteCall?.key, remoteCall?.visibleUntilMs, motionAllowed) {
            val expiry = remoteCall?.visibleUntilMs
            if (!motionAllowed) {
                remoteExit.snapTo(1f)
            } else if (expiry != null) {
                remoteExit.snapTo(1f)
                delay((expiry - android.os.SystemClock.elapsedRealtime() - 290L).coerceAtLeast(0L))
                val remaining = (expiry - android.os.SystemClock.elapsedRealtime() - 16L).coerceIn(1L, 274L)
                remoteExit.animateTo(0f, tween(remaining.toInt(), easing = FastOutSlowInEasing))
            } else {
                remoteExit.snapTo(1f)
            }
        }
        LaunchedEffect(ringingCameraExit?.key, ringingCameraExit?.visibleUntilMs, motionAllowed) {
            val expiry = ringingCameraExit?.visibleUntilMs
            if (!motionAllowed) {
                restoringAfterRinging = false
                ringingExit.snapTo(1f)
            } else if (expiry != null) {
                restoringAfterRinging = true
                ringingExit.snapTo(1f)
                val exitWindow = CameraIslandExitMillis.toLong()
                delay((expiry - android.os.SystemClock.elapsedRealtime() - exitWindow).coerceAtLeast(0L))
                val remaining = (expiry - android.os.SystemClock.elapsedRealtime() - 16L).coerceIn(1L, exitWindow - 16L)
                ringingExit.animateTo(0f, tween(remaining.toInt(), easing = LinearEasing))
            } else if (restoringAfterRinging && ringingExit.value < 1f) {
                val transitionSpec = IslandMotionPreferences.options.value
                    .configFor(IslandMotionSlot.ActivityTransition)
                    .toSpatialSpec<Float>(baseDurationMs = 260, reduced = reduced)
                ringingExit.animateTo(1f, transitionSpec)
                restoringAfterRinging = false
            } else {
                ringingExit.snapTo(1f)
                restoringAfterRinging = false
            }
        }
        val restored = animateFloatAsState(
            targetValue = if (notice == null && bluetooth == null) 1f else 0f,
            animationSpec = when {
                notice != null || !motionAllowed -> snap()
                bluetooth != null -> tween(145, easing = FastOutSlowInEasing)
                else -> spring(dampingRatio = 0.63f, stiffness = 470f)
            },
            label = "regularIslandReturn",
        )
        val departureStart = remember(notice) { restored.value }
        fun regularVisibility(): Float = when {
            notice == null -> restored.value
            nfcTime != null && motionAllowed && notice.handoffMillis > 0L -> {
                val departure = ((nfcTime.value + notice.handoffMillis) / notice.handoffMillis).coerceIn(0f, 1f)
                departureStart * (1f - FastOutSlowInEasing.transform(departure))
            }
            else -> 0f
        }
        fun regularScale(): Float {
            val ringingReturn = if (ringingCameraExit == null && restoringAfterRinging) ringingExit.value else 1f
            return regularVisibility() * ringingReturn * regularReappear.value
        }
        Box(Modifier.fillMaxSize()) {
            val regularSemantics = if (notice == null && bluetooth == null) Modifier else Modifier.clearAndSetSemantics {}
            Box(Modifier.fillMaxSize().offset { IntOffset(0, regularTopInsetPx) }.then(regularSemantics).graphicsLayer {
                val spacing = regularScale().coerceAtLeast(0f)
                val squash = 0.16f * sin(PI * spacing.coerceAtMost(1f)).toFloat()
                val anchorX = preferredCenterDp(screenWidthPx / density) * density - rootScreenLeft
                val anchorY = cutout?.let { it.exactCenterY() - (overlayWindowTopPx + regularTopInsetPx) } ?: px(compactHeightDp()) / 2f
                transformOrigin = TransformOrigin(
                    (anchorX / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                    (anchorY / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
                )
                scaleX = 0.10f + 0.90f * spacing + squash
                scaleY = 0.12f + 0.88f * spacing - squash * 0.45f
                alpha = smoothStep((spacing - 0.07f) / 0.53f)
            }) {
                CompositionLocalProvider(LocalCameraLayerScale provides ::regularScale) {
                    RegularIslandContent(
                        version, reduced, blurEnabled,
                        handoffScale = ::regularScale,
                        callPullsIntoCamera = ringingCameraExit != null,
                        remoteCallEnding = remoteCall != null,
                        remoteCallScale = { remoteExit.value },
                        hideCallNeighbor = ringingCameraExit != null,
                        remoteExitScale = { ringingExit.value },
                    )
                }
            }
            if (notice != null && nfcTime != null) {
                val exitBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && motionAllowed
                NfcPresentation(notice, nfcTime, blurEnabled && motionAllowed, exitBlurEnabled)
            } else if (bluetooth != null) {
                key(bluetooth.startedAtMs) {
                    CameraIslandPlacement(PaymentIslandOptions(sizeDp = 180f, offsetXDp = 0f, offsetYDp = 0f)) { placement ->
                        BluetoothConnectionIsland(
                            bluetooth, placement, motionAllowed, blurEnabled && motionAllowed,
                            cameraSafeForeground = { time -> Modifier.keepClearOfCamera { time.value + 1f } },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun NfcPresentation(
        notice: NfcNotice,
        time: State<Float>,
        blurEnabled: Boolean,
        exitBlurEnabled: Boolean,
    ) {
        val savedPayment by PaymentBackgroundPreferences.options.collectAsState()
        val options = if (notice.isWalletPurchase || notice.demo) savedPayment else PaymentIslandOptions()
        LaunchedEffect(options.sizeDp, options.offsetYDp) {
            if (attached) syncWindowFrameForNfc()
        }
        CameraIslandPlacement(options) { placement ->
            NfcIsland(
                notice = notice,
                time = time,
                placement = placement,
                sideDp = (placement.sidePx / density).dp,
                cameraClearance = (placement.cameraClearancePx / density).dp,
                blurEnabled = blurEnabled,
                exitBlurEnabled = exitBlurEnabled,
                cameraSafeForeground = Modifier.keepClearOfCamera { time.value + 1f },
                options = options,
            )
        }
    }

    @Composable
    private fun CameraIslandPlacement(
        options: PaymentIslandOptions,
        content: @Composable (PaymentIslandPlacement) -> Unit,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val camera = cutout
            val anchorX = preferredCenterDp(screenWidthPx / density) * density
            val anchorY = camera?.let { it.exactCenterY() - overlayWindowTopPx } ?: (regularTopInsetPx + px(compactHeightDp()) / 2f)
            val placement = resolvePaymentPlacement(
                options = options,
                screenWidthPx = screenWidthPx,
                maxWidthPx = constraints.maxWidth,
                maxHeightPx = constraints.maxHeight,
                density = density,
                anchorXPx = anchorX,
                anchorYPx = anchorY,
                windowTopPx = overlayWindowTopPx,
                baseTopOffsetPx = regularTopInsetPx,
                compactHeightPx = px(compactHeightDp()),
                cameraGapPx = px(CompactCameraGapDp),
                cameraLeftPx = camera?.left,
                cameraTopPx = camera?.top,
                cameraRightPx = camera?.right,
                cameraBottomPx = camera?.bottom,
            )
            Layout(content = { content(placement) }) { children, bounds ->
                val card = children.single().measure(Constraints.fixed(placement.sidePx, placement.sidePx))
                layout(bounds.maxWidth, bounds.maxHeight) {
                    placementScreenLeft = rootScreenLeft
                    hasPlacement = false
                    card.place(
                        (placement.centerXPx - placement.sidePx / 2f).roundToInt() - rootScreenLeft,
                        placement.topPx,
                    )
                }
            }
        }
    }

    @Composable
    private fun RegularIslandContent(
        version: Int,
        reduced: Boolean,
        blurEnabled: Boolean,
        handoffScale: () -> Float,
        callPullsIntoCamera: Boolean,
        remoteCallEnding: Boolean,
        remoteCallScale: () -> Float,
        hideCallNeighbor: Boolean,
        remoteExitScale: () -> Float,
    ) {
        val blurEffects = remember(blurEnabled, density) {
            if (blurEnabled) List(4) { index ->
                val radius = (index + 1) * density * 0.52f
                BlurEffect(radiusX = radius, radiusY = radius * 0.72f, edgeTreatment = TileMode.Clamp)
            } else emptyList()
        }
        val baseColors = remember(version) {
            val base = islandColorScheme(dark = true)
            val accent = settingsColorScheme(context, SettingsPalette.from(prefs.getString(SettingsPalettePreference, null)), dark = true)
            base.copy(primary = accent.primary, onPrimary = accent.onPrimary, tertiary = accent.tertiary)
        }
        val albumPalette = remember(state.artwork) { state.artwork?.let(AlbumPalette::fromBitmap) }
        val targetColors = remember(baseColors, albumPalette) { albumPalette?.applyTo(baseColors) ?: baseColors }
        val colorSpec = remember(reduced) { if (reduced) snap<Color>() else tween<Color>(durationMillis = 480, easing = FastOutSlowInEasing) }
        val animPrimary by animateColorAsState(targetColors.primary, colorSpec, label = "primary")
        val animOnPrimary by animateColorAsState(targetColors.onPrimary, colorSpec, label = "onPrimary")
        val animPrimaryContainer by animateColorAsState(targetColors.primaryContainer, colorSpec, label = "primaryContainer")
        val animOnPrimaryContainer by animateColorAsState(targetColors.onPrimaryContainer, colorSpec, label = "onPrimaryContainer")
        val animSecondaryContainer by animateColorAsState(targetColors.secondaryContainer, colorSpec, label = "secondaryContainer")
        val animOnSecondaryContainer by animateColorAsState(targetColors.onSecondaryContainer, colorSpec, label = "onSecondaryContainer")
        val animSurfaceVariant by animateColorAsState(targetColors.surfaceVariant, colorSpec, label = "surfaceVariant")
        val colors = targetColors.copy(
            primary = animPrimary,
            onPrimary = animOnPrimary,
            primaryContainer = animPrimaryContainer,
            onPrimaryContainer = animOnPrimaryContainer,
            secondaryContainer = animSecondaryContainer,
            onSecondaryContainer = animOnSecondaryContainer,
            surfaceVariant = animSurfaceVariant,
        )
        val feature = primary()
        val charging = feature == IslandFeature.Charging
        val companion = companionFeature()
        val expandedInMotion by remember { derivedStateOf { morph > 0f || expanded } }
        val animateSwap = !reduced && ValueAnimator.areAnimatorsEnabled()
        val callArrival = remember { Animatable(1f) }
        val callExit = remember(state.call?.key) { Animatable(0f) }
        var callTopOnScreen by remember(state.call?.key) { mutableStateOf(Offset.Unspecified) }
        var callScreenTopLeft by remember(state.call?.key) { mutableStateOf(Offset.Unspecified) }
        val incoming = state.call?.takeIf { it.phase == CallPhase.Ringing && feature == IslandFeature.Call }?.key
        val callExpiry = state.call?.takeUnless { callPullsIntoCamera || remoteCallEnding }?.visibleUntilMs
        LaunchedEffect(incoming, animateSwap) {
            callArrival.snapTo(1f)
            if (incoming != null && animateSwap) {
                callArrival.animateTo(1.045f, tween(105, easing = LinearOutSlowInEasing))
                val transitionSpec = IslandMotionPreferences.options.value
                    .configFor(IslandMotionSlot.ActivityTransition)
                    .toSpatialSpec<Float>(baseDurationMs = 280, reduced = reduced)
                callArrival.animateTo(1f, transitionSpec)
            }
        }
        LaunchedEffect(callExit, callExpiry, animateSwap) {
            if (callExpiry != null && animateSwap) {
                val exitWindow = 230L
                delay((callExpiry - android.os.SystemClock.elapsedRealtime() - exitWindow).coerceAtLeast(0L))
                val remaining = (callExpiry - android.os.SystemClock.elapsedRealtime() - 16L).coerceIn(1L, exitWindow - 16L)
                callExit.animateTo(1f, tween(remaining.toInt(), easing = FastOutSlowInEasing))
            } else callExit.snapTo(0f)
        }
        val cameraExitTime = remember(remoteExitScale) {
            derivedStateOf { (1f - remoteExitScale()).coerceIn(0f, 1f) * CameraIslandExitMillis }
        }
        val callMotion = Modifier.onGloballyPositioned { coordinates ->
            if (!callPullsIntoCamera || cameraExitTime.value == 0f || callTopOnScreen == Offset.Unspecified) {
                callTopOnScreen = coordinates.localToScreen(Offset(coordinates.size.width / 2f, 0f))
            }
            if (!remoteCallEnding || remoteCallScale() >= 0.999f || callScreenTopLeft == Offset.Unspecified) {
                callScreenTopLeft = coordinates.localToScreen(Offset.Zero)
            }
        }.graphicsLayer {
            val remoteSpacing = remoteCallScale().coerceIn(0f, 1f)
            if (remoteCallEnding && remoteSpacing < 0.999f && callScreenTopLeft != Offset.Unspecified) {
                val camera = cutout
                val compactTop = overlayWindowTopPx + regularTopInsetPx
                val compactHeight = px(compactHeightDp())
                val holeHeight = ((camera?.bottom ?: compactTop + compactHeight) - compactTop)
                    .coerceIn(1, compactHeight).toFloat()
                val anchorX = camera?.exactCenterX() ?: (preferredCenterDp(screenWidthPx / density) * density)
                val anchorY = compactTop + holeHeight / 2f
                val panelCenterX = callScreenTopLeft.x + size.width / 2f
                val panelCenterY = callScreenTopLeft.y + size.height / 2f
                val squash = 0.16f * sin(PI * remoteSpacing).toFloat()
                transformOrigin = TransformOrigin(0.5f, 0.5f)
                translationX = (anchorX - panelCenterX) * (1f - remoteSpacing)
                translationY = (anchorY - panelCenterY) * (1f - remoteSpacing)
                scaleX = 0.10f + 0.90f * remoteSpacing + squash
                scaleY = 0.12f + 0.88f * remoteSpacing - squash * 0.45f
                alpha = smoothStep((remoteSpacing - 0.07f) / 0.53f)
                return@graphicsLayer
            }
            val exit = callExit.value
            if (callPullsIntoCamera && cameraExitTime.value > 0f && callTopOnScreen != Offset.Unspecified) {
                val camera = cutout
                val compactTop = overlayWindowTopPx + regularTopInsetPx
                val compactHeight = px(compactHeightDp())
                val holeHeight = ((camera?.bottom ?: compactTop + compactHeight) - compactTop)
                    .coerceIn(1, compactHeight).toFloat()
                val seedWidth = minOf(camera?.width()?.toFloat() ?: holeHeight, holeHeight) * 0.62f
                val seedHeight = holeHeight * 0.62f
                val anchorY = compactTop + (holeHeight - seedHeight) / 2f
                val anchor = Offset(
                    camera?.exactCenterX() ?: preferredCenterDp(screenWidthPx / density) * density,
                    anchorY,
                )
                val suction = cameraIslandExitState(
                    cameraExitTime.value, 0f, CameraIslandExitMillis, anchor - callTopOnScreen,
                    Offset((seedWidth / size.width.coerceAtLeast(1f)).coerceIn(0.015f, 0.9f),
                        (seedHeight / size.height.coerceAtLeast(1f)).coerceIn(0.015f, 0.9f)),
                    containerFadeStart = 0.84f,
                )
                transformOrigin = TransformOrigin(.5f, 0f)
                translationX = suction.translationX
                translationY = suction.translationY
                scaleX = suction.scaleX
                scaleY = suction.scaleY
                rotationX = suction.rotationX
                cameraDistance = size.height * 2f
                alpha = suction.containerAlpha
                return@graphicsLayer
            }
            val scale = callArrival.value * (1f - .42f * exit)
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(.5f, .22f)
            alpha = 1f - exit
        }
        val neighborExit = if (hideCallNeighbor) Modifier.graphicsLayer {
            alpha = smoothStep((remoteExitScale() - 0.72f) / 0.28f)
        } else Modifier
        val upperFeature = if (expandedInMotion) stackedCompanion() else null
        val compactClock = clock(feature)
        val compactCompanionClock = clock(companion)
        val compactCall = state.call?.takeIf { feature == IslandFeature.Call || companion == IslandFeature.Call }
        LaunchedEffect(compactCall?.connectedAtMs, compactCall?.phase, expanded) {
            val start = compactCall?.connectedAtMs ?: return@LaunchedEffect
            if (expanded || compactCall.phase != CallPhase.Ongoing) return@LaunchedEffect
            val untilHour = start + 3_600_000L - android.os.SystemClock.elapsedRealtime()
            if (untilHour > 0) {
                delay(untilHour)
                if (shown) animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = true)
            }
        }
        LaunchedEffect(compactClock, compactCompanionClock, expanded) {
            if (expanded) return@LaunchedEffect
            val clocks = listOfNotNull(compactClock, compactCompanionClock).filter { it.running }
            if (clocks.isEmpty()) return@LaunchedEffect
            fun readingStyles(now: Long) = clocks.map { it.text(now).length to it.needsEmphasizedReading(now) }
            var priorStyles = readingStyles(android.os.SystemClock.elapsedRealtime())
            while (isActive) {
                delay(250)
                val now = android.os.SystemClock.elapsedRealtime()
                val nextStyles = readingStyles(now)
                if (nextStyles != priorStyles) {
                    priorStyles = nextStyles
                    if (shown) animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = targetWidth() > drawnWidth)
                }
                if (clocks.all { it.kind == ClockKind.Timer && it.reading(now) == 0L }) break
            }
        }
        val musicBackground = animateColorAsState(
            albumPalette?.backgroundBottom ?: Color(0xFF292929),
            colorSpec,
            label = "bgBottom",
        )
        val animSpectrumStart = animateColorAsState(albumPalette?.spectrumStart ?: baseColors.primary, colorSpec, label = "spectrumStart")
        val animSpectrumEnd = animateColorAsState(albumPalette?.spectrumEnd ?: baseColors.tertiary, colorSpec, label = "spectrumEnd")
        val albumFrame by AlbumFramePreferences.options.collectAsState()
        val roundness by IslandPanelPreferences.roundness.collectAsState()
        val motionSettings by IslandMotionPreferences.options.collectAsState()
        val perspectiveEnabled = motionSettings.perspective && !prefs.getBoolean("reduce", false)
        val fontOptions by FontStylePreferences.options.collectAsState()
        LaunchedEffect(fontOptions) {
            if (shown && !expanded) {
                animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = targetWidth() > drawnWidth)
            }
        }
        val sharedSpinAngle = rememberAlbumSpinAngle(albumFrame, state.playing, reduced)
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = IslandTypography) {
            @Composable
            fun Details(detail: IslandFeature?, width: Float, stacked: Boolean, anchors: IslandDetailAnchors? = null) {
                val clockActivity = clock(detail)
                val callActivity = state.call.takeIf { detail == IslandFeature.Call }
                val showStatusHeader = !stacked && !hasCompanion() && (clockActivity != null || callActivity != null)
                val contentHeaderHeight = if (stacked) 0f else
                    clockHeaderHeight() + (if (showStatusHeader) ExpandedStatusHeaderHeightDp else 0f)
                @Composable
                fun Body() {
                    when {
                        clockActivity != null -> key(clockActivity.key) {
                            ExpandedClock(
                                clock = clockActivity,
                                headerHeight = contentHeaderHeight,
                                reduced = reduced,
                                onDemoControl = { control -> controlDemoClock(clockActivity.key, control) },
                                anchors = anchors,
                            )
                        }
                        detail?.clock != null -> Unit
                        detail == IslandFeature.Call -> callActivity?.let {
                            ExpandedCall(
                                call = it,
                                headerHeight = callHeaderHeight(stacked),
                                reduced = !animateSwap,
                                anchors = anchors,
                                onControl = { action -> controlCall(it, action) },
                            )
                        } ?: Unit
                        detail == IslandFeature.Live -> LivePanel(state)
                        detail == IslandFeature.Navigation -> ExpandedNavigation(
                            nav = state.navigation,
                            colors = colors,
                            reduced = reduced,
                            stacked = stacked,
                            anchors = anchors,
                        )
                        else -> Expanded(
                            roomy = width >= 296f,
                            colors = colors,
                            stacked = stacked,
                            spectrumStart = animSpectrumStart,
                            spectrumEnd = animSpectrumEnd,
                            albumFrame = albumFrame,
                            sharedSpinAngle = sharedSpinAngle,
                            anchors = anchors,
                        )
                    }
                }
                // Always measure detail content from the top edge at its final width so expanding,
                // collapsing, or toggling the music output switcher never shifts top controls across the camera cutout.
                val musicDetail = detail == IslandFeature.Music || detail == null
                val viewport = expandedHeightDp(detail)
                val fullHeight = if (landscape) fullPanelHeightDp(detail) else viewport
                val detailSizeModifier = if (fullHeight > viewport) {
                    Modifier.size(width.dp, viewport.dp)
                        .verticalScroll(rememberScrollState()).height(fullHeight.dp)
                } else if (musicDetail) {
                    val minHeight = musicPanelHeightDp() + expandedReadoutInset(MusicReadoutInsetDp, stacked) - MusicReadoutInsetDp
                    Modifier.width(width.dp).heightIn(min = minHeight.dp)
                } else {
                    Modifier.size(width.dp, viewport.dp)
                }
                Box(
                    Modifier.fillMaxSize()
                        .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                        .then(detailSizeModifier)
                        .then(anchors?.panelModifier ?: Modifier),
                ) {
                    Body()
                    if (showStatusHeader) ExpandedStatusHeader()
                }
            }

            val perfMode by PerformancePreferences.mode.collectAsState()
            val useCover = albumFrame.useCover(state.artwork != null, state.preview?.music != null)
            val auroraEnabled = !useCover && remember(version, perfMode) {
                perfMode.allowAurora && prefs.getBoolean("aurora_bg", false)
            }
            val baseExpandedPx = remember(version) { px(musicPanelHeightDp()).toFloat() }
            val auroraPhaseState = if (auroraEnabled && !reduced && expandedInMotion && !charging) {
                rememberInfiniteTransition(label = "aurora").animateFloat(
                    initialValue = 0f,
                    targetValue = (Math.PI * 2.0).toFloat(),
                    animationSpec = infiniteRepeatable(tween(10000, easing = LinearEasing), RepeatMode.Restart),
                    label = "auroraPhase",
                )
            } else {
                remember { mutableFloatStateOf(0f) }
            }
            @Composable
            fun Panel(
                panel: IslandFeature?,
                expansion: () -> Float,
                recess: () -> Float = { 0f },
                depthProgress: () -> Float = expansion,
                modifier: Modifier = Modifier,
                content: @Composable BoxScope.() -> Unit,
            ) {
                val auroraPath = remember { Path() }
                val panelCoords = remember { LayoutRef() }
                val musicPanel = panel == IslandFeature.Music || panel == null
                fun depthTransit(): Float = if (animateSwap) {
                    sin(PI * depthProgress().coerceIn(0f, 1f)).toFloat()
                } else 0f
                fun depthRecess(): Float = if (animateSwap) smoothStep(recess()) else 0f
                fun depthScale(): Float = 1f - (0.115f + 0.085f * depthRecess()) * depthTransit()
                fun cornerRadius(size: Size): Float {
                    val compact = min(size.width, size.height) * 0.5f
                    val detail = min(compact, screenCorner ?: (min(size.width, baseExpandedPx) * 0.12f))
                    val amount = expansion()
                    return islandPanelRadius(size.width, size.height, lerpFloat(compact, detail, amount), roundness.atExpansion(amount))
                }
                CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                    val panelMotion = if (panel == IslandFeature.Call) callMotion else neighborExit
                    Box(modifier.fillMaxSize().then(panelMotion)
                        .onGloballyPositioned { panelCoords.coordinates = it }
                        .graphicsLayer {
                        val depth = depthTransit()
                        val camera = cutout
                        val cameraStrength = if (depth > 0f && camera != null) {
                            val position = panelCoords.coordinates?.takeIf { it.isAttached }?.screenToLocal(
                                Offset(camera.exactCenterX(), camera.exactCenterY()),
                            )
                            if (position != null && position.x.isFinite() && position.y in 0f..size.height) {
                                val edge = min(position.x, size.width - position.x)
                                val approach = px(18f).coerceAtLeast(1)
                                smoothStep((edge + approach) / approach)
                            } else 0f
                        } else 0f
                        val tilt = depth * (1f - cameraStrength)
                        val scale = 1f - (0.115f + 0.085f * depthRecess()) * tilt
                        scaleX = scale
                        scaleY = scale
                        val perspective = if (perspectiveEnabled && !animateSwap) {
                            sin(PI * expansion().coerceIn(0f, 1f)).toFloat() * 12f
                        } else 0f
                        rotationX = -13f * tilt * (1f - 0.55f * depthRecess()) - perspective
                        // The projected pane stays inside the collision-free layout bounds.
                        cameraDistance = maxOf(size.width, size.height, 1f) * 2.2f
                        shape = islandShape(cornerRadius(size), roundness.continuous)
                        clip = true
                    }.drawBehind {
                    val m = expansion()
                    val bgBottom = when {
                        musicPanel -> musicBackground.value
                        panel?.clock != null -> clockBackgroundGlow(clock(panel))
                        else -> Color(0xFF161616)
                    }
                    if (panel == IslandFeature.Charging && chargingVisibility < 1f) {
                        val progress = FastOutSlowInEasing.transform((chargingVisibility / 0.8f).coerceIn(0f, 1f))
                        val cameraWidth = compactCutout()?.width()?.toFloat() ?: 0f
                        val initialWidth = max(size.height, cameraWidth + px(CompactCameraGapDp * 2f)).coerceAtMost(size.width)
                        val width = lerpFloat(initialWidth, size.width, progress)
                        drawRoundRect(
                            Color.Black,
                            topLeft = Offset((size.width - width) / 2f, 0f),
                            size = Size(width, size.height),
                            cornerRadius = CornerRadius(islandPanelRadius(width, size.height, min(width, size.height) / 2f, roundness.compact)),
                            alpha = (chargingVisibility / 0.4f).coerceIn(0f, 1f),
                        )
                    } else if (panel == IslandFeature.Charging || m == 0f) {
                        drawRect(Color.Black)
                    } else {
                        drawRect(islandGradient(bgBottom, amount = m))
                    }
                    if (musicPanel && auroraEnabled && !reduced && m > 0.01f) {
                            val t = auroraPhaseState.value
                            val c1 = animSpectrumStart.value
                            val c2 = animSpectrumEnd.value
                            val w = size.width
                            val h = size.height
                            for (layer in 0..2) {
                                val baseTop = h * (0.26f + layer * 0.11f)
                                val amp1 = h * (0.08f - layer * 0.015f)
                                val amp2 = h * 0.045f
                                val dir = if (layer % 2 == 0) 1f else -1f
                                val phase = layer * 2.1f
                                auroraPath.reset()
                                val steps = 20
                                var minY = h
                                for (i in 0..steps) {
                                    val xr = i / steps.toFloat()
                                    val x = w * xr
                                    val wave = sin(xr * 4.4f + t * dir + phase) * amp1 + cos(xr * 7.2f - t * 2f * dir + phase) * amp2
                                    val y = (baseTop + wave).coerceIn(h * 0.18f, h * 0.85f)
                                    if (y < minY) minY = y
                                    if (i == 0) auroraPath.moveTo(x, y) else auroraPath.lineTo(x, y)
                                }
                                auroraPath.lineTo(w, h)
                                auroraPath.lineTo(0f, h)
                                auroraPath.close()
                                val curtainColor = when (layer) {
                                    0 -> lerp(c1, bgBottom, 0.35f)
                                    1 -> lerp(c2, bgBottom, 0.40f)
                                    else -> bgBottom
                                }
                                val alphaPeak = (0.28f - layer * 0.05f) * m
                                drawPath(
                                    path = auroraPath,
                                    brush = Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.32f to curtainColor.copy(alpha = alphaPeak),
                                        0.74f to curtainColor.copy(alpha = alphaPeak * 1.15f),
                                        1f to bgBottom.copy(alpha = 0.22f * m),
                                        startY = minY,
                                        endY = h,
                                    ),
                                )
                            }
                    }
                    }) {
                        if (musicPanel && useCover && expandedInMotion) {
                            val inset = expandedReadoutInset(MusicReadoutInsetDp, stackedCompanion() != null)
                            Box(Modifier.matchParentSize().graphicsLayer {
                                alpha = ((expansion() - .12f) / .78f).coerceIn(0f, 1f)
                            }) {
                                CoverBackground(state.artwork, state.preview?.music?.trackIndex, inset.dp, reduced, state.playing)
                            }
                        }
                        val motionBlur = if (!perfMode.allowBlur || blurEffects.isEmpty()) Modifier else Modifier.graphicsLayer {
                            val amount = when {
                                !animateSwap -> 0f
                                panel == IslandFeature.Charging -> sin(PI * chargingVisibility.coerceIn(0f, 1f)).toFloat()
                                recess() > 0.45f -> 0f
                                else -> depthTransit()
                            }
                            if (amount < 0.16f) {
                                renderEffect = null
                            } else {
                                val level = (((amount - 0.16f) / 0.84f) * blurEffects.size).roundToInt()
                                renderEffect = blurEffects.getOrNull(level - 1)
                            }
                        }
                        Box(
                            Modifier.matchParentSize().keepClearOfCamera {
                                val callScale = if (panel == IslandFeature.Call) {
                                    val remote = if (remoteCallEnding) remoteCallScale() else 1f
                                    callArrival.value * (1f - .42f * callExit.value) * remote
                                } else 1f
                                depthScale() * callScale * handoffScale()
                            }.graphicsLayer {
                                val offset = swipeOffset
                                translationX = offset * min(size.width * 0.36f, 44.dp.toPx())
                                alpha = 1f - abs(offset)
                            }.then(motionBlur).then(
                                if (panel == IslandFeature.Call && callPullsIntoCamera) {
                                    Modifier.cameraIslandExitContentFade(cameraExitTime, 0f)
                                } else Modifier,
                            ),
                            content = content,
                        )
                    }
                }
            }

            fun Modifier.dragIsland(enabled: () -> Boolean = { true }) = pointerInput(Unit) {
                var dy = 0f
                detectDragGestures(onDragStart = { dy = 0f }, onDragEnd = {
                    if (!enabled()) return@detectDragGestures
                    if (dy < -px(20f)) collapse("drag")
                    else if (dy > px(24f)) expand(true)
                }) { _, delta -> if (enabled()) dy += delta.y }
            }

            if (feature != null && upperFeature != null) {
                // Keep each activity in the same composition while it travels between the two slots.
                val pair = remember(feature, upperFeature) { listOf(feature, upperFeature).sorted() }
                key(pair) {
                    val firstRole = animateFloatAsState(
                        targetValue = if (feature == pair.first()) 1f else 0f,
                        animationSpec = if (animateSwap) spring(dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = StackedSwapStiffness) else snap(),
                        label = "stackedIslandSwap",
                    )
                    val compactHeight = compactHeightDp()
                    val compactFrames = pair.map { compactFrame(it, includeCompanion = false) }
                    val expandedFrame = expandedFrame()
                    val detailHeights = pair.map { item ->
                        animateFloatAsState(
                            targetValue = expandedHeightDp(item),
                            animationSpec = if (animateSwap) tween(280, easing = FastOutSlowInEasing) else snap(),
                            label = "stackedDetailHeight",
                        )
                    }
                    val detailTop = stackedOffsetPx().toFloat()
                    val clearanceTop = detailTop - px(2f)
                    val pairedMain = compactFrame(feature, includeCompanion = true)
                    val pairedOther = companionBounds(
                        px(pairedMain.width).toFloat(), px(compactHeight).toFloat(),
                        pairedMain.center * density - screenWidthPx / 2f,
                        pairedMain,
                    )
                    val opening = compactOpening?.takeIf { it.main.feature in pair && it.badge.feature in pair }
                    val mainFrame = opening?.mainFrame ?: pairedMain
                    val mainFeature = opening?.main?.feature ?: feature
                    val companionFrame = mainFrame.detachedCompanionFrame()
                    val badgeFeature = if (companionFrame != null) null
                        else opening?.badge?.feature ?: upperFeature.takeIf { pairedOther != null }
                    val label = stringResource(R.string.show_feature_details, stringResource(upperFeature.labelRes))
                    fun switchToUpper() {
                        if (expanded) stackedCompanion()?.let { openFeature(it, "stackedCompanion") }
                    }
                    fun expansion(index: Int): Float {
                        val role = firstRole.value.coerceIn(0f, 1f)
                        return (if (index == 0) role else 1f - role) * morph
                    }
                    fun swapping(): Boolean = firstRole.value > 0.001f && firstRole.value < 0.999f
                    fun spreadProgress(): Float = if (swapping()) morph else stackedSpreadProgress(morph)
                    fun contentExpansion(index: Int): Float {
                        if (swapping()) return expansion(index)
                        val expandedIndex = if (firstRole.value >= 0.5f) 0 else 1
                        return if (index == expandedIndex) spreadProgress() else 0f
                    }
                    fun detailOpacity(index: Int): Float = ((contentExpansion(index) - 0.45f) / 0.41f).coerceIn(0f, 1f)
                    fun sharedOpacity(index: Int): Float = ((contentExpansion(index) - 0.73f) / 0.24f).coerceIn(0f, 1f)
                    Layout(modifier = Modifier.fillMaxSize(), content = {
                        pair.forEachIndexed { index, item ->
                            val compactFrame = compactFrames[index]
                            val active = item == feature && expanded
                            val activeState = rememberUpdatedState(active)
                            val detailHeight by detailHeights[index]
                            val compactScale = min(compactFrame.width / expandedFrame.width, compactHeight / detailHeight)
                            val anchors = remember(index) { IslandDetailAnchors { sharedOpacity(index) } }
                            val showBadge by remember { derivedStateOf { sharedOpacity(index) < 1f } }
                            val isCompactBadge = item == badgeFeature
                            val showPairedCompanion by remember(isCompactBadge) {
                                derivedStateOf { isCompactBadge && morph < 0.24f }
                            }
                            val renderDetail by remember(index) {
                                derivedStateOf {
                                    (activeState.value && (morph >= 0.12f || !animateSwap)) ||
                                        detailOpacity(index) > 0.001f ||
                                        swapping()
                                }
                            }
                            Panel(
                                panel = item,
                                expansion = { expansion(index) },
                                recess = { morph - expansion(index) },
                                depthProgress = { if (swapping()) expansion(index) else morph },
                                modifier = Modifier
                                    .dragIsland { activeState.value }
                                    .graphicsLayer {
                                        if (!activeState.value && opening == null && pairedOther == null && !swapping()) {
                                            alpha = spreadProgress()
                                        }
                                    },
                            ) {
                                if (showBadge) {
                                    Box(
                                        Modifier.fillMaxSize()
                                            .graphicsLayer {
                                                val compactAlpha = if (isCompactBadge) {
                                                    (morph / 0.24f).coerceIn(0f, 1f)
                                                } else 1f
                                                alpha = (1f - sharedOpacity(index)) * compactAlpha
                                            }
                                            .clearAndSetSemantics {},
                                    ) {
                                        Compact(compactHeight, colors, animSpectrumStart, animSpectrumEnd,
                                            albumFrame.copy(scale = 1f), sharedSpinAngle, item, frame = compactFrame,
                                            motion = CompactMotion(px(compactFrame.width), px(compactHeight),
                                                { contentExpansion(index) }, anchors,
                                                pairedFrame = if (item == mainFeature) mainFrame else companionFrame,
                                                pairedProgress = ::spreadProgress))
                                    }
                                }
                                if (showPairedCompanion) {
                                    Box(Modifier.fillMaxSize().graphicsLayer {
                                        alpha = 1f - (morph / 0.24f).coerceIn(0f, 1f)
                                    }.clearAndSetSemantics {}) {
                                        CompanionContents(item, colors, albumFrame, sharedSpinAngle, animSpectrumStart, animSpectrumEnd)
                                    }
                                }
                                if (renderDetail) {
                                    Box(
                                        Modifier.fillMaxSize()
                                            .pointerInput(Unit) {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                                        if (!activeState.value) {
                                                            event.changes.forEach { it.consume() }
                                                        }
                                                    }
                                                }
                                            }
                                            .wrapContentSize(Alignment.TopCenter, unbounded = true)
                                            .size(expandedFrame.width.dp, detailHeight.dp)
                                            .graphicsLayer {
                                                val reveal = contentExpansion(index)
                                                val scale = lerpFloat(compactScale, 1f, reveal)
                                                transformOrigin = TransformOrigin(0.5f, 0f)
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = detailOpacity(index)
                                            },
                                    ) {
                                        Details(item, expandedFrame.width, stacked = true, anchors = if (animateSwap) anchors else null)
                                    }
                                }
                            }
                        }
                        Box(Modifier.fillMaxSize()
                            .clickable(
                                enabled = expanded,
                                interactionSource = null,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = label,
                                onClick = ::switchToUpper,
                            )
                            .semantics { contentDescription = label })
                    }) { children, constraints ->
                        val expansions = pair.indices.map(::expansion)
                        val frames = compactFrames.mapIndexed { index, compact ->
                            val standalone = Rect(px(compact.left).toFloat(), 0f, px(compact.right).toFloat(), px(compactHeight).toFloat())
                            val stacked = stackedIslandFrame(
                                standalone,
                                Rect(px(expandedFrame.left).toFloat(), detailTop, px(expandedFrame.right).toFloat(),
                                    detailTop + px(detailHeights[index].value)),
                                if (morph > 0f) expansions[index] / morph else 0f,
                            )
                            val joined = if (opening != null) {
                                if (pair[index] == opening.main.feature) opening.main.bounds else opening.badge.bounds
                            } else if (pair[index] == feature) {
                                Rect(px(pairedMain.left).toFloat(), 0f, px(pairedMain.right).toFloat(), standalone.bottom)
                            } else {
                                pairedOther?.let { Rect(it.left.toFloat(), 0f, it.right.toFloat(), standalone.bottom) } ?: standalone
                            }
                            if (swapping()) stackedIslandFrame(joined, stacked, morph)
                            else stackedPairPanelFrame(joined, stacked, morph, detail = pair[index] == feature, clearanceTop)
                        }
                        val panels = frames.mapIndexed { index, frame ->
                            children[index].measure(Constraints.fixed(
                                frame.width.roundToInt().coerceAtLeast(1),
                                frame.height.roundToInt().coerceAtLeast(1),
                            ))
                        }
                        val hitLeft = px(compactFrames.minOf { it.left })
                        val hitRight = px(compactFrames.maxOf { it.right })
                        val hit = children[2].measure(Constraints.fixed(hitRight - hitLeft, px(compactHeight)))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placementScreenLeft = rootScreenLeft
                            val selected = pair.indexOf(feature)
                            placedTarget = frames[selected].center.x
                            placedCenter = frames[selected].left.roundToInt() + panels[selected].width / 2f
                            hasPlacement = true
                            placedCallNeighbor = if (IslandFeature.Call in pair) {
                                val neighbor = pair.indexOfFirst { it != IslandFeature.Call }
                                IslandPlacement(pair[neighbor], frames[neighbor], expansions[neighbor])
                            } else null
                            panels.forEachIndexed { index, panel ->
                                val frame = frames[index]
                                val front = if (pair[index] == feature) 1f else 0f
                                panel.place(frame.left.roundToInt() - rootScreenLeft, frame.top.roundToInt(), front)
                            }
                            // The tap target stays at the compact slot even if both panels are in flight.
                            hit.place(hitLeft - rootScreenLeft, 0, 2f)
                        }
                    }
                }
            } else {
                // Measure the current width and place that exact width in the same pass.
                Layout(modifier = Modifier.fillMaxSize(), content = {
                    val showCompact by remember { derivedStateOf { morph < 0.99f } }
                    Panel(feature, expansion = { morph }, modifier = Modifier.dragIsland()) {
                        val compactH = remember(version) { compactHeightDp() }
                        val expandedW = remember(version) { expandedWidthDp() }
                        if (showCompact || charging) {
                            Box(
                                Modifier.fillMaxWidth().height(compactH.dp)
                                    .graphicsLayer {
                                        alpha = if (charging) {
                                            FastOutSlowInEasing.transform(((chargingVisibility - 0.48f) / 0.52f).coerceIn(0f, 1f))
                                        } else (1f - morph / 0.4f).coerceIn(0f, 1f)
                                    },
                            ) {
                                Compact(compactH, colors, animSpectrumStart, animSpectrumEnd,
                                    albumFrame.copy(scale = 1f), sharedSpinAngle, feature)
                            }
                        }
                        if (expandedInMotion && !charging) {
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                alpha = ((morph - 0.08f) / 0.6f).coerceIn(0f, 1f)
                            }) {
                                Details(feature, expandedW, stacked = false)
                            }
                        }
                    }
                    if (companion != null && !expanded) key(companion) {
                        FeatureCompanion(
                            companion, charging, colors, albumFrame, sharedSpinAngle,
                            animSpectrumStart, animSpectrumEnd,
                            if (companion == IslandFeature.Call) callMotion else neighborExit,
                            compactFrame().takeUnless { charging }?.detachedCompanionFrame(),
                            handoffScale,
                        )
                    }
                }) { children, constraints ->
                    val child = children.first().measure(Constraints.fixed(max(1, drawnWidth.roundToInt()), max(1, drawnHeight.roundToInt())))
                    val bounds = companionSlot(drawnWidth, drawnHeight, drawnCenter)?.bounds
                    val companionItem = bounds?.let { children.getOrNull(1)?.measure(Constraints.fixed(it.width(), it.height())) }
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placementScreenLeft = rootScreenLeft
                        placedTarget = screenWidthPx / 2f + drawnCenter
                        val left = (placedTarget - child.width / 2f).roundToInt() - rootScreenLeft
                        placedCenter = left + child.width / 2f
                        hasPlacement = true
                        val top = drawnTop.roundToInt()
                        placedCallNeighbor = when {
                            feature == IslandFeature.Call && companion != null && bounds != null && companionItem != null ->
                                IslandPlacement(companion, Rect(bounds.left.toFloat(), 0f, bounds.right.toFloat(), bounds.height().toFloat()), 0f)
                            companion == IslandFeature.Call && feature != null ->
                                IslandPlacement(feature, Rect(
                                    (left + rootScreenLeft).toFloat(), top.toFloat(),
                                    (left + rootScreenLeft + child.width).toFloat(), (top + child.height).toFloat(),
                                ), morph)
                            else -> null
                        }
                        child.place(left, top)
                        if (companionItem != null) companionItem.place(bounds.left - rootScreenLeft, 0)
                    }
                }
            }
        }
    }
    @Composable
    private fun Modifier.keepClearOfCamera(fadeReadout: Boolean = false, layerScale: () -> Float = { 1f }): Modifier {
        val ref = remember { LayoutRef() }
        val inheritedScale = LocalCameraLayerScale.current
        var drawRevision by remember { mutableIntStateOf(0) }
        val fadePaint = remember { Paint() }
        val cameraPath = remember { Path() }
        return onGloballyPositioned {
            val nextOrigin = it.localToScreen(Offset.Zero)
            val prevOrigin = ref.screenOrigin
            ref.coordinates = it
            ref.screenOrigin = nextOrigin
            val moved = prevOrigin == Offset.Unspecified || nextOrigin == Offset.Unspecified ||
                abs(nextOrigin.x - prevOrigin.x) >= 0.5f || abs(nextOrigin.y - prevOrigin.y) >= 0.5f
            if (moved) drawRevision++
        }.drawWithContent {
            @Suppress("UNUSED_VARIABLE") val rev = drawRevision
            val camera = cutout
            if (camera == null) {
                drawContent()
                return@drawWithContent
            }
            val location = ref.coordinates?.takeIf { it.isAttached } ?: return@drawWithContent
            if (ref.screenOrigin == Offset.Unspecified || layerScale() * inheritedScale() <= 0f) return@drawWithContent
            val gap = if (fadeReadout) 0 else px(CompactCameraGapDp)
            val topLeft = location.screenToLocal(Offset((camera.left - gap).toFloat(), (camera.top - gap).toFloat()))
            val topRight = location.screenToLocal(Offset((camera.right + gap).toFloat(), (camera.top - gap).toFloat()))
            val bottomRight = location.screenToLocal(Offset((camera.right + gap).toFloat(), (camera.bottom + gap).toFloat()))
            val bottomLeft = location.screenToLocal(Offset((camera.left - gap).toFloat(), (camera.bottom + gap).toFloat()))
            if (topLeft == Offset.Unspecified || topRight == Offset.Unspecified ||
                bottomRight == Offset.Unspecified || bottomLeft == Offset.Unspecified
            ) return@drawWithContent
            val left = minOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x)
            val right = maxOf(topLeft.x, topRight.x, bottomLeft.x, bottomRight.x)
            val top = minOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y)
            val bottom = maxOf(topLeft.y, topRight.y, bottomLeft.y, bottomRight.y)
            if (fadeReadout) {
                val clearance = maxOf(left - size.width, -right, top - size.height, -bottom)
                val alpha = (clearance / px(CompactCameraGapDp).coerceAtLeast(1)).coerceIn(0f, 1f)
                if (alpha >= 1f) drawContent()
                else if (alpha > 0f) {
                    fadePaint.alpha = alpha
                    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), fadePaint)
                    try {
                        drawContent()
                    } finally {
                        drawContext.canvas.restore()
                    }
                }
            } else if (left >= size.width || right <= 0f || top >= size.height || bottom <= 0f) {
                drawContent()
            } else {
                cameraPath.rewind()
                cameraPath.moveTo(topLeft.x, topLeft.y)
                cameraPath.lineTo(topRight.x, topRight.y)
                cameraPath.lineTo(bottomRight.x, bottomRight.y)
                cameraPath.lineTo(bottomLeft.x, bottomLeft.y)
                cameraPath.close()
                clipPath(cameraPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
            }
        }
    }

    @Composable private fun FeatureCompanion(
        feature: IslandFeature,
        charging: Boolean,
        colors: ColorScheme,
        albumFrame: AlbumFrameOptions,
        spinAngle: State<Float>,
        spectrumStart: State<Color>,
        spectrumEnd: State<Color>,
        badgeMotion: Modifier,
        compactFrame: CompactFrame?,
        handoffScale: () -> Float,
    ) {
        val animateReappear = !prefs.getBoolean("reduce", false) && ValueAnimator.areAnimatorsEnabled()
        val reappearTrigger = if (companionReappearTarget == feature) companionReappearRevision else 0
        val reappear = remember(feature) { Animatable(if (reappearTrigger > 0 && animateReappear) 0f else 1f) }
        var badgeTopLeft by remember(feature) { mutableStateOf(Offset.Unspecified) }
        LaunchedEffect(reappearTrigger, animateReappear) {
            if (reappearTrigger > 0 && animateReappear) {
                reappear.snapTo(0f)
                val transitionSpec = IslandMotionPreferences.options.value
                    .configFor(IslandMotionSlot.ActivityTransition)
                    .toSpatialSpec<Float>(baseDurationMs = 240, reduced = false)
                reappear.animateTo(1f, transitionSpec)
                if (companionReappearTarget == feature) companionReappearTarget = null
            } else {
                reappear.snapTo(1f)
            }
        }
        val shape = CircleShape
        val featureLabel = stringResource(feature.labelRes)
        val expandFeatureLabel = stringResource(R.string.expand_feature, featureLabel)
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    if (!reappear.isRunning || badgeTopLeft == Offset.Unspecified) {
                        badgeTopLeft = coordinates.localToScreen(Offset.Zero)
                    }
                }
                .graphicsLayer {
                    val spacing = reappear.value.coerceAtLeast(0f)
                    if ((reappear.isRunning || spacing < 0.999f) && badgeTopLeft != Offset.Unspecified) {
                        val camera = cutout
                        val compactTop = overlayWindowTopPx + regularTopInsetPx
                        val compactHeight = px(compactHeightDp())
                        val holeHeight = ((camera?.bottom ?: compactTop + compactHeight) - compactTop)
                            .coerceIn(1, compactHeight).toFloat()
                        val anchorX = camera?.exactCenterX() ?: (preferredCenterDp(screenWidthPx / density) * density)
                        val anchorY = compactTop + holeHeight / 2f
                        val panelCenterX = badgeTopLeft.x + size.width / 2f
                        val panelCenterY = badgeTopLeft.y + size.height / 2f
                        val squash = 0.16f * sin(PI * spacing.coerceAtMost(1f)).toFloat()
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        translationX = (anchorX - panelCenterX) * (1f - spacing)
                        translationY = (anchorY - panelCenterY) * (1f - spacing)
                        scaleX = 0.10f + 0.90f * spacing + squash
                        scaleY = 0.12f + 0.88f * spacing - squash * 0.45f
                        alpha = smoothStep((spacing - 0.07f) / 0.53f)
                    }
                }
                .then(badgeMotion).clip(shape).background(Color.Black)
                .clickable(enabled = !charging, onClickLabel = expandFeatureLabel) {
                    openFeature(feature, "companion")
                }
                .semantics { contentDescription = featureLabel },
            contentAlignment = Alignment.Center,
        ) {
            val parentScale = LocalCameraLayerScale.current
            CompositionLocalProvider(LocalCameraLayerScale provides { parentScale() * reappear.value }) {
                Box(Modifier.matchParentSize().keepClearOfCamera(layerScale = { handoffScale() * reappear.value })) {
                    if (compactFrame != null) {
                        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                            Compact(compactHeightDp(), colors, spectrumStart, spectrumEnd,
                                albumFrame.copy(scale = 1f), spinAngle, feature, frame = compactFrame)
                        }
                    } else {
                        CompanionContents(feature, colors, albumFrame, spinAngle, spectrumStart, spectrumEnd)
                    }
                }
            }
        }
    }

    @Composable private fun CompanionContents(
        feature: IslandFeature,
        colors: ColorScheme,
        albumFrame: AlbumFrameOptions,
        spinAngle: State<Float>,
        spectrumStart: State<Color>,
        spectrumEnd: State<Color>,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val showReading = maxWidth.value >= companionContentWidth(feature) - 1f
            val icon = companionIconWidth().dp
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = if (showReading) CompactCompanionPaddingDp.dp else 0.dp),
                horizontalArrangement = if (showReading) Arrangement.spacedBy(CompactCompanionContentGapDp.dp, Alignment.CenterHorizontally) else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (feature) {
                    IslandFeature.Live -> LiveIcon(state, icon)
                    IslandFeature.Music -> {
                        Album(Modifier.size(companionAlbumSize().dp), colors, albumFrame.copy(scale = 1f), spinAngle)
                        if (showReading) Spectrum(
                            Modifier.width(companionSpectrumWidth().dp).height(companionAlbumSize().dp),
                            spectrumStart, spectrumEnd,
                        )
                    }
                    IslandFeature.Navigation -> {
                        val nav = state.navigation
                        if (nav.maneuver.directionLabel != null) {
                            NavigationDirectionIcon(nav.maneuver, NavigationAccent, Modifier.size(icon))
                        } else if (nav.routeBadge?.code?.isNotBlank() == true && icon.value >= 16f) {
                            NavigationRouteMark(nav.routeBadge, icon.value)
                        } else {
                            CompactMapPinIcon(nav, Modifier.size(icon))
                        }
                        if (showReading) {
                            val fontOptions by FontStylePreferences.options.collectAsState()
                            val navText = if (nav.demo) nav.compactReading else localizeNavigationText(LocalContext.current, nav.compactReading, compact = true)
                            Text(
                                navText.ifBlank { stringResource(R.string.route) },
                                style = CompactNavPrimaryStyle.copy(fontFamily = IslandActivityFonts.compactNavigation(fontOptions, nav.transportMode)),
                                color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IslandFeature.Call -> state.call?.let { call ->
                        CompactCallIcon(call, icon, reduced = true)
                        if (showReading) CallCompactReading(call, CompactNavPrimaryStyle, reduced = true, secondary = true)
                    }
                    else -> clock(feature)?.let { current ->
                        CompactClockIcon(current, icon, reduced = true)
                        if (showReading) ClockReading(current, CompactClockStyle)
                    }
                }
            }
        }
    }

    @Composable private fun ExpandedStatusHeader() {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(ExpandedStatusHeaderHeightDp.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCompanion()) Spacer(Modifier.weight(1f))
            else SystemStatusRow(context, Modifier.weight(1f))
        }
    }

    private fun controlDemoClock(key: String, control: ClockControl) {
        IslandBus.update { state ->
            val sample = state.preview ?: return@update state
            val now = android.os.SystemClock.elapsedRealtime()
            val clocks = sample.clocks.mapNotNull { clock ->
                when {
                    clock.key != key -> clock
                    control == ClockControl.Stop && clock.finished -> null
                    else -> clock.applyDemoControl(control, now)
                }
            }
            state.copy(preview = sample.copy(clocks = clocks).activeOrNull())
        }
    }

    @Composable private fun Compact(
        height: Float,
        colors: ColorScheme,
        spectrumStart: State<Color>,
        spectrumEnd: State<Color>,
        albumFrame: AlbumFrameOptions,
        sharedSpinAngle: State<Float>,
        feature: IslandFeature?,
        frame: CompactFrame? = null,
        motion: CompactMotion? = null,
    ) {
        val inset = compactEdgePadding(height)
        val content = musicCompactContentSize(height)
        val reduced = prefs.getBoolean("reduce", false)
        val placement = (frame ?: compactFrame()).contentPlacement
        val screenLeft = frame?.let { px(it.left) }
        val detailsLabel = stringResource(R.string.open_details)
        val trackDescription = stringResource(R.string.track_details_description, musicDisplayTitle())
        fun openDetails(): Boolean {
            if (feature != null) openFeature(feature, "accessibility") else expand(true)
            return true
        }
        when (feature) {
                IslandFeature.Live -> CompactEdgeSlots(
                    Modifier.semantics { contentDescription = detailsLabel; onClick(detailsLabel, ::openDetails) },
                    inset, contentPlacement = placement, screenLeft = screenLeft, motion = motion,
                    leading = { LiveIcon(state, minOf(18f, height * 0.65f).dp) },
                ) { LiveReading(state) }
                IslandFeature.Charging -> CompactChargingBanner(state.chargingBanner ?: return, state.batteryLevel, height, inset, reduced, placement)
                IslandFeature.Navigation -> {
                    val nav = state.navigation
                    val localCtx = LocalContext.current
                    val dirLabel = nav.maneuver.directionLabelRes?.let { stringResource(it) }
                    val navSummary = listOfNotNull(
                        dirLabel,
                        nav.routeBadge?.label,
                        if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true),
                        if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline),
                    ).filter { it.isNotBlank() }.distinct().joinToString(" ")
                    val navDescription = stringResource(R.string.track_details_description, navSummary.ifBlank { stringResource(R.string.route) })
                    CompactNavRow(nav, height, inset, placement, screenLeft, motion,
                        modifier = Modifier.semantics { contentDescription = navDescription; onClick(detailsLabel, ::openDetails) })
                }
                IslandFeature.Timer, IslandFeature.Stopwatch -> clock(feature)?.let { current ->
                    val clockLabel = stringResource(current.kind.labelRes)
                    CompactEdgeSlots(
                        Modifier.semantics { contentDescription = clockLabel; onClick(detailsLabel, ::openDetails) },
                        inset,
                        contentPlacement = placement,
                        screenLeft = screenLeft,
                        motion = motion,
                        leading = { CompactClockIcon(current, clockCompactIconSizeDp(height).dp, reduced) },
                    ) { ClockReading(current, CompactClockStyle) }
                }
                IslandFeature.Call -> state.call?.let { call ->
                    val motionReduced = reduced || !ValueAnimator.areAnimatorsEnabled()
                    val callPhaseLabel = stringResource(call.phase.labelRes)
                    CompactEdgeSlots(
                        Modifier.semantics {
                            contentDescription = callPhaseLabel
                            onClick(detailsLabel, ::openDetails)
                        },
                        inset,
                        contentPlacement = placement,
                        screenLeft = screenLeft,
                        motion = motion,
                        leading = { CompactCallIcon(call, callCompactIconSizeDp(height).dp, motionReduced) },
                    ) { CallCompactReading(call, CompactClockStyle, motionReduced) }
                }
                else -> {
                    CompactEdgeSlots(
                        Modifier.semantics { contentDescription = trackDescription; onClick(detailsLabel, ::openDetails) },
                        padding = musicEdgePadding(height),
                        contentPlacement = placement,
                        screenLeft = screenLeft,
                        motion = motion,
                        leading = { Album(Modifier.size(content.dp), colors, albumFrame, sharedSpinAngle) },
                    ) {
                        Spectrum(Modifier.width((content * 1.55f).dp).height(content.dp), spectrumStart, spectrumEnd)
                    }
                }
        }
    }
    @Composable private fun CompactChargingBanner(
        banner: ChargingBanner,
        batteryLevel: Int,
        height: Float,
        inset: Float,
        reduced: Boolean,
        contentPlacement: CompactContentPlacement,
    ) {
        val showPower = banner.showWatts && banner.watts != null
        val description = stringResource(R.string.charging_description, banner.text(batteryLevel, showPower))
        val animate = !reduced && ValueAnimator.areAnimatorsEnabled()
        val motionScheme = MaterialTheme.motionScheme
        val spatial = motionScheme.fastSpatialSpec<IntOffset>()
        val effects = motionScheme.fastEffectsSpec<Float>()
        CompactEdgeSlots(
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            padding = inset,
            contentPlacement = contentPlacement,
            leading = { ChargingIcon(chargingIconSizeDp(height), banner.startedAtNanos, showPower, animate) },
        ) {
            AnimatedContent(
                targetState = showPower,
                contentAlignment = Alignment.CenterEnd,
                transitionSpec = {
                    if (!animate) fadeIn(snap()) togetherWith fadeOut(snap())
                    else (
                        fadeIn(effects) + slideInVertically(spatial) { it / 3 }
                    ).togetherWith(fadeOut(effects) + slideOutVertically(spatial) { -it / 3 })
                },
                label = "chargingReading",
            ) { showWatts ->
                val reading = banner.text(batteryLevel, showWatts)
                val fontOptions by FontStylePreferences.options.collectAsState()
                if (reading.isNotEmpty()) Text(
                    reading,
                    style = chargingTextStyle(height, fontOptions),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
    }

    @Composable
    private fun ChargingIcon(sizeDp: Float, startedAtNanos: Long, showPower: Boolean, animate: Boolean) {
        val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val reveal = remember(startedAtNanos) { Animatable(if (animate) 0.68f else 1f) }
        LaunchedEffect(startedAtNanos, showPower, animate) {
            if (animate) {
                if (showPower) reveal.snapTo(0.82f)
                reveal.animateTo(1f, spatial)
            } else reveal.snapTo(1f)
        }
        Icon(
            Symbols.Bolt, null,
            Modifier.size(sizeDp.dp).graphicsLayer { scaleX = reveal.value; scaleY = reveal.value },
            tint = ChargingBoltColor,
        )
    }

    @Composable private fun CompactNavRow(
        nav: NavigationState,
        height: Float,
        inset: Float,
        contentPlacement: CompactContentPlacement,
        screenLeft: Int?,
        motion: CompactMotion?,
        modifier: Modifier,
    ) {
        CompactEdgeSlots(
            modifier, inset, contentPlacement = contentPlacement, screenLeft = screenLeft, motion = motion,
            contentGapDp = NavigationReadoutGapDp,
            leading = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NavigationIconGapDp.dp),
                ) {
                    val badge = nav.compactRouteBadge(height)
                    if (badge != null) NavigationRouteMark(badge, navLeadSizeDp(nav, height))
                    else CompactMapPinIcon(nav, Modifier.size(navLeadSizeDp(nav, height).dp))
                    if (nav.maneuver.directionLabel != null) {
                        NavigationDirectionIcon(nav.maneuver, NavigationAccent, Modifier.size(navigationDirectionSizeDp(height).dp))
                    }
                }
            },
        ) {
            CompactNavMetrics(nav)
        }
    }

    @Composable private fun CompactEdgeSlots(
        modifier: Modifier,
        padding: Float,
        contentPlacement: CompactContentPlacement = CompactContentPlacement.Separated,
        screenLeft: Int? = null,
        motion: CompactMotion? = null,
        contentGapDp: Float = CompactCameraGapDp,
        leading: @Composable () -> Unit,
        trailing: @Composable () -> Unit,
    ) {
        Layout(
            content = {
                Box(Modifier.clipToBounds().keepClearOfCamera(fadeReadout = true)) { leading() }
                Box(Modifier.clipToBounds().keepClearOfCamera(fadeReadout = true)) { trailing() }
            },
            modifier = modifier.fillMaxSize(),
        ) { children, constraints ->
            val width = motion?.width ?: constraints.maxWidth
            val height = motion?.height ?: constraints.maxHeight
            val progress = motion?.progress?.invoke() ?: 0f
            fun Placeable.PlacementScope.placeContent(element: Placeable, x: Float, target: Rect?) {
                val y = (height - element.height) / 2
                if (target == null || element.width == 0 || element.height == 0 || progress == 0f) {
                    element.place(x.roundToInt(), y)
                    return
                }
                val centerX = lerpFloat(x + element.width / 2f, target.center.x, progress)
                val centerY = lerpFloat(y + element.height / 2f, target.center.y, progress)
                val scale = lerpFloat(1f, min(target.width / element.width, target.height / element.height), progress)
                element.placeWithLayer(
                    (centerX - element.width / 2f).roundToInt(),
                    (centerY - element.height / 2f).roundToInt(),
                ) {
                    scaleX = scale
                    scaleY = scale
                }
            }
            val rowLeft = screenLeft ?: (screenWidthPx / 2f + drawnCenter - drawnWidth.roundToInt() / 2f).roundToInt()
            val camera = compactCutout()
            val cameraGap = px(CompactCameraGapDp)
            val gap = px(contentGapDp)
            fun contentBounds(frameWidth: Int, left: Int): CompactContentBounds {
                val start = px(padding).coerceIn(0, frameWidth / 2)
                val end = frameWidth - start
                return if (camera != null) compactContentBounds(
                    start, end, camera.left - left - cameraGap, camera.right - left + cameraGap,
                ) else CompactContentBounds(start, end, start, end)
            }
            fun groupStart(bounds: CompactContentBounds, placement: CompactContentPlacement, groupWidth: Int): Int =
                if (placement == CompactContentPlacement.Left) bounds.leadingStart
                else bounds.trailingStart + ((bounds.trailingEnd - bounds.trailingStart - groupWidth) / 2).coerceAtLeast(0)

            val bounds = contentBounds(width, rowLeft)
            val paired = motion?.pairedFrame
            val pairedProgress = motion?.pairedProgress?.invoke() ?: 1f
            if (paired != null && pairedProgress < 1f) {
                // Measure the readout once and move its anchors between the two compact arrangements.
                val pairedWidth = px(paired.width)
                val pairedBounds = contentBounds(pairedWidth, px(paired.left))
                val leading = children[0].measure(Constraints(maxWidth = max(width, pairedWidth), maxHeight = height))
                val trailing = children[1].measure(Constraints(maxWidth = max(width, pairedWidth), maxHeight = height))
                val open = compactSlotHorizontalPositions(bounds, leading.width, trailing.width)
                val closed = if (paired.contentPlacement != CompactContentPlacement.Separated &&
                    pairedBounds.leadingEnd <= pairedBounds.trailingStart
                ) {
                    val first = groupStart(pairedBounds, paired.contentPlacement, leading.width + gap + trailing.width)
                    CompactSlotX(first, first + leading.width + gap)
                } else compactSlotHorizontalPositions(pairedBounds, leading.width, trailing.width)
                return@Layout layout(constraints.maxWidth, constraints.maxHeight) {
                    placeContent(leading, lerpFloat(closed.leadingX.toFloat(), open.leadingX.toFloat(), pairedProgress), motion?.anchors?.leading)
                    placeContent(trailing, lerpFloat(closed.trailingX.toFloat(), open.trailingX.toFloat(), pairedProgress), motion?.anchors?.trailing)
                }
            }
            if (contentPlacement != CompactContentPlacement.Separated && bounds.leadingEnd <= bounds.trailingStart) {
                val packLeft = contentPlacement == CompactContentPlacement.Left
                val slotStart = if (packLeft) bounds.leadingStart else bounds.trailingStart
                val slotEnd = if (packLeft) bounds.leadingEnd else bounds.trailingEnd
                val slotWidth = slotEnd - slotStart
                val leadingPlaceable = children[0].measure(Constraints(maxWidth = slotWidth, maxHeight = height))
                val remaining = (slotWidth - leadingPlaceable.width - gap).coerceAtLeast(0)
                val trailingPlaceable = children[1].measure(Constraints(maxWidth = remaining, maxHeight = height))
                val groupWidth = leadingPlaceable.width + gap + trailingPlaceable.width
                val groupStart = groupStart(bounds, contentPlacement, groupWidth)
                return@Layout layout(constraints.maxWidth, constraints.maxHeight) {
                    placeContent(leadingPlaceable, groupStart.toFloat(), motion?.anchors?.leading)
                    placeContent(trailingPlaceable, (groupStart + leadingPlaceable.width + gap).toFloat(), motion?.anchors?.trailing)
                }
            }
            val leadingPlaceable = children[0].measure(Constraints(maxWidth = bounds.leadingEnd - bounds.leadingStart, maxHeight = height))
            val trailingStart = max(bounds.trailingStart, bounds.leadingStart + leadingPlaceable.width + gap)
            val trailingPlaceable = children[1].measure(Constraints(maxWidth = (bounds.trailingEnd - trailingStart).coerceAtLeast(0), maxHeight = height))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val positions = compactSlotHorizontalPositions(bounds, leadingPlaceable.width, trailingPlaceable.width)
                placeContent(leadingPlaceable, positions.leadingX.toFloat(), motion?.anchors?.leading)
                placeContent(trailingPlaceable, positions.trailingX.toFloat(), motion?.anchors?.trailing)
            }
        }
    }

    @Composable private fun CompactNavMetrics(nav: NavigationState) {
        val localCtx = LocalContext.current
        val fontOptions by FontStylePreferences.options.collectAsState()
        val navFont = IslandActivityFonts.compactNavigation(fontOptions, nav.transportMode)
        val primary = (if (nav.demo) nav.compactReading else localizeNavigationText(localCtx, nav.compactReading, compact = true))
            .ifBlank { stringResource(R.string.route) }
        val secondary = if (nav.demo) nav.compactDetail else localizeNavigationText(localCtx, nav.compactDetail, compact = true)
        if (secondary.isNotBlank()) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    primary,
                    style = CompactNavPrimaryStyle.copy(fontFamily = navFont),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    secondary,
                    style = CompactNavSecondaryStyle,
                    color = Color(0xFFB5B5B5),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                primary,
                style = CompactNavSingleStyle.copy(fontFamily = navFont),
                color = Color(0xFFE8E8E8),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    @Composable private fun MapPinGlyph(modifier: Modifier, color: Color = Color.White, cutoutColor: Color = Color.Black) {
        Canvas(modifier) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.38f
            val r = w * 0.34f
            val pin = Path().apply {
                moveTo(cx, h * 0.94f)
                cubicTo(cx - r * 0.45f, h * 0.68f, cx - r, cy + r * 0.45f, cx - r, cy)
                cubicTo(cx - r, cy - r, cx + r, cy - r, cx + r, cy)
                cubicTo(cx + r, cy + r * 0.45f, cx + r * 0.45f, h * 0.68f, cx, h * 0.94f)
                close()
            }
            drawPath(pin, color = color)
            drawCircle(cutoutColor, radius = r * 0.42f, center = Offset(cx, cy))
        }
    }
    @Composable private fun TransportModeGlyph(
        mode: NavigationTransportMode,
        modifier: Modifier,
        ink: Color = Color.White,
        cutout: Color = Color.Black,
    ) {
        Canvas(modifier) {
            val w = size.width
            val h = size.height
            when (mode) {
                NavigationTransportMode.Flight -> {
                    val plane = Path().apply {
                        moveTo(w * 0.40f, h * 0.30f)
                        lineTo(w * 0.40f, h * 0.17f)
                        quadraticTo(w * 0.50f, 0f, w * 0.60f, h * 0.17f)
                        lineTo(w * 0.60f, h * 0.30f)
                        lineTo(w * 0.94f, h * 0.53f)
                        lineTo(w * 0.94f, h * 0.66f)
                        lineTo(w * 0.60f, h * 0.53f)
                        lineTo(w * 0.60f, h * 0.76f)
                        lineTo(w * 0.73f, h * 0.85f)
                        lineTo(w * 0.73f, h * 0.94f)
                        lineTo(w * 0.50f, h * 0.89f)
                        lineTo(w * 0.27f, h * 0.94f)
                        lineTo(w * 0.27f, h * 0.85f)
                        lineTo(w * 0.40f, h * 0.76f)
                        lineTo(w * 0.40f, h * 0.53f)
                        lineTo(w * 0.06f, h * 0.66f)
                        lineTo(w * 0.06f, h * 0.53f)
                        close()
                    }
                    drawPath(plane, ink)
                }
                NavigationTransportMode.Walk -> {
                    drawCircle(ink, radius = w * 0.13f, center = Offset(w * 0.56f, h * 0.16f))
                    val bodyStroke = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val body = Path().apply {
                        moveTo(w * 0.50f, h * 0.32f)
                        lineTo(w * 0.44f, h * 0.58f)
                        lineTo(w * 0.28f, h * 0.90f)
                    }
                    drawPath(body, ink, style = bodyStroke)
                    val backLeg = Path().apply {
                        moveTo(w * 0.44f, h * 0.58f)
                        lineTo(w * 0.64f, h * 0.72f)
                        lineTo(w * 0.72f, h * 0.90f)
                    }
                    drawPath(backLeg, ink, style = bodyStroke)
                    val arms = Path().apply {
                        moveTo(w * 0.24f, h * 0.52f)
                        lineTo(w * 0.48f, h * 0.38f)
                        lineTo(w * 0.74f, h * 0.50f)
                    }
                    drawPath(arms, ink, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                NavigationTransportMode.Train -> {
                    drawRoundRect(ink, Offset(w * 0.16f, h * 0.08f), Size(w * 0.68f, h * 0.68f), CornerRadius(w * 0.18f, w * 0.18f))
                    drawRoundRect(cutout, Offset(w * 0.26f, h * 0.20f), Size(w * 0.48f, h * 0.24f), CornerRadius(w * 0.08f, w * 0.08f))
                    drawCircle(cutout, radius = w * 0.06f, center = Offset(w * 0.34f, h * 0.60f))
                    drawCircle(cutout, radius = w * 0.06f, center = Offset(w * 0.66f, h * 0.60f))
                    drawLine(ink, Offset(w * 0.34f, h * 0.80f), Offset(w * 0.22f, h * 0.94f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                    drawLine(ink, Offset(w * 0.66f, h * 0.80f), Offset(w * 0.78f, h * 0.94f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
                }
                NavigationTransportMode.Bus -> {
                    // Clean front-view bus pictogram (wide boxy silhouette, large windshield, twin headlights, wheels)
                    drawRoundRect(ink, Offset(w * 0.14f, h * 0.10f), Size(w * 0.72f, h * 0.68f), CornerRadius(w * 0.16f, w * 0.16f))
                    // Destination sign strip
                    drawRoundRect(cutout, Offset(w * 0.30f, h * 0.16f), Size(w * 0.40f, h * 0.06f), CornerRadius(w * 0.03f, w * 0.03f))
                    // Wide windshield
                    drawRoundRect(cutout, Offset(w * 0.22f, h * 0.27f), Size(w * 0.56f, h * 0.25f), CornerRadius(w * 0.07f, w * 0.07f))
                    // Twin headlights
                    drawCircle(cutout, radius = w * 0.06f, center = Offset(w * 0.30f, h * 0.64f))
                    drawCircle(cutout, radius = w * 0.06f, center = Offset(w * 0.70f, h * 0.64f))
                    // Wheels
                    drawRoundRect(ink, Offset(w * 0.20f, h * 0.74f), Size(w * 0.15f, h * 0.16f), CornerRadius(w * 0.05f, w * 0.05f))
                    drawRoundRect(ink, Offset(w * 0.65f, h * 0.74f), Size(w * 0.15f, h * 0.16f), CornerRadius(w * 0.05f, w * 0.05f))
                }
                NavigationTransportMode.Shinkansen -> {
                    // Sleek aerodynamic bullet-train profile (Shinkansen)
                    val nose = Path().apply {
                        moveTo(w * 0.06f, h * 0.28f)
                        lineTo(w * 0.48f, h * 0.28f)
                        cubicTo(w * 0.72f, h * 0.28f, w * 0.94f, h * 0.50f, w * 0.96f, h * 0.66f)
                        quadraticTo(w * 0.96f, h * 0.76f, w * 0.84f, h * 0.76f)
                        lineTo(w * 0.06f, h * 0.76f)
                        close()
                    }
                    drawPath(nose, ink)
                    // Slanted cockpit window
                    val cockpit = Path().apply {
                        moveTo(w * 0.48f, h * 0.36f)
                        lineTo(w * 0.66f, h * 0.36f)
                        lineTo(w * 0.80f, h * 0.52f)
                        lineTo(w * 0.56f, h * 0.52f)
                        close()
                    }
                    drawPath(cockpit, cutout)
                    // Passenger windows
                    drawRoundRect(cutout, Offset(w * 0.14f, h * 0.38f), Size(w * 0.14f, h * 0.14f), CornerRadius(w * 0.04f, w * 0.04f))
                    drawRoundRect(cutout, Offset(w * 0.32f, h * 0.38f), Size(w * 0.14f, h * 0.14f), CornerRadius(w * 0.04f, w * 0.04f))
                    // Sleek speed stripe
                    drawLine(cutout, Offset(w * 0.08f, h * 0.64f), Offset(w * 0.86f, h * 0.64f), strokeWidth = h * 0.06f, cap = StrokeCap.Round)
                    // Track rail line
                    drawLine(ink.copy(alpha = 0.75f), Offset(w * 0.10f, h * 0.86f), Offset(w * 0.90f, h * 0.86f), strokeWidth = h * 0.08f, cap = StrokeCap.Round)
                }
                NavigationTransportMode.Car -> {
                    // Clean front-view sedan car silhouette
                    val cabin = Path().apply {
                        moveTo(w * 0.22f, h * 0.48f)
                        lineTo(w * 0.30f, h * 0.22f)
                        quadraticTo(w * 0.33f, h * 0.16f, w * 0.40f, h * 0.16f)
                        lineTo(w * 0.60f, h * 0.16f)
                        quadraticTo(w * 0.67f, h * 0.16f, w * 0.70f, h * 0.22f)
                        lineTo(w * 0.78f, h * 0.48f)
                        close()
                    }
                    drawPath(cabin, ink)
                    // Windshield cutout
                    val glass = Path().apply {
                        moveTo(w * 0.29f, h * 0.44f)
                        lineTo(w * 0.34f, h * 0.25f)
                        lineTo(w * 0.66f, h * 0.25f)
                        lineTo(w * 0.71f, h * 0.44f)
                        close()
                    }
                    drawPath(glass, cutout)
                    // Main car body
                    drawRoundRect(ink, Offset(w * 0.10f, h * 0.44f), Size(w * 0.80f, h * 0.32f), CornerRadius(w * 0.12f, w * 0.12f))
                    // Headlights
                    drawCircle(cutout, radius = w * 0.065f, center = Offset(w * 0.26f, h * 0.60f))
                    drawCircle(cutout, radius = w * 0.065f, center = Offset(w * 0.74f, h * 0.60f))
                    // Wheels
                    drawRoundRect(ink, Offset(w * 0.16f, h * 0.72f), Size(w * 0.16f, h * 0.14f), CornerRadius(w * 0.05f, w * 0.05f))
                    drawRoundRect(ink, Offset(w * 0.68f, h * 0.72f), Size(w * 0.16f, h * 0.14f), CornerRadius(w * 0.05f, w * 0.05f))
                }
            }
        }
    }
    @Composable private fun CompactMapPinIcon(nav: NavigationState, modifier: Modifier) {
        TransportModeGlyph(
            mode = nav.transportMode,
            modifier = modifier,
            ink = navigationModeAccent(nav),
            cutout = Color.Black,
        )
    }
    @Composable private fun ExpandedNavigation(
        nav: NavigationState,
        colors: ColorScheme,
        reduced: Boolean,
        stacked: Boolean,
        anchors: IslandDetailAnchors? = null,
    ) {
        val smoothCurve = remember { CubicBezierEasing(0.2f, 0f, 0f, 1f) }
        val waveAmp by animateFloatAsState(
            if (reduced) 0f else 0.72f,
            if (reduced) snap() else tween(260, easing = smoothCurve),
            label = "navWaveAmp",
        )

        val latestNav by rememberUpdatedState(nav)
        var liveProgress by remember(nav.demo, nav.demoVariant) {
            mutableFloatStateOf(NavigationProgressTracker.liveProgress(nav))
        }
        LaunchedEffect(nav.demo, nav.demoVariant, nav.progress, nav.hasExplicitProgress, nav.updatedAtMs, expanded) {
            liveProgress = NavigationProgressTracker.liveProgress(latestNav)
            if (!expanded || latestNav.hasExplicitProgress) return@LaunchedEffect
            while (isActive) {
                delay(if (latestNav.demo) 500L else 5000L)
                liveProgress = NavigationProgressTracker.liveProgress(latestNav)
            }
        }
        val smoothProgress by animateFloatAsState(
            liveProgress.coerceIn(0f, 1f),
            if (reduced) snap()
            else if (nav.hasExplicitProgress && nav.demo) tween(220, easing = LinearEasing)
            else tween(if (nav.demo) 950 else 900, easing = FastOutSlowInEasing),
            label = "navSmoothProgress",
        )

        BentoExpandedNavigationContent(
            nav = nav,
            smoothProgress = smoothProgress,
            waveAmp = waveAmp,
            reduced = reduced,
            topInsetDp = expandedReadoutInset(NavigationReadoutInsetDp, stacked),
            anchors = anchors,
            backgroundBrush = islandGradient(Color(0xFF171717)),
            statusHeader = { ExpandedStatusHeader() },
            directionIcon = { maneuver, tint, mod -> NavigationDirectionIcon(maneuver, tint, mod) },
            modeGlyph = { mode, mod, ink, cutout -> TransportModeGlyph(mode, mod, ink, cutout) },
            overflowText = { text, style, color -> OverflowText(text, style, color, reduced) },
            onOpenMaps = {
                collapse("openMap")
                if (!NavigationIntentHolder.open(context, nav.packageName)) {
                    IslandBus.update { it.copy(message = IslandLanguage.text(context, R.string.open_maps_failed)) }
                }
            },
            onStop = {
                if (nav.demo) {
                    IslandBus.update {
                        it.copy(
                            preview = it.preview?.copy(
                                navigation = null,
                                navigationSimulation = null,
                            )?.activeOrNull(),
                        )
                    }
                    collapse("exitNavDemo")
                } else {
                    collapse("exitNav")
                    NavigationIntentHolder.exit(context, nav.packageName)
                }
            },
        )
    }

    @Composable
    private fun musicDisplayTitle(): String {
        val initial = state.trackTitleForDisplay
        if (state.sourcePackage != MusicListener.AppleMusicPackage || state.local || state.preview?.music != null ||
            LyricsRepository.hasJapaneseTitle(initial)
        ) return initial
        val trackLyrics by LyricsRepository.current.collectAsState()
        val currentKey = state.lyricsRequest()?.identity()
        return trackLyrics.localizedTitle.takeIf { trackLyrics.trackKey == currentKey && it.isNotBlank() } ?: initial
    }

    @Composable
    private fun syncedLyricLine(lyrics: SyncedLyrics?, clock: LyricClock?, mode: LyricSyncMode): LyricFrame? {
        val word = mode == LyricSyncMode.Word
        var line by remember(lyrics, clock, word) {
            mutableStateOf(lyrics?.frameAt(clock?.positionAt(android.os.SystemClock.elapsedRealtime()) ?: -1L, word))
        }
        LaunchedEffect(lyrics, clock, word) {
            if (lyrics == null || clock == null) return@LaunchedEffect
            while (true) {
                val now = android.os.SystemClock.elapsedRealtime()
                val position = clock.positionAt(now)
                line = lyrics.frameAt(position, word)
                val next = lyrics.nextCueAfter(position, word) ?: break
                val waitMs = clock.waitUntil(next, now) ?: break
                // Scheduling uses the absolute playback timestamp. A delayed UI frame
                // jumps straight to the current word rather than replaying old boundaries.
                delay(waitMs)
            }
        }
        return line
    }

    @Composable private fun Expanded(
        roomy: Boolean,
        colors: ColorScheme,
        stacked: Boolean,
        spectrumStart: State<Color>,
        spectrumEnd: State<Color>,
        albumFrame: AlbumFrameOptions,
        sharedSpinAngle: State<Float>,
        anchors: IslandDetailAnchors? = null,
    ) {
        val positionDescription = stringResource(R.string.playback_position)
        val horizontalPadding = 16.dp
        val topInset = expandedReadoutInset(MusicReadoutInsetDp, stacked)
        val reduced = prefs.getBoolean("reduce", false)
        val albumSize = (40f * albumFrame.scale).coerceIn(32f, 54f)
        val lyricsEnabled by LyricsPreferences.enabled.collectAsState()
        val lyricsMode by LyricsPreferences.mode.collectAsState()
        val reserveLyricsSpace = lyricsEnabled && state.preview?.music == null && !state.local
        val displayTitle = musicDisplayTitle().ifBlank { stringResource(R.string.no_track_playing) }
        val trackLyrics by LyricsRepository.current.collectAsState()
        val synced = if (reserveLyricsSpace && trackLyrics.trackKey == state.lyricsRequest()?.identity()) {
            trackLyrics.forMode(lyricsMode)
        } else null
        val activeLyric = syncedLyricLine(synced, state.lyricClock, lyricsMode)
        val displaySubtitle = when {
            state.preview?.music != null -> state.artist
            activeLyric != null -> activeLyric.text
            else -> state.composer.ifBlank { state.artist }.ifBlank { stringResource(R.string.choose_music_file_prompt) }
        }
        val fontOptions by FontStylePreferences.options.collectAsState()
        @Composable
        fun Output() {
                val outputLabel = stringResource(R.string.music_accessory_settings)
                val configuredPanels by IslandPanelPreferences.musicPanels.collectAsState()
                val spectrumBackground by animateColorAsState(
                    if (showOutputSwitcher) colors.primaryContainer.copy(alpha = 0.62f) else Color.Transparent,
                    if (reduced) snap() else tween(200), label = "spectrumOutputBackground",
                )
                Box(
                    Modifier.size(width = 52.dp, height = 48.dp)
                        .then(anchors?.trailingModifier ?: Modifier)
                        .clip(RoundedCornerShape(16.dp))
                        .background(spectrumBackground)
                        .then(if (configuredPanels.isEmpty()) Modifier
                            else Modifier.clickable(role = Role.Button, onClickLabel = outputLabel, onClick = ::toggleOutputSwitcher)),
                    contentAlignment = Alignment.Center,
                ) {
                    Spectrum(Modifier.size(width = 48.dp, height = 40.dp), spectrumStart, spectrumEnd)
                }
        }
        val lyricLineLimit = 3
        val lyricsStyle = MaterialTheme.typography.bodySmall
        val titleStyle = MaterialTheme.typography.titleMedium
        val titleLift = with(LocalDensity.current) { (titleStyle.fontSize * 0.5f).toDp() }
        val lyricLineHeight = with(LocalDensity.current) { lyricsStyle.lineHeight.toDp() }
        val lyricLift = with(LocalDensity.current) { (lyricsStyle.fontSize * 0.5f).toDp() }
        val seekBarHeight = 36.dp
        val additionalLyricHeight = lyricLineHeight * (lyricLineLimit - 1)
        // The track sits at mid-height, so its upper touch area can share the reserved
        // space. Keep the painted track clear of the third line at large font scales.
        val lyricSeekGap = maxOf(
            8.dp + additionalLyricHeight - lyricLineHeight * 1.5f,
            additionalLyricHeight - seekBarHeight / 2f + 4.dp,
        )
        Box(Modifier.fillMaxWidth()) {
        ExpandedStatusHeader()
        Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = topInset.dp, bottom = 8.dp)) {
            var seeking by remember { mutableStateOf(false) }
            var seekValue by remember { mutableFloatStateOf(0f) }
            val currentPos = playbackPosition
            val fraction = if (state.duration > 0) (currentPos.toFloat() / state.duration).coerceIn(0f, 1f) else 0f
            val displayedPosition = if (seeking) (state.duration * seekValue).toLong() else currentPos
            @Composable
            fun Seek(modifier: Modifier) {
            Slider(value = if (seeking) seekValue else fraction, onValueChange = { seeking = true; seekValue = it }, onValueChangeFinished = {
                seekTo((state.duration * seekValue).toLong())
                seeking = false
            }, enabled = state.canSeek && state.duration > 0, modifier = modifier.height(seekBarHeight).semantics { contentDescription = positionDescription })
            }
            val playSmoothCurve = remember { CubicBezierEasing(0.2f, 0f, 0f, 1f) }
            val radius by animateDpAsState(if (state.playing) 10.dp else 28.dp, if (reduced) snap() else tween(240, easing = playSmoothCurve), label = "playShape")
            val unfilled = IconButtonDefaults.iconButtonColors(
                containerColor = Color.Transparent, contentColor = colors.onSurface,
                disabledContainerColor = Color.Transparent,
                disabledContentColor = colors.onSurface.copy(alpha = .38f),
            )
            @Composable
            fun Transport(forward: Boolean, skip: Boolean) {
                val compact = albumFrame.coverBackground
                val button = Modifier.size(if (compact) 40.dp else 48.dp)
                if (skip) {
                    FilledTonalIconButton(
                        onClick = { action(if (forward) IslandService.NEXT else IslandService.PREVIOUS) },
                        enabled = if (forward) state.canSkipNext else state.canSkipPrevious,
                        modifier = button,
                        colors = if (albumFrame.skipFill) IconButtonDefaults.filledTonalIconButtonColors() else unfilled,
                    ) {
                        Icon(if (forward) Symbols.SkipNext else Symbols.SkipPrevious,
                            stringResource(if (forward) R.string.next_track else R.string.previous_track),
                            Modifier.size(if (compact) 24.dp else 26.dp))
                    }
                } else {
                    IconButton(
                        onClick = { action(if (forward) IslandService.FORWARD_TEN else IslandService.BACK_TEN) },
                        enabled = state.canSeek, modifier = button,
                    ) {
                        Icon(if (forward) Symbols.Forward10 else Symbols.Replay10,
                            stringResource(if (forward) R.string.forward_ten else R.string.back_ten),
                            Modifier.size(if (compact) 22.dp else 26.dp), tint = colors.onSecondaryContainer)
                    }
                }
            }
            if (albumFrame.coverBackground) {
                val bodyHeight = (musicPanelHeightDp() - MusicReadoutInsetDp - 8f).dp
                val titleFont = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = IslandActivityFonts.musicTitle(fontOptions), fontWeight = FontWeight.Bold)
                val subtitleFont = MaterialTheme.typography.bodySmall
                val artist = state.artist.ifBlank { state.composer }
                val hasLyrics = !synced?.lines.isNullOrEmpty()
                val subtitle = buildAnnotatedString {
                    append(activeLyric?.text.orEmpty())
                    activeLyric?.activeWords?.forEach { word ->
                        addStyle(SpanStyle(color = colors.primary), word.startChar, word.endChar)
                    }
                }
                Box(Modifier.fillMaxWidth().height(bodyHeight - 48.dp)) {
                    Box(Modifier.align(Alignment.TopEnd).offset(y = if (bodyHeight < 145.dp) (-26).dp else (-6).dp)) { Output() }
                    Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BoxWithConstraints(Modifier.weight(1f).then(anchors?.leadingModifier ?: Modifier)
                            .clickable(enabled = state.preview?.music == null,
                                onClickLabel = stringResource(R.string.open_source_app), onClick = ::openSource)) {
                            val measure = androidx.compose.ui.text.rememberTextMeasurer()
                            val inline = remember(displayTitle, artist, titleFont, subtitleFont, constraints.maxWidth) {
                                measure.measure(displayTitle, titleFont, maxLines = 1, softWrap = false).size.width +
                                    measure.measure(artist, subtitleFont, maxLines = 1, softWrap = false).size.width +
                                    px(8f) <= constraints.maxWidth
                            }
                            Column {
                                if (hasLyrics && subtitle.isNotBlank()) {
                                    val maxLyricLines = if (bodyHeight >= 145.dp) 2 else 1
                                    Text(
                                        subtitle,
                                        modifier = Modifier.padding(bottom = 3.dp),
                                        style = subtitleFont,
                                        color = Color.White,
                                        maxLines = maxLyricLines,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (inline) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(displayTitle, Modifier.alignByBaseline(), style = titleFont, color = Color.White, maxLines = 1)
                                        Text(artist, Modifier.alignByBaseline(), style = subtitleFont, color = Color(0xFFE4E4E4), maxLines = 1)
                                    }
                                } else {
                                    Column {
                                        OverflowText(displayTitle, titleFont, Color.White, reduced)
                                        Text(artist, style = subtitleFont, color = Color(0xFFE4E4E4),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        FilledIconButton(onClick = { action(IslandService.TOGGLE) },
                            modifier = Modifier.width(if (roomy) 58.dp else 48.dp).height(48.dp),
                            shape = RoundedCornerShape(radius)) {
                            Icon(if (state.playing) Symbols.PauseFilled else Symbols.PlayArrow,
                                stringResource(if (state.playing) R.string.pause else R.string.play), Modifier.size(30.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Transport(false, false)
                    Transport(false, true)
                    // Match the visible margin around the unfilled ten-second icons.
                    // Leave the full slider touch target intact between the two gaps.
                    val gap = if (roomy) 10.dp else 6.dp
                    Spacer(Modifier.width(gap))
                    Seek(Modifier.weight(1f).semantics { stateDescription = time(displayedPosition) + " / " + time(state.duration) })
                    Spacer(Modifier.width(gap))
                    Transport(true, true)
                    Transport(true, false)
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.weight(1f).clickable(enabled = state.preview?.music == null, onClickLabel = stringResource(R.string.open_source_app), onClick = ::openSource), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Album(Modifier.size(albumSize.dp).then(anchors?.leadingModifier ?: Modifier), colors, albumFrame, sharedSpinAngle)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OverflowText(
                            displayTitle,
                            titleStyle.copy(
                                fontFamily = IslandActivityFonts.musicTitle(fontOptions),
                                fontWeight = FontWeight.SemiBold,
                            ),
                            colors.onSurface,
                            reduced,
                            modifier = Modifier.offset(y = -titleLift),
                        )
                        Box(Modifier.fillMaxWidth()) {
                            if (reserveLyricsSpace) {
                                // The header is measured like the old one-line subtitle.
                                Text(text = "", style = lyricsStyle, maxLines = 1)
                            }
                            val subtitleSlot = if (reserveLyricsSpace) Modifier.matchParentSize()
                                .wrapContentHeight(Alignment.Top, unbounded = true) else Modifier
                            // Both variants start on the same raised subtitle line.
                            Box(subtitleSlot.offset(y = -lyricLift)) {
                                if (activeLyric != null) {
                                    Text(
                                        buildAnnotatedString {
                                            append(displaySubtitle)
                                            activeLyric.activeWords.forEach { word ->
                                                addStyle(SpanStyle(color = colors.primary), word.startChar, word.endChar)
                                            }
                                        },
                                        style = lyricsStyle,
                                        color = colors.onSurface,
                                        maxLines = lyricLineLimit,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    OverflowText(
                                        displaySubtitle,
                                        lyricsStyle,
                                        colors.onSurfaceVariant,
                                        reduced,
                                    )
                                }
                            }
                        }
                    }
                    }
                    Output()
                }
                Spacer(Modifier.height(if (reserveLyricsSpace) lyricSeekGap else 6.dp))
                Seek(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(time(displayedPosition), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    Text(if (state.duration > 0) "−${time((state.duration - displayedPosition).coerceAtLeast(0))}" else "", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (roomy) 8.dp else 1.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    Transport(false, false)
                    Transport(false, true)
                    FilledIconButton(onClick = { action(IslandService.TOGGLE) }, modifier = Modifier.width(if (roomy) 72.dp else 48.dp).height(56.dp), shape = RoundedCornerShape(radius)) { Icon(if (state.playing) Symbols.PauseFilled else Symbols.PlayArrow, if (state.playing) stringResource(R.string.pause) else stringResource(R.string.play), Modifier.size(32.dp)) }
                    Transport(true, true)
                    Transport(true, false)
                }
            }
            AnimatedVisibility(
                visible = showOutputSwitcher,
                enter = if (reduced) fadeIn(snap()) else fadeIn(tween(220, easing = playSmoothCurve)) +
                    expandVertically(tween(260, easing = playSmoothCurve), expandFrom = Alignment.Top),
                exit = if (reduced) fadeOut(snap()) else fadeOut(tween(160, easing = playSmoothCurve)) +
                    shrinkVertically(tween(220, easing = playSmoothCurve), shrinkTowards = Alignment.Top),
            ) {
                MusicAccessoriesPanel(colors, reduced)
            }
        }
        }
    }

    @Composable
    private fun MusicAccessoriesPanel(colors: ColorScheme, reduced: Boolean) {
        val configured by IslandPanelPreferences.musicPanels.collectAsState()
        val published by MusicListener.playQueue.collectAsState()
        val queue = visibleMediaQueue(published)
        val panels = visibleMusicAccessories(configured, queue != null)
        val base = prefs.getFloat("expanded_height", DefaultIslandExpandedHeightDp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = musicAccessoryViewport(base).dp)
                .verticalScroll(rememberScrollState()).padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val showOutput = MusicAccessory.Output in panels
            val showQueue = MusicAccessory.Queue in panels
            val split = showOutput && showQueue && canSplitMusicAccessoryPanel(
                expandedWidthDp() - 32f, queue?.tracks?.size ?: 0,
            )
            LaunchedEffect(configured, panels, split) {
                if (expanded && showOutputSwitcher) {
                    if (configured.isEmpty()) showOutputSwitcher = false
                    animateSize(targetWidth(), targetHeight(), drawnWidth, drawnHeight, opening = showOutputSwitcher)
                }
            }
            if (split && queue != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutputSwitcherPanel(colors, reduced, Modifier.weight(1f), dense = true)
                    PlaybackQueuePanel(queue, colors, Modifier.weight(1f))
                }
            } else {
                if (showOutput) OutputSwitcherPanel(colors, reduced, Modifier.fillMaxWidth(), dense = false)
                if (showQueue && queue != null) PlaybackQueuePanel(queue, colors, Modifier.fillMaxWidth())
            }
            if (panels.isEmpty() && configured.isNotEmpty()) {
                Text(stringResource(R.string.music_accessories_unavailable),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun PlaybackQueuePanel(queue: MediaQueueSnapshot, colors: ColorScheme, modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Symbols.LibraryMusic, null, Modifier.size(16.dp), tint = colors.primary)
                Text(stringResource(R.string.playback_queue), style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val first = queue.tracks.indexOfFirst { it.id == queue.activeId }.coerceAtLeast(0)
            val scroll = remember(queue.token) { androidx.compose.foundation.lazy.LazyListState(first) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 172.dp), state = scroll,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(queue.tracks, key = { it.id }) { track ->
                    val active = track.id == queue.activeId
                    val fill = if (active) colors.primaryContainer else colors.surfaceContainerHigh
                    val ink = if (active) colors.onPrimaryContainer else colors.onSurface
                    val selectable = queue.selectable && !active
                    val click = if (selectable) Modifier.clickable(role = Role.Button) {
                        MusicListener.selectQueueTrack(queue, track.id)
                    } else Modifier
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                            .background(fill).then(click).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (active) {
                            Icon(Symbols.GraphicEq, stringResource(R.string.playing), Modifier.size(14.dp), tint = ink)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = ink, style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (track.subtitle.isNotBlank()) {
                                Text(track.subtitle, color = ink.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun OutputSwitcherPanel(colors: ColorScheme, reduced: Boolean, modifier: Modifier, dense: Boolean) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Symbols.Bluetooth, null, Modifier.size(16.dp), tint = colors.primary)
                Text(stringResource(R.string.volume_output), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val routes = activeOutputDevices()
            if (routes.isEmpty()) {
                Surface(
                    onClick = ::openSystemOutputSwitcher,
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Symbols.Bluetooth, null, Modifier.size(20.dp), tint = colors.primary)
                        Text(if (loadingOutputs) stringResource(R.string.loading_audio_devices) else stringResource(R.string.open_system_audio_output),
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 172.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    routes.forEach { device ->
                        val corner by animateDpAsState(if (device.selected) 16.dp else 26.dp, if (reduced) snap() else tween(220, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)), label = "deviceShape")
                        val container by animateColorAsState(
                            when {
                                device.selected -> colors.primaryContainer
                                device.connected -> colors.surfaceContainerHigh
                                else -> colors.surfaceContainer
                            },
                            if (reduced) snap() else tween(260),
                            label = "deviceBg",
                        )
                        val content by animateColorAsState(
                            when {
                                device.selected -> colors.onPrimaryContainer
                                device.connected -> colors.onSurface
                                else -> colors.onSurfaceVariant
                            },
                            if (reduced) snap() else tween(260),
                            label = "deviceFg",
                        )
                        val icon = when (device.type) {
                            2 -> Symbols.Smartphone
                            3, 4, 22, 26 -> Symbols.Headphones
                            else -> Symbols.Bluetooth
                        }
                        val statusText = when {
                            device.selected -> stringResource(R.string.playing)
                            device.connected -> stringResource(R.string.audio_output_connected)
                            else -> stringResource(R.string.audio_output_paired)
                        }
                        Surface(
                            onClick = { selectOutputDevice(device) },
                            shape = RoundedCornerShape(corner),
                            color = container,
                            contentColor = content,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .padding(horizontal = if (dense) 8.dp else 14.dp, vertical = if (dense) 6.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (dense) 6.dp else 12.dp)) {
                                Box(
                                    Modifier.size(if (dense) 26.dp else 34.dp)
                                        .clip(RoundedCornerShape(if (device.selected) 10.dp else 17.dp))
                                        .background(if (device.selected) colors.primary.copy(alpha = 0.18f) else colors.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(icon, null, Modifier.size(18.dp), tint = if (device.selected) colors.primary else content)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        device.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (device.selected) FontWeight.SemiBold else FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (device.selected) colors.primary else colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!dense) Icon(
                                    if (device.selected) Symbols.CheckCircle else Symbols.ChevronRight,
                                    if (device.selected) stringResource(R.string.selected) else stringResource(R.string.switch_output),
                                    Modifier.size(if (device.selected) 20.dp else 18.dp),
                                    tint = if (device.selected) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    @Composable private fun Album(modifier: Modifier, colors: ColorScheme, albumFrame: AlbumFrameOptions, sharedSpinAngle: State<Float>) {
        val reduced = prefs.getBoolean("reduce", false)
        AlbumArtworkFrame(
            artwork = state.artwork,
            options = albumFrame,
            playing = state.playing,
            reduced = reduced,
            modifier = modifier,
            morphProvider = { morph },
            containerColor = colors.surfaceContainerHighest,
            placeholderTint = colors.onSurfaceVariant,
            sharedSpinAngle = sharedSpinAngle,
        )
    }
    @Composable private fun Spectrum(modifier: Modifier, startColor: State<Color>, endColor: State<Color>) {
        val liveLevels by IslandBus.levels.collectAsState()
        val effectiveLevels = if (state.preview?.music != null) previewAudioLevels else liveLevels
        val animator = spectrumMotionState(effectiveLevels, state.playing, prefs.getBoolean("reduce", false))
        val description = stringResource(R.string.audio_spectrum_description)
        Box(modifier.semantics { contentDescription = description }.drawWithCache {
            val step = size.width / 10f
            val barWidth = step * 0.58f
            val corner = CornerRadius(step / 2)
            val minHeight = max(1f, size.height * 0.028f)
            var cachedStart = Color.Unspecified
            var cachedEnd = Color.Unspecified
            var cachedBrush: Brush? = null
            onDrawBehind {
                @Suppress("UNUSED_VARIABLE") val frame = animator.tick
                val s = startColor.value
                val e = endColor.value
                val brush = if (cachedBrush != null && s == cachedStart && e == cachedEnd) cachedBrush!!
                else Brush.horizontalGradient(listOf(s, e), endX = size.width).also {
                    cachedStart = s; cachedEnd = e; cachedBrush = it
                }
                val levels = animator.values
                for (i in 0..8) {
                    val height = max(minHeight, levels[i].coerceIn(0f, 1f) * size.height)
                    drawRoundRect(brush, Offset((i + 1f) * step - step * 0.29f, (size.height - height) / 2), Size(barWidth, height), corner)
                }
            }
        })
    }
    private fun time(ms: Long) = "${ms / 60000}:${((ms / 1000) % 60).toString().padStart(2, '0')}"
}
