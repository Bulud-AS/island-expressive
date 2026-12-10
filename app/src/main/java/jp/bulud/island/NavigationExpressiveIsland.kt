@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2

private val FlightGoldAccent = Color(0xFFF0C649)
private val FlightMintInk = Color(0xFF0A2416)
private val ShinkansenBlueAccent = Color(0xFF56A8FF)
private val ShinkansenPillBg = Color(0xFF24282E)
private val BusAmberAccent = Color(0xFFFFA94D)
private val WalkSkyAccent = Color(0xFF9ACBFF)
private val CarBlueAccent = Color(0xFF6BB5FF)
private val CarManeuverAmber = Color(0xFFFFCA58)
private val CarManeuverBg = Color(0xFF2D2514)
private val DefaultNavAccent = Color(0xFF8FC5FF)

internal fun navigationModeAccent(nav: NavigationState): Color = when (nav.transportMode) {
    NavigationTransportMode.Flight -> FlightGoldAccent
    NavigationTransportMode.Shinkansen -> liftForDarkSurface(nav.routeBadge?.lineColor, ShinkansenBlueAccent)
    NavigationTransportMode.Train -> liftForDarkSurface(nav.routeBadge?.lineColor, DefaultNavAccent)
    NavigationTransportMode.Bus -> liftForDarkSurface(nav.routeBadge?.lineColor, BusAmberAccent)
    NavigationTransportMode.Walk -> WalkSkyAccent
    NavigationTransportMode.Car -> CarBlueAccent
}

private fun liftForDarkSurface(rawColor: Long?, fallback: Color): Color {
    if (rawColor == null || rawColor == 0L) return fallback
    val base = Color(rawColor)
    return if (base.luminance() < 0.28f) lerp(base, Color.White, 0.38f) else base
}

internal fun trainStationNodeCount(initialStops: Int?, remainingStops: Int?): Int {
    val total = initialStops ?: remainingStops?.plus(1) ?: 4
    return total.coerceIn(3, 7)
}

internal fun flightEndpointTokens(nav: NavigationState): Pair<String, String> {
    if (nav.originCode.isNotBlank() && nav.destinationCode.isNotBlank()) {
        return nav.originCode to nav.destinationCode
    }
    val dep = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arr = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    if (dep.isNotBlank() && arr.isNotBlank()) {
        return dep to arr
    }
    return "" to ""
}

