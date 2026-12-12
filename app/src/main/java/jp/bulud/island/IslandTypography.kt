@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
)
package jp.bulud.island

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidPlatformFont
import android.graphics.fonts.FontFamily as AndroidPlatformFontFamily
import android.graphics.fonts.FontStyle as AndroidPlatformFontStyle
import android.os.Build
import android.util.LruCache
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * All 5 variable axes supported by bundled Google Sans Flex (verified against fvar table).
 */
internal data class GoogleSansFlexAxes(
    val weight: Int = 600,
    val width: Float = 100f,
    val roundness: Float = 50f,
    val slant: Float = 0f,
    val opticalSize: Float = 48f,
) {
    fun clamped(): GoogleSansFlexAxes = GoogleSansFlexAxes(
        weight = weight.coerceIn(100, 1000),
        width = width.coerceIn(25f, 151f),
        roundness = roundness.coerceIn(0f, 100f),
        slant = slant.coerceIn(-10f, 0f),
        opticalSize = opticalSize.coerceIn(6f, 144f),
    )

    fun toVariationSettings(): String {
        val c = clamped()
        return buildString {
            append("'wght' ").append(c.weight)
            append(", 'ROND' ").append(formatAxisValue(c.roundness))
            append(", 'wdth' ").append(formatAxisValue(c.width))
            if (abs(c.slant) >= 0.05f) append(", 'slnt' ").append(formatAxisValue(c.slant))
            append(", 'opsz' ").append(formatAxisValue(c.opticalSize))
        }
    }

    companion object {
        fun interpolate(from: GoogleSansFlexAxes, to: GoogleSansFlexAxes, fraction: Float): GoogleSansFlexAxes {
            val t = fraction.coerceIn(0f, 1f)
            return GoogleSansFlexAxes(
                weight = lerp(from.weight, to.weight, t),
                width = lerp(from.width, to.width, t),
                roundness = lerp(from.roundness, to.roundness, t),
                slant = lerp(from.slant, to.slant, t),
                opticalSize = lerp(from.opticalSize, to.opticalSize, t),
            )
        }
    }
}

/**
 * All 13 variable axes supported by bundled Roboto Flex (verified against fvar table).
 */
