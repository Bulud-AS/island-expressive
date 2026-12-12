@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Provides a unified monochrome (black / gray / white) Material 3 Expressive color scheme
 * with full tonal surface hierarchy and crisp contrast in both light and dark themes.
 */
internal fun islandColorScheme(dark: Boolean): ColorScheme {
    return if (dark) {
        darkColorScheme(
            primary = Color(0xFFE5E5E5),
            onPrimary = Color(0xFF171717),
            primaryContainer = Color(0xFF333333),
            onPrimaryContainer = Color(0xFFF2F2F2),
            secondary = Color(0xFFC6C6C6),
            onSecondary = Color(0xFF1F1F1F),
            secondaryContainer = Color(0xFF383838),
            onSecondaryContainer = Color(0xFFE8E8E8),
            tertiary = Color(0xFFA8A8A8),
            onTertiary = Color(0xFF1A1A1A),
            tertiaryContainer = Color(0xFF2C2C2C),
            onTertiaryContainer = Color(0xFFE2E2E2),
            background = Color(0xFF121212),
            onBackground = Color(0xFFEAEAEA),
            surface = Color(0xFF121212),
            onSurface = Color(0xFFEAEAEA),
            surfaceVariant = Color(0xFF3F3F3F),
            onSurfaceVariant = Color(0xFFAFAFAF),
            surfaceContainerLowest = Color(0xFF0A0A0A),
            surfaceContainerLow = Color(0xFF1A1A1A),
            surfaceContainer = Color(0xFF1F1F1F),
            surfaceContainerHigh = Color(0xFF282828),
            surfaceContainerHighest = Color(0xFF333333),
            outline = Color(0xFF8C8C8C),
            outlineVariant = Color(0xFF3F3F3F),
            inverseSurface = Color(0xFFEAEAEA),
            inverseOnSurface = Color(0xFF1F1F1F),
            inversePrimary = Color(0xFF2B2B2B),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF1C1C1C),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFE4E4E4),
            onPrimaryContainer = Color(0xFF141414),
            secondary = Color(0xFF4A4A4A),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFE6E6E6),
            onSecondaryContainer = Color(0xFF1C1C1C),
            tertiary = Color(0xFF666666),
            onTertiary = Color(0xFFFFFFFF),
            tertiaryContainer = Color(0xFFEDEDED),
            onTertiaryContainer = Color(0xFF1E1E1E),
            background = Color(0xFFFAFAFA),
            onBackground = Color(0xFF171717),
            surface = Color(0xFFFAFAFA),
            onSurface = Color(0xFF171717),
            surfaceVariant = Color(0xFFE2E2E2),
            onSurfaceVariant = Color(0xFF555555),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF3F3F3),
            surfaceContainer = Color(0xFFEEEEEE),
            surfaceContainerHigh = Color(0xFFE8E8E8),
            surfaceContainerHighest = Color(0xFFE0E0E0),
            outline = Color(0xFF757575),
            outlineVariant = Color(0xFFC8C8C8),
            inverseSurface = Color(0xFF2B2B2B),
            inverseOnSurface = Color(0xFFF2F2F2),
            inversePrimary = Color(0xFFE5E5E5),
            error = Color(0xFFBA1A1A),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFFDAD6),
            onErrorContainer = Color(0xFF410002),
        )
    }
}

/**
 * Returns Material 3 Expressive segmented list item shape:
 * outer corners are generously rounded, inner adjacent corners have tight radius.
 */
internal val LocalReducedMotion = compositionLocalOf { false }

@Composable
internal fun <T> expressiveSpatialSpec(): FiniteAnimationSpec<T> {
    if (LocalReducedMotion.current) return snap()
    val motionOptions by IslandMotionPreferences.options.collectAsState()
    return motionOptions.configFor(IslandMotionSlot.ControlsAndShapes).toSpatialSpec(baseDurationMs = 280)
}

