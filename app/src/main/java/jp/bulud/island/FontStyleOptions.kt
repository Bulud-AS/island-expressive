package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidPlatformFont
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

internal const val StyleSampleText = "Aa 123"

internal enum class AlphanumericPriority(val id: String) {
    English("english"),
    Local("local");

    companion object {
        fun fromId(id: String?): AlphanumericPriority =
            entries.firstOrNull { it.id == id } ?: English
    }
}

internal enum class FontLanguageScope(
    val id: String,
    val nativeName: String,
    val sampleGlyph: String,
) {
    English("en", "English", "Aa 123"),
    Japanese("ja", "日本語", "あア安"),
    Chinese("zh", "简体中文", "汉永文"),
    Spanish("es", "Español", "Ññ 123");

    companion object {
        fun fromId(id: String?): FontLanguageScope = entries.firstOrNull { it.id == id } ?: English

        fun fromLocale(locale: Locale?): FontLanguageScope {
            val lang = locale?.language?.lowercase(Locale.US).orEmpty()
            return when {
                lang.startsWith("ja") -> Japanese
                lang.startsWith("zh") -> Chinese
                lang.startsWith("es") -> Spanish
                else -> English
            }
        }

        fun resolveActive(context: Context): FontLanguageScope = when (IslandLanguage.current(context)) {
            IslandLanguage.English -> English
            IslandLanguage.Japanese -> Japanese
            IslandLanguage.Chinese -> Chinese
            IslandLanguage.Spanish -> Spanish
            IslandLanguage.System -> fromLocale(context.resources.configuration.locales[0] ?: Locale.getDefault())
        }
    }
}

internal enum class IslandFontSlot(
    val id: String,
    val labelRes: Int,
    val defaultPreset: IslandFontPreset,
    val samplePrimary: String,
    val sampleSecondary: String,
    val navigationMode: NavigationTransportMode? = null,
) {
    Music(
        id = "music",
        labelRes = R.string.music,
        defaultPreset = IslandFontPreset.RobotoEditorial,
        samplePrimary = "Midnight City",
        sampleSecondary = "Aa 123 · 02:46",
    ),
    NavFlight(
        id = "nav_flight",
        labelRes = R.string.flight,
        defaultPreset = IslandFontPreset.RobotoKinetic,
        samplePrimary = "HND › SFO",
        sampleSecondary = "Aa 123 · 1h 45m",
        navigationMode = NavigationTransportMode.Flight,
    ),
    NavShinkansen(
        id = "nav_shinkansen",
        labelRes = R.string.bullet_train,
        defaultPreset = IslandFontPreset.RobotoKinetic,
        samplePrimary = "240 km",
        sampleSecondary = "Aa 123 · 12 min",
        navigationMode = NavigationTransportMode.Shinkansen,
    ),
    NavTrain(
        id = "nav_train",
        labelRes = R.string.train,
        defaultPreset = IslandFontPreset.RobotoCondensed,
        samplePrimary = "14 min",
        sampleSecondary = "Aa 123 · 5 stops",
        navigationMode = NavigationTransportMode.Train,
    ),
    NavBus(
        id = "nav_bus",
        labelRes = R.string.bus,
        defaultPreset = IslandFontPreset.RobotoCondensed,
        samplePrimary = "14 min",
        sampleSecondary = "Aa 123 · 4 stops",
        navigationMode = NavigationTransportMode.Bus,
    ),
    NavWalk(
        id = "nav_walk",
        labelRes = R.string.walking,
        defaultPreset = IslandFontPreset.GoogleRounded,
        samplePrimary = "8 min",
        sampleSecondary = "Aa 123 · 620 m",
        navigationMode = NavigationTransportMode.Walk,
    ),
    NavCar(
        id = "nav_car",
        labelRes = R.string.driving,
        defaultPreset = IslandFontPreset.RobotoTechnical,
        samplePrimary = "300 m",
        sampleSecondary = "Aa 123 · 15 min",
        navigationMode = NavigationTransportMode.Car,
    ),
    Timer(
        id = "timer",
        labelRes = R.string.timer_stopwatch,
        defaultPreset = IslandFontPreset.RobotoWide,
        samplePrimary = "02:46",
        sampleSecondary = "Aa 123 · .42",
    ),
    Charging(
        id = "charging",
        labelRes = R.string.charging,
        defaultPreset = IslandFontPreset.RobotoWide,
        samplePrimary = "84% · 18 W",
        sampleSecondary = "Aa 123 · Rapid",
    ),
    Payment(
        id = "payment",
        labelRes = R.string.payment,
        defaultPreset = IslandFontPreset.RobotoEditorial,
        samplePrimary = "¥1,280",
        sampleSecondary = "Aa 123 · Wallet",
    ),
    Call(
        id = "call",
        labelRes = R.string.call,
        defaultPreset = IslandFontPreset.RobotoTechnical,
        samplePrimary = "04:18",
        sampleSecondary = "Aa 123 · Alice",
    ),
    Bluetooth(
        id = "bluetooth",
        labelRes = R.string.bluetooth_connection,
        defaultPreset = IslandFontPreset.RobotoCondensed,
        samplePrimary = "85%",
        sampleSecondary = "Aa 123 · L 90% R 80%",
    );

    val prefKey: String get() = "island_font_slot_v2_$id"
    val legacyPrefKey: String get() = "island_font_slot_$id"
    fun prefKeyFor(language: FontLanguageScope): String = "island_font_slot_v3_${language.id}_$id"
    val isNavigationSlot: Boolean get() = navigationMode != null
    val priorityKey: String get() = "island_font_alnum_activity_" + if (isNavigationSlot) "maps" else id

    fun defaultConfig(language: FontLanguageScope = FontLanguageScope.English): SlotFontConfig =
        if (language == FontLanguageScope.Japanese) {
            when (this) {
                NavWalk, Bluetooth -> IslandFontPreset.MPlusRounded.defaultConfig()
                Timer, Charging, NavFlight, NavShinkansen -> IslandFontPreset.MPlus1Bold.defaultConfig()
                else -> IslandFontPreset.MPlus1Clean.defaultConfig()
            }
        } else {
            defaultPreset.defaultConfig()
        }

    companion object {
        val navigationSlots: List<IslandFontSlot> = entries.filter { it.isNavigationSlot }

        fun fromId(id: String?): IslandFontSlot = entries.firstOrNull { it.id == id } ?: Timer

        fun forNavigationMode(mode: NavigationTransportMode): IslandFontSlot = when (mode) {
            NavigationTransportMode.Flight -> NavFlight
            NavigationTransportMode.Shinkansen -> NavShinkansen
            NavigationTransportMode.Train -> NavTrain
            NavigationTransportMode.Bus -> NavBus
            NavigationTransportMode.Walk -> NavWalk
            NavigationTransportMode.Car -> NavCar
        }
    }
}