internal data class RobotoFlexAxes(
    val weight: Int = 600,
    val width: Float = 100f,
    val grade: Float = 0f,
    val slant: Float = 0f,
    val opticalSize: Float = 48f,
    val thickStroke: Float = 96f,
    val thinStroke: Float = 79f,
    val counterWidth: Float = 468f,
    val uppercaseHeight: Float = 712f,
    val lowercaseHeight: Float = 514f,
    val ascenderHeight: Float = 750f,
    val descenderDepth: Float = -203f,
    val figureHeight: Float = 738f,
) {
    fun clamped(): RobotoFlexAxes = RobotoFlexAxes(
        weight = weight.coerceIn(100, 1000),
        width = width.coerceIn(25f, 151f),
        grade = grade.coerceIn(-200f, 150f),
        slant = slant.coerceIn(-10f, 0f),
        opticalSize = opticalSize.coerceIn(8f, 144f),
        thickStroke = thickStroke.coerceIn(27f, 175f),
        thinStroke = thinStroke.coerceIn(25f, 135f),
        counterWidth = counterWidth.coerceIn(323f, 603f),
        uppercaseHeight = uppercaseHeight.coerceIn(528f, 760f),
        lowercaseHeight = lowercaseHeight.coerceIn(416f, 570f),
        ascenderHeight = ascenderHeight.coerceIn(649f, 854f),
        descenderDepth = descenderDepth.coerceIn(-305f, -98f),
        figureHeight = figureHeight.coerceIn(560f, 788f),
    )

    fun toVariationSettings(): String {
        val c = clamped()
        return buildString {
            append("'wght' ").append(c.weight)
            append(", 'wdth' ").append(formatAxisValue(c.width))
            append(", 'opsz' ").append(formatAxisValue(c.opticalSize))
            if (abs(c.grade) >= 0.05f) append(", 'GRAD' ").append(formatAxisValue(c.grade))
            if (abs(c.slant) >= 0.05f) append(", 'slnt' ").append(formatAxisValue(c.slant))
            if (abs(c.thickStroke - 96f) >= 0.05f) append(", 'XOPQ' ").append(formatAxisValue(c.thickStroke))
            if (abs(c.thinStroke - 79f) >= 0.05f) append(", 'YOPQ' ").append(formatAxisValue(c.thinStroke))
            if (abs(c.counterWidth - 468f) >= 0.05f) append(", 'XTRA' ").append(formatAxisValue(c.counterWidth))
            if (abs(c.uppercaseHeight - 712f) >= 0.05f) append(", 'YTUC' ").append(formatAxisValue(c.uppercaseHeight))
            if (abs(c.lowercaseHeight - 514f) >= 0.05f) append(", 'YTLC' ").append(formatAxisValue(c.lowercaseHeight))
            if (abs(c.ascenderHeight - 750f) >= 0.05f) append(", 'YTAS' ").append(formatAxisValue(c.ascenderHeight))
            if (abs(c.descenderDepth - (-203f)) >= 0.05f) append(", 'YTDE' ").append(formatAxisValue(c.descenderDepth))
            if (abs(c.figureHeight - 738f) >= 0.05f) append(", 'YTFI' ").append(formatAxisValue(c.figureHeight))
        }
    }

    companion object {
        fun interpolate(from: RobotoFlexAxes, to: RobotoFlexAxes, fraction: Float): RobotoFlexAxes {
            val t = fraction.coerceIn(0f, 1f)
            return RobotoFlexAxes(
                weight = lerp(from.weight, to.weight, t),
                width = lerp(from.width, to.width, t),
                grade = lerp(from.grade, to.grade, t),
                slant = lerp(from.slant, to.slant, t),
                opticalSize = lerp(from.opticalSize, to.opticalSize, t),
                thickStroke = lerp(from.thickStroke, to.thickStroke, t),
                thinStroke = lerp(from.thinStroke, to.thinStroke, t),
                counterWidth = lerp(from.counterWidth, to.counterWidth, t),
                uppercaseHeight = lerp(from.uppercaseHeight, to.uppercaseHeight, t),
                lowercaseHeight = lerp(from.lowercaseHeight, to.lowercaseHeight, t),
                ascenderHeight = lerp(from.ascenderHeight, to.ascenderHeight, t),
                descenderDepth = lerp(from.descenderDepth, to.descenderDepth, t),
                figureHeight = lerp(from.figureHeight, to.figureHeight, t),
            )
        }
    }
}

internal fun formatAxisValue(value: Float): String {
    val rounded = value.roundToInt()
    return if (abs(value - rounded) < 0.05f) rounded.toString() else String.format(Locale.US, "%.1f", value)
}

internal sealed interface IslandFontSource {
    data class GoogleSansFlex(
        val axes: GoogleSansFlexAxes = GoogleSansFlexAxes(),
        val explicitOpticalSize: Boolean = false,
    ) : IslandFontSource

    data class RobotoFlex(
        val axes: RobotoFlexAxes,
    ) : IslandFontSource

    data object MPlusRounded : IslandFontSource

    data class MPlus1(
        val weight: Int = 500,
    ) : IslandFontSource

    data class CustomFile(
        val path: String,
        val version: Long = 0L,
    ) : IslandFontSource
}

internal data class IslandTypefaceFont(
    override val weight: FontWeight,
    val source: IslandFontSource = IslandFontSource.GoogleSansFlex(),
    val fallbackSource: IslandFontSource? = null,
) : AndroidFont(
    FontLoadingStrategy.Blocking,
    IslandTypefaceLoader,
    FontVariation.Settings(),
) {
    override val style = FontStyle.Normal
}