@Composable
internal fun <T> expressiveEffectsSpec(): FiniteAnimationSpec<T> {
    if (LocalReducedMotion.current) return snap()
    val motionOptions by IslandMotionPreferences.options.collectAsState()
    return motionOptions.configFor(IslandMotionSlot.ControlsAndShapes).toEffectsSpec(baseDurationMs = 210)
}

/**
 * Returns a Material 3 Expressive segmented shape for cards in a stacked group:
 * outer corners are generously rounded, inner adjacent corners have tight radius.
 */
@Composable
internal fun segmentedShape(
    index: Int,
    count: Int,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 4.dp,
    pressed: Boolean = false,
): Shape {
    val effectiveOuter = if (pressed) (outerRadius - 4.dp).coerceAtLeast(12.dp) else outerRadius
    val effectiveInner = if (pressed) (innerRadius + 8.dp) else innerRadius
    val top = if (index == 0) effectiveOuter else effectiveInner
    val bottom = if (index == count - 1) effectiveOuter else effectiveInner
    if (StyleOption.Continuous in LocalStyle.current) {
        return with(androidx.compose.ui.platform.LocalDensity.current) {
            ContinuousCorners(top.toPx(), bottom.toPx())
        }
    }
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    if (LocalSimple.current) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SimpleHeading(title)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
        return
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun StatusPill(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    activeContainer: Color = MaterialTheme.colorScheme.primaryContainer,
    activeContent: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    if (LocalSimple.current) {
        Text(text, modifier, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (active) 1f else .6f))
        return
    }
    val effectsSpec = expressiveEffectsSpec<Color>()
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val container by animateColorAsState(
        if (active) activeContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = effectsSpec,
        label = "pillContainer",
    )
    val content by animateColorAsState(
        if (active) activeContent else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = effectsSpec,
        label = "pillContent",
    )
    val dot by animateColorAsState(
        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        animationSpec = effectsSpec,
        label = "pillDot",
    )
    val shapeCorner by animateDpAsState(
        if (active) 10.dp else 20.dp,
        animationSpec = spatialSpec,
        label = "pillCorner",
    )
    Surface(modifier = modifier, color = container, shape = RoundedCornerShape(shapeCorner)) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(6.dp).background(dot, CircleShape))
            Text(text, style = MaterialTheme.typography.labelMediumEmphasized, color = content)
        }
    }
}

@Composable
internal fun SegmentedSurface(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    pressed: Boolean = false,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable () -> Unit,
) {
    if (LocalSimple.current) {
        Box(modifier) { content() }
        return
    }
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val effectsSpec = expressiveEffectsSpec<Color>()
    val outer by animateDpAsState(
        if (pressed) 20.dp else 24.dp,
        animationSpec = spatialSpec,
        label = "segOuter",
    )
    val inner by animateDpAsState(
        if (pressed) 12.dp else 4.dp,
        animationSpec = spatialSpec,
        label = "segInner",
    )
    val resolvedColor by animateColorAsState(
        if (pressed) MaterialTheme.colorScheme.surfaceContainer else color,
        animationSpec = effectsSpec,
        label = "segColor",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = segmentedShape(index, count, outerRadius = outer, innerRadius = inner),
        color = resolvedColor,
        content = content,
    )
}

@Composable
private fun ExpressiveIconBadge(
    icon: ImageVector,
    active: Boolean,
    pressed: Boolean = false,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
) {
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val floatSpatialSpec = expressiveSpatialSpec<Float>()
    val effectsSpec = expressiveEffectsSpec<Color>()
    val iconRadius by animateDpAsState(
        if (active) 10.dp else 20.dp,
        animationSpec = spatialSpec,
        label = "badgeIconShape",
    )
    val iconScale by animateFloatAsState(
        if (pressed) 1.04f else 1f,
        animationSpec = floatSpatialSpec,
        label = "badgeIconScale",
    )
    val resolvedContainer = containerColor
        ?: if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val resolvedContent = contentColor
        ?: if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val iconBg by animateColorAsState(
        resolvedContainer,
        animationSpec = effectsSpec,
        label = "badgeIconBg",
    )
    val iconTint by animateColorAsState(
        resolvedContent,
        animationSpec = effectsSpec,
        label = "badgeIconTint",
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = iconScale
                scaleY = iconScale
            }
            .clip(shape ?: RoundedCornerShape(iconRadius))
            .background(iconBg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            null,
            Modifier.size(20.dp),
            tint = iconTint,
        )
    }
}

