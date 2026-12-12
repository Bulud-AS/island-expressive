@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection

internal val LocalSimple = staticCompositionLocalOf { false }

@Composable
internal fun SimplePaper(dark: Boolean, ink: Color, paper: Color, content: @Composable () -> Unit) {
    val muted = ink.copy(alpha = .64f)
    val tint = if (dark) Color(0xFF29292C) else Color(0xFFE6E6EA)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ink, onPrimary = paper, primaryContainer = paper, onPrimaryContainer = ink,
        secondary = ink, onSecondary = paper, secondaryContainer = tint, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = paper, tertiaryContainer = tint, onTertiaryContainer = ink,
        background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceVariant = tint, onSurfaceVariant = muted, surfaceTint = paper,
        surfaceContainerLowest = paper, surfaceContainerLow = paper, surfaceContainer = paper,
        surfaceContainerHigh = tint, surfaceContainerHighest = tint,
        outline = muted, outlineVariant = ink.copy(alpha = .16f),
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper,
    )
    fun type(size: Int) = TextStyle(fontSize = size.sp, lineHeight = (size + 5).sp,
        letterSpacing = (-.025 * size).sp, fontWeight = FontWeight.Normal)
    val typography = Typography(titleLarge = type(26), titleMedium = type(22), titleSmall = type(19),
        labelLarge = type(17), labelMedium = type(15), labelSmall = type(13),
        bodyLarge = type(19), bodyMedium = type(16), bodySmall = type(14))
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(LocalSimple provides true, LocalContentColor provides ink, content = content)
    }
}

@Composable
internal fun SimpleMark(checked: Boolean, ink: Color = MaterialTheme.colorScheme.onSurface) {
    val background by animateColorAsState(if (checked) ink else ink.copy(alpha = .10f),
        tween(if (LocalReducedMotion.current) 0 else 155), label = "simpleMark")
    Box(Modifier.size(52.dp, 32.dp).background(background, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) {
            val stroke = 1.7.dp.toPx()
            if (checked) {
                val color = if (ink == Color.White) Color.Black else Color.White
                val mid = Offset(size.width * .41f, size.height * .73f)
                drawLine(color, Offset(size.width * .17f, size.height * .49f), mid, stroke, StrokeCap.Round)
                drawLine(color, mid, Offset(size.width * .84f, size.height * .28f), stroke, StrokeCap.Round)
            } else drawLine(ink, Offset(size.width * .26f, center.y), Offset(size.width * .74f, center.y), stroke, StrokeCap.Round)
        }
    }
}

@Composable
internal fun SimpleLine(title: String, note: String?, modifier: Modifier = Modifier,
    value: String? = null, checked: Boolean? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(modifier.fillMaxWidth().simpleRule(ink, .09f).heightIn(min = 54.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-.5).sp,
                color = if (checked == false) ink.copy(alpha = .62f) else ink)
            if (!note.isNullOrBlank()) Text(note, color = ink.copy(alpha = .64f), fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (checked != null) SimpleMark(checked)
        else if (value != null) Text(value, Modifier.widthIn(max = 124.dp), color = ink, fontSize = 18.sp, lineHeight = 22.sp)
    }
}

@Composable
internal fun SimpleToggle(title: String, note: String, checked: Boolean, change: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SimpleLine(title, note, modifier.toggleable(checked, role = Role.Switch, onValueChange = change), checked = checked)
}

@Composable
internal fun <T> SimpleOptions(options: List<T>, selected: T, change: (T) -> Unit, label: @Composable (T) -> String) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        options.forEach { item ->
            SimpleOption(item == selected, { change(item) }) { Text(label(item)) }
        }
    }
}

@Composable
internal fun SimpleOption(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(modifier.selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides ink.copy(alpha = if (selected) 1f else .56f)) {
            ProvideTextStyle(MaterialTheme.typography.titleSmall) {
                if (selected) Text("● ", fontSize = 12.sp)
                label()
            }
        }
    }
}