@Composable
internal fun ExpressiveExpandedNavigationContent(
    nav: NavigationState,
    smoothProgress: Float,
    waveAmp: Float,
    reduced: Boolean,
    topInsetDp: Float,
    anchors: IslandDetailAnchors?,
    backgroundBrush: Brush,
    statusHeader: @Composable () -> Unit,
    directionIcon: @Composable (NavigationManeuver, Color, Modifier) -> Unit,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    drivingDistances: @Composable (DrivingDistances) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
    onStop: () -> Unit,
) {
    val layoutStyle by NavigationStylePreferences.style.collectAsState()
    if (layoutStyle == NavigationLayoutStyle.ExpressiveBento || nav.transportMode == NavigationTransportMode.Flight) {
        BentoExpandedNavigationContent(
            nav = nav,
            smoothProgress = smoothProgress,
            waveAmp = waveAmp,
            reduced = reduced,
            topInsetDp = topInsetDp,
            anchors = anchors,
            backgroundBrush = backgroundBrush,
            statusHeader = statusHeader,
            directionIcon = directionIcon,
            modeGlyph = modeGlyph,
            overflowText = overflowText,
            onOpenMaps = onOpenMaps,
            onStop = onStop,
        )
        return
    }
    val accent = navigationModeAccent(nav)

    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(backgroundBrush)) {
        statusHeader()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(top = topInsetDp.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            when (nav.transportMode) {
                NavigationTransportMode.Flight -> FlightNavigationSection(
                    nav = nav,
                    accent = accent,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Shinkansen -> ShinkansenNavigationSection(
                    nav = nav,
                    accent = accent,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Train, NavigationTransportMode.Bus -> TrainNavigationSection(
                    nav = nav,
                    accent = accent,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Walk -> WalkNavigationSection(
                    nav = nav,
                    accent = accent,
                    smoothProgress = smoothProgress,
                    waveAmp = waveAmp,
                    anchors = anchors,
                    directionIcon = directionIcon,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Car -> CarNavigationSection(
                    nav = nav,
                    accent = accent,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    directionIcon = directionIcon,
                    modeGlyph = modeGlyph,
                    drivingDistances = drivingDistances,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
            }

            Button(
                onClick = onStop,
                shapes = ButtonDefaults.shapes(
                    shape = RoundedCornerShape(21.dp),
                    pressedShape = RoundedCornerShape(12.dp),
                ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF282828),
                    contentColor = Color(0xFFF2F2F2),
                ),
                contentPadding = PaddingValues(vertical = 10.dp),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Text(
                    if (nav.demo) stringResource(R.string.stop_display_test) else stringResource(R.string.stop_directions),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                )
            }
        }
    }
}

@Composable
private fun FlightNavigationSection(
    nav: NavigationState,
    accent: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val fontOptions by FontStylePreferences.options.collectAsState()
    val durationText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val (originToken, destToken) = flightEndpointTokens(nav)
    val showingCodes = nav.originCode.isNotBlank() && nav.destinationCode.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f)) {
                overflowText(
                    nav.placeName.ifBlank { stringResource(R.string.flight) },
                    MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    Color(0xFFE5EDE8),
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = anchors?.trailingModifier ?: Modifier,
            ) {
                if (durationText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            durationText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Flight),
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = FlightMintInk,
                            maxLines = 1,
                        )
                    }
                }
                if (secondaryText.isNotBlank()) {
                    Text(
                        secondaryText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Flight),
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFB5C2BA),
                        maxLines = 1,
                    )
                }
            }
        }

        FlightArcTrack(
            progress = smoothProgress,
            accent = accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .then(anchors?.leadingModifier ?: Modifier),
        )

        if (showingCodes && (nav.departureTime.isNotBlank() || nav.arrivalTime.isNotBlank())) {
            NavTimeRow(nav = nav, arrow = "", arrowColor = Color.Transparent, fontSizeSp = 12f)
        }

        if (originToken.isNotBlank() && destToken.isNotBlank()) {
            val clampedProgress = smoothProgress.coerceIn(0f, 1f)
            val originEmphasis = 1f - clampedProgress
            val destEmphasis = clampedProgress
            val originColor = lerp(Color(0xFF95A39B), Color.White, originEmphasis)
            val destColor = lerp(Color(0xFF95A39B), Color.White, destEmphasis)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                Text(
                    originToken,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = NavigationExpressiveFonts.flightEndpoint(originEmphasis, fontOptions),
                        fontSize = 30.sp,
                        lineHeight = 32.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = originColor,
                    maxLines = 1,
                )
                Text(
                    "›",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp),
                    color = Color(0xFF83918A),
                    maxLines = 1,
                )
                Text(
                    destToken,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = NavigationExpressiveFonts.flightEndpoint(destEmphasis, fontOptions),
                        fontSize = 30.sp,
                        lineHeight = 32.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = destColor,
                    maxLines = 1,
                )
            }
        } else {
            NavTimeRow(nav = nav, arrow = "›", arrowColor = accent.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun FlightArcTrack(
    progress: Float,
    accent: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val padX = 12.dp.toPx()
        val p0 = Offset(padX, size.height * 0.86f)
        val p1 = Offset(size.width * 0.5f, size.height * 0.02f)
        val p2 = Offset(size.width - padX, size.height * 0.86f)

        fun point(t: Float): Offset {
            val u = 1f - t
            return Offset(
                x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x,
                y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y,
            )
        }

        fun tangentDeg(t: Float): Float {
            val dx = 2f * (1f - t) * (p1.x - p0.x) + 2f * t * (p2.x - p1.x)
            val dy = 2f * (1f - t) * (p1.y - p0.y) + 2f * t * (p2.y - p1.y)
            return (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
        }

        fun sampleArc(startT: Float, endT: Float): Path? {
            if (endT <= startT + 0.01f) return null
            val path = Path()
            val steps = 28
            for (i in 0..steps) {
                val t = startT + (endT - startT) * (i.toFloat() / steps)
                val pt = point(t)
                if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            return path
        }

        val t = progress.coerceIn(0.05f, 0.95f)
        val gap = 0.06f
        sampleArc(0f, (t - gap).coerceAtLeast(0f))?.let { traveled ->
            drawPath(traveled, accent, style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round))
        }
        sampleArc((t + gap).coerceAtMost(1f), 1f)?.let { remaining ->
            drawPath(remaining, Color(0x59FFFFFF), style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
        }

        val center = point(t)
        val iconSize = 20.dp.toPx()
        val left = center.x - iconSize / 2f
        val top = center.y - iconSize / 2f
        rotate(degrees = tangentDeg(t), pivot = center) {
            val plane = Path().apply {
                moveTo(left + iconSize * 0.41f, top + iconSize * 0.28f)
                lineTo(left + iconSize * 0.41f, top + iconSize * 0.14f)
                quadraticTo(left + iconSize * 0.50f, top, left + iconSize * 0.59f, top + iconSize * 0.14f)
                lineTo(left + iconSize * 0.59f, top + iconSize * 0.28f)
                lineTo(left + iconSize * 0.95f, top + iconSize * 0.52f)
                lineTo(left + iconSize * 0.95f, top + iconSize * 0.65f)
                lineTo(left + iconSize * 0.59f, top + iconSize * 0.52f)
                lineTo(left + iconSize * 0.59f, top + iconSize * 0.76f)
                lineTo(left + iconSize * 0.73f, top + iconSize * 0.86f)
                lineTo(left + iconSize * 0.73f, top + iconSize * 0.95f)
                lineTo(left + iconSize * 0.50f, top + iconSize * 0.89f)
                lineTo(left + iconSize * 0.27f, top + iconSize * 0.95f)
                lineTo(left + iconSize * 0.27f, top + iconSize * 0.86f)
                lineTo(left + iconSize * 0.41f, top + iconSize * 0.76f)
                lineTo(left + iconSize * 0.41f, top + iconSize * 0.52f)
                lineTo(left + iconSize * 0.05f, top + iconSize * 0.65f)
                lineTo(left + iconSize * 0.05f, top + iconSize * 0.52f)
                close()
            }
            drawPath(plane, Color.White)
        }
    }
}

@Composable
private fun ShinkansenNavigationSection(
    nav: NavigationState,
    accent: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val fontOptions by FontStylePreferences.options.collectAsState()
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val routeReadout = buildRouteReadout(nav, direction = null)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                headlineText,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = NavigationExpressiveFonts.shinkansenHero(fontOptions),
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).then(anchors?.trailingModifier ?: Modifier),
            )
            if (secondaryText.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ShinkansenPillBg)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        secondaryText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Shinkansen),
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFD5DCE4),
                        maxLines = 1,
                    )
                }
            }
        }
        if (routeReadout.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val route = nav.routeBadge
                if (route != null && route.code.isNotBlank()) {
                    NavigationRouteMark(route, 42f, expanded = true)
                } else {
                    modeGlyph(NavigationTransportMode.Shinkansen, Modifier.size(16.dp), accent, Color.Black)
                }
                overflowText(routeReadout, MaterialTheme.typography.bodyLarge, Color(0xFFD4D4D4))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val badgeSize = 30.dp
            val travel = (maxWidth - badgeSize).coerceAtLeast(0.dp)
            Canvas(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
                val cy = size.height / 2f
                val trackStroke = 6.dp.toPx()
                val splitX = size.width * smoothProgress.coerceIn(0.02f, 0.98f)
                // Clean architectural Shinkansen rail without visual gimmicks
                drawLine(Color(0xFF30353C), Offset(0f, cy), Offset(size.width, cy), strokeWidth = trackStroke, cap = StrokeCap.Round)
                drawLine(accent, Offset(0f, cy), Offset(splitX, cy), strokeWidth = trackStroke, cap = StrokeCap.Round)
                // Origin station dot and destination terminal ring
                drawCircle(accent, radius = 4.dp.toPx(), center = Offset(0f, cy))
                drawCircle(accent, radius = 5.5.dp.toPx(), center = Offset(size.width, cy))
                drawCircle(Color(0xFF171717), radius = 2.4.dp.toPx(), center = Offset(size.width, cy))
            }
            ModeProgressBadge(
                mode = NavigationTransportMode.Shinkansen,
                accent = accent,
                modeGlyph = modeGlyph,
                modifier = Modifier
                    .offset(x = travel * smoothProgress)
                    .size(badgeSize)
                    .then(anchors?.leadingModifier ?: Modifier),
            )
        }
        NavTimeRow(nav = nav, arrow = "→", arrowColor = Color(0xFF707070))
    }
}

