package jp.bulud.island

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAppearanceTest {
    @Test fun fixedPalettesKeepTextLegibleInBothModes() {
        for (palette in SettingsPalette.entries) for (dark in listOf(false, true)) {
            val scheme = fixedSettingsColorScheme(palette, dark)
            assertContrast(scheme.onSurface, scheme.surface, palette, dark)
            assertContrast(scheme.onSurfaceVariant, scheme.surfaceContainerHigh, palette, dark)
            assertContrast(scheme.onPrimary, scheme.primary, palette, dark)
            assertContrast(scheme.onPrimaryContainer, scheme.primaryContainer, palette, dark)
            assertContrast(scheme.onSecondary, scheme.secondary, palette, dark)
            assertContrast(scheme.onSecondaryContainer, scheme.secondaryContainer, palette, dark)
            assertContrast(scheme.onTertiary, scheme.tertiary, palette, dark)
            assertContrast(scheme.onTertiaryContainer, scheme.tertiaryContainer, palette, dark)
        }
    }

    @Test fun storedBrightnessAndPaletteNamesContinueToResolve() {
        assertEquals(SettingsTheme.Dark, SettingsTheme.from("Dark"))
        assertEquals(SettingsTheme.Light, SettingsTheme.from("Light"))
        assertEquals(SettingsTheme.System, SettingsTheme.from(null))
        assertEquals(SettingsPalette.Slate, SettingsPalette.from(null))
        for (palette in SettingsPalette.entries) assertEquals(palette, SettingsPalette.from(palette.name))
    }

    private fun assertContrast(text: Color, background: Color, palette: SettingsPalette, dark: Boolean) {
        val a = text.luminance()
        val b = background.luminance()
        val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("$palette dark=$dark contrast=$contrast text=$text background=$background", contrast >= 4.5f)
    }
}