internal object IslandTypefaceLoader : AndroidFont.TypefaceLoader {
    private var japaneseFamily: AndroidPlatformFontFamily? = null
    private var googleSansBaseFont: AndroidPlatformFont? = null
    private var robotoFlexBaseFont: AndroidPlatformFont? = null
    private var mPlus1BaseFont: AndroidPlatformFont? = null
    private var googleSansBuffer: ByteBuffer? = null
    private var robotoFlexBuffer: ByteBuffer? = null
    private var mPlus1Buffer: ByteBuffer? = null
    private val cache = LruCache<IslandTypefaceFont, Typeface>(32)

    @Synchronized
    fun evictCustomFont(path: String) {
        val snapshot = cache.snapshot()
        for (key in snapshot.keys) {
            val source = key.source
            if (source is IslandFontSource.CustomFile && source.path == path) {
                cache.remove(key)
            }
        }
    }

    @Synchronized
    private fun readFontBuffer(context: Context, resId: Int): ByteBuffer {
        val bytes = context.resources.openRawResource(resId).use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            rewind()
        }.asReadOnlyBuffer()
    }

    @Synchronized
    private fun googleSansBuilder(context: Context): AndroidPlatformFont.Builder {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = googleSansBaseFont ?: AndroidPlatformFont.Builder(context.resources, R.font.google_sans_flex)
                .build()
                .also { googleSansBaseFont = it }
            return AndroidPlatformFont.Builder(base)
        }
        val buf = googleSansBuffer ?: readFontBuffer(context, R.font.google_sans_flex).also { googleSansBuffer = it }
        return AndroidPlatformFont.Builder(buf.duplicate())
    }

    @Synchronized
    private fun robotoFlexBuilder(context: Context): AndroidPlatformFont.Builder {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = robotoFlexBaseFont ?: AndroidPlatformFont.Builder(context.resources, R.font.roboto_flex)
                .build()
                .also { robotoFlexBaseFont = it }
            return AndroidPlatformFont.Builder(base)
        }
        val buf = robotoFlexBuffer ?: readFontBuffer(context, R.font.roboto_flex).also { robotoFlexBuffer = it }
        return AndroidPlatformFont.Builder(buf.duplicate())
    }

    @Synchronized
    private fun mPlus1Builder(context: Context): AndroidPlatformFont.Builder {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = mPlus1BaseFont ?: AndroidPlatformFont.Builder(context.resources, R.font.m_plus_1)
                .build()
                .also { mPlus1BaseFont = it }
            return AndroidPlatformFont.Builder(base)
        }
        val buf = mPlus1Buffer ?: readFontBuffer(context, R.font.m_plus_1).also { mPlus1Buffer = it }
        return AndroidPlatformFont.Builder(buf.duplicate())
    }

    @Synchronized
    private fun japaneseFamily(context: Context): AndroidPlatformFontFamily {
        japaneseFamily?.let { return it }
        val resources = context.resources
        val regular = AndroidPlatformFont.Builder(resources, R.font.m_plus_rounded_regular).build()
        val medium = AndroidPlatformFont.Builder(resources, R.font.m_plus_rounded_medium).build()
        val bold = AndroidPlatformFont.Builder(resources, R.font.m_plus_rounded_bold).build()
        return AndroidPlatformFontFamily.Builder(regular)
            .addFont(medium)
            .addFont(bold)
            .build()
            .also { japaneseFamily = it }
    }

    private fun buildWithJapaneseFallback(
        context: Context,
        primary: AndroidPlatformFont,
        weight: Int,
    ): Typeface = Typeface.CustomFallbackBuilder(AndroidPlatformFontFamily.Builder(primary).build())
        .addCustomFallback(japaneseFamily(context))
        .setSystemFallback("sans-serif")
        .setStyle(AndroidPlatformFontStyle(weight.coerceIn(1, 1000), AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT))
        .build()

    private fun buildGoogleSansFont(
        context: Context,
        weight: Int,
        source: IslandFontSource.GoogleSansFlex,
    ): AndroidPlatformFont {
        val axes = source.axes.clamped()
        val effectiveWeight = if (source.explicitOpticalSize) axes.weight else weight.coerceIn(100, 1000)
        val variation = if (source.explicitOpticalSize) {
            axes.toVariationSettings()
        } else {
            buildString {
                append("'wght' ").append(effectiveWeight)
                append(", 'ROND' ").append(formatAxisValue(axes.roundness))
                if (abs(axes.width - 100f) >= 0.05f) append(", 'wdth' ").append(formatAxisValue(axes.width))
                if (abs(axes.slant) >= 0.05f) append(", 'slnt' ").append(formatAxisValue(axes.slant))
            }
        }
        return googleSansBuilder(context)
            .setFontVariationSettings(variation)
            .setWeight(effectiveWeight)
            .build()
    }

    private fun buildRobotoFlexFont(
        context: Context,
        source: IslandFontSource.RobotoFlex,
    ): AndroidPlatformFont {
        val axes = source.axes.clamped()
        return robotoFlexBuilder(context)
            .setFontVariationSettings(axes.toVariationSettings())
            .setWeight(axes.weight)
            .build()
    }

    private fun buildFamilyFromSource(
        context: Context,
        weight: Int,
        source: IslandFontSource,
    ): AndroidPlatformFontFamily? = when (source) {
        is IslandFontSource.GoogleSansFlex ->
            AndroidPlatformFontFamily.Builder(buildGoogleSansFont(context, weight, source)).build()
        is IslandFontSource.RobotoFlex ->
            AndroidPlatformFontFamily.Builder(buildRobotoFlexFont(context, source)).build()
        IslandFontSource.MPlusRounded -> japaneseFamily(context)
        is IslandFontSource.MPlus1 -> {
            val w = source.weight.coerceIn(100, 900)
            val primary = mPlus1Builder(context)
                .setFontVariationSettings("'wght' $w")
                .setWeight(w)
                .build()
            AndroidPlatformFontFamily.Builder(primary).build()
        }
        is IslandFontSource.CustomFile -> {
            val file = File(source.path)
            if (file.isFile && file.canRead()) {
                runCatching {
                    val primary = AndroidPlatformFont.Builder(file)
                        .setWeight(weight.coerceIn(100, 1000))
                        .build()
                    AndroidPlatformFontFamily.Builder(primary).build()
                }.getOrNull()
            } else {
                null
            }
        }
    }

    private fun loadGoogleSansFlex(
        context: Context,
        weight: Int,
        source: IslandFontSource.GoogleSansFlex,
    ): Typeface {
        val effectiveWeight = if (source.explicitOpticalSize) source.axes.clamped().weight else weight.coerceIn(100, 1000)
        return buildWithJapaneseFallback(context, buildGoogleSansFont(context, weight, source), effectiveWeight)
    }

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val spec = font as? IslandTypefaceFont
            ?: return loadGoogleSansFlex(context, font.weight.weight, IslandFontSource.GoogleSansFlex())
        cache.get(spec)?.let { return it }
        val clampedWeight = spec.weight.weight.coerceIn(100, 1000)
        val primaryFamily = buildFamilyFromSource(context, clampedWeight, spec.source)
            ?: AndroidPlatformFontFamily.Builder(buildGoogleSansFont(context, clampedWeight, IslandFontSource.GoogleSansFlex())).build()
        val builder = Typeface.CustomFallbackBuilder(primaryFamily)
        spec.fallbackSource?.let { secondary ->
            if (secondary != spec.source) {
                buildFamilyFromSource(context, clampedWeight, secondary)?.let { builder.addCustomFallback(it) }
            }
        }
        if (spec.source != IslandFontSource.MPlusRounded && spec.fallbackSource != IslandFontSource.MPlusRounded) {
            builder.addCustomFallback(japaneseFamily(context))
        }
        val loaded = builder
            .setSystemFallback("sans-serif")
            .setStyle(AndroidPlatformFontStyle(clampedWeight, AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT))
            .build()
        cache.put(spec, loaded)
        return loaded
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface =
        loadBlocking(context, font)
}

