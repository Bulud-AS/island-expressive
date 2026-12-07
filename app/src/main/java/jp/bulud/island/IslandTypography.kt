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
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

private data class IslandTypefaceFont(
    override val weight: FontWeight,
    val width: Float = 100f,
    val roundness: Float = 50f,
    val slant: Float = 0f,
    val opticalSize: Float? = null,
) : AndroidFont(
    FontLoadingStrategy.Blocking,
    IslandTypefaceLoader,
    FontVariation.Settings(),
) {
    override val style = FontStyle.Normal
}

private object IslandTypefaceLoader : AndroidFont.TypefaceLoader {
    private var japaneseFamily: AndroidPlatformFontFamily? = null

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

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface {
        val spec = font as? IslandTypefaceFont
        val weight = font.weight.weight
        val width = spec?.width ?: 100f
        val roundness = spec?.roundness ?: 50f
        val slant = spec?.slant ?: 0f
        val variation = buildString {
            append("'wght' ").append(weight)
            append(", 'ROND' ").append(roundness)
            if (width != 100f) append(", 'wdth' ").append(width)
            if (slant != 0f) append(", 'slnt' ").append(slant)
            spec?.opticalSize?.let { append(", 'opsz' ").append(it) }
        }
        val latin = AndroidPlatformFont.Builder(context.resources, R.font.google_sans_flex)
            .setFontVariationSettings(variation)
            .setWeight(weight)
            .build()
        return Typeface.CustomFallbackBuilder(AndroidPlatformFontFamily.Builder(latin).build())
            .addCustomFallback(japaneseFamily(context))
            .setSystemFallback("sans-serif")
            .setStyle(AndroidPlatformFontStyle(weight, AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT))
            .build()
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface =
        loadBlocking(context, font)
}

private val IslandFontFamily = FontFamily(
    listOf(300, 400, 500, 600, 700).map { IslandTypefaceFont(FontWeight(it)) }
)

private val Defaults = Typography()

val IslandTypography = Typography(
    displayLarge = Defaults.displayLarge.copy(fontFamily = IslandFontFamily),
    displayMedium = Defaults.displayMedium.copy(fontFamily = IslandFontFamily),
    displaySmall = Defaults.displaySmall.copy(fontFamily = IslandFontFamily),
    headlineLarge = Defaults.headlineLarge.copy(fontFamily = IslandFontFamily),
    headlineMedium = Defaults.headlineMedium.copy(fontFamily = IslandFontFamily),
    headlineSmall = Defaults.headlineSmall.copy(fontFamily = IslandFontFamily),
    titleLarge = Defaults.titleLarge.copy(fontFamily = IslandFontFamily),
    titleMedium = Defaults.titleMedium.copy(fontFamily = IslandFontFamily),
    titleSmall = Defaults.titleSmall.copy(fontFamily = IslandFontFamily),
    bodyLarge = Defaults.bodyLarge.copy(fontFamily = IslandFontFamily),
    bodyMedium = Defaults.bodyMedium.copy(fontFamily = IslandFontFamily),
    bodySmall = Defaults.bodySmall.copy(fontFamily = IslandFontFamily),
    labelLarge = Defaults.labelLarge.copy(fontFamily = IslandFontFamily),
    labelMedium = Defaults.labelMedium.copy(fontFamily = IslandFontFamily),
    labelSmall = Defaults.labelSmall.copy(fontFamily = IslandFontFamily),
    displayLargeEmphasized = Defaults.displayLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    displayMediumEmphasized = Defaults.displayMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    displaySmallEmphasized = Defaults.displaySmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    headlineLargeEmphasized = Defaults.headlineLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold),
    headlineMediumEmphasized = Defaults.headlineMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold),
    headlineSmallEmphasized = Defaults.headlineSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold),
    titleLargeEmphasized = Defaults.titleLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold),
    titleMediumEmphasized = Defaults.titleMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    titleSmallEmphasized = Defaults.titleSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    bodyLargeEmphasized = Defaults.bodyLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium),
    bodyMediumEmphasized = Defaults.bodyMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium),
    bodySmallEmphasized = Defaults.bodySmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Medium),
    labelLargeEmphasized = Defaults.labelLargeEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.Bold),
    labelMediumEmphasized = Defaults.labelMediumEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
    labelSmallEmphasized = Defaults.labelSmallEmphasized.copy(fontFamily = IslandFontFamily, fontWeight = FontWeight.SemiBold),
)

