package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class FontStyleOptionsTest {
    @Test
    fun robotoFlexVariationSettingsUsesDotDecimalAcrossLocales() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            val axes = RobotoFlexAxes(
                weight = 750,
                width = 112.5f,
                grade = 25.5f,
                slant = -7.5f,
                opticalSize = 48.2f,
                thickStroke = 142.4f,
                thinStroke = 32.6f,
                counterWidth = 510.2f,
            )
            val settings = axes.toVariationSettings()
            assertFalse("Variation string must not use comma decimals: $settings", settings.contains("112,5"))
            assertTrue(settings.contains("'wght' 750"))
            assertTrue(settings.contains("'wdth' 112.5"))
            assertTrue(settings.contains("'GRAD' 25.5"))
            assertTrue(settings.contains("'slnt' -7.5"))
            assertTrue(settings.contains("'XOPQ' 142.4"))
            assertTrue(settings.contains("'YOPQ' 32.6"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun robotoFlexAxesClampsToVerifiedBounds() {
        val clamped = RobotoFlexAxes(
            weight = 2000,
            width = 10f,
            grade = -500f,
            slant = 5f,
            opticalSize = 300f,
            thickStroke = 999f,
            thinStroke = 1f,
            counterWidth = 900f,
            uppercaseHeight = 100f,
            lowercaseHeight = 999f,
            ascenderHeight = 1000f,
            descenderDepth = 0f,
            figureHeight = 1000f,
        ).clamped()
        assertEquals(1000, clamped.weight)
        assertEquals(25f, clamped.width, 0.001f)
        assertEquals(-200f, clamped.grade, 0.001f)
        assertEquals(0f, clamped.slant, 0.001f)
        assertEquals(144f, clamped.opticalSize, 0.001f)
        assertEquals(175f, clamped.thickStroke, 0.001f)
        assertEquals(25f, clamped.thinStroke, 0.001f)
        assertEquals(603f, clamped.counterWidth, 0.001f)
        assertEquals(528f, clamped.uppercaseHeight, 0.001f)
        assertEquals(570f, clamped.lowercaseHeight, 0.001f)
        assertEquals(854f, clamped.ascenderHeight, 0.001f)
        assertEquals(-98f, clamped.descenderDepth, 0.001f)
        assertEquals(788f, clamped.figureHeight, 0.001f)
    }

    @Test
    fun slotFontConfigRoundTripsAll13RobotoFlexAxesAcrossLocales() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            val customAxes = RobotoFlexAxes(
                weight = 840,
                width = 124f,
                grade = 65f,
                slant = -6.5f,
                opticalSize = 72f,
                thickStroke = 160f,
                thinStroke = 30f,
                counterWidth = 530f,
                uppercaseHeight = 755f,
                lowercaseHeight = 548f,
                ascenderHeight = 810f,
                descenderDepth = -260f,
                figureHeight = 782f,
            )
            val original = SlotFontConfig.Roboto(IslandFontPreset.RobotoEditorial, customAxes)
            assertTrue(original.isCustomized)
            val parsed = SlotFontConfig.parse(original.serialize(), IslandFontSlot.Payment)
            assertEquals(original, parsed)
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun slotFontConfigHandlesLegacyAutoAndPresetValues() {
        assertEquals(IslandFontSlot.Timer.defaultConfig(), SlotFontConfig.parse(null, IslandFontSlot.Timer))
        assertEquals(IslandFontSlot.Timer.defaultConfig(), SlotFontConfig.parse("auto", IslandFontSlot.Timer))
        assertEquals(IslandFontSlot.Timer.defaultConfig(), SlotFontConfig.parse("preset:roboto_custom", IslandFontSlot.Timer))
        assertEquals(
            IslandFontPreset.GoogleRounded.defaultConfig(),
            SlotFontConfig.parse("preset:google_rounded", IslandFontSlot.NavWalk),
        )
        assertEquals(
            SlotFontConfig.CustomFile("font_123"),
            SlotFontConfig.parse("custom:font_123", IslandFontSlot.Music),
        )
    }

    @Test
    fun navigationTransportModesMapToDistinctSlots() {
        val slots = NavigationTransportMode.entries.map { IslandFontSlot.forNavigationMode(it) }
        assertEquals(NavigationTransportMode.entries.size, slots.toSet().size)
        assertTrue(slots.all { it.isNavigationSlot })
        assertEquals(IslandFontPreset.GoogleRounded, IslandFontSlot.NavWalk.defaultPreset)
        assertEquals(IslandFontPreset.RobotoCondensed, IslandFontSlot.NavTrain.defaultPreset)
        assertEquals(IslandFontPreset.RobotoCondensed, IslandFontSlot.NavBus.defaultPreset)
        assertEquals(IslandFontPreset.RobotoTechnical, IslandFontSlot.NavCar.defaultPreset)
    }

    @Test
    fun importedFontsEncodeDecodePreservesSpecialCharacters() {
        val items = listOf(
            ImportedFontEntry(
                id = "font_1",
                displayName = "Zen\tMaru\\Gothic",
                fileName = "font_1.ttf",
                filePath = "/data/user/0/jp.bulud.island/files/custom_fonts/font_1.ttf",
                importedAt = 1700000000000L,
            ),
            ImportedFontEntry(
                id = "font_2",
                displayName = "日本語フォント",
                fileName = "font_2.otf",
                filePath = "/data/user/0/jp.bulud.island/files/custom_fonts/font_2.otf",
                importedAt = 1700000005000L,
            ),
        )
        val encoded = encodeImportedFonts(items)
        val decoded = decodeImportedFonts(encoded)
        assertEquals(items, decoded)
    }

    @Test
    fun missingImportedFontFallsBackToSlotDefault() {
        val options = FontStyleOptions(
            slots = mapOf(
                IslandFontSlot.Timer to SlotFontConfig.CustomFile("missing_id"),
                IslandFontSlot.Payment to IslandFontPreset.RobotoPoster.defaultConfig(),
            ),
            importedFonts = emptyList(),
        )
        assertEquals(IslandFontSlot.Timer.defaultConfig(), options.configFor(IslandFontSlot.Timer))
        assertEquals(IslandFontPreset.RobotoPoster.defaultConfig(), options.configFor(IslandFontSlot.Payment))
    }

    @Test
    fun customFontHeaderValidationRecognizesSupportedFormats() {
        assertTrue(CustomFontStorage.isSupportedFontHeader(byteArrayOf(0x00, 0x01, 0x00, 0x00)))
        assertTrue(CustomFontStorage.isSupportedFontHeader("true".toByteArray()))
        assertTrue(CustomFontStorage.isSupportedFontHeader("OTTO".toByteArray()))
        assertTrue(CustomFontStorage.isSupportedFontHeader("ttcf".toByteArray()))

        assertFalse(CustomFontStorage.isSupportedFontHeader("wOFF".toByteArray()))
        assertFalse(CustomFontStorage.isSupportedFontHeader("PNG!".toByteArray()))
        assertFalse(CustomFontStorage.isSupportedFontHeader(byteArrayOf(0x00, 0x01)))
    }

    @Test
    fun sanitizeDisplayNameStripsExtensionsAndPath() {
        assertEquals("Zen Maru Gothic", CustomFontStorage.sanitizeDisplayName("folder/Zen_Maru_Gothic.ttf"))
        assertEquals("Shippori Mincho", CustomFontStorage.sanitizeDisplayName("Shippori_Mincho.OTF"))
        assertEquals("Custom Font", CustomFontStorage.sanitizeDisplayName("   .ttf"))
    }

    @Test
    fun batteryTextScaleFitsWideFontsAndClampsMinimum() {
        assertEquals(1f, computeBatteryTextScale(availableTextPx = 200f, measuredTextPx = 140f), 0.001f)
        assertEquals(0.6f, computeBatteryTextScale(availableTextPx = 120f, measuredTextPx = 200f), 0.001f)
        assertEquals(0.42f, computeBatteryTextScale(availableTextPx = 40f, measuredTextPx = 250f), 0.001f)
    }
}