internal enum class IslandFontPreset(
    val id: String,
    val labelRes: Int,
    val engineTag: String,
    val isRobotoFlex: Boolean,
    val isJapanesePreset: Boolean = false,
) {
    MPlusRounded("m_plus_rounded", R.string.font_preset_mplus_rounded, "M PLUS", false, isJapanesePreset = true),
    MPlus1Light("m_plus_1_light", R.string.font_preset_mplus1_light, "M PLUS 1", false, isJapanesePreset = true),
    MPlus1Clean("m_plus_1_clean", R.string.font_preset_mplus1_clean, "M PLUS 1", false, isJapanesePreset = true),
    MPlus1Bold("m_plus_1_bold", R.string.font_preset_mplus1_bold, "M PLUS 1", false, isJapanesePreset = true),
    RobotoClean("roboto_clean", R.string.font_preset_roboto_clean, "Roboto Flex", true),
    RobotoWide("roboto_wide", R.string.font_preset_wide, "Roboto Flex", true),
    RobotoCondensed("roboto_condensed", R.string.font_preset_condensed, "Roboto Flex", true),
    RobotoEditorial("roboto_editorial", R.string.font_preset_editorial, "Roboto Flex", true),
    RobotoKinetic("roboto_kinetic", R.string.font_preset_kinetic, "Roboto Flex", true),
    RobotoTechnical("roboto_technical", R.string.font_preset_technical, "Roboto Flex", true),
    RobotoPoster("roboto_poster", R.string.font_preset_poster, "Roboto Flex", true),
    GoogleRounded("google_rounded", R.string.font_preset_rounded, "Google Sans", false),
    GoogleSans("google_sans", R.string.font_preset_google_sans, "Google Sans", false);

    fun defaultRobotoAxes(): RobotoFlexAxes = when (this) {
        RobotoClean -> RobotoFlexAxes(
            weight = 650,
            width = 100f,
            grade = 0f,
            slant = 0f,
            opticalSize = 48f,
            thickStroke = 96f,
            thinStroke = 79f,
            counterWidth = 468f,
            uppercaseHeight = 712f,
            lowercaseHeight = 514f,
            ascenderHeight = 750f,
            descenderDepth = -203f,
            figureHeight = 750f,
        )
        RobotoWide -> RobotoFlexAxes(
            weight = 820,
            width = 138f,
            grade = 30f,
            slant = 0f,
            opticalSize = 56f,
            thickStroke = 136f,
            thinStroke = 82f,
            counterWidth = 545f,
            uppercaseHeight = 740f,
            lowercaseHeight = 528f,
            ascenderHeight = 750f,
            descenderDepth = -203f,
            figureHeight = 775f,
        )
        RobotoCondensed -> RobotoFlexAxes(
            weight = 780,
            width = 64f,
            grade = 0f,
            slant = 0f,
            opticalSize = 56f,
            thickStroke = 114f,
            thinStroke = 76f,
            counterWidth = 400f,
            uppercaseHeight = 760f,
            lowercaseHeight = 520f,
            ascenderHeight = 780f,
            descenderDepth = -195f,
            figureHeight = 788f,
        )
        RobotoEditorial -> RobotoFlexAxes(
            weight = 740,
            width = 106f,
            grade = 0f,
            slant = 0f,
            opticalSize = 96f,
            thickStroke = 152f,
            thinStroke = 28f,
            counterWidth = 492f,
            uppercaseHeight = 750f,
            lowercaseHeight = 510f,
            ascenderHeight = 770f,
            descenderDepth = -210f,
            figureHeight = 765f,
        )
        RobotoKinetic -> RobotoFlexAxes(
            weight = 800,
            width = 116f,
            grade = 20f,
            slant = -10f,
            opticalSize = 60f,
            thickStroke = 124f,
            thinStroke = 60f,
            counterWidth = 500f,
            uppercaseHeight = 736f,
            lowercaseHeight = 520f,
            ascenderHeight = 755f,
            descenderDepth = -203f,
            figureHeight = 768f,
        )
        RobotoTechnical -> RobotoFlexAxes(
            weight = 740,
            width = 86f,
            grade = 10f,
            slant = 0f,
            opticalSize = 36f,
            thickStroke = 114f,
            thinStroke = 96f,
            counterWidth = 418f,
            uppercaseHeight = 740f,
            lowercaseHeight = 555f,
            ascenderHeight = 750f,
            descenderDepth = -185f,
            figureHeight = 788f,
        )
        RobotoPoster -> RobotoFlexAxes(
            weight = 960,
            width = 126f,
            grade = 110f,
            slant = 0f,
            opticalSize = 120f,
            thickStroke = 164f,
            thinStroke = 108f,
            counterWidth = 515f,
            uppercaseHeight = 760f,
            lowercaseHeight = 540f,
            ascenderHeight = 760f,
            descenderDepth = -190f,
            figureHeight = 788f,
        )
        MPlusRounded, MPlus1Light, MPlus1Clean, MPlus1Bold, GoogleRounded, GoogleSans -> RobotoFlexAxes()
    }

    fun defaultMPlus1Weight(): Int = when (this) {
        MPlus1Light -> 300
        MPlus1Bold -> 800
        else -> 500
    }

    fun defaultGoogleSansAxes(): GoogleSansFlexAxes = when (this) {
        GoogleRounded -> GoogleSansFlexAxes(weight = 660, width = 102f, roundness = 100f, slant = 0f, opticalSize = 48f)
        else -> GoogleSansFlexAxes(weight = 600, width = 100f, roundness = 50f, slant = 0f, opticalSize = 48f)
    }

    fun defaultConfig(): SlotFontConfig = when {
        this == MPlusRounded -> SlotFontConfig.MPlusRounded
        this == MPlus1Light || this == MPlus1Clean || this == MPlus1Bold ->
            SlotFontConfig.MPlus1(basePreset = this, weight = defaultMPlus1Weight())
        isRobotoFlex -> SlotFontConfig.Roboto(basePreset = this, axes = defaultRobotoAxes())
        else -> SlotFontConfig.GoogleSans(basePreset = this, axes = defaultGoogleSansAxes())
    }

    companion object {
        fun fromId(id: String?): IslandFontPreset? = entries.firstOrNull { it.id == id }
    }
}