@Composable
internal fun SettingsChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier) {
    if (LocalSimple.current) SimpleOption(selected, onClick, modifier, label)
    else FilterChip(selected = selected, onClick = onClick, label = label, modifier = modifier)
}

@Composable
internal fun SimpleScale(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    update: (Float) -> Unit, valueLabel: String, note: String? = null, enabled: Boolean = true, index: Int = 0) {
    var open by remember(label) { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    Column(Modifier.revealLine(index)) {
        SimpleLine(label, note, Modifier.clickable(enabled = enabled) { open = !open }, value = valueLabel)
        if (LocalReducedMotion.current) {
            if (open && enabled) SimpleTrack(label, value, range, update, ink, valueLabel) { open = false }
        } else AnimatedVisibility(visible = open && enabled) { SimpleTrack(label, value, range, update, ink, valueLabel) { open = false } }
    }
}

@Composable
internal fun SimpleTrack(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    update: (Float) -> Unit, ink: Color, valueLabel: String, done: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(verticalAlignment = Alignment.CenterVertically) {
        val applyLabel = stringResource(R.string.apply)
        Slider(value = value.coerceIn(range), onValueChange = update, valueRange = range,
        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
            contentDescription = label
            stateDescription = valueLabel
        },
        thumb = { Box(Modifier.size(5.dp, 28.dp).background(ink, RoundedCornerShape(3.dp))) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                repeat(41) { i ->
                    val f = i / 40f
                    val x = (if (rtl) 1f - f else f) * size.width
                    val h = if (i % 5 == 0) 8.dp.toPx() else 4.dp.toPx()
                    drawLine(ink.copy(alpha = if (f <= fraction) .92f else .25f),
                        Offset(x, center.y - h), Offset(x, center.y + h), 1.4.dp.toPx(), StrokeCap.Round)
                }
            }
        })
        Box(Modifier.heightIn(min = 48.dp).semantics { contentDescription = applyLabel }
            .clickable(role = Role.Button, onClick = done).padding(start = 12.dp),
            contentAlignment = Alignment.Center) { SimpleMark(true, ink) }
    }
}

@Composable
internal fun SimpleHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }.padding(top = 12.dp, bottom = 5.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp, lineHeight = 22.sp,
        letterSpacing = (-.35).sp)
}

internal enum class PressKind { Button, OutlinedButton, FilledTonalButton }

@Composable
internal fun SettingsPress(
    kind: PressKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shapes: ButtonShapes? = null,
    interactionSource: MutableInteractionSource? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalSimple.current) {
        val ink = MaterialTheme.colorScheme.onSurface
        val paper = MaterialTheme.colorScheme.surface
        val filled = kind == PressKind.Button
        val source = interactionSource ?: remember { MutableInteractionSource() }
        val pressed by source.collectIsPressedAsState()
        val reverse = filled != pressed
        val bg by animateColorAsState(if (reverse) ink else paper,
            tween(if (LocalReducedMotion.current) 0 else 95), label = "simpleButton")
        Box(modifier.heightIn(min = 48.dp).clickable(interactionSource = source, indication = null,
            enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
            Row(Modifier.background(if (enabled) bg else paper, RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides
                    (if (!enabled) ink.copy(alpha = .42f) else if (reverse) paper else ink)) {
                    ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
                }
            }
        }
        return
    }
    when (kind) {
        PressKind.Button -> if (shapes == null) Button(onClick, modifier, enabled,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
        else Button(onClick = onClick, modifier = modifier, enabled = enabled, shapes = shapes,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
        PressKind.OutlinedButton -> if (shapes == null) OutlinedButton(onClick, modifier, enabled,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
        else OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled, shapes = shapes,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
        PressKind.FilledTonalButton -> if (shapes == null) FilledTonalButton(onClick, modifier, enabled,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
        else FilledTonalButton(onClick = onClick, modifier = modifier, enabled = enabled, shapes = shapes,
            contentPadding = contentPadding, interactionSource = interactionSource, content = content)
    }
}
