package jp.bulud.island

import kotlin.math.*

/** Hann-windowed radix-2 FFT. Bar positions are always low → mid → high. */
class SpectrumAnalyzer(private val size: Int = 4096, private val range: () -> SpectrumRange = { SpectrumRange() }) {
    init { require(size > 1 && size and (size - 1) == 0) }
    private val real = DoubleArray(size)
    private val imag = DoubleArray(size)
    private val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
    private val twiddleReal = DoubleArray(size / 2) { cos(-2.0 * PI * it / size) }
    private val twiddleImag = DoubleArray(size / 2) { sin(-2.0 * PI * it / size) }
    private var currentRange = SpectrumRange()
    private var edges = currentRange.edges()

    fun pcm(samples: ShortArray, sampleRate: Int): List<Float> {
        require(samples.size >= size && sampleRate > 0)
        for (i in 0 until size) { real[i] = samples[i] / 32768.0 * window[i]; imag[i] = 0.0 }
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val temp = real[i]; real[i] = real[j]; real[j] = temp }
        }
        var length = 2
        while (length <= size) {
            val stride = size / length
            for (start in 0 until size step length) {
                for (k in 0 until length / 2) {
                    val c = twiddleReal[k * stride]; val s = twiddleImag[k * stride]
                    val odd = start + k + length / 2; val even = start + k
                    val tr = real[odd] * c - imag[odd] * s
                    val ti = real[odd] * s + imag[odd] * c
                    real[odd] = real[even] - tr; imag[odd] = imag[even] - ti
                    real[even] += tr; imag[even] += ti
                }
            }
            length = length shl 1
        }
        // One-sided power, corrected for the Hann window's mean-square gain (3/8).
        return bands(sampleRate, size) { bin -> (real[bin] * real[bin] + imag[bin] * imag[bin]) / (size.toDouble() * size) * (16.0 / 3.0) }
    }

    /** sampleRate is Hz; rmsMb is unnormalized power in hundredths of a decibel. */
    fun visualizer(
        fft: ByteArray,
        sampleRate: Int,
        rmsMb: Int? = null,
        outputVolumeDb: Float = 0f,
        softwareVolumeApplied: Boolean = true,
        estimatedSpeakerCurve: Boolean = false,
    ): List<Float> {
        val power = DoubleArray(fft.size / 2)
        for (bin in 1 until power.size) {
            val re = fft[bin * 2].toDouble() / 128.0
            val im = fft[bin * 2 + 1].toDouble() / 128.0
            val amplitude = (hypot(re, im) - sqrt(2.0) / 128.0).coerceAtLeast(0.0)
            power[bin] = amplitude * amplitude
        }
        val total = power.sum()
        if (!outputVolumeDb.isFinite() || total <= 1e-10 || (rmsMb != null && rmsMb <= -9000)) return List(9) { 0f }
        // Normalization is used only to preserve frequency detail in the 8-bit FFT.
        // Recover absolute band power from the separately measured, pre-normalization
        // RMS. A fading source therefore stays quiet instead of being boosted to full.
        // Cancel only the device volume curve when AudioFlinger actually applied it.
        val useEstimatedCurve = softwareVolumeApplied && estimatedSpeakerCurve
        val rawAttenuationDb = if (softwareVolumeApplied) outputVolumeDb.coerceIn(-60f, 0f).toDouble() else 0.0
        val guardMarginDb = if (useEstimatedCurve) 3.0 else 1.0
        val attenuationDb = if (rmsMb != null && rmsMb / 100.0 > rawAttenuationDb + guardMarginDb) 0.0 else rawAttenuationDb
        val scale = if (rmsMb == null) {
            // AS_PLAYED is an 8-bit fallback, not calibrated absolute loudness.
            // Inverting the full speaker attenuation here can amplify tiny bins
            // by hundreds of times after an OEM PeakRms failure. Keep a modest
            // boost without changing calibrated RMS, Bluetooth, or PCM capture.
            10.0.pow((-attenuationDb).coerceAtMost(6.0) / 10.0)
        } else 10.0.pow((rmsMb / 100.0 - attenuationDb).coerceAtMost(0.0) / 10.0) / total
        return bands(sampleRate, fft.size, calmerScale = useEstimatedCurve) { bin -> power[bin] * scale }
    }

    private fun bands(rate: Int, n: Int, calmerScale: Boolean = false, power: (Int) -> Double): List<Float> {
        val requested = range()
        if (requested != currentRange && requested.valid()) { currentRange = requested; edges = requested.edges() }
        return (0..8).map { b ->
        val first = max(1, ceil(edges[b] * n / rate).toInt())
        val last = min(n / 2 - 1, ceil(edges[b + 1] * n / rate).toInt() - 1)
        var energy = 0.0
        if (first <= last) {
            for (bin in first..last) energy += power(bin)
        } else {
            energy = power(first.coerceIn(1, n / 2 - 1))
        }
        // The same fixed dB scale is used for every band and both input paths.
        // No per-frame/per-band gain, route multiplier, or treble boost. Reserve
        // 4 dB above -4 dBFS as headroom while keeping music dynamics vivid.
        // Estimated speaker curves (e.g. OEMs with scaled volume-dB APIs) use a
        // slightly calmer ceiling/curve so their hotter post-DSP RMS stays balanced.
        if (energy < 1e-10) 0f
        else if (calmerScale) ((10.0 * log10(energy) + 46.0) / 44.0).coerceIn(0.0, 1.0).pow(1.75).toFloat()
        else ((10.0 * log10(energy) + 49.0) / 41.0).coerceIn(0.0, 1.0).pow(1.55).toFloat()
        }
    }
}

