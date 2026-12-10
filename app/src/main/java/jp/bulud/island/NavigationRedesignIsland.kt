@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import android.text.format.DateFormat
import java.util.Calendar
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.roundToInt

internal enum class NavigationLayoutStyle(
    val id: String,
    val labelRes: Int,
    val descriptionRes: Int,
) {
    ExpressiveBento(
        id = "expressive_bento",
        labelRes = R.string.nav_style_m3e_redesign,
        descriptionRes = R.string.nav_style_m3e_redesign_description,
    ),
    Classic(
        id = "classic",
        labelRes = R.string.nav_style_classic,
        descriptionRes = R.string.nav_style_classic_description,
    );

    companion object {
        fun fromId(id: String?): NavigationLayoutStyle =
            entries.firstOrNull { it.id == id } ?: ExpressiveBento
    }
}

internal object NavigationStylePreferences {
    const val KEY_LAYOUT_STYLE = "navigation_layout_style"
    private val mutable = MutableStateFlow(NavigationLayoutStyle.ExpressiveBento)
    val style: StateFlow<NavigationLayoutStyle> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key == KEY_LAYOUT_STYLE) {
            mutable.value = NavigationLayoutStyle.fromId(shared.getString(KEY_LAYOUT_STYLE, null))
        }
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = NavigationLayoutStyle.fromId(shared.getString(KEY_LAYOUT_STYLE, null))
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setStyle(shared: SharedPreferences, next: NavigationLayoutStyle) {
        shared.edit().putString(KEY_LAYOUT_STYLE, next.id).apply()
        mutable.value = next
    }
}

private val BentoSurfaceDark = Color(0xFF17191E)
private val BentoTrackDark = Color(0xFF13151A)
private val BentoStopBg = Color(0xFF311F24)
private val BentoStopInk = Color(0xFFFFB4AB)
private val BentoFlightInk = Color(0xFF0A2416)
private val BentoFlightGold = Color(0xFFF0C649)
private val BentoCarAmber = Color(0xFFFFCA58)
private val BentoCarInk = Color(0xFF281A00)

@Composable
internal fun BentoExpandedNavigationContent(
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
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
    onStop: () -> Unit,
) {
    val accent = navigationModeAccent(nav)
    val heroTint = lerp(BentoSurfaceDark, accent, 0.15f)
    val fontOptions by FontStylePreferences.options.collectAsState()

    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(backgroundBrush)) {
        statusHeader()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = topInsetDp.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            when (nav.transportMode) {
                NavigationTransportMode.Flight -> BentoFlightBody(
                    nav = nav,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    fontOptions = fontOptions,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                    onStop = onStop,
                    modifier = Modifier.fillMaxSize(),
                )
                NavigationTransportMode.Shinkansen,
                NavigationTransportMode.Train,
                NavigationTransportMode.Bus -> BentoTrainBody(
                    nav = nav,
                    accent = accent,
                    heroTint = heroTint,
                    smoothProgress = smoothProgress,
                    anchors = anchors,
                    fontOptions = fontOptions,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Walk -> BentoWalkBody(
                    nav = nav,
                    accent = accent,
                    heroTint = heroTint,
                    smoothProgress = smoothProgress,
                    waveAmp = waveAmp,
                    anchors = anchors,
                    fontOptions = fontOptions,
                    directionIcon = directionIcon,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
                NavigationTransportMode.Car -> BentoCarBody(
                    nav = nav,
                    accent = accent,
                    heroTint = heroTint,
                    smoothProgress = smoothProgress,
                    reduced = reduced,
                    anchors = anchors,
                    fontOptions = fontOptions,
                    directionIcon = directionIcon,
                    modeGlyph = modeGlyph,
                    overflowText = overflowText,
                    onOpenMaps = onOpenMaps,
                )
            }

            if (nav.transportMode != NavigationTransportMode.Flight) {
                BentoNavigationActionBar(
                    demo = nav.demo,
                    accent = accent,
                    onOpenMaps = onOpenMaps,
                    onStop = onStop,
                )
            }
        }
    }
}

private val FlightNumberRegex = Regex(
    """\b(?:JAL|ANA|SKY|ADO|SFJ|SNJ|APJ|JJP|SJO|FDA|IBX|ORC|RAC|JTA|JL|NH|UA|DL|AA|BA|LH|AF|KL|SQ|CX|KE|OZ|BR|CI|QF|EK|QR)\s?\d{1,4}\b""",
    RegexOption.IGNORE_CASE,
)
private val FlightDistancePartsRegex = Regex("""(\d+(?:\.\d+)?)\s*(km|mi|m)\b""", RegexOption.IGNORE_CASE)
private val ClockHourMinuteRegex = Regex("""\b(\d{1,2}):(\d{2})\b""")

internal fun flightDistanceParts(nav: NavigationState): Pair<String, String>? {
    val candidates = listOf(nav.secondaryMetric, nav.compactSecondary, nav.headline)
    for (raw in candidates) {
        val match = FlightDistancePartsRegex.find(raw) ?: continue
        return match.groupValues[1] to match.groupValues[2].lowercase()
    }
    return null
}

internal fun flightNumberOrSubtitle(nav: NavigationState): String {
    val candidates = listOf(nav.placeName, nav.secondaryMetric, nav.headline)
    for (raw in candidates) {
        val match = FlightNumberRegex.find(raw) ?: continue
        return match.value.uppercase().replace(Regex("""([A-Z])(\d)"""), "$1 $2")
    }
    return nav.placeName.trim()
}

internal fun formatClockTime(hour24: Int, minute: Int, is24Hour: Boolean): String {
    val h = hour24.coerceIn(0, 23)
    val m = minute.coerceIn(0, 59)
    return if (is24Hour) {
        "%d:%02d".format(h, m)
    } else {
        val period = if (h < 12) "AM" else "PM"
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        "%d:%02d %s".format(h12, m, period)
    }
}