@Composable
private fun TrainNavigationSection(
    nav: NavigationState,
    accent: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val route = nav.routeBadge
    val routeReadout = buildRouteReadout(nav, direction = null)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier.weight(1f, fill = false).then(anchors?.trailingModifier ?: Modifier),
            ) {
                if (route != null && route.code.isNotBlank()) {
                    NavigationRouteMark(route, 54f, expanded = true)
                }
                val fontOptions by FontStylePreferences.options.collectAsState()
                Text(
                    headlineText,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = NavigationExpressiveFonts.trainHero(fontOptions),
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (secondaryText.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF252525))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    val pillFontOptions by FontStylePreferences.options.collectAsState()
                    Text(
                        secondaryText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = NavigationExpressiveFonts.metricPill(pillFontOptions, NavigationTransportMode.Train),
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFD0D0D0),
                        maxLines = 1,
                    )
                }
            }
        }
        if (routeReadout.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (route?.code.isNullOrBlank()) {
                    modeGlyph(NavigationTransportMode.Train, Modifier.size(16.dp), accent, Color.Black)
                }
                overflowText(routeReadout, MaterialTheme.typography.bodyLarge, Color(0xFFD4D4D4))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val nodeCount = trainStationNodeCount(nav.initialStops, nav.remainingStops)
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val badgeSize = 30.dp
            val travel = (maxWidth - badgeSize).coerceAtLeast(0.dp)
            Canvas(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
                val cy = size.height / 2f
                val splitX = size.width * smoothProgress.coerceIn(0.02f, 0.98f)
                val railStroke = 5.dp.toPx()
                drawLine(Color(0xFF343434), Offset(0f, cy), Offset(size.width, cy), strokeWidth = railStroke, cap = StrokeCap.Round)
                drawLine(accent, Offset(0f, cy), Offset(splitX, cy), strokeWidth = railStroke, cap = StrokeCap.Round)
                val step = if (nodeCount > 1) size.width / (nodeCount - 1) else size.width
                for (i in 0 until nodeCount) {
                    val x = step * i
                    val isDest = i == nodeCount - 1
                    val passed = x <= splitX
                    val outerR = if (isDest) 5.5.dp.toPx() else 4.dp.toPx()
                    if (isDest) {
                        drawCircle(accent, radius = outerR, center = Offset(x, cy))
                        drawCircle(Color(0xFF171717), radius = 2.4.dp.toPx(), center = Offset(x, cy))
                    } else if (passed) {
                        drawCircle(accent, radius = outerR, center = Offset(x, cy))
                    } else {
                        drawCircle(Color(0xFF171717), radius = outerR, center = Offset(x, cy))
                        drawCircle(accent.copy(alpha = 0.72f), radius = outerR, center = Offset(x, cy), style = Stroke(width = 1.8.dp.toPx()))
                    }
                }
            }
            ModeProgressBadge(
                mode = NavigationTransportMode.Train,
                accent = accent,
                modeGlyph = modeGlyph,
                modifier = Modifier
                    .offset(x = travel * smoothProgress)
                    .size(badgeSize)
                    .then(anchors?.leadingModifier ?: Modifier),
            )
        }
        NavTimeRow(nav = nav, arrow = "→", arrowColor = accent.copy(alpha = 0.65f))
    }
}