@Composable
internal fun SegmentedSwitchItem(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    icon: ImageVector? = null,
) {
    if (LocalSimple.current) {
        SimpleToggle(title, description, checked, onCheckedChange, Modifier.revealLine(index))
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    SegmentedSurface(index, count, pressed = pressed) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = checked, interactionSource = interaction, indication = LocalIndication.current,
                    role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) ExpressiveIconBadge(icon = icon, active = checked, pressed = pressed)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (description.isNotEmpty()) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingsSwitch(checked)
        }
    }
}

@Composable
internal fun SegmentedActionItem(
    title: String,
    subtitle: String,
    badge: String?,
    positive: Boolean,
    onClick: () -> Unit,
    index: Int,
    count: Int,
    icon: ImageVector? = null,
    iconShape: Shape? = null,
    iconContainerColor: Color? = null,
    iconContentColor: Color? = null,
) {
    if (LocalSimple.current) {
        SimpleLine(title, subtitle, Modifier.revealLine(index).clickable(onClick = onClick), value = badge ?: "↗")
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val chevronOffset by animateDpAsState(
        if (pressed) 3.dp else 0.dp,
        animationSpec = spatialSpec,
        label = "actionChevronNudge",
    )
    SegmentedSurface(index, count, pressed = pressed) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .heightIn(min = 38.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) ExpressiveIconBadge(
                icon = icon,
                active = positive,
                pressed = pressed,
                shape = iconShape,
                containerColor = iconContainerColor,
                contentColor = iconContentColor,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (badge != null) {
                val badgeShape by animateDpAsState(
                    if (positive) 10.dp else 20.dp,
                    animationSpec = spatialSpec,
                    label = "badgeShape",
                )
                Surface(
                    shape = RoundedCornerShape(badgeShape),
                    color = if (positive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (positive) {
                            Icon(
                                Symbols.CheckCircle,
                                null,
                                Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            badge,
                            style = MaterialTheme.typography.labelMediumEmphasized,
                            color = if (positive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            } else {
                Icon(
                    if (positive) Symbols.CheckCircle else Symbols.ChevronRight,
                    null,
                    Modifier.size(20.dp).offset(x = if (positive) 0.dp else chevronOffset),
                    tint = if (positive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun SegmentedSliderItem(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    index: Int,
    count: Int,
    valueLabel: String = "${value.roundToInt()} dp",
    enabled: Boolean = true,
    supportingText: String? = null,
) {
    if (LocalSimple.current) {
        SimpleScale(label, value, range, onValueChange, valueLabel, supportingText, enabled, index)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val contentAlpha = if (enabled) 1f else 0.62f
    SegmentedSurface(index, count) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface.copy(alpha = contentAlpha),
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (enabled) scheme.secondaryContainer else scheme.surfaceContainerHigh,
                ) {
                    Text(
                        valueLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                        color = (if (enabled) scheme.onSecondaryContainer else scheme.onSurfaceVariant).copy(alpha = contentAlpha),
                    )
                }
            }
            if (!supportingText.isNullOrBlank()) {
                Text(
                    supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Slider(
                value = value.coerceIn(range),
                onValueChange = onValueChange,
                valueRange = range,
                enabled = enabled,
                modifier = Modifier.semantics {
                    contentDescription = label
                    stateDescription = valueLabel
                },
            )
        }
    }
}

@Composable
internal fun ExpressiveToggleTile(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    activeShape: Shape = MaterialShapes.Cookie9Sided.toShape(),
) {
    if (LocalSimple.current) {
        SimpleToggle(title, "", checked, onCheckedChange, modifier)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val effectsSpec = expressiveEffectsSpec<Color>()

    val corner by animateDpAsState(
        when {
            pressed -> 14.dp
            checked -> 18.dp
            else -> 28.dp
        },
        animationSpec = spatialSpec,
        label = "tileCorner",
    )
    val container by animateColorAsState(
        if (checked) scheme.primary else scheme.surfaceContainerLow,
        animationSpec = effectsSpec,
        label = "tileBg",
    )
    val content by animateColorAsState(
        if (checked) scheme.onPrimary else scheme.onSurface,
        animationSpec = effectsSpec,
        label = "tileFg",
    )
    val badgeBg by animateColorAsState(
        if (checked) scheme.onPrimary.copy(alpha = 0.14f) else scheme.surfaceContainerHighest,
        animationSpec = effectsSpec,
        label = "tileBadgeBg",
    )

    Surface(
        modifier = modifier,
        shape = segmentedShape(0, 1, corner),
        color = container,
        contentColor = content,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Switch) {
                    onCheckedChange(!checked)
                }
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(if (checked) activeShape else CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, Modifier.size(20.dp), tint = content)
                }
                Text(
                    if (checked) "ON" else "OFF",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = content.copy(alpha = if (checked) 0.85f else 0.55f),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 2,
            )
        }
    }
}

@Composable
internal fun ExpressiveStatusTile(
    title: String,
    positive: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalSimple.current) {
        SimpleLine(title, null, modifier.clickable(onClick = onClick), checked = positive)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spatialSpec = expressiveSpatialSpec<Dp>()
    val effectsSpec = expressiveEffectsSpec<Color>()

    val corner by animateDpAsState(
        when {
            pressed -> 14.dp
            positive -> 20.dp
            else -> 26.dp
        },
        animationSpec = spatialSpec,
        label = "statusTileCorner",
    )
    val container by animateColorAsState(
        if (positive) scheme.primaryContainer else scheme.surfaceContainerLow,
        animationSpec = effectsSpec,
        label = "statusTileBg",
    )
    val content by animateColorAsState(
        if (positive) scheme.onPrimaryContainer else scheme.onSurface,
        animationSpec = effectsSpec,
        label = "statusTileFg",
    )
    val badgeShape = MaterialShapes.SoftBurst.toShape()

    Surface(
        modifier = modifier,
        shape = segmentedShape(0, 1, corner),
        color = container,
        contentColor = content,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(if (positive) badgeShape else CircleShape)
                        .background(if (positive) scheme.primary else scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon,
                        null,
                        Modifier.size(18.dp),
                        tint = if (positive) scheme.onPrimary else scheme.onSurfaceVariant,
                    )
                }
                Icon(
                    if (positive) Symbols.CheckCircle else Symbols.ChevronRight,
                    null,
                    Modifier.size(18.dp),
                    tint = if (positive) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 2,
            )
        }
    }
}

@Composable
internal fun <T> ExpressiveFloatingDock(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    icon: @Composable (T, Boolean) -> Unit,
    labelOf: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val effectsSpec = expressiveEffectsSpec<Color>()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = scheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(6.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val isSelected = item == selected
                    val pillBg by animateColorAsState(
                        if (isSelected) scheme.primary else Color.Transparent,
                        animationSpec = effectsSpec,
                        label = "dockBg",
                    )
                    val pillFg by animateColorAsState(
                        if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                        animationSpec = effectsSpec,
                        label = "dockFg",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(pillBg)
                            .selectable(selected = isSelected, role = Role.Tab) { onSelect(item) }
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides pillFg) { icon(item, isSelected) }
                        Text(
                            labelOf(item),
                            style = if (isSelected) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
                            color = pillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
