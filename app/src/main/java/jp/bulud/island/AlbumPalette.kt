package jp.bulud.island

import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal data class AlbumPalette(
    val backgroundBottom: Color,
    val spectrumStart: Color,
    val spectrumEnd: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val surfaceVariant: Color,
    val isSingleColor: Boolean,
) {
    fun applyTo(base: ColorScheme): ColorScheme = base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        surfaceVariant = surfaceVariant,
    )

    companion object {
        fun fromBitmap(bitmap: Bitmap): AlbumPalette {
            val scaled = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
            val pixels = IntArray(32 * 32)
            scaled.getPixels(pixels, 0, 32, 0, 0, 32, 32)
            if (scaled !== bitmap) scaled.recycle()
            return fromPixels(pixels)
        }

        fun fromPixels(pixels: IntArray): AlbumPalette {
            data class Bucket(var count: Int = 0, var rSum: Long = 0, var gSum: Long = 0, var bSum: Long = 0, var sSum: Double = 0.0, var vSum: Double = 0.0) {
                fun avgRgb(): Triple<Int, Int, Int> = Triple((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
                fun score(): Double {
                    val avgS = sSum / count
                    val avgV = vSum / count
                    val midV = 1.0 - abs(avgV - 0.55) * 0.6
                    return count * (0.35 + 0.65 * avgS) * midV.coerceAtLeast(0.25)
                }
            }

            // 24 hue bins for chromatic colors + 1 achromatic bin (index 24)
            val buckets = Array(25) { Bucket() }
            val fallback = Bucket()

            for (pixel in pixels) {
                val a = (pixel ushr 24) and 0xFF
                if (a < 128) continue
                val r = (pixel ushr 16) and 0xFF
                val g = (pixel ushr 8) and 0xFF
                val b = pixel and 0xFF
                val (h, s, v) = rgbToHsv(r, g, b)
                fallback.count++; fallback.rSum += r; fallback.gSum += g; fallback.bSum += b; fallback.sSum += s; fallback.vSum += v
                if (v < 0.12f || (v > 0.96f && s < 0.10f)) continue
                val bin = if (s < 0.16f) 24 else ((h / 360f) * 24f).toInt().coerceIn(0, 23)
                buckets[bin].let {
                    it.count++; it.rSum += r; it.gSum += g; it.bSum += b; it.sSum += s; it.vSum += v
                }
            }

            val candidates = buckets.filter { it.count > 0 }.sortedByDescending { it.score() }
            val primaryBucket = candidates.firstOrNull() ?: fallback.takeIf { it.count > 0 }
            val (r1, g1, b1) = primaryBucket?.avgRgb() ?: Triple(0x90, 0xA8, 0x78)
            val hsv1 = rgbToHsv(r1, g1, b1)

            val primaryScore = primaryBucket?.score() ?: 1.0
            val secondaryBucket = candidates.drop(1).firstOrNull { candidate ->
                if (candidate.score() < primaryScore * 0.16) return@firstOrNull false
                val (r2, g2, b2) = candidate.avgRgb()
                val hsv2 = rgbToHsv(r2, g2, b2)
                val hueDiff = hueDistance(hsv1.first, hsv2.first)
                val bothChromatic = hsv1.second >= 0.16f && hsv2.second >= 0.16f
                if (bothChromatic) hueDiff >= 28f else colorDistance(r1, g1, b1, r2, g2, b2) >= 0.25f
            }

            val isSingle = secondaryBucket == null
            val hsv2 = if (secondaryBucket != null) {
                val (r2, g2, b2) = secondaryBucket.avgRgb()
                rgbToHsv(r2, g2, b2)
            } else hsv1

            val bgBottom = hsvColor(hsv1.first, (hsv1.second * 0.85f).coerceAtMost(0.68f), if (hsv1.second < 0.12f) 0.18f else 0.28f)
            val spec1 = hsvColor(hsv1.first, hsv1.second.coerceAtMost(0.76f), max(0.80f, hsv1.third))
            val spec2 = if (isSingle) spec1 else hsvColor(hsv2.first, hsv2.second.coerceAtMost(0.76f), max(0.80f, hsv2.third))

            // Material 3 Expressive pastel tones derived from the album accent
            val pastelSat = if (hsv1.second < 0.12f) hsv1.second else hsv1.second.coerceIn(0.28f, 0.44f)
            val primary = hsvColor(hsv1.first, pastelSat, 0.94f)
            val onPrimary = hsvColor(hsv1.first, (pastelSat * 1.15f).coerceAtMost(0.60f), 0.16f)
            val primaryContainer = hsvColor(hsv1.first, (pastelSat * 0.95f).coerceAtMost(0.42f), 0.30f)
            val onPrimaryContainer = hsvColor(hsv1.first, (pastelSat * 0.75f).coerceAtMost(0.32f), 0.96f)

            val secHue = if (isSingle) hsv1.first else hsv2.first
            val secRawSat = if (isSingle) hsv1.second else hsv2.second
            val secSat = if (secRawSat < 0.12f) secRawSat else secRawSat.coerceIn(0.22f, 0.38f)
            val secondaryContainer = hsvColor(secHue, secSat, 0.28f)
            val onSecondaryContainer = hsvColor(secHue, (secSat * 0.8f).coerceAtMost(0.30f), 0.94f)
            val surfaceVariant = hsvColor(hsv1.first, (pastelSat * 0.6f).coerceAtMost(0.28f), 0.32f)

            return AlbumPalette(
                backgroundBottom = bgBottom,
                spectrumStart = spec1,
                spectrumEnd = spec2,
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                surfaceVariant = surfaceVariant,
                isSingleColor = isSingle,
            )
        }

        private fun hueDistance(h1: Float, h2: Float): Float {
            val d = abs(h1 - h2) % 360f
            return if (d > 180f) 360f - d else d
        }

        private fun colorDistance(r1: Int, g1: Int, b1: Int, r2: Int, g2: Int, b2: Int): Float {
            val dr = (r1 - r2) / 255f
            val dg = (g1 - g2) / 255f
            val db = (b1 - b2) / 255f
            return sqrt(dr * dr + dg * dg + db * db) / sqrt(3f)
        }

        private fun rgbToHsv(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
            val rf = r / 255f; val gf = g / 255f; val bf = b / 255f
            val maxC = max(rf, max(gf, bf))
            val minC = min(rf, min(gf, bf))
            val delta = maxC - minC
            val h = when {
                delta < 1e-5f -> 0f
                maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
                maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
                else -> 60f * (((rf - gf) / delta) + 4f)
            }.let { if (it < 0f) it + 360f else it }
            val s = if (maxC < 1e-5f) 0f else delta / maxC
            return Triple(h, s, maxC)
        }

        private fun hsvColor(h: Float, s: Float, v: Float): Color {
            val c = v * s
            val x = c * (1f - abs((h / 60f) % 2f - 1f))
            val m = v - c
            val (r1, g1, b1) = when {
                h < 60f -> Triple(c, x, 0f)
                h < 120f -> Triple(x, c, 0f)
                h < 180f -> Triple(0f, c, x)
                h < 240f -> Triple(0f, x, c)
                h < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            return Color(
                red = (r1 + m).coerceIn(0f, 1f),
                green = (g1 + m).coerceIn(0f, 1f),
                blue = (b1 + m).coerceIn(0f, 1f),
            )
        }
    }
}