@Composable
private fun WalkNavigationSection(
    nav: NavigationState,
    accent: Color,
    smoothProgress: Float,
    waveAmp: Float,
    anchors: IslandDetailAnchors?,
    directionIcon: @Composable (NavigationManeuver, Color, Modifier) -> Unit,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val fontOptions by FontStylePreferences.options.collectAsState()
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val direction = nav.maneuver.directionLabelRes?.let { stringResource(it) }
    val routeReadout = buildRouteReadout(nav, direction)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                headlineText,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = NavigationExpressiveFonts.walkHero(fontOptions),
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).then(anchors?.trailingModifier ?: Modifier),
            )
            if (secondaryText.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF232933))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        secondaryText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Walk),
                            fontFeatureSettings = "tnum",
                        ),
                        color = accent,
                        maxLines = 1,
                    )
                }
            }
        }
        if (routeReadout.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (direction != null) {
                    directionIcon(nav.maneuver, accent, Modifier.size(16.dp).semantics { contentDescription = direction })
                } else {
                    modeGlyph(NavigationTransportMode.Walk, Modifier.size(16.dp), accent, Color.Black)
                }
                overflowText(routeReadout, MaterialTheme.typography.bodyLarge, Color(0xFFD4D4D4))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val badgeSize = 30.dp
            val travel = (maxWidth - badgeSize).coerceAtLeast(0.dp)
            LinearWavyProgressIndicator(
                progress = { smoothProgress },
                amplitude = { waveAmp },
                color = accent,
                trackColor = Color(0xFF333333),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp)
                    .height(10.dp)
                    .align(Alignment.Center),
            )
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            ModeProgressBadge(
                mode = NavigationTransportMode.Walk,
                accent = accent,
                modeGlyph = modeGlyph,
                modifier = Modifier
                    .offset(x = travel * smoothProgress)
                    .size(badgeSize)
                    .then(anchors?.leadingModifier ?: Modifier),
            )
        }
        NavTimeRow(
            nav = nav,
            arrow = "→",
            arrowColor = Color(0xFF707070),
            departureFont = NavigationExpressiveFonts.walkTime(fontOptions),
            arrivalFont = NavigationExpressiveFonts.walkTime(fontOptions),
        )
    }
}

