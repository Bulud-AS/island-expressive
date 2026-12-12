package jp.bulud.island

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val home = SettingsDestination(IslandTab.Home)
private val design = SettingsDestination(IslandTab.Design)
private val music = design.copy(design = DesignCategory.Music)
private enum class SimpleLayer { Index, Page }
private val LocalMenuBlur = staticCompositionLocalOf<List<BlurEffect>> { emptyList() }

@Composable
private fun MenuEffects(content: @Composable () -> Unit) {
    val performance by PerformancePreferences.mode.collectAsState()
    val enabled = android.os.Build.VERSION.SDK_INT >= 31 && performance.allowBlur && !LocalReducedMotion.current
    val density = LocalDensity.current.density
    val levels = remember(enabled, density) {
        if (!enabled) emptyList() else List(8) { i ->
            val radius = (i + 1) * .32f * density
            BlurEffect(radius * .72f, radius, TileMode.Decal)
        }
    }
    CompositionLocalProvider(LocalMenuBlur provides levels, content = content)
}

internal fun Modifier.simpleRule(ink: Color, strength: Float = .115f) = drawBehind {
    val y = size.height - .5f
    drawLine(ink.copy(alpha = strength), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
}


@Composable
internal fun SimpleSettings(
    destination: SettingsDestination,
    dark: Boolean,
    active: Boolean,
    onToggleOverlay: (Boolean) -> Unit,
    onNavigate: (SettingsDestination) -> Unit,
    onExpressive: () -> Unit,
    dimensions: List<Float>,
    onDimension: (Int, Float) -> Unit,
    content: @Composable (SettingsDestination) -> Unit,
) {
    val paper = if (dark) Color(0xFF121214) else Color(0xFFF7F7FA)
    val ink = if (dark) Color.White else Color(0xFF18181B)
    val reduced = LocalReducedMotion.current
    var layer by rememberSaveable { mutableStateOf(SimpleLayer.Index) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var musicScroll by rememberSaveable { mutableIntStateOf(0) }
    var indexScroll by rememberSaveable { mutableIntStateOf(0) }
    var categoryScroll by rememberSaveable { mutableIntStateOf(0) }
    val musicDetail = destination.design in musicLinks
    val inDetail = layer == SimpleLayer.Page && destination.design != DesignCategory.Overview
    var advancedSize by rememberSaveable(destination.design) { mutableStateOf(false) }
    var sizeScroll by rememberSaveable { mutableIntStateOf(0) }
    fun moveTo(offset: Int) {
        scope.launch {
            withFrameNanos { }
            if (reduced) scroll.scrollTo(offset)
            else scroll.animateScrollTo(offset, tween(315, easing = RevealCurve))
        }
    }
    fun back() {
        if (advancedSize) {
            advancedSize = false
            moveTo(sizeScroll)
        } else if (musicDetail) {
            onNavigate(music)
            moveTo(musicScroll)
        } else if (inDetail) {
            onNavigate(design)
            moveTo(categoryScroll)
        } else {
            layer = SimpleLayer.Index
            onNavigate(home)
            moveTo(indexScroll)
        }
    }
    val expanded = layer != SimpleLayer.Index
    BackHandler(expanded) { back() }
    val goBack by rememberUpdatedState(newValue = { back() })
    val fade by animateFloatAsState(if (expanded) .085f else 1f,
        tween(if (reduced) 0 else 245), label = "menuInk")
    MenuEffects {
        Box(Modifier.fillMaxSize().background(paper).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                val viewport = constraints.maxHeight
                val origin = remember { FloatArray(1) }
                fun focus(rowTop: () -> Float) {
                    // The row can move up as the previous section collapses above it.
                    val anchor = (rowTop() - origin[0]).coerceIn(viewport * .18f, viewport * .39f)
                    scope.launch {
                        scroll.scroll {
                            val start = withFrameNanos { it }
                            var previous = 0f
                            do {
                                val now = withFrameNanos { it }
                                val fraction = if (reduced) 1f else ((now - start) / 430_000_000f).coerceIn(0f, 1f)
                                val progress = RevealCurve.transform(fraction)
                                val weight = if (fraction == 1f) 1f else
                                    ((progress - previous) / (1f - previous).coerceAtLeast(.001f)).coerceIn(.12f, 1f)
                                scrollBy((rowTop() - origin[0] - anchor) * weight)
                                previous = progress
                            } while (fraction < 1f)
                        }
                    }
                }
                Column(Modifier.fillMaxSize().onGloballyPositioned { origin[0] = it.positionInWindow().y }
                    .pointerInput(expanded) {
                        if (!expanded) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var zoom = 1f
                            do {
                                val event = awaitPointerEvent()
                                zoom *= event.calculateZoom()
                                if (zoom < .73f) { goBack(); break }
                            } while (event.changes.any { it.pressed })
                        }
                    }) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Island Expressive", Modifier.weight(1f).graphicsLayer { alpha = fade }.revealLine(0),
                            color = ink, fontSize = 24.sp, letterSpacing = (-.9).sp)
                    }
                    val pages = listOf(design, SettingsDestination(IslandTab.Connect),
                        SettingsDestination(IslandTab.General), SettingsDestination(IslandTab.Debug))
                    val parent = if (inDetail) design else destination
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(top = 28.dp, bottom = 24.dp)) {
                        pages.forEachIndexed { row, target ->
                            val chosen = layer == SimpleLayer.Page && parent == target
                            InlineEntry(stringResource(target.title), ink, chosen, expanded, row,
                                onOpen = { y ->
                                    if (!expanded) indexScroll = scroll.value
                                    layer = SimpleLayer.Page
                                    onNavigate(target)
                                    focus(y)
                                }) {
                                SimplePaper(dark, ink, paper) {
                                    when (target) {
                                        design -> Column {
                                            designLinks.forEachIndexed { index, category ->
                                                val child = design.copy(design = category)
                                                val selected = destination == child || (child == music && musicDetail)
                                                InlineEntry(stringResource(category.label), ink, selected,
                                                    inDetail, index, onOpen = { y ->
                                                        if (!inDetail) categoryScroll = scroll.value
                                                        onNavigate(child)
                                                        focus(y)
                                                    }) {
                                                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                                        if (category == DesignCategory.Geometry && !advancedSize) {
                                                            SimpleDimensions(dimensions, onDimension, ink) {
                                                                sizeScroll = scroll.value
                                                                advancedSize = true
                                                                moveTo(categoryScroll)
                                                            }
                                                        } else if (child == music) {
                                                            musicLinks.forEachIndexed { i, section ->
                                                                val sub = design.copy(design = section)
                                                                InlineEntry(stringResource(section.label), ink,
                                                                    destination == sub, musicDetail, i, onOpen = { y ->
                                                                        if (!musicDetail) musicScroll = scroll.value
                                                                        onNavigate(sub)
                                                                        focus(y)
                                                                    }) {
                                                                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content(sub) }
                                                                }
                                                            }
                                                        } else content(child)
                                                    }
                                                }
                                            }
                                        }
                                        else -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content(target) }
                                    }
                                }
                            }
                        }
                    }
                    Crossfade(targetState = expanded, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                        animationSpec = tween(if (reduced) 0 else 180), label = "simpleFooter") { showBack ->
                        if (showBack) {
                            val parentTitle = when {
                                advancedSize -> stringResource(R.string.position_and_size)
                                musicDetail -> stringResource(music.title)
                                inDetail -> stringResource(design.title)
                                else -> "Island Expressive"
                            }
                            val backLabel = stringResource(R.string.back)
                            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = backLabel) { back() }
                                .heightIn(min = 60.dp).padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("←  $backLabel", Modifier.background(ink, RoundedCornerShape(50))
                                    .padding(horizontal = 16.dp, vertical = 8.dp), color = paper,
                                    fontSize = 16.sp, lineHeight = 21.sp)
                                Text(parentTitle, Modifier.weight(1f), color = ink.copy(alpha = .66f),
                                    fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).toggleable(active, role = Role.Switch, onValueChange = onToggleOverlay)
                                    .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Box(Modifier.size(30.dp, 18.dp).background(ink.copy(alpha = if (active) 1f else .18f),
                                        RoundedCornerShape(50)).padding(3.dp),
                                        contentAlignment = if (active) Alignment.CenterEnd else Alignment.CenterStart) {
                                        Box(Modifier.size(12.dp).background(if (active) paper else ink, RoundedCornerShape(50)))
                                    }
                                    Text(stringResource(R.string.show_island), color = ink.copy(alpha = .72f),
                                        fontSize = 14.sp, lineHeight = 18.sp)
                                }
                                Text("Expressive ↗", Modifier.clickable(onClick = onExpressive).padding(vertical = 16.dp),
                                    color = ink, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val musicLinks = listOf(DesignCategory.Album, DesignCategory.Lyrics, DesignCategory.Spectrum)
private val designLinks = listOf(DesignCategory.Appearance, DesignCategory.Typography, DesignCategory.Geometry,
    DesignCategory.Motion, DesignCategory.Music, DesignCategory.Maps, DesignCategory.Clock, DesignCategory.Payment)
private val RevealCurve = CubicBezierEasing(.2f, .8f, .2f, 1f)

@Composable
private fun InlineEntry(
    label: String, ink: Color, selected: Boolean, focused: Boolean, index: Int = 0,
    onOpen: (() -> Float) -> Unit, detail: @Composable () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val location = remember { FloatArray(1) }
    val effects = LocalMenuBlur.current
    val opacity by animateFloatAsState(if (focused && !selected) .36f else 1f,
        tween(if (reduced) 0 else if (focused) 210 else 340,
            delayMillis = if (reduced || focused) 0 else index.coerceAtMost(6) * 16,
            easing = RevealCurve), label = "neighborInk")
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    AnimatedContent(
        targetState = selected, contentAlignment = Alignment.TopStart,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { location[0] = it.positionInWindow().y },
        transitionSpec = {
            val duration = if (reduced) 0 else if (targetState) 410 else 340
            val enter = if (reduced) EnterTransition.None else
                fadeIn(tween(225, 45)) + slideInVertically(tween(320, easing = RevealCurve)) { if (targetState) offset else -offset / 2 }
            val exit = if (reduced) ExitTransition.None else fadeOut(tween(140)) + slideOutVertically(tween(165)) { -offset }
            (enter togetherWith exit).using(SizeTransform(clip = true) { _, _ -> tween(duration, easing = RevealCurve) })
        }, label = "inlineEntry",
    ) { showing ->
        if (showing) {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp)) { detail() }
        } else {
            val departure by transition.animateFloat(
                transitionSpec = { tween(if (reduced) 0 else 145) }, label = "menuDeparture",
            ) { if (it == EnterExitState.PostExit) 1f else 0f }
            Text(label, Modifier.fillMaxWidth().graphicsLayer {
                alpha = opacity
                val softness = maxOf(departure, (1f - opacity) * .18f)
                renderEffect = effects.getOrNull((softness * effects.size).roundToInt() - 1)
            }.revealLine(index)
                .clickable(enabled = !selected, role = Role.Button) { onOpen { location[0] } }
                .heightIn(min = 54.dp).padding(vertical = 8.dp),
                color = ink, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-1.1).sp)
        }
    }
}