internal sealed interface SlotFontConfig {
    data class Roboto(
        val basePreset: IslandFontPreset,
        val axes: RobotoFlexAxes,
    ) : SlotFontConfig {
        val isCustomized: Boolean
            get() = !axesAlmostEqual(axes.clamped(), basePreset.defaultRobotoAxes().clamped())
    }

    data class GoogleSans(
        val basePreset: IslandFontPreset,
        val axes: GoogleSansFlexAxes = basePreset.defaultGoogleSansAxes(),
    ) : SlotFontConfig

    data object MPlusRounded : SlotFontConfig

    data class MPlus1(
        val basePreset: IslandFontPreset,
        val weight: Int = basePreset.defaultMPlus1Weight(),
    ) : SlotFontConfig {
        val isCustomized: Boolean
            get() = weight.coerceIn(100, 900) != basePreset.defaultMPlus1Weight()
    }

    data class CustomFile(
        val fontId: String,
    ) : SlotFontConfig

    fun serialize(): String = when (this) {
        is Roboto -> {
            val a = axes.clamped()
            val values = listOf(
                a.weight.toString(),
                formatAxisValue(a.width),
                formatAxisValue(a.grade),
                formatAxisValue(a.slant),
                formatAxisValue(a.opticalSize),
                formatAxisValue(a.thickStroke),
                formatAxisValue(a.thinStroke),
                formatAxisValue(a.counterWidth),
                formatAxisValue(a.uppercaseHeight),
                formatAxisValue(a.lowercaseHeight),
                formatAxisValue(a.ascenderHeight),
                formatAxisValue(a.descenderDepth),
                formatAxisValue(a.figureHeight),
            ).joinToString(",")
            "roboto:${basePreset.id}|$values"
        }
        is GoogleSans -> "gsans:${basePreset.id}"
        MPlusRounded -> "mplus_rounded"
        is MPlus1 -> "mplus1:${basePreset.id}|${weight.coerceIn(100, 900)}"
        is CustomFile -> "custom:$fontId"
    }