/** Ignore mixed/stale samples at hand-off, then bring in newly measured levels smoothly. */
internal fun spectrumTrackGain(trackChangedAtMs: Long, sampleAtMs: Long): Float {
    if (trackChangedAtMs == 0L) return 1f
    return ((sampleAtMs - trackChangedAtMs - 120L) / 160f).coerceIn(0f, 1f)
}

internal fun hasBrokenOemVolumeCurve(reportedDb: Float, reportedMaxDb: Float): Boolean =
    !(reportedDb.isFinite() && reportedMaxDb.isFinite() && reportedMaxDb >= -1.0f)

internal fun hasFftEnergy(fft: ByteArray): Boolean {
    val bins = fft.size / 2
    var sum = 0.0
    for (bin in 1 until bins) {
        val re = fft[bin * 2].toDouble() / 128.0
        val im = fft[bin * 2 + 1].toDouble() / 128.0
        val amp = (hypot(re, im) - sqrt(2.0) / 128.0).coerceAtLeast(0.0)
        sum += amp * amp
        if (sum > 1e-6) return true
    }
    return false
}

internal fun resolveSpectrumVolumeDb(
    index: Int,
    minIndex: Int,
    maxIndex: Int,
    reportedDb: Float,
    reportedMaxDb: Float,
    reportedMinPositiveDb: Float,
): Float {
    if (index <= minIndex || maxIndex <= minIndex) return Float.NEGATIVE_INFINITY
    if (!hasBrokenOemVolumeCurve(reportedDb, reportedMaxDb)) {
        return reportedDb.coerceAtMost(0f)
    }
    // Some OEMs (e.g. MagicOS) map getStreamVolumeDb() against a 10x internal index range,
    // reporting e.g. -48 dB even at maxIndex. Fall back to a normalized speaker curve anchored
    // to the device's own minimum positive attenuation.
    val floorDb = if (reportedMinPositiveDb.isFinite() && reportedMinPositiveDb in -80f..-20f) {
        reportedMinPositiveDb
    } else {
        -58f
    }
    val pct = ((index - minIndex).toFloat() / (maxIndex - minIndex).toFloat()).coerceIn(0f, 1f) * 100f
    val factor = when {
        pct <= 12.5f -> 1.0f - (pct / 12.5f) * 0.26f
        pct <= 25f -> 0.74f - ((pct - 12.5f) / 12.5f) * 0.18f
        pct <= 50f -> 0.56f - ((pct - 25f) / 25f) * 0.25f
        pct <= 75f -> 0.31f - ((pct - 50f) / 25f) * 0.18f
        else -> 0.13f - ((pct - 75f) / 25f) * 0.13f
    }
    return (floorDb * factor).coerceAtMost(0f)
}

/** Require multiple valid hardware probes before returning to normalized FFT. */
internal class SpectrumRmsRecovery {
    private var consecutive = 0

    fun observe(rmsMb: Int?): Boolean {
        consecutive = if (rmsMb != null && rmsMb in -8999..0) consecutive + 1 else 0
        return consecutive >= 3
    }

    fun reset() { consecutive = 0 }
}