internal fun googleSansFlexFamily(
    axes: GoogleSansFlexAxes,
    fallbackSource: IslandFontSource? = null,
): FontFamily {
    val clamped = axes.clamped()
    return FontFamily(
        IslandTypefaceFont(
            weight = FontWeight(clamped.weight),
            source = IslandFontSource.GoogleSansFlex(axes = clamped, explicitOpticalSize = true),
            fallbackSource = fallbackSource,
        )
    )
}

internal fun robotoFlexFamily(
    axes: RobotoFlexAxes,
    fallbackSource: IslandFontSource? = null,
): FontFamily {
    val clamped = axes.clamped()
    return FontFamily(
        IslandTypefaceFont(
            weight = FontWeight(clamped.weight),
            source = IslandFontSource.RobotoFlex(clamped),
            fallbackSource = fallbackSource,
        )
    )
}

internal fun mPlusRoundedFamily(weight: Int = 600): FontFamily = FontFamily(
    IslandTypefaceFont(
        weight = FontWeight(weight.coerceIn(400, 800)),
        source = IslandFontSource.MPlusRounded,
    )
)

internal fun mPlus1Family(weight: Int = 500): FontFamily = FontFamily(
    IslandTypefaceFont(
        weight = FontWeight(weight.coerceIn(100, 900)),
        source = IslandFontSource.MPlus1(weight.coerceIn(100, 900)),
    )
)