    companion object {
        fun parse(
            raw: String?,
            fallbackSlot: IslandFontSlot,
            language: FontLanguageScope = FontLanguageScope.English,
        ): SlotFontConfig {
            if (raw.isNullOrBlank() || raw == "auto") return fallbackSlot.defaultConfig(language)
            if (raw == "mplus_rounded") return MPlusRounded
            if (raw.startsWith("mplus1:")) {
                val payload = raw.removePrefix("mplus1:")
                val sep = payload.indexOf('|')
                val presetId = if (sep >= 0) payload.substring(0, sep) else payload
                val preset = IslandFontPreset.fromId(presetId)
                    ?.takeIf { it == IslandFontPreset.MPlus1Light || it == IslandFontPreset.MPlus1Clean || it == IslandFontPreset.MPlus1Bold }
                    ?: IslandFontPreset.MPlus1Clean
                val weight = if (sep >= 0) payload.substring(sep + 1).toIntOrNull() ?: preset.defaultMPlus1Weight()
                else preset.defaultMPlus1Weight()
                return MPlus1(basePreset = preset, weight = weight.coerceIn(100, 900))
            }
            if (raw.startsWith("roboto:")) {
                val payload = raw.removePrefix("roboto:")
                val sep = payload.indexOf('|')
                val presetId = if (sep >= 0) payload.substring(0, sep) else payload
                val preset = IslandFontPreset.fromId(presetId)?.takeIf { it.isRobotoFlex }
                    ?: return fallbackSlot.defaultConfig(language)
                if (sep < 0) return preset.defaultConfig()
                val parts = payload.substring(sep + 1).split(',')
                if (parts.size < 13) return preset.defaultConfig()
                val def = preset.defaultRobotoAxes()
                val axes = RobotoFlexAxes(
                    weight = parts[0].toIntOrNull() ?: def.weight,
                    width = parts[1].toFloatOrNull() ?: def.width,
                    grade = parts[2].toFloatOrNull() ?: def.grade,
                    slant = parts[3].toFloatOrNull() ?: def.slant,
                    opticalSize = parts[4].toFloatOrNull() ?: def.opticalSize,
                    thickStroke = parts[5].toFloatOrNull() ?: def.thickStroke,
                    thinStroke = parts[6].toFloatOrNull() ?: def.thinStroke,
                    counterWidth = parts[7].toFloatOrNull() ?: def.counterWidth,
                    uppercaseHeight = parts[8].toFloatOrNull() ?: def.uppercaseHeight,
                    lowercaseHeight = parts[9].toFloatOrNull() ?: def.lowercaseHeight,
                    ascenderHeight = parts[10].toFloatOrNull() ?: def.ascenderHeight,
                    descenderDepth = parts[11].toFloatOrNull() ?: def.descenderDepth,
                    figureHeight = parts[12].toFloatOrNull() ?: def.figureHeight,
                ).clamped()
                return Roboto(basePreset = preset, axes = axes)
            }
            if (raw.startsWith("gsans:")) {
                val preset = IslandFontPreset.fromId(raw.removePrefix("gsans:"))
                    ?.takeIf { it == IslandFontPreset.GoogleRounded || it == IslandFontPreset.GoogleSans }
                    ?: return fallbackSlot.defaultConfig(language)
                return preset.defaultConfig()
            }
            if (raw.startsWith("preset:")) {
                val preset = IslandFontPreset.fromId(raw.removePrefix("preset:"))
                    ?: return fallbackSlot.defaultConfig(language)
                return preset.defaultConfig()
            }
            if (raw.startsWith("custom:")) {
                val id = raw.removePrefix("custom:").trim()
                return if (id.isNotEmpty()) CustomFile(id) else fallbackSlot.defaultConfig(language)
            }
            return fallbackSlot.defaultConfig(language)
        }
    }
}

private fun axesAlmostEqual(a: RobotoFlexAxes, b: RobotoFlexAxes): Boolean =
    a.weight == b.weight &&
        abs(a.width - b.width) < 0.1f &&
        abs(a.grade - b.grade) < 0.1f &&
        abs(a.slant - b.slant) < 0.1f &&
        abs(a.opticalSize - b.opticalSize) < 0.1f &&
        abs(a.thickStroke - b.thickStroke) < 0.1f &&
        abs(a.thinStroke - b.thinStroke) < 0.1f &&
        abs(a.counterWidth - b.counterWidth) < 0.1f &&
        abs(a.uppercaseHeight - b.uppercaseHeight) < 0.1f &&
        abs(a.lowercaseHeight - b.lowercaseHeight) < 0.1f &&
        abs(a.ascenderHeight - b.ascenderHeight) < 0.1f &&
        abs(a.descenderDepth - b.descenderDepth) < 0.1f &&
        abs(a.figureHeight - b.figureHeight) < 0.1f

internal data class ImportedFontEntry(
    val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String,
    val importedAt: Long,
)