@Composable
internal fun Modifier.revealLine(index: Int): Modifier {
    if (LocalReducedMotion.current) return this
    val effects = LocalMenuBlur.current
    val amount = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        amount.animateTo(1f, tween(355, index.coerceIn(0, 7) * 34, RevealCurve))
    }
    return graphicsLayer {
        val remaining = 1f - amount.value
        alpha = amount.value
        translationY = 9.dp.toPx() * remaining
        renderEffect = effects.getOrNull((remaining * effects.size).roundToInt() - 1)
    }
}

@Composable
private fun SimpleDimensions(values: List<Float>, change: (Int, Float) -> Unit, ink: Color, advanced: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    val ranges = listOf(64f..260f, 16f..80f, 0f..100f)
    val labels = listOf(R.string.idle_width, R.string.island_height, R.string.distance_from_top)
    Box(Modifier.fillMaxWidth().height(188.dp).revealLine(0), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.padding(top = values[2].dp).size(values[0].dp, values[1].dp)
            .background(ink, RoundedCornerShape(50)))
    }
    labels.forEachIndexed { index, id ->
        val label = stringResource(id)
        val phrase = stringResource(R.string.simple_dimension, label, values[index].roundToInt())
        val number = phrase.indexOf(values[index].roundToInt().toString()).coerceAtLeast(0)
        Text(buildAnnotatedString {
            append(phrase.take(number))
            withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Medium)) { append(phrase.drop(number)) }
        }, Modifier.fillMaxWidth().revealLine(index).simpleRule(ink).clickable { selected = if (selected == index) -1 else index }
            .heightIn(min = 50.dp).padding(vertical = 6.dp),
            color = ink.copy(alpha = .58f), fontSize = 25.sp, lineHeight = 32.sp)
        if (selected == index) {
            SimpleTrack(label, values[index], ranges[index], { change(index, it.roundToInt().toFloat()) },
                ink, "${values[index].roundToInt()} dp") { selected = -1 }
        }
    }
    Text(stringResource(R.string.advanced_settings) + " ↗",
        Modifier.clickable(onClick = advanced).padding(vertical = 18.dp), color = ink)
}