internal fun customFileFontFamily(path: String, version: Long = 0L, weight: Int = 600): FontFamily = FontFamily(
    IslandTypefaceFont(
        weight = FontWeight(weight.coerceIn(100, 1000)),
        source = IslandFontSource.CustomFile(path = path, version = version),
    )
)

private val IslandFontFamily = FontFamily(
    listOf(300, 400, 500, 600, 700).map { IslandTypefaceFont(FontWeight(it)) }
)

private val Defaults = Typography()

val IslandTypography = Typography(
    displayLarge = Defaults.displayLarge.copy(fontFamily = IslandFontFamily, letterSpacing = (-0.25).sp),
    displayMedium = Defaults.displayMedium.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    displaySmall = Defaults.displaySmall.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    headlineLarge = Defaults.headlineLarge.copy(fontFamily = IslandFontFamily, letterSpacing = (-0.15).sp),
    headlineMedium = Defaults.headlineMedium.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    headlineSmall = Defaults.headlineSmall.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    titleLarge = Defaults.titleLarge.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    titleMedium = Defaults.titleMedium.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    titleSmall = Defaults.titleSmall.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    bodyLarge = Defaults.bodyLarge.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    bodyMedium = Defaults.bodyMedium.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    bodySmall = Defaults.bodySmall.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    labelLarge = Defaults.labelLarge.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    labelMedium = Defaults.labelMedium.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    labelSmall = Defaults.labelSmall.copy(fontFamily = IslandFontFamily, letterSpacing = 0.sp),
    displayLargeEmphasized = Defaults.displayLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    displayMediumEmphasized = Defaults.displayMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    displaySmallEmphasized = Defaults.displaySmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    headlineLargeEmphasized = Defaults.headlineLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold, letterSpacing = (-0.15).sp),
    headlineMediumEmphasized = Defaults.headlineMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineSmallEmphasized = Defaults.headlineSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleLargeEmphasized = Defaults.titleLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleMediumEmphasized = Defaults.titleMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmallEmphasized = Defaults.titleSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLargeEmphasized = Defaults.bodyLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    bodyMediumEmphasized = Defaults.bodyMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    bodySmallEmphasized = Defaults.bodySmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
    labelLargeEmphasized = Defaults.labelLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    labelMediumEmphasized = Defaults.labelMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelSmallEmphasized = Defaults.labelSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
)

internal object ClockExpressiveFonts {
    private const val StepsPerTransition = 24

    private fun primaryConfigForSlot(slot: IslandFontSlot, options: FontStyleOptions): SlotFontConfig {
        val local = options.configFor(slot)
        return if (options.activeLanguage != FontLanguageScope.English &&
            options.priorityFor(slot) == AlphanumericPriority.English
        ) {
            options.configFor(slot, FontLanguageScope.English)
        } else {
            local
        }
    }