internal data class FontStyleOptions(
    val slots: Map<IslandFontSlot, SlotFontConfig> = emptyMap(),
    val importedFonts: List<ImportedFontEntry> = emptyList(),
    val activeLanguage: FontLanguageScope = FontLanguageScope.English,
    val languageSlots: Map<FontLanguageScope, Map<IslandFontSlot, SlotFontConfig>> = emptyMap(),
    val alphanumericPriority: AlphanumericPriority = AlphanumericPriority.English,
    val activityPriorities: Map<String, AlphanumericPriority> = emptyMap(),
) {
    fun priorityFor(slot: IslandFontSlot): AlphanumericPriority =
        activityPriorities[slot.priorityKey] ?: alphanumericPriority

    fun configFor(slot: IslandFontSlot, language: FontLanguageScope = activeLanguage): SlotFontConfig {
        val raw = languageSlots[language]?.get(slot) ?: slots[slot] ?: slot.defaultConfig(language)
        if (raw is SlotFontConfig.CustomFile && importedFonts.none { it.id == raw.fontId }) {
            return slot.defaultConfig(language)
        }
        return raw
    }

    fun isSlotCustomized(slot: IslandFontSlot, language: FontLanguageScope = activeLanguage): Boolean =
        configFor(slot, language) != slot.defaultConfig(language)

    fun importedFont(fontId: String): ImportedFontEntry? =
        importedFonts.firstOrNull { it.id == fontId }

    fun hasAnyOverride(language: FontLanguageScope = activeLanguage): Boolean =
        IslandFontSlot.entries.any { isSlotCustomized(it, language) }

    val hasAnyOverride: Boolean
        get() = hasAnyOverride(activeLanguage)

    companion object {
        const val KEY_IMPORTED_FONTS = "island_imported_fonts_v1"
        const val KEY_ALNUM_PRIORITY = "island_font_alnum_priority_v1"

        fun from(
            prefs: SharedPreferences,
            activeLanguage: FontLanguageScope = FontLanguageScope.English,
        ): FontStyleOptions {
            val imported = decodeImportedFonts(prefs.getString(KEY_IMPORTED_FONTS, null))
            val priority = AlphanumericPriority.fromId(prefs.getString(KEY_ALNUM_PRIORITY, null))
            val validIds = imported.map { it.id }.toSet()
            val byLang = FontLanguageScope.entries.associateWith { lang ->
                IslandFontSlot.entries.associateWith { slot ->
                    val raw = prefs.getString(slot.prefKeyFor(lang), null)
                        ?: prefs.getString(slot.prefKey, null)
                        ?: prefs.getString(slot.legacyPrefKey, null)
                    val parsed = SlotFontConfig.parse(raw, slot, lang)
                    if (parsed is SlotFontConfig.CustomFile && parsed.fontId !in validIds) {
                        slot.defaultConfig(lang)
                    } else {
                        parsed
                    }
                }
            }
            return FontStyleOptions(
                slots = byLang[activeLanguage].orEmpty(),
                importedFonts = imported,
                activeLanguage = activeLanguage,
                languageSlots = byLang,
                alphanumericPriority = priority,
                activityPriorities = IslandFontSlot.entries.map { it.priorityKey }.distinct().mapNotNull { key ->
                    prefs.getString(key, null)?.let { key to AlphanumericPriority.fromId(it) }
                }.toMap(),
            )
        }
    }
}

internal fun encodeImportedFonts(entries: List<ImportedFontEntry>): String =
    entries.joinToString("\n") { entry ->
        listOf(
            escapeField(entry.id),
            escapeField(entry.displayName),
            escapeField(entry.fileName),
            escapeField(entry.filePath),
            entry.importedAt.toString(),
        ).joinToString("\t")
    }

internal fun decodeImportedFonts(raw: String?): List<ImportedFontEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lineSequence()
        .mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = line.split('\t')
            if (parts.size < 5) return@mapNotNull null
            val id = unescapeField(parts[0]).trim()
            val displayName = unescapeField(parts[1]).trim()
            val fileName = unescapeField(parts[2]).trim()
            val filePath = unescapeField(parts[3]).trim()
            val importedAt = parts[4].toLongOrNull() ?: 0L
            if (id.isEmpty() || displayName.isEmpty() || filePath.isEmpty()) return@mapNotNull null
            ImportedFontEntry(
                id = id,
                displayName = displayName,
                fileName = fileName,
                filePath = filePath,
                importedAt = importedAt,
            )
        }
        .toList()
}

private fun escapeField(value: String): String = buildString(value.length) {
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(ch)
        }
    }
}

private fun unescapeField(value: String): String = buildString(value.length) {
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        if (ch == '\\' && i + 1 < value.length) {
            when (value[i + 1]) {
                '\\' -> append('\\')
                't' -> append('\t')
                'n' -> append('\n')
                'r' -> append('\r')
                else -> append(value[i + 1])
            }
            i += 2
        } else {
            append(ch)
            i++
        }
    }
}

internal fun resolveBuiltInPreset(preset: IslandFontPreset): FontFamily = when {
    preset == IslandFontPreset.MPlusRounded -> mPlusRoundedFamily()
    preset == IslandFontPreset.MPlus1Light || preset == IslandFontPreset.MPlus1Clean || preset == IslandFontPreset.MPlus1Bold ->
        mPlus1Family(preset.defaultMPlus1Weight())
    preset.isRobotoFlex -> robotoFlexFamily(preset.defaultRobotoAxes())
    else -> googleSansFlexFamily(preset.defaultGoogleSansAxes())
}

