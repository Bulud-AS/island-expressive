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
    private var hardwareVolumeDetected = false
    private var referenceDb: Double? = null
    private var belowReferenceFrames = 0

    fun resetReference() {
        hardwareVolumeDetected = false
        referenceDb = null
        belowReferenceFrames = 0
    }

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
        adaptiveReference: Boolean = false,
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
        val rawAttenuationDb = if (softwareVolumeApplied) outputVolumeDb.coerceIn(-60f, 0f).toDouble() else 0.0
        if (rmsMb != null && rawAttenuationDb < -1.0 && rmsMb / 100.0 > rawAttenuationDb + 1.0) {
            hardwareVolumeDetected = true
        }
        val attenuationDb = if (hardwareVolumeDetected) 0.0 else rawAttenuationDb
        val scale = if (rmsMb == null) {
            val boostDb = if (adaptiveReference) adaptiveBoostDb((10.0 * log10(total) - attenuationDb).coerceAtMost(0.0)) else 0.0
            10.0.pow((-attenuationDb + boostDb) / 10.0)
        } else {
            val baseDb = (rmsMb / 100.0 - attenuationDb).coerceAtMost(0.0)
            val boostDb = if (adaptiveReference) adaptiveBoostDb(baseDb) else 0.0
            10.0.pow((baseDb + boostDb).coerceAtMost(0.0) / 10.0) / total
        }
        return bands(sampleRate, fft.size) { bin -> power[bin] * scale }
    }

    private fun adaptiveBoostDb(baseDb: Double): Double {
        if (baseDb <= -86.0) return 0.0
        val current = referenceDb
        val updated = when {
            current == null -> {
                belowReferenceFrames = 0
                baseDb
            }
            baseDb > current -> {
                belowReferenceFrames = 0
                current + (baseDb - current) * 0.25
            }
            baseDb >= current - 6.0 -> {
                belowReferenceFrames = 0
                current + (baseDb - current) * 0.015
            }
            else -> {
                belowReferenceFrames++
                if (belowReferenceFrames >= 18 && baseDb > -82.0) current + (baseDb - current) * 0.08
                else current
            }
        }
        referenceDb = updated
        // Leave well-calibrated outputs (around -18 dBFS and above) untouched while lifting
        // devices whose speaker volume curve attenuates Visualizer more than getStreamVolumeDb reports.
        return if (updated < -18.0) (-14.0 - updated).coerceIn(0.0, 54.0) else 0.0
    }

    private fun bands(rate: Int, n: Int, power: (Int) -> Double): List<Float> {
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
        if (energy < 1e-10) 0f else ((10.0 * log10(energy) + 49.0) / 41.0)
            .coerceIn(0.0, 1.0).pow(1.55).toFloat()
        }
    }
}