private fun formatNavTimeForDevice(raw: String, context: Context): String {
    val trimmed = raw.trim()
    val match = ClockHourMinuteRegex.find(trimmed) ?: return trimmed.split(' ').firstOrNull().orEmpty()
    val h = match.groupValues[1].toIntOrNull() ?: return trimmed.split(' ').firstOrNull().orEmpty()
    val m = match.groupValues[2].toIntOrNull() ?: return trimmed.split(' ').firstOrNull().orEmpty()
    if (h !in 0..23 || m !in 0..59) return match.value
    val isPm = Regex("""\bPM\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
    val isAm = Regex("""\bAM\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
    val hour24 = when {
        isPm && h in 1..11 -> h + 12
        isAm && h == 12 -> 0
        else -> h
    }
    return runCatching {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        DateFormat.getTimeFormat(context).format(cal.time)
    }.getOrElse {
        formatClockTime(hour24, m, DateFormat.is24HourFormat(context))
    }
}

@Composable
private fun BentoFlightBody(
    nav: NavigationState,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    fontOptions: FontStyleOptions,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val localCtx = LocalContext.current
    val durationText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val compactSecondary = if (nav.demo) nav.compactSecondary else localizeNavigationText(localCtx, nav.compactSecondary, compact = true)
    val (originToken, destToken) = flightEndpointTokens(nav)
    val clamped = smoothProgress.coerceIn(0f, 1f)
    val titleText = if (destToken.isNotBlank()) {
        stringResource(R.string.flight_to_destination, destToken)
    } else {
        nav.placeName.ifBlank { stringResource(R.string.flight) }
    }
    val flightNumber = flightNumberOrSubtitle(nav).takeIf { it.isNotBlank() && it != titleText }
    val distanceParts = flightDistanceParts(nav)
    val distanceLabel = distanceParts?.let { "${it.first} ${it.second}" }
    val subtitleText = listOfNotNull(flightNumber, distanceLabel).distinct().joinToString(" · ")
    val heroMetric = extractTrainHeroMetric(nav, durationText, secondaryText, compactSecondary, localCtx)
    val depTime = formatNavTimeForDevice(nav.departureTime, localCtx)
    val arrTime = formatNavTimeForDevice(nav.arrivalTime, localCtx)
    val gold = BentoFlightGold
    val flightHeroFont = NavigationExpressiveFonts.flightEndpoint(1f, fontOptions)
    val flightMetricFont = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Flight)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Header: Left ("Flight to CTS" + "JAL 501 · 820 km") / Right (Train-style Giant Gold Remaining Time)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                overflowText(
                    titleText,
                    MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = flightHeroFont,
                        fontSize = 25.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    Color.White,
                )
                if (subtitleText.isNotBlank()) {
                    Text(
                        subtitleText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = flightMetricFont,
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFB2BAB6),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = anchors?.trailingModifier ?: Modifier,
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (heroMetric.subValue.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.value,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = flightHeroFont,
                                fontSize = 24.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = gold,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = flightMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = gold.copy(alpha = 0.90f),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.subValue,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = flightHeroFont,
                                fontSize = 20.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.subUnit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = flightMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color(0xFFD5DCE4),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 1.dp),
                        )
                    }
                } else {
                    Text(
                        heroMetric.value,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = flightHeroFont,
                            fontSize = 32.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = gold,
                        maxLines = 1,
                    )
                    if (heroMetric.unit.isNotBlank()) {
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = flightMetricFont,
                                fontSize = 12.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Wide bold golden flight arc spanning across the center of the Island
        BentoFlightWideArc(
            progress = clamped,
            gold = gold,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .then(anchors?.leadingModifier ?: Modifier),
        )

        // Bottom airport codes + device-formatted times (with compact stop pill centered in the gap)
        if (originToken.isNotBlank() && destToken.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                BentoFlightEndpointColumn(
                    code = originToken,
                    time = depTime,
                    alignment = Alignment.Start,
                    fontFamily = NavigationExpressiveFonts.flightEndpoint(1f - clamped, fontOptions),
                )
                Button(
                    onClick = onStop,
                    shapes = ButtonDefaults.shapes(
                        shape = CircleShape,
                        pressedShape = RoundedCornerShape(12.dp),
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BentoStopBg,
                        contentColor = BentoStopInk,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 36.dp),
                ) {
                    Text(
                        stringResource(R.string.end),
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        maxLines = 1,
                    )
                }
                BentoFlightEndpointColumn(
                    code = destToken,
                    time = arrTime,
                    alignment = Alignment.End,
                    fontFamily = NavigationExpressiveFonts.flightEndpoint(clamped, fontOptions),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoTimeEndpointsRow(
                    nav,
                    gold,
                    fontFamily = flightMetricFont,
                )
                BentoNavigationActionBar(
                    demo = nav.demo,
                    accent = gold,
                    onOpenMaps = onOpenMaps,
                    onStop = onStop,
                )
            }
        }
    }
}

@Composable
private fun BentoFlightEndpointColumn(
    code: String,
    time: String,
    alignment: Alignment.Horizontal,
    fontFamily: FontFamily,
) {
    Column(
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            code,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = fontFamily,
                fontSize = 30.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = Color.White,
            maxLines = 1,
        )
        if (time.isNotBlank() && time != code) {
            Text(
                time,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 18.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = Color(0xFFE6EAE8),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BentoFlightWideArc(
    progress: Float,
    gold: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val padX = 22.dp.toPx()
        val startY = size.height * 0.76f
        val topY = size.height * 0.08f
        val p0 = Offset(padX, startY)
        val c1 = Offset(size.width * 0.22f, topY)
        val c2 = Offset(size.width * 0.78f, topY)
        val p3 = Offset(size.width - padX, startY)

        fun point(t: Float): Offset {
            val u = 1f - t
            val uu = u * u
            val uuu = uu * u
            val tt = t * t
            val ttt = tt * t
            return Offset(
                uuu * p0.x + 3f * uu * t * c1.x + 3f * u * tt * c2.x + ttt * p3.x,
                uuu * p0.y + 3f * uu * t * c1.y + 3f * u * tt * c2.y + ttt * p3.y,
            )
        }

        fun tangentDeg(t: Float): Float {
            val u = 1f - t
            val dx = 3f * u * u * (c1.x - p0.x) + 6f * u * t * (c2.x - c1.x) + 3f * t * t * (p3.x - c2.x)
            val dy = 3f * u * u * (c1.y - p0.y) + 6f * u * t * (c2.y - c1.y) + 3f * t * t * (p3.y - c2.y)
            return (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
        }

        fun arcSegment(startT: Float, endT: Float): Path? {
            if (endT <= startT + 0.01f) return null
            val path = Path()
            val steps = 40
            for (i in 0..steps) {
                val pt = point(startT + (endT - startT) * (i.toFloat() / steps))
                if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            return path
        }

        val strokeWidth = 8.dp.toPx()
        val t = progress.coerceIn(0f, 1f)
        val planeT = t.coerceIn(0.05f, 0.95f)
        val planeGap = 0.068f

        // Traveled bold golden arch (leaving a clean blank gap around the airplane icon)
        arcSegment(0f, (planeT - planeGap).coerceAtLeast(0f))?.let {
            drawPath(
                it,
                gold,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        // Remaining arch in soft translucent gold after the airplane gap
        arcSegment((planeT + planeGap).coerceAtMost(1f), 1f)?.let {
            drawPath(
                it,
                gold.copy(alpha = 0.24f),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }

        // Departure and arrival endpoint dots anchored to the arch ends
        val dotRadius = 4.5.dp.toPx()
        drawCircle(color = gold, radius = dotRadius, center = p0)
        drawCircle(
            color = if (t >= 0.96f) gold else gold.copy(alpha = 0.45f),
            radius = dotRadius,
            center = p3,
        )

        // Gliding airplane icon centered inside the arc gap
        val center = point(planeT)
        val iconSize = 22.dp.toPx()
        val left = center.x - iconSize / 2f
        val top = center.y - iconSize / 2f
        rotate(degrees = tangentDeg(planeT), pivot = center) {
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
private fun BentoShinkansenBody(
    nav: NavigationState,
    accent: Color,
    heroTint: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    fontOptions: FontStyleOptions,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val routeReadout = bentoRouteReadout(nav, direction = null)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Hero Split Bento: Giant slanted ETA card + sculpted Gem speed badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 12.dp, bottomEnd = 12.dp))
                    .background(heroTint)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    headlineText,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = NavigationExpressiveFonts.shinkansenHero(fontOptions),
                        fontSize = 26.sp,
                        lineHeight = 28.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = anchors?.trailingModifier ?: Modifier,
                )
                if (routeReadout.isNotBlank()) {
                    overflowText(routeReadout, MaterialTheme.typography.labelMedium, Color(0xFFC4CEDB))
                }
            }
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 22.dp, bottomEnd = 22.dp))
                    .background(accent)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(MaterialShapes.Gem.toShape())
                        .background(Color(0xFF0A1D33))
                        .then(anchors?.leadingModifier ?: Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    modeGlyph(NavigationTransportMode.Shinkansen, Modifier.size(16.dp), accent, Color(0xFF0A1D33))
                }
                if (secondaryText.isNotBlank()) {
                    Text(
                        secondaryText,
                        style = MaterialTheme.typography.labelSmallEmphasized.copy(
                            fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Shinkansen),
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFF081B2E),
                        maxLines = 1,
                    )
                }
            }
        }

        // High-speed rail telemetry bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = BentoTrackDark,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                    val cy = size.height / 2f
                    val barH = 6.dp.toPx()
                    val splitX = (size.width * smoothProgress.coerceIn(0.06f, 0.96f))
                    drawRoundRect(
                        Color(0xFF2B303A),
                        topLeft = Offset(0f, cy - barH / 2f),
                        size = Size(size.width, barH),
                        cornerRadius = CornerRadius(barH / 2f),
                    )
                    drawRoundRect(
                        accent,
                        topLeft = Offset(0f, cy - barH / 2f),
                        size = Size(splitX, barH),
                        cornerRadius = CornerRadius(barH / 2f),
                    )
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(splitX, cy))
                    drawCircle(accent, radius = 2.6.dp.toPx(), center = Offset(splitX, cy))
                }
                BentoTimeEndpointsRow(nav, accent, fontFamily = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Shinkansen))
            }
        }
    }
}