internal fun slotConfigToFontSource(
    config: SlotFontConfig,
    options: FontStyleOptions,
    opticalSizeOverride: Float? = null,
): IslandFontSource = when (config) {
    is SlotFontConfig.Roboto -> {
        val axes = if (opticalSizeOverride != null) config.axes.copy(opticalSize = opticalSizeOverride) else config.axes
        IslandFontSource.RobotoFlex(axes.clamped())
    }
    is SlotFontConfig.GoogleSans -> {
        val axes = if (opticalSizeOverride != null) config.axes.copy(opticalSize = opticalSizeOverride) else config.axes
        IslandFontSource.GoogleSansFlex(axes.clamped(), explicitOpticalSize = true)
    }
    SlotFontConfig.MPlusRounded -> IslandFontSource.MPlusRounded
    is SlotFontConfig.MPlus1 -> IslandFontSource.MPlus1(config.weight.coerceIn(100, 900))
    is SlotFontConfig.CustomFile -> {
        val entry = options.importedFont(config.fontId)
        if (entry != null) IslandFontSource.CustomFile(entry.filePath, entry.importedAt)
        else IslandFontSource.RobotoFlex(IslandFontPreset.RobotoClean.defaultRobotoAxes().clamped())
    }
}

internal fun slotConfigWeight(config: SlotFontConfig): Int = when (config) {
    is SlotFontConfig.Roboto -> config.axes.clamped().weight
    is SlotFontConfig.GoogleSans -> config.axes.clamped().weight
    SlotFontConfig.MPlusRounded -> 600
    is SlotFontConfig.MPlus1 -> config.weight.coerceIn(100, 900)
    is SlotFontConfig.CustomFile -> 600
}

internal fun resolveSlotFontConfig(
    config: SlotFontConfig,
    options: FontStyleOptions,
    opticalSizeOverride: Float? = null,
    fallbackConfig: SlotFontConfig? = null,
): FontFamily {
    val primary = slotConfigToFontSource(config, options, opticalSizeOverride)
    val fallback = fallbackConfig
        ?.takeIf { it != config }
        ?.let { slotConfigToFontSource(it, options, opticalSizeOverride) }
    return FontFamily(
        IslandTypefaceFont(
            weight = FontWeight(slotConfigWeight(config).coerceIn(100, 1000)),
            source = primary,
            fallbackSource = fallback,
        )
    )
}

internal fun resolveEffectiveSlotFont(
    slot: IslandFontSlot,
    options: FontStyleOptions,
    language: FontLanguageScope = options.activeLanguage,
    opticalSizeOverride: Float? = null,
): FontFamily {
    val localConfig = options.configFor(slot, language)
    if (language != FontLanguageScope.English && options.priorityFor(slot) == AlphanumericPriority.English) {
        val englishConfig = options.configFor(slot, FontLanguageScope.English)
        return resolveSlotFontConfig(
            config = englishConfig,
            options = options,
            opticalSizeOverride = opticalSizeOverride,
            fallbackConfig = localConfig,
        )
    }
    return resolveSlotFontConfig(
        config = localConfig,
        options = options,
        opticalSizeOverride = opticalSizeOverride,
    )
}

internal fun previewFontForSlot(
    slot: IslandFontSlot,
    options: FontStyleOptions,
    language: FontLanguageScope = options.activeLanguage,
): FontFamily = resolveEffectiveSlotFont(slot, options, language)