@Composable
private fun CarNavigationSection(
    nav: NavigationState,
    accent: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    directionIcon: @Composable (NavigationManeuver, Color, Modifier) -> Unit,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    drivingDistances: @Composable (DrivingDistances) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val direction = nav.maneuver.directionLabelRes?.let { stringResource(it) }
    val route = nav.routeBadge
    val routeReadout = buildRouteReadout(nav, direction)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f, fill = false).then(anchors?.trailingModifier ?: Modifier),
            ) {
                if (direction != null) {
                    val maneuverPop = remember { Animatable(1f) }
                    val motionOptions by IslandMotionPreferences.options.collectAsState()
                    val reducedMotion = LocalReducedMotion.current
                    LaunchedEffect(nav.maneuver, reducedMotion) {
                        if (!reducedMotion) {
                            maneuverPop.snapTo(0.82f)
                            maneuverPop.animateTo(
                                1f,
                                motionOptions.configFor(IslandMotionSlot.ControlsAndShapes).toSpatialSpec(260),
                            )
                        } else {
                            maneuverPop.snapTo(1f)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .graphicsLayer {
                                scaleX = maneuverPop.value
                                scaleY = maneuverPop.value
                            }
                            .clip(MaterialShapes.Cookie4Sided.toShape())
                            .background(CarManeuverBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        directionIcon(
                            nav.maneuver,
                            CarManeuverAmber,
                            Modifier.size(21.dp).semantics { contentDescription = direction },
                        )
                    }
                }
                val fontOptions by FontStylePreferences.options.collectAsState()
                Text(
                    headlineText,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = NavigationExpressiveFonts.carHero(fontOptions),
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            drivingDistances(nav.drivingDistances)
        }
        if (routeReadout.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (route != null && route.code.isNotBlank()) {
                    NavigationRouteMark(route, 48f, expanded = true)
                } else if (direction == null) {
                    modeGlyph(NavigationTransportMode.Car, Modifier.size(16.dp), accent, Color.Black)
                }
                overflowText(routeReadout, MaterialTheme.typography.bodyLarge, Color(0xFFD8E0E8))
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val badgeSize = 30.dp
            val travel = (maxWidth - badgeSize).coerceAtLeast(0.dp)
            Canvas(Modifier.fillMaxSize().padding(horizontal = 15.dp)) {
                val cy = size.height / 2f
                val roadH = 8.dp.toPx()
                val splitX = size.width * smoothProgress.coerceIn(0.02f, 0.98f)
                // Clean, non-distracting high-contrast road bar
                drawRoundRect(
                    color = Color(0xFF2B3138),
                    topLeft = Offset(0f, cy - roadH / 2f),
                    size = Size(size.width, roadH),
                    cornerRadius = CornerRadius(roadH / 2f, roadH / 2f),
                )
                // Subtle center-lane dashes ahead of the car
                if (splitX < size.width - 10.dp.toPx()) {
                    drawLine(
                        color = Color(0x55FFFFFF),
                        start = Offset(splitX + 6.dp.toPx(), cy),
                        end = Offset(size.width - 6.dp.toPx(), cy),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 6.dp.toPx()), 0f),
                    )
                }
                // Traveled highway fill
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(0f, cy - roadH / 2f),
                    size = Size(splitX.coerceAtLeast(roadH), roadH),
                    cornerRadius = CornerRadius(roadH / 2f, roadH / 2f),
                )
                // Solid destination beacon
                drawCircle(accent, radius = 5.dp.toPx(), center = Offset(size.width, cy))
            }
            ModeProgressBadge(
                mode = NavigationTransportMode.Car,
                accent = accent,
                modeGlyph = modeGlyph,
                modifier = Modifier
                    .offset(x = travel * smoothProgress)
                    .size(badgeSize)
                    .then(anchors?.leadingModifier ?: Modifier),
            )
        }
        NavTimeRow(nav = nav, arrow = "→", arrowColor = Color(0xFF707070))
    }
}