internal object ClockExpressiveFonts {
    private const val StepsPerTransition = 32
    private data class Axes(val weight: Int, val roundness: Float, val width: Float)
    private val paused = Axes(460, 42f, 95f)
    private val running = Axes(760, 100f, 103f)
    private val urgent = Axes(850, 100f, 108f)
    val Running = family(running)
    val Urgent = family(urgent)
    val Fraction = family(Axes(600, 90f, 92f), opticalSize = 24f)

    // Reuse intermediate faces across pauses and resumes.
    private val transitionFaces by lazy {
        val toRunning = interpolate(paused, running)
        toRunning + Running + interpolate(running, urgent).drop(1) + Urgent
    }

    fun digits(progress: Float): FontFamily {
        return transitionFaces[(progress.coerceIn(0f, 2f) * StepsPerTransition).roundToInt()]
    }

    private fun interpolate(from: Axes, to: Axes) = List(StepsPerTransition) { index ->
        val progress = index.toFloat() / StepsPerTransition
        family(
            Axes(
                weight = lerp(from.weight, to.weight, progress),
                roundness = lerp(from.roundness, to.roundness, progress),
                width = lerp(from.width, to.width, progress),
            )
        )
    }

    private fun family(axes: Axes, opticalSize: Float = 48f) = FontFamily(
        Font(
            R.font.google_sans_flex,
            weight = FontWeight(axes.weight),
            variationSettings = FontVariation.Settings(
                FontVariation.weight(axes.weight),
                FontVariation.Setting("ROND", axes.roundness),
                FontVariation.Setting("wdth", axes.width),
                FontVariation.Setting("opsz", opticalSize),
            ),
        )
    )
}

internal object NavigationExpressiveFonts {
    private const val FlightSteps = 24

    private fun flex(
        weight: Int,
        width: Float,
        roundness: Float,
        slant: Float = 0f,
        opticalSize: Float = 48f,
    ): FontFamily = FontFamily(
        IslandTypefaceFont(
            weight = FontWeight(weight),
            width = width,
            roundness = roundness,
            slant = slant,
            opticalSize = opticalSize,
        )
    )

    // Pre-cached variable font ramp so Flight origin/destination endpoints morph smoothly
    // from bold-wide at departure to condensed-thin as the flight approaches arrival.
    private val flightFaces by lazy {
        List(FlightSteps + 1) { step ->
            val t = step.toFloat() / FlightSteps
            flex(
                weight = lerp(300, 900, t),
                width = lerp(55f, 148f, t),
                roundness = lerp(0f, 50f, t),
                slant = lerp(0f, -10f, t),
                opticalSize = 72f,
            )
        }
    }

    fun flightEndpoint(emphasis: Float): FontFamily =
        flightFaces[(emphasis.coerceIn(0f, 1f) * FlightSteps).roundToInt()]

    val ShinkansenHero by lazy { flex(weight = 760, width = 110f, roundness = 18f, slant = 0f, opticalSize = 48f) }
    val TrainHero by lazy { flex(weight = 780, width = 112f, roundness = 75f, slant = 0f, opticalSize = 48f) }
    val WalkHero by lazy { flex(weight = 680, width = 102f, roundness = 100f, slant = 0f, opticalSize = 48f) }
    val WalkTime by lazy { flex(weight = 620, width = 100f, roundness = 100f, slant = 0f, opticalSize = 24f) }
    val CarHero by lazy { flex(weight = 780, width = 108f, roundness = 35f, slant = 0f, opticalSize = 48f) }
    val MetricPill by lazy { flex(weight = 700, width = 96f, roundness = 65f, slant = 0f, opticalSize = 18f) }
}