internal object FontStylePreferences {
    private val mutable = MutableStateFlow(FontStyleOptions())
    val options: StateFlow<FontStyleOptions> = mutable
    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null
    private fun currentLang(): FontLanguageScope =
        appContext?.let { FontLanguageScope.resolveActive(it) } ?: mutable.value.activeLanguage

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key.startsWith("island_font_") || key == FontStyleOptions.KEY_IMPORTED_FONTS || key == "app_language") {
            mutable.value = FontStyleOptions.from(shared, currentLang())
        }
    }

    fun bind(context: Context) {
        appContext = context.applicationContext
        val lang = FontLanguageScope.resolveActive(context)
        val existing = prefs
        if (existing != null) {
            if (mutable.value.activeLanguage != lang) {
                mutable.value = FontStyleOptions.from(existing, lang)
            }
            return
        }
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = FontStyleOptions.from(shared, lang)
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun refreshLanguage(context: Context) {
        appContext = context.applicationContext
        val shared = prefs ?: context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE).also {
            prefs = it
            it.registerOnSharedPreferenceChangeListener(listener)
        }
        mutable.value = FontStyleOptions.from(shared, FontLanguageScope.resolveActive(context))
    }

    fun setAlphanumericPriority(shared: SharedPreferences, slot: IslandFontSlot, priority: AlphanumericPriority) {
        shared.edit().putString(slot.priorityKey, priority.id).apply()
        mutable.value = FontStyleOptions.from(shared, currentLang())
    }

    fun setSlotConfig(
        shared: SharedPreferences,
        slot: IslandFontSlot,
        config: SlotFontConfig,
        language: FontLanguageScope = currentLang(),
    ) {
        shared.edit().putString(slot.prefKeyFor(language), config.serialize()).apply()
        mutable.value = FontStyleOptions.from(shared, currentLang())
    }

    fun selectPreset(
        shared: SharedPreferences,
        slot: IslandFontSlot,
        preset: IslandFontPreset,
        language: FontLanguageScope = currentLang(),
    ) {
        setSlotConfig(shared, slot, preset.defaultConfig(), language)
    }

    fun updateRobotoAxes(
        shared: SharedPreferences,
        slot: IslandFontSlot,
        language: FontLanguageScope = currentLang(),
        transform: (RobotoFlexAxes) -> RobotoFlexAxes,
    ) {
        val current = FontStyleOptions.from(shared, currentLang()).configFor(slot, language)
        val basePreset = (current as? SlotFontConfig.Roboto)?.basePreset ?: IslandFontPreset.RobotoClean
        val baseAxes = (current as? SlotFontConfig.Roboto)?.axes ?: basePreset.defaultRobotoAxes()
        val next = SlotFontConfig.Roboto(basePreset = basePreset, axes = transform(baseAxes).clamped())
        setSlotConfig(shared, slot, next, language)
    }

    fun updateMPlus1Weight(
        shared: SharedPreferences,
        slot: IslandFontSlot,
        language: FontLanguageScope = currentLang(),
        weight: Int,
    ) {
        val current = FontStyleOptions.from(shared, currentLang()).configFor(slot, language)
        val basePreset = (current as? SlotFontConfig.MPlus1)?.basePreset ?: IslandFontPreset.MPlus1Clean
        val next = SlotFontConfig.MPlus1(basePreset = basePreset, weight = weight.coerceIn(100, 900))
        setSlotConfig(shared, slot, next, language)
    }

    fun resetSlotAxesToPreset(
        shared: SharedPreferences,
        slot: IslandFontSlot,
        language: FontLanguageScope = currentLang(),
    ) {
        val current = FontStyleOptions.from(shared, currentLang()).configFor(slot, language)
        when (current) {
            is SlotFontConfig.Roboto -> setSlotConfig(shared, slot, current.basePreset.defaultConfig(), language)
            is SlotFontConfig.MPlus1 -> setSlotConfig(shared, slot, current.basePreset.defaultConfig(), language)
            else -> Unit
        }
    }

    fun applyToAll(
        shared: SharedPreferences,
        config: SlotFontConfig,
        language: FontLanguageScope = currentLang(),
    ) {
        val serialized = config.serialize()
        shared.edit().apply {
            for (slot in IslandFontSlot.entries) {
                putString(slot.prefKeyFor(language), serialized)
            }
        }.apply()
        mutable.value = FontStyleOptions.from(shared, currentLang())
    }

    fun addImportedFont(shared: SharedPreferences, entry: ImportedFontEntry) {
        val current = FontStyleOptions.from(shared, currentLang()).importedFonts
        val updated = current.filterNot { it.id == entry.id } + entry
        shared.edit()
            .putString(FontStyleOptions.KEY_IMPORTED_FONTS, encodeImportedFonts(updated))
            .apply()
        mutable.value = FontStyleOptions.from(shared, currentLang())
    }

    fun removeImportedFont(shared: SharedPreferences, fontId: String): ImportedFontEntry? {
        val activeLang = currentLang()
        val current = FontStyleOptions.from(shared, activeLang)
        val removed = current.importedFont(fontId) ?: return null
        val remaining = current.importedFonts.filterNot { it.id == fontId }
        shared.edit().apply {
            putString(FontStyleOptions.KEY_IMPORTED_FONTS, encodeImportedFonts(remaining))
            for (lang in FontLanguageScope.entries) {
                for (slot in IslandFontSlot.entries) {
                    val config = current.configFor(slot, lang)
                    if (config is SlotFontConfig.CustomFile && config.fontId == fontId) {
                        putString(slot.prefKeyFor(lang), slot.defaultConfig().serialize())
                    }
                }
            }
        }.apply()
        IslandTypefaceLoader.evictCustomFont(removed.filePath)
        runCatching { File(removed.filePath).delete() }
        mutable.value = FontStyleOptions.from(shared, activeLang)
        return removed
    }

    fun resetDefaults(
        shared: SharedPreferences,
        language: FontLanguageScope = currentLang(),
    ) {
        shared.edit().apply {
            for (slot in IslandFontSlot.entries) {
                val hasLegacy = shared.contains(slot.prefKey) || shared.contains(slot.legacyPrefKey)
                if (hasLegacy) {
                    putString(slot.prefKeyFor(language), slot.defaultConfig(language).serialize())
                } else {
                    remove(slot.prefKeyFor(language))
                }
            }
        }.apply()
        mutable.value = FontStyleOptions.from(shared, currentLang())
    }
}

internal enum class CustomFontImportError {
    Unreadable,
    TooLarge,
    InsufficientStorage,
    UnsupportedFormat,
    InvalidFont,
}

internal sealed interface CustomFontImportResult {
    data class Success(val entry: ImportedFontEntry) : CustomFontImportResult
    data class Failure(val error: CustomFontImportError) : CustomFontImportResult
}

internal object CustomFontStorage {
    private const val FontsDirName = "custom_fonts"
    // Android's file-backed Font.Builder maps to a ByteBuffer, whose index is an Int.
    private const val PlatformFontBytes = 2_147_483_647L
    private const val StorageReserveBytes = 64L * 1024L * 1024L
    private const val StorageCheckBytes = 1024L * 1024L

    internal class ImportRejected(val reason: CustomFontImportError) : java.io.IOException(reason.name)