    private fun fallbackSourceForSlot(slot: IslandFontSlot, options: FontStyleOptions): IslandFontSource? {
        if (options.activeLanguage == FontLanguageScope.English ||
            options.priorityFor(slot) != AlphanumericPriority.English
        ) return null
        val local = options.configFor(slot)
        val english = options.configFor(slot, FontLanguageScope.English)
        if (local == english) return null
        return slotConfigToFontSource(local, options)
    }

    fun digits(progress: Float, options: FontStyleOptions): FontFamily {
        val config = primaryConfigForSlot(IslandFontSlot.Timer, options)
        val fallback = fallbackSourceForSlot(IslandFontSlot.Timer, options)
        val clamped = progress.coerceIn(0f, 2f)
        val quantized = (clamped * StepsPerTransition).roundToInt().toFloat() / StepsPerTransition
        return when (config) {
            is SlotFontConfig.Roboto -> {
                val base = config.axes.clamped()
                val paused = base.copy(
                    weight = (base.weight - 320).coerceIn(220, 900),
                    width = (base.width - 18f).coerceIn(40f, 145f),
                    grade = (base.grade - 55f).coerceIn(-200f, 150f),
                ).clamped()
                val urgent = base.copy(
                    weight = (base.weight + 140).coerceIn(300, 1000),
                    width = (base.width + 12f).coerceIn(40f, 151f),
                    grade = (base.grade + 75f).coerceIn(-200f, 150f),
                    slant = (base.slant - 4f).coerceIn(-10f, 0f),
                ).clamped()
                val morphed = if (quantized <= 1f) {
                    RobotoFlexAxes.interpolate(paused, base, quantized)
                } else {
                    RobotoFlexAxes.interpolate(base, urgent, quantized - 1f)
                }
                robotoFlexFamily(morphed, fallback)
            }
            is SlotFontConfig.GoogleSans -> {
                val base = config.axes.clamped()
                val paused = base.copy(
                    weight = (base.weight - 280).coerceIn(200, 900),
                    width = (base.width - 10f).coerceIn(40f, 145f),
                    roundness = (base.roundness - 40f).coerceIn(0f, 100f),
                ).clamped()
                val urgent = base.copy(
                    weight = (base.weight + 160).coerceIn(300, 1000),
                    width = (base.width + 10f).coerceIn(40f, 151f),
                    roundness = (base.roundness + 20f).coerceIn(0f, 100f),
                ).clamped()
                val morphed = if (quantized <= 1f) {
                    GoogleSansFlexAxes.interpolate(paused, base, quantized)
                } else {
                    GoogleSansFlexAxes.interpolate(base, urgent, quantized - 1f)
                }
                googleSansFlexFamily(morphed, fallback)
            }
            SlotFontConfig.MPlusRounded,
            is SlotFontConfig.MPlus1,
            is SlotFontConfig.CustomFile -> resolveEffectiveSlotFont(IslandFontSlot.Timer, options)
        }
    }

    fun running(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Timer, options)

    fun urgent(options: FontStyleOptions): FontFamily =
        digits(2f, options)

    fun fraction(options: FontStyleOptions): FontFamily {
        val config = primaryConfigForSlot(IslandFontSlot.Timer, options)
        val fallback = fallbackSourceForSlot(IslandFontSlot.Timer, options)
        return when (config) {
            is SlotFontConfig.Roboto -> robotoFlexFamily(
                config.axes.copy(
                    weight = (config.axes.weight - 140).coerceIn(300, 900),
                    width = (config.axes.width - 10f).coerceIn(40f, 140f),
                    opticalSize = 24f,
                ),
                fallback,
            )
            is SlotFontConfig.GoogleSans -> googleSansFlexFamily(
                config.axes.copy(
                    weight = (config.axes.weight - 100).coerceIn(300, 900),
                    opticalSize = 24f,
                ),
                fallback,
            )
            SlotFontConfig.MPlusRounded,
            is SlotFontConfig.MPlus1,
            is SlotFontConfig.CustomFile -> resolveEffectiveSlotFont(IslandFontSlot.Timer, options)
        }
    }
}