private val TrainDistanceRegex = Regex("""(\d+(?:\.\d+)?\s*(?:km|mi|ft|m))(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
private val TrainDurationHmRegex = Regex("""(\d+)\s*(?:時間|小时|hrs?|h)\s*(\d+)\s*(?:分钟|分|mins?|m)\b""", RegexOption.IGNORE_CASE)
private val TrainDurationHOnlyRegex = Regex("""(\d+)\s*(時間|小时|hrs?|h)\b""", RegexOption.IGNORE_CASE)
private val TrainDurationJaMinRegex = Regex("""(\d+)\s*(?:分钟|分)""")
private val TrainDurationEnMinRegex = Regex("""(\d+)\s*mins?\b""", RegexOption.IGNORE_CASE)
private val TrainDestJaRegex = Regex("""(.+?)駅?で(?:降車|下車|乗換|乗り換え)""")
private val TrainDestEnRegex = Regex("""(?:get\s+off\s+at|alight\s+at|exit\s+at)\s+(.+)""", RegexOption.IGNORE_CASE)
private val TrainDestEsRegex = Regex("""(?:bajar\s+en)\s+(.+)""", RegexOption.IGNORE_CASE)
private val TrainDestZhRegex = Regex("""在(.+?)站?下车""")

private data class TrainHeroMetric(
    val value: String,
    val unit: String,
    val subValue: String = "",
    val subUnit: String = "",
)

private fun extractTrainActionTitle(nav: NavigationState): String {
    val raw = nav.placeName.trim()
    val routeLabel = nav.routeBadge?.label?.trim().orEmpty()
    if (raw.isBlank()) return routeLabel
    if (routeLabel.isNotBlank()) {
        for (sep in listOf(" · ", "·", " / ", " - ")) {
            val prefix = routeLabel + sep
            if (raw.startsWith(prefix, ignoreCase = true)) {
                return raw.removePrefix(prefix).trim().ifBlank { raw }
            }
        }
    }
    val parts = raw.split("·").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size >= 2) {
        if (routeLabel.isNotBlank() && parts.first().equals(routeLabel, ignoreCase = true)) {
            return parts.drop(1).joinToString(" · ")
        }
        if (nav.transportMode == NavigationTransportMode.Shinkansen || nav.transportMode == NavigationTransportMode.Bus) {
            return parts.last()
        }
    }
    return raw
}

private fun extractTrainDestinationStation(actionTitle: String, fallback: String): String {
    val t = actionTitle.trim()
    if (t.isBlank()) return fallback
    TrainDestJaRegex.find(t)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
    TrainDestEnRegex.find(t)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
    TrainDestEsRegex.find(t)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
    TrainDestZhRegex.find(t)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
    return t.ifBlank { fallback }
}

private fun extractTrainDistance(secondaryText: String, nav: NavigationState): String {
    for (candidate in listOf(secondaryText, nav.secondaryMetric, nav.compactSecondary)) {
        TrainDistanceRegex.find(candidate)?.groupValues?.getOrNull(1)?.let { return it.trim() }
    }
    val meters = nav.remainingMeters
    if (meters != null && meters > 0f) {
        return if (meters >= 1000f) String.format(java.util.Locale.US, "%.1f km", meters / 1000f)
        else "${meters.roundToInt()} m"
    }
    return ""
}

private fun extractTrainHeroMetric(
    nav: NavigationState,
    headlineText: String,
    secondaryText: String,
    compactSecondary: String,
    context: Context,
): TrainHeroMetric {
    val unitHourShort = IslandLanguage.text(context, R.string.nav_unit_hour_short)
    val unitMinShort = IslandLanguage.text(context, R.string.nav_unit_min_short)
    val candidates = listOf(secondaryText, compactSecondary, headlineText)
    for (s in candidates) {
        TrainDurationHmRegex.find(s)?.let { m ->
            val h = m.groupValues[1]
            val min = m.groupValues[2]
            return TrainHeroMetric(
                value = h,
                unit = unitHourShort,
                subValue = min,
                subUnit = unitMinShort,
            )
        }
        TrainDurationHOnlyRegex.find(s)?.let { m ->
            val h = m.groupValues[1]
            val unit = IslandLanguage.text(
                context,
                if (h == "1") R.string.nav_unit_hour_one else R.string.nav_unit_hour_many,
            )
            return TrainHeroMetric(h, unit)
        }
        TrainDurationJaMinRegex.find(s)?.let { m ->
            val v = m.groupValues[1]
            val unit = IslandLanguage.text(
                context,
                if (v == "1") R.string.nav_unit_min_one else R.string.nav_unit_min_many,
            )
            return TrainHeroMetric(v, unit)
        }
        TrainDurationEnMinRegex.find(s)?.let { m ->
            val v = m.groupValues[1]
            val unit = IslandLanguage.text(
                context,
                if (v == "1") R.string.nav_unit_min_one else R.string.nav_unit_min_many,
            )
            return TrainHeroMetric(v, unit)
        }
    }
    nav.remainingMinutes?.takeIf { it >= 1f }?.let { mins ->
        val total = mins.roundToInt()
        if (total >= 60) {
            val h = total / 60
            val m = total % 60
            return if (m == 0) {
                val unit = IslandLanguage.text(
                    context,
                    if (h == 1) R.string.nav_unit_hour_one else R.string.nav_unit_hour_many,
                )
                TrainHeroMetric(h.toString(), unit)
            } else {
                TrainHeroMetric(h.toString(), unitHourShort, m.toString(), unitMinShort)
            }
        }
        val unit = IslandLanguage.text(
            context,
            if (total == 1) R.string.nav_unit_min_one else R.string.nav_unit_min_many,
        )
        return TrainHeroMetric(total.toString(), unit)
    }
    nav.remainingStops?.takeIf { it > 0 }?.let { stops ->
        val unit = IslandLanguage.text(
            context,
            if (stops == 1) R.string.nav_unit_stop_one else R.string.nav_unit_stop_many,
        )
        return TrainHeroMetric(stops.toString(), unit)
    }
    return TrainHeroMetric(headlineText.ifBlank { "—" }, "")
}

@Composable
private fun BentoTrainBody(
    nav: NavigationState,
    accent: Color,
    @Suppress("UNUSED_PARAMETER") heroTint: Color,
    smoothProgress: Float,
    anchors: IslandDetailAnchors?,
    fontOptions: FontStyleOptions,
    modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val compactSecondary = if (nav.demo) nav.compactSecondary else localizeNavigationText(localCtx, nav.compactSecondary, compact = true)
    val route = nav.routeBadge
    val mode = nav.transportMode
    val defaultModeLabel = when (mode) {
        NavigationTransportMode.Shinkansen -> stringResource(R.string.bullet_train)
        NavigationTransportMode.Bus -> stringResource(R.string.bus)
        else -> stringResource(R.string.train)
    }
    val actionTitle = extractTrainActionTitle(nav).ifBlank { route?.label.orEmpty().ifBlank { defaultModeLabel } }
    val distanceText = extractTrainDistance(secondaryText, nav)
    val heroMetric = extractTrainHeroMetric(nav, headlineText, secondaryText, compactSecondary, localCtx)
    val depTime = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arrTime = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    val isCjk = actionTitle.any { it in '\u3040'..'\u9FFF' }

    val clampedProgress = smoothProgress.coerceIn(0f, 1f)

    val demoStations: List<String>? = when {
        nav.demo && nav.demoVariant == 1 -> if (isCjk) {
            listOf("池袋", "目白", "高田馬場", "新大久保", "新宿")
        } else {
            listOf("Ikebukuro", "Mejiro", "Takadanobaba", "Shin-Okubo", "Shinjuku")
        }
        nav.demo && nav.demoVariant == 6 -> if (isCjk) {
            listOf("渋谷", "表参道", "青山一丁目", "赤坂見附", "虎ノ門", "銀座")
        } else {
            listOf("Shibuya", "Omotesando", "Aoyama", "Akasaka", "Toranomon", "Ginza")
        }
        nav.demo && nav.demoVariant == 2 -> if (isCjk) {
            listOf("東京", "新横浜", "名古屋", "京都", "新大阪")
        } else {
            listOf("Tokyo", "Shin-Yokohama", "Nagoya", "Kyoto", "Shin-Osaka")
        }
        nav.demo && nav.demoVariant == 7 -> if (isCjk) {
            listOf("渋谷駅前", "青山学院前", "南青山五丁目", "六本木駅前", "新橋駅前")
        } else {
            listOf("Shibuya", "Aoyama", "Minami-Aoyama", "Roppongi", "Shimbashi")
        }
        else -> null
    }

    val nodeCount = demoStations?.size ?: trainStationNodeCount(nav.initialStops, nav.remainingStops).coerceIn(3, 6)

    val originStation: String
    val currentStation: String
    val destStation: String
    val targetStationIndex: Int?
    if (demoStations != null) {
        originStation = demoStations.first()
        destStation = demoStations.last()
        val exactPos = smoothProgress.coerceIn(0f, 1f) * demoStations.lastIndex
        val nearestIdx = exactPos.roundToInt().coerceIn(0, demoStations.lastIndex)
        val nextIdx = ceil(exactPos.toDouble()).toInt().coerceIn(1, demoStations.lastIndex)
        val resolvedIdx = if (abs(exactPos - nearestIdx) <= 0.22f) nearestIdx else nextIdx
        targetStationIndex = resolvedIdx
        currentStation = if (resolvedIdx == 0 || resolvedIdx == demoStations.lastIndex) {
            ""
        } else {
            demoStations[resolvedIdx]
        }
    } else {
        originStation = nav.originCode.ifBlank { route?.label.orEmpty() }
        destStation = nav.destinationCode.ifBlank {
            extractTrainDestinationStation(actionTitle, fallback = route?.label.orEmpty())
        }
        when {
            nav.remainingStops == 1 && destStation.isNotBlank() -> {
                currentStation = ""
                targetStationIndex = nodeCount - 1
            }
            nav.remainingStops != null -> {
                currentStation = headlineText
                targetStationIndex = (nodeCount - nav.remainingStops).coerceIn(1, nodeCount - 1)
            }
            else -> {
                currentStation = ""
                targetStationIndex = null
            }
        }
    }

    val originEmphasized = targetStationIndex == 0
    val destEmphasized = targetStationIndex == nodeCount - 1
    val originScale by animateFloatAsState(
        targetValue = if (originEmphasized) 1.18f else 1.0f,
        animationSpec = expressiveSpatialSpec(),
        label = "trainOriginScale",
    )
    val destScale by animateFloatAsState(
        targetValue = if (destEmphasized) 1.18f else 1.0f,
        animationSpec = expressiveSpatialSpec(),
        label = "trainDestScale",
    )

    val trainMetricFont = NavigationExpressiveFonts.metricPill(fontOptions, mode)
    val trainHeroFont = when (mode) {
        NavigationTransportMode.Shinkansen -> NavigationExpressiveFonts.shinkansenHero(fontOptions)
        NavigationTransportMode.Bus -> NavigationExpressiveFonts.busHero(fontOptions)
        else -> NavigationExpressiveFonts.trainHero(fontOptions)
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val targetFrac = when {
        targetStationIndex != null && nodeCount > 1 ->
            (targetStationIndex.toFloat() / (nodeCount - 1)).coerceIn(0f, 1f)
        else -> clampedProgress
    }
    val animatedStationFrac by animateFloatAsState(
        targetValue = targetFrac,
        animationSpec = expressiveSpatialSpec(),
        label = "trainTargetStationX",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // --- UPPER HERO ROW: Existing Route Mark + Action Title/Distance + Giant Accent ETA ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.then(anchors?.leadingModifier ?: Modifier),
                contentAlignment = Alignment.Center,
            ) {
                val useRouteMark = mode == NavigationTransportMode.Train && route != null && route.code.isNotBlank()
                if (useRouteMark) {
                    NavigationRouteMark(route!!, 46f, expanded = true)
                } else {
                    val glyphInk = Color(0xFF0A140E)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        modeGlyph(mode, Modifier.size(28.dp), glyphInk, accent)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                overflowText(
                    actionTitle,
                    MaterialTheme.typography.titleMedium.copy(
                        fontFamily = trainHeroFont,
                        fontSize = 18.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    Color.White,
                )
                val subLine = distanceText.ifBlank {
                    if (nav.remainingStops != null) headlineText else secondaryText
                }
                if (subLine.isNotBlank()) {
                    Text(
                        subLine,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = trainMetricFont,
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFA7B0B9),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                modifier = anchors?.trailingModifier ?: Modifier,
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (heroMetric.subValue.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.value,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = trainHeroFont,
                                fontSize = 23.sp,
                                lineHeight = 23.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = accent,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = trainMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = accent.copy(alpha = 0.90f),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.subValue,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = trainHeroFont,
                                fontSize = 19.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.subUnit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = trainMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color(0xFFD5DCE4),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 1.dp),
                        )
                    }
                } else {
                    Text(
                        heroMetric.value,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = trainHeroFont,
                            fontSize = 31.sp,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = accent,
                        maxLines = 1,
                    )
                    if (heroMetric.unit.isNotBlank()) {
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = trainMetricFont,
                                fontSize = 12.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // --- LOWER TRAIN LCD ROUTE LINE DIAGRAM (Directly on surface, no outer card frame) ---
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Row 1: Departure time · Intermediate station callout · Arrival time
            // Placed directly above the rail so times sit right next to the line and never collide
            val timeStyle = MaterialTheme.typography.labelMedium.copy(
                fontFamily = trainMetricFont,
                fontSize = 12.sp,
                fontFeatureSettings = "tnum",
            )
            val calloutStyle = MaterialTheme.typography.labelMedium.copy(
                fontFamily = trainHeroFont,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().height(21.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                if (depTime.isNotBlank()) {
                    Text(
                        depTime,
                        style = timeStyle,
                        color = Color(0xFFDCE3EB),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
                if (arrTime.isNotBlank()) {
                    Text(
                        arrTime,
                        style = timeStyle,
                        color = Color(0xFFDCE3EB),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
                if (currentStation.isNotBlank()) {
                    val containerWidthPx = with(density) { maxWidth.toPx() }
                    val padXPx = with(density) { 11.dp.toPx() }
                    val trackWPx = (containerWidthPx - padXPx * 2f).coerceAtLeast(1f)
                    val anchorXPx = padXPx + trackWPx * animatedStationFrac
                    val measured = remember(currentStation, calloutStyle) {
                        textMeasurer.measure(currentStation, style = calloutStyle, maxLines = 1)
                    }
                    val depGuardPx = if (depTime.isNotBlank()) {
                        remember(depTime, timeStyle) {
                            textMeasurer.measure(depTime, style = timeStyle, maxLines = 1).size.width
                        } + with(density) { 6.dp.toPx() }
                    } else 0f
                    val arrGuardPx = if (arrTime.isNotBlank()) {
                        remember(arrTime, timeStyle) {
                            textMeasurer.measure(arrTime, style = timeStyle, maxLines = 1).size.width
                        } + with(density) { 6.dp.toPx() }
                    } else 0f
                    val horizontalPillPadPx = with(density) { 14.dp.toPx() }
                    val availMiddle = (containerWidthPx - depGuardPx - arrGuardPx).coerceAtLeast(1f)
                    val chipWidthPx = (measured.size.width + horizontalPillPadPx).coerceAtMost(availMiddle)
                    val minX = depGuardPx.coerceAtMost((containerWidthPx - chipWidthPx).coerceAtLeast(0f))
                    val maxX = (containerWidthPx - arrGuardPx - chipWidthPx).coerceAtLeast(minX)
                    val offsetX = (anchorXPx - chipWidthPx / 2f).coerceIn(minX, maxX).roundToInt()

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset { IntOffset(offsetX, 0) }
                            .widthIn(max = with(density) { availMiddle.toDp() })
                            .clip(RoundedCornerShape(7.dp))
                            .background(lerp(Color(0xFF13171D), accent, 0.22f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            currentStation,
                            style = calloutStyle,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Row 3: Thick Colored Line Bar + Distinct Station Marker Shapes
            // Regular stops: circles (filled=passed, hollow=upcoming) — always drawn, never hidden
            // Alighting destination: crisp rounded-square terminal station box
            // Current location: larger glowing rounded diamond overlaid cleanly on top of any station mark
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val padX = 11.dp.toPx()
                val cy = size.height / 2f
                val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
                val currentX = padX + trackW * clampedProgress
                val railStroke = 7.5.dp.toPx()
                val upcomingRailColor = lerp(Color(0xFF0D1610), accent, 0.44f)
                val passedCoreColor = lerp(accent, Color(0xFF142419), 0.28f)
                val darkBg = Color(0xFF0A0C0E)

                // Full remaining rail + bright traveled rail
                drawLine(
                    upcomingRailColor,
                    Offset(padX, cy),
                    Offset(padX + trackW, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    accent,
                    Offset(padX, cy),
                    Offset(currentX, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )

                val step = if (nodeCount > 1) trackW / (nodeCount - 1) else trackW

                // Subtle target-station ring highlight matching the callout above
                if (targetStationIndex != null && targetStationIndex in 0 until nodeCount) {
                    val targetX = padX + step * targetStationIndex
                    drawCircle(accent.copy(alpha = 0.26f), radius = 10.dp.toPx(), center = Offset(targetX, cy))
                }

                // 1) All regular circular stations (never hidden when overlapped by current marker)
                for (i in 0 until nodeCount - 1) {
                    val x = padX + step * i
                    val passed = x <= currentX
                    val r = 6.dp.toPx()
                    if (passed) {
                        drawCircle(accent, radius = r, center = Offset(x, cy))
                        drawCircle(passedCoreColor, radius = 3.dp.toPx(), center = Offset(x, cy))
                    } else {
                        drawCircle(darkBg, radius = r, center = Offset(x, cy))
                        drawCircle(accent, radius = r, center = Offset(x, cy), style = Stroke(width = 2.6.dp.toPx()))
                    }
                }

                // 2) Alighting / Destination station marker — Rounded-Square Terminal Box
                val destX = padX + trackW
                val destSize = 14.5.dp.toPx()
                val destHalf = destSize / 2f
                val destCorner = CornerRadius(4.2.dp.toPx(), 4.2.dp.toPx())
                drawRoundRect(
                    color = darkBg,
                    topLeft = Offset(destX - destHalf, cy - destHalf),
                    size = Size(destSize, destSize),
                    cornerRadius = destCorner,
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(destX - destHalf, cy - destHalf),
                    size = Size(destSize, destSize),
                    cornerRadius = destCorner,
                    style = Stroke(width = 2.8.dp.toPx()),
                )
                val destInner = 5.2.dp.toPx()
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(destX - destInner / 2f, cy - destInner / 2f),
                    size = Size(destInner, destInner),
                    cornerRadius = CornerRadius(1.6.dp.toPx(), 1.6.dp.toPx()),
                )

                // 3) Current Location ("Now") marker — Larger Glowing Rounded Diamond (45° Squircle)
                val nowCenter = Offset(currentX, cy)
                drawCircle(accent.copy(alpha = 0.24f), radius = 12.5.dp.toPx(), center = nowCenter)
                rotate(degrees = 45f, pivot = nowCenter) {
                    val outerSize = 14.5.dp.toPx()
                    val outerHalf = outerSize / 2f
                    drawRoundRect(
                        color = lerp(accent, Color.White, 0.16f),
                        topLeft = Offset(nowCenter.x - outerHalf, nowCenter.y - outerHalf),
                        size = Size(outerSize, outerSize),
                        cornerRadius = CornerRadius(4.2.dp.toPx(), 4.2.dp.toPx()),
                    )
                    val innerSize = 7.4.dp.toPx()
                    val innerHalf = innerSize / 2f
                    drawRoundRect(
                        color = lerp(darkBg, accent, 0.34f),
                        topLeft = Offset(nowCenter.x - innerHalf, nowCenter.y - innerHalf),
                        size = Size(innerSize, innerSize),
                        cornerRadius = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx()),
                    )
                }
                drawCircle(Color.White, radius = 2.2.dp.toPx(), center = nowCenter)
            }

            // Row 4: Origin and Alighting station names (smoothly scale up when active)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    originStation,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = trainHeroFont,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (originEmphasized) Color.White else Color(0xFFD5DCE4),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            scaleX = originScale
                            scaleY = originScale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    destStation,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = trainHeroFont,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (destEmphasized) Color.White else Color(0xFFD5DCE4),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            scaleX = destScale
                            scaleY = destScale
                            transformOrigin = TransformOrigin(1f, 0.5f)
                        },
                )
            }
        }
    }
}

private val WalkBadgeBlue = Color(0xFF5372CE)
private val WalkTrackActive = Color(0xFF39A0DC)
private val WalkTrackRemaining = Color(0xFF14526E)
private val WalkOriginOuter = Color(0xFF6DD5FA)
private val WalkOriginInner = Color(0xFF4F9EDB)
private val WalkDestOuter = Color(0xFF4E5FC4)
private val WalkDestInner = Color(0xFF4EA6DB)
private val WalkAnchorOuter = Color(0xFFA284FA)
private val WalkAnchorInner = Color(0xFF7B4AC9)

private fun walkCompassDegrees(text: String): Float? {
    val s = text.lowercase()
    return when {
        s.contains("北東") || Regex("""\b(northeast|ne)\b""").containsMatchIn(s) -> -45f
        s.contains("南東") || Regex("""\b(southeast|se)\b""").containsMatchIn(s) -> 45f
        s.contains("南西") || Regex("""\b(southwest|sw)\b""").containsMatchIn(s) -> 135f
        s.contains("北西") || Regex("""\b(northwest|nw)\b""").containsMatchIn(s) -> -135f
        s.contains("東") || Regex("""\b(east|e)\b""").containsMatchIn(s) -> 0f
        s.contains("南") || Regex("""\b(south|s)\b""").containsMatchIn(s) -> 90f
        s.contains("西") || Regex("""\b(west|w)\b""").containsMatchIn(s) -> 180f
        s.contains("北") || Regex("""\b(north|n)\b""").containsMatchIn(s) -> -90f
        else -> null
    }
}

@Composable
private fun WalkCompassArrow(degrees: Float, tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        rotate(degrees = degrees + 90f, pivot = Offset(cx, cy)) {
            val path = Path().apply {
                moveTo(size.width * 0.5f, size.height * 0.85f)
                lineTo(size.width * 0.5f, size.height * 0.17f)
                moveTo(size.width * 0.28f, size.height * 0.39f)
                lineTo(size.width * 0.5f, size.height * 0.17f)
                lineTo(size.width * 0.72f, size.height * 0.39f)
            }
            drawPath(
                path = path,
                color = tint,
                style = Stroke(
                    width = size.minDimension * 0.13f,
                    cap = StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
private fun BentoWalkBody(
    nav: NavigationState,
    @Suppress("UNUSED_PARAMETER") accent: Color,
    @Suppress("UNUSED_PARAMETER") heroTint: Color,
    smoothProgress: Float,
    @Suppress("UNUSED_PARAMETER") waveAmp: Float,
    anchors: IslandDetailAnchors?,
    fontOptions: FontStyleOptions,
    directionIcon: @Composable (NavigationManeuver, Color, Modifier) -> Unit,
    @Suppress("UNUSED_PARAMETER") modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val compactSecondary = if (nav.demo) nav.compactSecondary else localizeNavigationText(localCtx, nav.compactSecondary, compact = true)
    val direction = nav.maneuver.directionLabelRes?.let { stringResource(it) }
    val actionTitle = nav.placeName.trim().ifBlank { direction.orEmpty().ifBlank { stringResource(R.string.walking) } }
    val distanceText = nav.drivingDistances.next.ifBlank {
        extractTrainDistance(secondaryText, nav).ifBlank { compactSecondary }
    }
    val heroMetric = extractTrainHeroMetric(nav, headlineText, secondaryText, compactSecondary, localCtx)
    val depTime = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arrTime = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    val clampedProgress = smoothProgress.coerceIn(0f, 1f)
    val originLabel = nav.originCode.ifBlank {
        if (nav.demo) stringResource(R.string.demo_nav_walk_origin) else ""
    }
    val destLabel = nav.destinationCode.ifBlank {
        if (nav.demo) stringResource(R.string.demo_nav_walk_dest)
        else extractTrainDestinationStation(nav.placeName, fallback = "")
    }
    val walkHeroFont = NavigationExpressiveFonts.walkHero(fontOptions)
    val walkMetricFont = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Walk)
    val walkTimeFont = NavigationExpressiveFonts.walkTime(fontOptions)
    val compassDeg = walkCompassDegrees(actionTitle)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // --- UPPER HERO ROW (Adapted from BentoTrainBody: Direction Badge + Action/Distance + Remaining Time) ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(WalkBadgeBlue)
                    .then(anchors?.leadingModifier ?: Modifier),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    compassDeg != null -> WalkCompassArrow(
                        degrees = compassDeg,
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .semantics { contentDescription = actionTitle },
                    )
                    direction != null -> directionIcon(
                        nav.maneuver,
                        Color.White,
                        Modifier.size(28.dp).semantics { contentDescription = direction },
                    )
                    else -> WalkCompassArrow(
                        degrees = -90f,
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .semantics { contentDescription = actionTitle },
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                overflowText(
                    actionTitle,
                    MaterialTheme.typography.titleMedium.copy(
                        fontFamily = walkHeroFont,
                        fontSize = 18.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    Color.White,
                )
                if (distanceText.isNotBlank()) {
                    Text(
                        distanceText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = walkMetricFont,
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFA7B0B9),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                modifier = anchors?.trailingModifier ?: Modifier,
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (heroMetric.subValue.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.value,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = walkHeroFont,
                                fontSize = 23.sp,
                                lineHeight = 23.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = WalkBadgeBlue,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = walkMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = WalkBadgeBlue.copy(alpha = 0.90f),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            heroMetric.subValue,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = walkHeroFont,
                                fontSize = 19.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            heroMetric.subUnit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = walkMetricFont,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color(0xFFD5DCE4),
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 1.dp),
                        )
                    }
                } else {
                    Text(
                        heroMetric.value,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = walkHeroFont,
                            fontSize = 31.sp,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = WalkBadgeBlue,
                        maxLines = 1,
                    )
                    if (heroMetric.unit.isNotBlank()) {
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = walkMetricFont,
                                fontSize = 12.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // --- LOWER ROUTE LINE DIAGRAM (Directly on surface, flower-shaped purple current anchor) ---
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (depTime.isNotBlank() || arrTime.isNotBlank()) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = walkTimeFont,
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(depTime, style = timeStyle, color = Color(0xFFDCE3EB), maxLines = 1)
                    Text(arrTime, style = timeStyle, color = Color(0xFFDCE3EB), maxLines = 1)
                }
            }

            // Row 2: Track + Endpoints + Purple Glowing Rounded Diamond Current Location Marker (adapted from BentoTrainBody)
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val padX = 11.dp.toPx()
                val cy = size.height / 2f
                val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
                val currentX = padX + trackW * clampedProgress
                val railStroke = 7.5.dp.toPx()
                val darkBg = Color(0xFF0A0C0E)

                drawLine(
                    color = WalkTrackRemaining,
                    start = Offset(padX, cy),
                    end = Offset(padX + trackW, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = WalkTrackActive,
                    start = Offset(padX, cy),
                    end = Offset(currentX, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )
                // Origin node
                drawCircle(WalkOriginOuter, radius = 7.5.dp.toPx(), center = Offset(padX, cy))
                drawCircle(WalkOriginInner, radius = 4.dp.toPx(), center = Offset(padX, cy))
                // Destination node
                val destX = padX + trackW
                drawCircle(WalkDestOuter, radius = 7.5.dp.toPx(), center = Offset(destX, cy))
                drawCircle(WalkDestInner, radius = 4.dp.toPx(), center = Offset(destX, cy))

                // Current Location ("Now") marker — Train's Glowing Rounded Diamond (45° Squircle) in Purple
                val nowCenter = Offset(currentX, cy)
                drawCircle(WalkAnchorOuter.copy(alpha = 0.24f), radius = 12.5.dp.toPx(), center = nowCenter)
                rotate(degrees = 45f, pivot = nowCenter) {
                    val outerSize = 14.5.dp.toPx()
                    val outerHalf = outerSize / 2f
                    drawRoundRect(
                        color = lerp(WalkAnchorOuter, Color.White, 0.16f),
                        topLeft = Offset(nowCenter.x - outerHalf, nowCenter.y - outerHalf),
                        size = Size(outerSize, outerSize),
                        cornerRadius = CornerRadius(4.2.dp.toPx(), 4.2.dp.toPx()),
                    )
                    val innerSize = 7.4.dp.toPx()
                    val innerHalf = innerSize / 2f
                    drawRoundRect(
                        color = lerp(darkBg, WalkAnchorInner, 0.55f),
                        topLeft = Offset(nowCenter.x - innerHalf, nowCenter.y - innerHalf),
                        size = Size(innerSize, innerSize),
                        cornerRadius = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx()),
                    )
                }
                drawCircle(Color.White, radius = 2.2.dp.toPx(), center = nowCenter)
            }

            if (originLabel.isNotBlank() || destLabel.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        originLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = walkHeroFont,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        destLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = walkHeroFont,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private val CarBadgeGreen = Color(0xFF1F9D55)
private val CarTrackActive = Color(0xFF34C77B)
private val CarTrackRemaining = Color(0xFF134A2E)
private val CarOriginOuter = Color(0xFF7AE8AE)
private val CarOriginInner = Color(0xFF2FA866)
private val CarDestOuter = Color(0xFF1E874B)
private val CarDestInner = Color(0xFF66DBA0)
private val CarAnchorOuter = Color(0xFF5AE89C)
private val CarAnchorInner = Color(0xFF15693A)

@Composable
private fun BentoCarBody(
    nav: NavigationState,
    @Suppress("UNUSED_PARAMETER") accent: Color,
    @Suppress("UNUSED_PARAMETER") heroTint: Color,
    smoothProgress: Float,
    reduced: Boolean,
    anchors: IslandDetailAnchors?,
    fontOptions: FontStyleOptions,
    directionIcon: @Composable (NavigationManeuver, Color, Modifier) -> Unit,
    @Suppress("UNUSED_PARAMETER") modeGlyph: @Composable (NavigationTransportMode, Modifier, Color, Color) -> Unit,
    overflowText: @Composable (String, TextStyle, Color) -> Unit,
    onOpenMaps: () -> Unit,
) {
    val localCtx = LocalContext.current
    val headlineText = (if (nav.demo) nav.headline else localizeNavigationText(localCtx, nav.headline))
        .ifBlank { if (nav.demo) nav.compactText else localizeNavigationText(localCtx, nav.compactText, compact = true) }
    val secondaryText = if (nav.demo) nav.secondaryMetric else localizeNavigationText(localCtx, nav.secondaryMetric)
    val compactSecondary = if (nav.demo) nav.compactSecondary else localizeNavigationText(localCtx, nav.compactSecondary, compact = true)
    val direction = nav.maneuver.directionLabelRes?.let { stringResource(it) }
    val route = nav.routeBadge
    val actionTitle = nav.placeName.trim().ifBlank { direction.orEmpty().ifBlank { stringResource(R.string.driving) } }
    val nextDist = nav.drivingDistances.next.ifBlank {
        extractTrainDistance(secondaryText, nav).ifBlank { compactSecondary }
    }
    val subLine = listOf(nextDist, headlineText)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
    val heroMetric = extractTrainHeroMetric(nav, headlineText, secondaryText, compactSecondary, localCtx)
    val depTime = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arrTime = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    val clampedProgress = smoothProgress.coerceIn(0f, 1f)
    val originLabel = nav.originCode.ifBlank {
        if (nav.demo) stringResource(R.string.demo_nav_car_origin_tokyo_ic) else ""
    }
    val destLabel = nav.destinationCode.ifBlank {
        if (nav.demo) stringResource(R.string.demo_nav_car_dest_yokohama)
        else extractTrainDestinationStation(nav.placeName, fallback = "")
    }
    val carHeroFont = NavigationExpressiveFonts.carHero(fontOptions)
    val carMetricFont = NavigationExpressiveFonts.metricPill(fontOptions, NavigationTransportMode.Car)
    val compassDeg = walkCompassDegrees(actionTitle)

    val maneuverPop = remember { Animatable(1f) }
    val motionOptions by IslandMotionPreferences.options.collectAsState()
    LaunchedEffect(nav.maneuver, reduced) {
        if (!reduced) {
            maneuverPop.snapTo(0.84f)
            maneuverPop.animateTo(1f, motionOptions.configFor(IslandMotionSlot.ControlsAndShapes).toSpatialSpec(250))
        } else {
            maneuverPop.snapTo(1f)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !nav.demo, onClickLabel = stringResource(R.string.open_maps), onClick = onOpenMaps),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // --- UPPER HERO ROW (Adapted from BentoWalkBody in Green Theme + Road Sign on Top Right) ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .graphicsLayer { scaleX = maneuverPop.value; scaleY = maneuverPop.value }
                    .clip(RoundedCornerShape(12.dp))
                    .background(CarBadgeGreen)
                    .then(anchors?.leadingModifier ?: Modifier),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    compassDeg != null -> WalkCompassArrow(
                        degrees = compassDeg,
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .semantics { contentDescription = actionTitle },
                    )
                    direction != null -> directionIcon(
                        nav.maneuver,
                        Color.White,
                        Modifier.size(28.dp).semantics { contentDescription = direction },
                    )
                    else -> WalkCompassArrow(
                        degrees = -90f,
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .semantics { contentDescription = actionTitle },
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                overflowText(
                    actionTitle,
                    MaterialTheme.typography.titleMedium.copy(
                        fontFamily = carHeroFont,
                        fontSize = 18.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    Color.White,
                )
                if (subLine.isNotBlank()) {
                    Text(
                        subLine,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = carMetricFont,
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color(0xFFA7B0B9),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                modifier = anchors?.trailingModifier ?: Modifier,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (route != null && route.code.isNotBlank()) {
                    NavigationRouteMark(route, 44f, expanded = true)
                } else {
                    Text(
                        heroMetric.value,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = carHeroFont,
                            fontSize = 31.sp,
                            lineHeight = 31.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = CarBadgeGreen,
                        maxLines = 1,
                    )
                    if (heroMetric.unit.isNotBlank()) {
                        Text(
                            heroMetric.unit,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = carMetricFont,
                                fontSize = 12.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // --- LOWER ROUTE LINE DIAGRAM (Green Theme, 0%..100% Track + Glowing Diamond Anchor) ---
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (depTime.isNotBlank() || arrTime.isNotBlank()) {
                val timeStyle = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = carMetricFont,
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(depTime, style = timeStyle, color = Color(0xFFDCE3EB), maxLines = 1)
                    Text(arrTime, style = timeStyle, color = Color(0xFFDCE3EB), maxLines = 1)
                }
            }

            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val padX = 11.dp.toPx()
                val cy = size.height / 2f
                val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
                val currentX = padX + trackW * clampedProgress
                val railStroke = 7.5.dp.toPx()
                val darkBg = Color(0xFF0A0C0E)

                drawLine(
                    color = CarTrackRemaining,
                    start = Offset(padX, cy),
                    end = Offset(padX + trackW, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = CarTrackActive,
                    start = Offset(padX, cy),
                    end = Offset(currentX, cy),
                    strokeWidth = railStroke,
                    cap = StrokeCap.Round,
                )
                // Origin node
                drawCircle(CarOriginOuter, radius = 7.5.dp.toPx(), center = Offset(padX, cy))
                drawCircle(CarOriginInner, radius = 4.dp.toPx(), center = Offset(padX, cy))
                // Destination node
                val destX = padX + trackW
                drawCircle(CarDestOuter, radius = 7.5.dp.toPx(), center = Offset(destX, cy))
                drawCircle(CarDestInner, radius = 4.dp.toPx(), center = Offset(destX, cy))

                // Current Location ("Now") marker — Glowing Rounded Diamond (45° Squircle) in Green
                val nowCenter = Offset(currentX, cy)
                drawCircle(CarAnchorOuter.copy(alpha = 0.24f), radius = 12.5.dp.toPx(), center = nowCenter)
                rotate(degrees = 45f, pivot = nowCenter) {
                    val outerSize = 14.5.dp.toPx()
                    val outerHalf = outerSize / 2f
                    drawRoundRect(
                        color = lerp(CarAnchorOuter, Color.White, 0.16f),
                        topLeft = Offset(nowCenter.x - outerHalf, nowCenter.y - outerHalf),
                        size = Size(outerSize, outerSize),
                        cornerRadius = CornerRadius(4.2.dp.toPx(), 4.2.dp.toPx()),
                    )
                    val innerSize = 7.4.dp.toPx()
                    val innerHalf = innerSize / 2f
                    drawRoundRect(
                        color = lerp(darkBg, CarAnchorInner, 0.55f),
                        topLeft = Offset(nowCenter.x - innerHalf, nowCenter.y - innerHalf),
                        size = Size(innerSize, innerSize),
                        cornerRadius = CornerRadius(2.2.dp.toPx(), 2.2.dp.toPx()),
                    )
                }
                drawCircle(Color.White, radius = 2.2.dp.toPx(), center = nowCenter)
            }

            if (originLabel.isNotBlank() || destLabel.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        originLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = carHeroFont,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        destLabel,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = carHeroFont,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = Color.White,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoMiniMetric(label: String, value: String, fontFamily: FontFamily) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF9EA8B8), maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFamily = fontFamily, fontFeatureSettings = "tnum"),
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun BentoTimeEndpointsRow(
    nav: NavigationState,
    accent: Color,
    fontFamily: FontFamily,
) {
    val dep = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arr = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    if (dep.isBlank() && arr.isBlank()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dep.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    dep,
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFamily = fontFamily, fontFeatureSettings = "tnum"),
                    color = Color(0xFFE4E8EF),
                    maxLines = 1,
                )
                Text(stringResource(R.string.nav_departure), style = MaterialTheme.typography.labelSmall, color = Color(0xFF919AA8))
            }
        } else Spacer(Modifier.width(1.dp))
        if (dep.isNotBlank() && arr.isNotBlank()) {
            Text("→", style = MaterialTheme.typography.labelSmall, color = accent.copy(alpha = 0.72f))
        }
        if (arr.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                Text(
                    arr,
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFamily = fontFamily, fontFeatureSettings = "tnum"),
                    color = Color.White,
                    maxLines = 1,
                )
                Text(stringResource(R.string.nav_arrival), style = MaterialTheme.typography.labelSmall, color = accent)
            }
        }
    }
}

@Composable
private fun BentoNavigationActionBar(
    demo: Boolean,
    accent: Color,
    onOpenMaps: () -> Unit,
    onStop: () -> Unit,
) {
    if (demo) {
        Button(
            onClick = onStop,
            shapes = ButtonDefaults.shapes(
                shape = RoundedCornerShape(20.dp),
                pressedShape = RoundedCornerShape(12.dp),
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = BentoStopBg,
                contentColor = BentoStopInk,
            ),
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier.fillMaxWidth().height(40.dp),
        ) {
            Text(stringResource(R.string.stop_display_test), style = MaterialTheme.typography.labelLargeEmphasized)
        }
        return
    }
    // M3E Connected Split Button Pair: Open Maps (primary tonal) + Stop (compact coral tonal)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onOpenMaps,
            shapes = ButtonDefaults.shapes(
                shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 8.dp, bottomEnd = 8.dp),
                pressedShape = RoundedCornerShape(12.dp),
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = lerp(Color(0xFF242730), accent, 0.22f),
                contentColor = Color.White,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f).height(40.dp),
        ) {
            Text(stringResource(R.string.open_maps), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
        }
        Button(
            onClick = onStop,
            shapes = ButtonDefaults.shapes(
                shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 20.dp, bottomEnd = 20.dp),
                pressedShape = RoundedCornerShape(12.dp),
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = BentoStopBg,
                contentColor = BentoStopInk,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            modifier = Modifier.height(40.dp),
        ) {
            Text(stringResource(R.string.end), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
        }
    }
}

private fun bentoRouteReadout(nav: NavigationState, direction: String?): String {
    val route = nav.routeBadge
    val place = nav.placeName.ifBlank { direction.orEmpty() }
    return if (route != null && !place.contains(route.label)) {
        listOf(route.label, place).filter(String::isNotBlank).joinToString(" · ")
    } else place
}

@Composable
internal fun NavigationStyleSettingsPanel(
    prefs: SharedPreferences,
    onPreviewMode: (NavigationTransportMode) -> Unit,
) {
    val selectedStyle by NavigationStylePreferences.style.collectAsState()
    val scheme = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = stringResource(R.string.nav_style_title),
                subtitle = stringResource(R.string.nav_style_subtitle),
            )
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (option in NavigationLayoutStyle.entries) {
                    val selected = option == selectedStyle
                    val radius by animateDpAsState(if (selected) 24.dp else 14.dp, expressiveSpatialSpec<Dp>(), label = "navStyleShape")
                    val bg by animateColorAsState(
                        if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
                        expressiveEffectsSpec<Color>(), label = "navStyleBg",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius))
                            .background(bg)
                            .selectable(selected, role = Role.RadioButton, onClick = {
                                NavigationStylePreferences.setStyle(prefs, option)
                            })
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    stringResource(option.labelRes),
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                                )
                                Text(
                                    stringResource(option.descriptionRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) scheme.onSecondaryContainer.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Icon(Symbols.CheckCircle, null, Modifier.size(20.dp), tint = scheme.primary)
                            }
                        }
                        // Mini architectural schematic preview comparing Bento vs Classic
                        NavigationLayoutSchematic(option, scheme.primary)
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = stringResource(R.string.nav_style_preview_title),
                subtitle = stringResource(R.string.nav_style_preview_subtitle),
            )
            val modes = listOf(
                NavigationTransportMode.Flight to R.string.flight,
                NavigationTransportMode.Shinkansen to R.string.bullet_train,
                NavigationTransportMode.Train to R.string.train,
                NavigationTransportMode.Bus to R.string.bus,
                NavigationTransportMode.Walk to R.string.walking,
                NavigationTransportMode.Car to R.string.driving,
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                modes.forEachIndexed { index, (mode, labelRes) ->
                    SegmentedActionItem(
                        title = stringResource(labelRes),
                        subtitle = stringResource(selectedStyle.labelRes),
                        badge = null,
                        positive = false,
                        onClick = { onPreviewMode(mode) },
                        index = index,
                        count = modes.size,
                        icon = Symbols.PlayArrow,
                    )
                }
            }
        }
    }
}

@Composable
private fun NavigationLayoutSchematic(style: NavigationLayoutStyle, accent: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(74.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF141519),
    ) {
        if (style == NavigationLayoutStyle.ExpressiveBento) {
            Column(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.width(26.dp).fillMaxHeight().background(accent, RoundedCornerShape(8.dp)))
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF242832), RoundedCornerShape(10.dp)))
                }
                Box(Modifier.fillMaxWidth().height(10.dp).background(Color(0xFF1C1F27), CircleShape))
                Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(accent.copy(alpha = 0.35f), RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 3.dp, bottomEnd = 3.dp)))
                    Box(Modifier.width(34.dp).fillMaxHeight().background(BentoStopBg, RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)))
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.width(74.dp).height(12.dp).background(Color(0xFFDFE3EC), CircleShape))
                    Box(Modifier.width(42.dp).height(12.dp).background(Color(0xFF282C35), CircleShape))
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(accent.copy(alpha = 0.7f), CircleShape))
                Box(Modifier.fillMaxWidth().height(14.dp).background(Color(0xFF2A2A2E), CircleShape))
            }
        }
    }
}