    internal fun copyFont(
        input: InputStream,
        output: OutputStream,
        usableBytes: () -> Long,
        checkCancelled: () -> Unit = {},
    ): ByteArray {
        val header = ByteArray(4)
        var offset = 0
        while (offset < header.size) {
            checkCancelled()
            val count = input.read(header, offset, header.size - offset)
            if (count < 0) throw ImportRejected(CustomFontImportError.UnsupportedFormat)
            if (count == 0) throw ImportRejected(CustomFontImportError.Unreadable)
            offset += count
        }
        if (!isSupportedFontHeader(header)) throw ImportRejected(CustomFontImportError.UnsupportedFormat)

        var totalBytes = 0L
        var remaining = 0L
        fun append(bytes: ByteArray, count: Int) {
            if (totalBytes + count > PlatformFontBytes) throw ImportRejected(CustomFontImportError.TooLarge)
            if (remaining < count) {
                remaining = (usableBytes() - StorageReserveBytes).coerceIn(0L, StorageCheckBytes)
                if (remaining < count) throw ImportRejected(CustomFontImportError.InsufficientStorage)
            }
            output.write(bytes, 0, count)
            totalBytes += count
            remaining -= count
        }

        append(header, header.size)
        val buffer = ByteArray(32 * 1024)
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count == -1) break
            if (count == 0) throw ImportRejected(CustomFontImportError.Unreadable)
            append(buffer, count)
        }
        return header
    }

    /**
     * Checks OpenType / TrueType magic bytes:
     * - 00 01 00 00 (TrueType)
     * - "true" (Apple TrueType)
     * - "OTTO" (OpenType CFF / .otf)
     * - "ttcf" (TrueType Collection / .ttc)
     */
    internal fun isSupportedFontHeader(header: ByteArray, length: Int = header.size): Boolean {
        if (length < 4) return false
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        val isTrueType = b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00
        val isAppleTrue = b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code
        val isOpenType = b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code
        val isCollection = b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code
        return isTrueType || isAppleTrue || isOpenType || isCollection
    }

    internal fun sanitizeDisplayName(rawName: String?): String {
        val base = rawName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            .orEmpty()
        val withoutExt = base.replace(Regex("\\.(ttf|otf|ttc)$", RegexOption.IGNORE_CASE), "").trim()
        val cleaned = withoutExt
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.ifBlank { "Custom Font" }.take(40)
    }

    internal fun extensionFrom(rawName: String?, header: ByteArray): String {
        val lower = rawName?.lowercase().orEmpty()
        return when {
            lower.endsWith(".otf") -> "otf"
            lower.endsWith(".ttc") -> "ttc"
            lower.endsWith(".ttf") -> "ttf"
            header.size >= 4 && header[0] == 'O'.code.toByte() -> "otf"
            header.size >= 4 && header[0] == 't'.code.toByte() && header[1] == 't'.code.toByte() -> "ttc"
            else -> "ttf"
        }
    }

    suspend fun importFromUri(context: Context, prefs: SharedPreferences, uri: Uri): CustomFontImportResult {
        val coroutine = currentCoroutineContext()
        val rawName = queryDisplayName(context, uri)
        val dir = File(context.applicationContext.filesDir, FontsDirName)
        var temporary: File? = null
        var destination: File? = null
        var imported = false
        return try {
            if (!dir.isDirectory && !dir.mkdirs()) return CustomFontImportResult.Failure(CustomFontImportError.Unreadable)
            if (dir.usableSpace <= StorageReserveBytes) return CustomFontImportResult.Failure(CustomFontImportError.InsufficientStorage)
            val staged = File.createTempFile("font-", ".tmp", dir)
            temporary = staged
            val stream = context.contentResolver.openInputStream(uri)
                ?: return CustomFontImportResult.Failure(CustomFontImportError.Unreadable)
            val header = stream.use { input ->
                staged.outputStream().use { output ->
                    copyFont(input, output, { dir.usableSpace }, coroutine::ensureActive)
                }
            }
            coroutine.ensureActive()
            if (!isLoadableFont(staged)) return CustomFontImportResult.Failure(CustomFontImportError.InvalidFont)
            val id = "font_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val fileName = "$id.${extensionFrom(rawName, header)}"
            val target = File(dir, fileName)
            destination = target
            // The temporary file is already on the same storage volume: don't copy a
            // large file again merely to rename it.
            try {
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staged.toPath(), target.toPath())
            }
            val entry = ImportedFontEntry(
                id = id,
                displayName = sanitizeDisplayName(rawName),
                fileName = fileName,
                filePath = target.absolutePath,
                importedAt = System.currentTimeMillis(),
            )
            FontStylePreferences.addImportedFont(prefs, entry)
            imported = true
            CustomFontImportResult.Success(entry)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (rejected: ImportRejected) {
            CustomFontImportResult.Failure(rejected.reason)
        } catch (_: Exception) {
            CustomFontImportResult.Failure(if (dir.usableSpace <= StorageReserveBytes)
                CustomFontImportError.InsufficientStorage else CustomFontImportError.Unreadable)
        } finally {
            temporary?.delete()
            if (!imported) destination?.delete()
        }
    }

    private fun isLoadableFont(file: File): Boolean {
        val platformOk = runCatching { AndroidPlatformFont.Builder(file).build() }.isSuccess
        if (platformOk) return true
        return runCatching { Typeface.createFromFile(file) != null }.getOrDefault(false)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}
