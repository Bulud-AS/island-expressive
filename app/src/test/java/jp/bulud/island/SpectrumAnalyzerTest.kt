package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SpectrumAnalyzerTest {
    @Test fun rmsFallbackRecoversOnlyAfterThreeConsecutiveValidProbes() {
        val gate = SpectrumRmsRecovery()
        assertFalse(gate.observe(-4200))
        assertFalse(gate.observe(-9600))
        assertFalse(gate.observe(-4200))
        assertFalse(gate.observe(null))
        assertFalse(gate.observe(-4100))
        assertFalse(gate.observe(-4000))
        assertTrue(gate.observe(-4300))
        gate.reset()
        assertFalse(gate.observe(-4000))
    }

    @Test fun asPlayedFallbackCapsSpeakerBoostWhenRmsIsUnavailable() {
        val data = ByteArray(1024).apply { this[2 * 16] = 8 }
        val analyzer = SpectrumAnalyzer()
        val capped = analyzer.visualizer(data, 48000, outputVolumeDb = -6f)
        val m08 = analyzer.visualizer(data, 48000, outputVolumeDb = -26f)
        val veryLowVolume = analyzer.visualizer(data, 48000, outputVolumeDb = -55f)
        assertEquals(capped, m08)
        assertEquals(capped, veryLowVolume)
        assertTrue(m08[4] in 0.01f..0.6f)
        assertEquals(
            analyzer.visualizer(data, 48000),
            analyzer.visualizer(data, 48000, outputVolumeDb = -26f, softwareVolumeApplied = false),
        )
        assertTrue(analyzer.visualizer(data, 48000, outputVolumeDb = Float.NEGATIVE_INFINITY).all { it == 0f })
    }

    @Test fun trackTransitionSuppressesStaleFramesAndRampsInNewAudio() {
        assertEquals(1f, spectrumTrackGain(0, 3), 0f)
        assertEquals(0f, spectrumTrackGain(1000, 999), 0f)
        assertEquals(0f, spectrumTrackGain(1000, 1120), 0f)
        assertEquals(0.5f, spectrumTrackGain(1000, 1200), 0f)
        assertEquals(1f, spectrumTrackGain(1000, 1280), 0f)
        assertEquals(1f, spectrumTrackGain(1000, 2500), 0f)
    }
    @Test fun customFrequencyRangeIsUsedAndUpdatesLive() {
        var range = SpectrumRange()
        val analyzer = SpectrumAnalyzer(range = { range })
        assertEquals(4, analyzer.pcm(tone(750.0), 48000).let { values -> values.indices.maxBy { values[it] } })
        range = SpectrumRange(20f, 1000f, 4000f, 16000f)
        assertEquals(2, analyzer.pcm(tone(750.0), 48000).let { values -> values.indices.maxBy { values[it] } })
        assertTrue(range.edges().toList().zipWithNext().all { (a, b) -> a < b })
        assertFalse(SpectrumRange(1000f, 100f, 2000f, 4000f).valid())
    }
    private fun tone(hz: Double, rate: Int = 48000) = ShortArray(4096) { (sin(2 * PI * hz * it / rate) * 12000).toInt().toShort() }
    @Test fun silenceIsActuallySilent() { assertTrue(SpectrumAnalyzer().pcm(ShortArray(4096), 48000).all { it == 0f }) }
    @Test fun lowMidHighStayInTheirPositions() {
        for ((hz, expected) in listOf(100.0 to 1, 750.0 to 4, 6000.0 to 7)) {
            val bars = SpectrumAnalyzer().pcm(tone(hz), 48000)
            assertEquals("Tone $hz: $bars", expected, bars.indices.maxBy { bars[it] })
            val otherGroups = bars.filterIndexed { i, _ -> i / 3 != expected / 3 }
            assertTrue("Cross-band leakage $hz: $bars", otherGroups.max() < bars[expected] * 0.3f)
        }
    }
    @Test fun sampleRateChangesPreserveFrequencyMapping() {
        for (rate in listOf(44100, 48000)) assertEquals(4, SpectrumAnalyzer().pcm(tone(750.0, rate), rate).let { b -> b.indices.maxBy { b[it] } })
    }
    @Test fun quieterAudioProducesLowerBars() {
        val loud = tone(750.0); val quiet = ShortArray(4096) { (loud[it] / 20).toShort() }
        assertTrue(SpectrumAnalyzer().pcm(loud, 48000)[4] > SpectrumAnalyzer().pcm(quiet, 48000)[4])
    }
    @Test fun visualizerSignedComplexBinsMapCorrectly() {
        val data = ByteArray(1024); data[2 * 128] = -64; data[2 * 128 + 1] = 32
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertEquals(7, bars.indices.maxBy { bars[it] })
        assertTrue(bars.filterIndexed { i, _ -> i != 7 }.all { it == 0f })
    }
    @Test fun visualizerQuantizationNoiseDoesNotAnimateTreble() {
        val data = ByteArray(1024) { if (it % 2 == 0) 1 else -1 }
        data[4] = 35; data[5] = -20
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertTrue(bars[1] > 0f)
        assertTrue(bars.drop(3).all { it == 0f })
    }
    @Test fun strongAudioStillLeavesHeadroomAndHasWideVariation() {
        val loud = tone(750.0); val quiet = ShortArray(4096) { (loud[it] / 10).toShort() }
        val a = SpectrumAnalyzer().pcm(loud, 48000)[4]
        val b = SpectrumAnalyzer().pcm(quiet, 48000)[4]
        assertTrue(a < 0.95f)
        assertTrue(a > b * 3)
    }
    @Test fun visualizerSubBassBandIsActive() {
        val data = ByteArray(1024); data[2] = 64
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertTrue(bars[0] > 0f)
    }
    @Test fun visualizerVolumeAndBluetoothAreUnified() {
        val data = ByteArray(1024); data[2 * 16] = 64
        val analyzer = SpectrumAnalyzer()
        val fullVol = analyzer.visualizer(data, 48000, rmsMb = -2000, outputVolumeDb = 0f, softwareVolumeApplied = true)
        val lowVolSoftware = analyzer.visualizer(data, 48000, rmsMb = -4000, outputVolumeDb = -20f, softwareVolumeApplied = true)
        val bluetoothAbsVol = analyzer.visualizer(data, 48000, rmsMb = -2000, outputVolumeDb = -20f, softwareVolumeApplied = false)
        val muted = analyzer.visualizer(data, 48000, rmsMb = -2000, outputVolumeDb = Float.NEGATIVE_INFINITY, softwareVolumeApplied = true)
        assertEquals(fullVol[4], lowVolSoftware[4], 0.01f)
        assertEquals(fullVol[4], bluetoothAbsVol[4], 0.01f)
        assertTrue(muted.all { it == 0f })
    }

    @Test fun brokenOemVolumeCurveFallsBackToNormalizedSpeakerAttenuation() {
        // Standard Android: reportedMaxDb == 0f -> reportedDb is trusted verbatim.
        assertEquals(-21.5f, resolveSpectrumVolumeDb(7, 0, 16, -21.5f, 0f, -58f), 0.01f)
        // MagicOS-like 10x index bug: reportedMaxDb == -48.33f -> normalized fallback anchored to -61 dB floor.
        val vol2Db = resolveSpectrumVolumeDb(2, 0, 16, -61.0f, -48.33f, -61.0f)
        val vol7Db = resolveSpectrumVolumeDb(7, 0, 16, -56.2f, -48.33f, -61.0f)
        val vol12Db = resolveSpectrumVolumeDb(12, 0, 16, -51.83f, -48.33f, -61.0f)
        val vol16Db = resolveSpectrumVolumeDb(16, 0, 16, -48.33f, -48.33f, -61.0f)
        assertEquals(-45.14f, vol2Db, 0.2f)
        assertEquals(-22.72f, vol7Db, 0.2f)
        assertEquals(-7.93f, vol12Db, 0.2f)
        assertEquals(0f, vol16Db, 0.01f)
        assertEquals(Float.NEGATIVE_INFINITY, resolveSpectrumVolumeDb(0, 0, 16, -61.0f, -48.33f, -61.0f))

        // Measured Magic V3 Apple Music RMS at vol 2 (-58.0 dB), vol 7 (-33.0 dB), vol 12 (-19.9 dB)
        // should produce consistent, calmer bars on estimated speaker curves while keeping standard paths unchanged.
        assertFalse(hasBrokenOemVolumeCurve(-21.5f, 0f))
        assertTrue(hasBrokenOemVolumeCurve(-56.2f, -48.33f))
        val data = ByteArray(1024); data[2 * 16] = 64
        val analyzer = SpectrumAnalyzer()
        val low = analyzer.visualizer(data, 48000, rmsMb = -5800, outputVolumeDb = vol2Db, softwareVolumeApplied = true, estimatedSpeakerCurve = true)[4]
        val mid = analyzer.visualizer(data, 48000, rmsMb = -3300, outputVolumeDb = vol7Db, softwareVolumeApplied = true, estimatedSpeakerCurve = true)[4]
        val high = analyzer.visualizer(data, 48000, rmsMb = -1990, outputVolumeDb = vol12Db, softwareVolumeApplied = true, estimatedSpeakerCurve = true)[4]
        val standard = analyzer.visualizer(data, 48000, rmsMb = -3300, outputVolumeDb = vol7Db, softwareVolumeApplied = true, estimatedSpeakerCurve = false)[4]
        val bluetooth = analyzer.visualizer(data, 48000, rmsMb = -1200, outputVolumeDb = vol7Db, softwareVolumeApplied = false, estimatedSpeakerCurve = true)[4]
        val standardBluetooth = analyzer.visualizer(data, 48000, rmsMb = -1200, outputVolumeDb = vol7Db, softwareVolumeApplied = false, estimatedSpeakerCurve = false)[4]
        assertTrue("low=$low should be active", low > 0.5f)
        assertTrue("estimated speaker curve ($mid) should be calmer than standard ($standard)", mid < standard)
        assertEquals(standardBluetooth, bluetooth, 0.001f)
        assertEquals(mid, low, 0.12f)
        assertEquals(mid, high, 0.12f)
    }
}