internal object NavigationExpressiveFonts {
    private const val FlightSteps = 20

    fun flightEndpoint(emphasis: Float, options: FontStyleOptions): FontFamily {
        val useEnglish = options.activeLanguage != FontLanguageScope.English &&
            options.priorityFor(IslandFontSlot.NavFlight) == AlphanumericPriority.English
        val config = if (useEnglish) {
            options.configFor(IslandFontSlot.NavFlight, FontLanguageScope.English)
        } else {
            options.configFor(IslandFontSlot.NavFlight)
        }
        val fallback = if (useEnglish) {
            val local = options.configFor(IslandFontSlot.NavFlight)
            if (local != config) slotConfigToFontSource(local, options) else null
        } else null
        val t = (emphasis.coerceIn(0f, 1f) * FlightSteps).roundToInt().toFloat() / FlightSteps
        return when (config) {
            is SlotFontConfig.Roboto -> {
                val base = config.axes.clamped()
                val low = base.copy(
                    weight = (base.weight - 420).coerceIn(220, 700),
                    width = (base.width * 0.55f).coerceIn(40f, 95f),
                    grade = (base.grade - 50f).coerceIn(-200f, 150f),
                    slant = 0f,
                    opticalSize = 72f,
                ).clamped()
                val high = base.copy(
                    weight = (base.weight + 140).coerceIn(600, 1000),
                    width = (base.width * 1.24f).coerceIn(105f, 151f),
                    grade = (base.grade + 45f).coerceIn(-200f, 150f),
                    slant = minOf(base.slant, -8f).coerceIn(-10f, 0f),
                    opticalSize = 72f,
                ).clamped()
                robotoFlexFamily(RobotoFlexAxes.interpolate(low, high, t), fallback)
            }
            is SlotFontConfig.GoogleSans -> {
                val base = config.axes.clamped()
                val low = base.copy(
                    weight = (base.weight - 340).coerceIn(220, 700),
                    width = (base.width * 0.62f).coerceIn(45f, 95f),
                    slant = 0f,
                    opticalSize = 72f,
                ).clamped()
                val high = base.copy(
                    weight = (base.weight + 200).coerceIn(600, 1000),
                    width = (base.width * 1.28f).coerceIn(105f, 151f),
                    slant = minOf(base.slant, -8f).coerceIn(-10f, 0f),
                    opticalSize = 72f,
                ).clamped()
                googleSansFlexFamily(GoogleSansFlexAxes.interpolate(low, high, t), fallback)
            }
            SlotFontConfig.MPlusRounded,
            is SlotFontConfig.MPlus1,
            is SlotFontConfig.CustomFile -> resolveEffectiveSlotFont(IslandFontSlot.NavFlight, options)
        }
    }

    fun shinkansenHero(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavShinkansen, options)

    fun trainHero(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavTrain, options)

    fun busHero(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavBus, options)

    fun walkHero(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavWalk, options)

    fun walkTime(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavWalk, options, opticalSizeOverride = 24f)

    fun carHero(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.NavCar, options)

    fun metricPill(options: FontStyleOptions, mode: NavigationTransportMode): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.forNavigationMode(mode), options, opticalSizeOverride = 18f)
}

internal object IslandActivityFonts {
    fun musicTitle(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Music, options)

    fun charging(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Charging, options)

    fun paymentAmount(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Payment, options)

    fun callReadout(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Call, options)

    fun bluetoothReadout(options: FontStyleOptions): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.Bluetooth, options)

    fun compactNavigation(options: FontStyleOptions, mode: NavigationTransportMode): FontFamily =
        resolveEffectiveSlotFont(IslandFontSlot.forNavigationMode(mode), options, opticalSizeOverride = 18f)

    fun compactClock(options: FontStyleOptions, emphasized: Boolean): FontFamily =
        if (emphasized) ClockExpressiveFonts.urgent(options) else ClockExpressiveFonts.running(options)
}
