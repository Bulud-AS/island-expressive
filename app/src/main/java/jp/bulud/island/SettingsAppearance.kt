@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val SettingsPalettePreference = "settings_palette"
internal const val SettingsThemePreference = "settings_theme"
internal const val SettingsOnboardingPreference = "settings_onboarding_complete"
internal const val DefaultIslandTopDp = 6f
internal const val DefaultIslandHeightDp = 24f
internal const val DefaultIslandExpandedHeightDp = 208f

internal enum class SettingsTheme(val label: Int) {
    System(R.string.follow_device), Light(R.string.light), Dark(R.string.dark);

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.name == value } ?: System
    }
}

internal enum class SettingsPalette(val label: Int, val light: Color, val dark: Color) {
    Wallpaper(R.string.wallpaper, Color(0xFF43556F), Color(0xFFB6C8E6)),
    Slate(R.string.slate, Color(0xFF43556F), Color(0xFFB6C8E6)),
    Cobalt(R.string.cobalt, Color(0xFF29509F), Color(0xFFAEC7FF)),
    Sage(R.string.sage, Color(0xFF3C5E48), Color(0xFFACD1B3)),
    Terracotta(R.string.terracotta, Color(0xFF8C4634), Color(0xFFFFB5A1)),
    Iris(R.string.iris, Color(0xFF5E46A1), Color(0xFFCFBCFF));

    companion object {
        fun from(value: String?) = entries.firstOrNull { it.name == value } ?: Slate
        fun available() = entries.filter { it != Wallpaper || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    }
}

internal fun settingsColorScheme(context: Context, palette: SettingsPalette, dark: Boolean): ColorScheme {
    if (palette == SettingsPalette.Wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return fixedSettingsColorScheme(palette, dark)
}

internal fun fixedSettingsColorScheme(palette: SettingsPalette, dark: Boolean): ColorScheme {
    val base = islandColorScheme(dark)
    val accent = if (dark) palette.dark else palette.light
    val onAccent = if (dark) Color(0xFF13151A) else Color.White
    val secondary = lerp(base.secondary, accent, 0.46f)
    val tertiary = lerp(base.tertiary, accent, 0.28f)
    val neutralMix = if (dark) 0.043f else 0.024f
    fun surface(source: Color, amount: Float = neutralMix) = lerp(source, accent, amount)
    val primaryContainer = surface(base.primaryContainer, if (dark) 0.18f else 0.115f)
    val secondaryContainer = surface(base.secondaryContainer, if (dark) 0.095f else 0.065f)
    val tertiaryContainer = surface(base.tertiaryContainer, if (dark) 0.13f else 0.075f)
    return base.copy(
        primary = accent, onPrimary = onAccent,
        primaryContainer = primaryContainer, onPrimaryContainer = base.onSurface,
        secondary = secondary, onSecondary = onAccent,
        secondaryContainer = secondaryContainer, onSecondaryContainer = base.onSurface,
        tertiary = tertiary, onTertiary = onAccent,
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = base.onSurface,
        background = surface(base.background), surface = surface(base.surface),
        surfaceDim = surface(base.surfaceContainer), surfaceBright = surface(if (dark) base.surfaceContainerHighest else base.surface),
        surfaceContainerLowest = surface(base.surfaceContainerLowest),
        surfaceContainerLow = surface(base.surfaceContainerLow),
        surfaceContainer = surface(base.surfaceContainer),
        surfaceContainerHigh = surface(base.surfaceContainerHigh),
        surfaceContainerHighest = surface(base.surfaceContainerHighest),
        surfaceTint = accent, inversePrimary = if (dark) palette.light else palette.dark,
    )
}

@Composable
internal fun SettingsPalettePicker(
    palette: SettingsPalette,
    dark: Boolean,
    onSelect: (SettingsPalette) -> Unit,
) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val selectedColors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 390.dp && fontScale <= 1.25f) 3 else if (maxWidth >= 240.dp && fontScale <= 1.6f) 2 else 1
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (row in SettingsPalette.available().chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in row) {
                        val colors = settingsColorScheme(context, option, dark)
                        val selected = option == palette
                        val radius by animateDpAsState(if (selected) 24.dp else 13.dp, expressiveSpatialSpec<Dp>(), label = "paletteShape")
                        val background by animateColorAsState(
                            if (selected) selectedColors.secondaryContainer else selectedColors.surfaceContainerLow,
                            expressiveEffectsSpec<Color>(), label = "paletteSelection",
                        )
                        Column(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(radius)).background(background)
                                .selectable(selected, role = Role.RadioButton, onClick = { onSelect(option) })
                                .heightIn(min = 72.dp).padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Box(Modifier.size(18.dp).background(colors.primary, CircleShape))
                                    Box(Modifier.size(18.dp).background(colors.primaryContainer, CircleShape))
                                }
                                if (selected) Icon(Symbols.CheckCircle, null, Modifier.size(18.dp), tint = selectedColors.primary)
                            }
                            Text(stringResource(option.label), style = MaterialTheme.typography.labelLarge, color = selectedColors.onSurface)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun SettingsBrightnessPicker(theme: SettingsTheme, onChange: (SettingsTheme) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    if (fontScale <= 1.25f) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SettingsTheme.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = theme == option, onClick = { onChange(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, SettingsTheme.entries.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                ) { Text(stringResource(option.label)) }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingsTheme.entries.forEachIndexed { index, option ->
                val selected = theme == option
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = segmentedShape(index, SettingsTheme.entries.size)) {
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onChange(option) })
                            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(selected, onClick = null)
                        Text(stringResource(option.label))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized)
}