@Composable
private fun ModeProgressBadge(
    mode: NavigationTransportMode,
    accent: Color,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    modifier: Modifier,
) {
    val reduced = LocalReducedMotion.current
    val pulse = if (!reduced) {
        rememberInfiniteTransition(label = "navModeMicro").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(
                    durationMillis = when (mode) {
                        NavigationTransportMode.Shinkansen -> 900
                        NavigationTransportMode.Walk -> 760
                        else -> 1500
                    },
                    easing = FastOutSlowInEasing,
                ),
                RepeatMode.Reverse,
            ),
            label = "navModePulse",
        ).value
    } else 0.5f
    val shape = when (mode) {
        NavigationTransportMode.Flight -> MaterialShapes.Sunny.toShape()
        NavigationTransportMode.Shinkansen -> MaterialShapes.Gem.toShape()
        NavigationTransportMode.Train, NavigationTransportMode.Bus -> MaterialShapes.Cookie6Sided.toShape()
        NavigationTransportMode.Walk -> MaterialShapes.Clover4Leaf.toShape()
        NavigationTransportMode.Car -> MaterialShapes.Slanted.toShape()
    }
    Box(
        modifier
            .graphicsLayer {
                when (mode) {
                    NavigationTransportMode.Walk -> {
                        translationY = (pulse - 0.5f) * -2.8.dp.toPx()
                        rotationZ = (pulse - 0.5f) * 6f
                    }
                    NavigationTransportMode.Shinkansen -> {
                        translationX = (pulse - 0.5f) * 1.8.dp.toPx()
                    }
                    else -> {
                        val s = 0.97f + 0.05f * pulse
                        scaleX = s
                        scaleY = s
                    }
                }
            }
            .clip(shape)
            .background(accent),
        contentAlignment = Alignment.Center,
    ) {
        modeGlyph(mode, Modifier.fillMaxSize(0.58f), Color.Black, accent)
    }
}

private fun buildRouteReadout(nav: NavigationState, direction: String?): String {
    val route = nav.routeBadge
    val place = nav.placeName.ifBlank { direction.orEmpty() }
    return if (route != null && !place.contains(route.label)) {
        listOf(route.label, place).filter(String::isNotBlank).joinToString(" · ")
    } else place
}

@Composable
private fun NavTimeRow(
    nav: NavigationState,
    arrow: String,
    arrowColor: Color,
    departureFont: FontFamily? = null,
    arrivalFont: FontFamily? = null,
    arrivalColor: Color = Color.White,
    fontSizeSp: Float = 15f,
) {
    val hasDep = nav.departureTime.isNotBlank()
    val hasArr = nav.arrivalTime.isNotBlank()
    if (!hasDep && !hasArr) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasDep) {
            NavTimeEndpoint(nav, nav.departureTime, isArrival = false, alignEnd = false, fontFamily = departureFont, fontSizeSp = fontSizeSp)
        } else {
            Spacer(Modifier.width(1.dp))
        }
        if (hasDep && hasArr && arrow.isNotBlank()) {
            Text(arrow, style = MaterialTheme.typography.labelMedium, color = arrowColor)
        }
        if (hasArr) {
            NavTimeEndpoint(nav, nav.arrivalTime, isArrival = true, alignEnd = true, fontFamily = arrivalFont, textColor = arrivalColor, fontSizeSp = fontSizeSp)
        }
    }
}

@Composable
private fun NavTimeEndpoint(
    nav: NavigationState,
    raw: String,
    isArrival: Boolean,
    alignEnd: Boolean,
    fontFamily: FontFamily? = null,
    textColor: Color = Color.White,
    fontSizeSp: Float = 15f,
) {
    val parts = raw.trim().split(' ')
    val timePart = parts.firstOrNull().orEmpty()
    val suffixPart = stringResource(if (isArrival) R.string.nav_arrival else R.string.nav_departure)
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp, if (alignEnd) Alignment.End else Alignment.Start),
    ) {
        Text(
            timePart,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = fontFamily ?: MaterialTheme.typography.titleMedium.fontFamily,
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = textColor,
            maxLines = 1,
        )
        if (suffixPart.isNotBlank()) {
            Text(
                suffixPart,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = (fontSizeSp - 4f).coerceAtLeast(10f).sp),
                color = Color(0xFFA8A8A8),
                modifier = Modifier.padding(bottom = 1.dp),
                maxLines = 1,
            )
        }
    }
}
