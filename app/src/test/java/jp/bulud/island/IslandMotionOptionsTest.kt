package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class IslandMotionOptionsTest {
    @Test
    fun bezierConfigRoundTripsAcrossCommaLocales() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            val custom = MotionCurveConfig.Bezier(
                basePreset = IslandMotionPreset.Overshoot,
                x1 = 0.25f,
                y1 = 1.32f,
                x2 = 0.40f,
                y2 = 0.98f,
                durationScale = 1.25f,
            )
            val serialized = custom.serialize()
            assertFalse("Must use dot decimal: $serialized", serialized.contains("0,25"))
            val parsed = MotionCurveConfig.parse(serialized, IslandMotionSlot.IslandOpen) as MotionCurveConfig.Bezier
            assertEquals(custom.basePreset, parsed.basePreset)
            assertEquals(custom.x1, parsed.x1, 0.002f)
            assertEquals(custom.y1, parsed.y1, 0.002f)
            assertEquals(custom.x2, parsed.x2, 0.002f)
            assertEquals(custom.y2, parsed.y2, 0.002f)
            assertEquals(custom.durationScale, parsed.durationScale, 0.002f)
            assertTrue(parsed.hasPossibleOvershoot())
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun springConfigRoundTripsAndClampsBounds() {
        val raw = MotionCurveConfig.SpringPhysics(
            basePreset = IslandMotionPreset.SpringBouncy,
            dampingRatio = 0.10f,
            stiffness = 5000f,
        ).clamped()
        assertEquals(0.36f, raw.dampingRatio, 0.001f)
        assertEquals(1200f, raw.stiffness, 0.001f)

        val parsed = MotionCurveConfig.parse(raw.serialize(), IslandMotionSlot.ControlsAndShapes) as MotionCurveConfig.SpringPhysics
        assertEquals(raw.dampingRatio, parsed.dampingRatio, 0.002f)
        assertEquals(raw.stiffness, parsed.stiffness, 0.2f)
    }

    @Test
    fun evaluateCubicBezierHitsEndpointsAndOvershoot() {
        assertEquals(0f, evaluateCubicBezier(0f, 0.2f, 0f, 0f, 1f), 0.001f)
        assertEquals(1f, evaluateCubicBezier(1f, 0.2f, 0f, 0f, 1f), 0.001f)
        // Linear bezier stays linear
        assertEquals(0.5f, evaluateCubicBezier(0.5f, 0f, 0f, 1f, 1f), 0.01f)
        // Overshoot bezier exceeds 1.0 mid-flight
        val peak = (1..20).maxOf { i -> evaluateCubicBezier(i / 20f, 0.22f, 1.35f, 0.36f, 1.0f) }
        assertTrue("Expected overshoot > 1.0, got $peak", peak > 1.02f)
    }

    @Test
    fun evaluateSpringResponseOscillatesWhenUnderdampedAndSettlesNearOne() {
        assertEquals(0f, evaluateSpringResponse(0f, 0.5f, 400f), 0.001f)
        val peak = (1..40).maxOf { i -> evaluateSpringResponse(i / 40f, 0.45f, 400f) }
        val end = evaluateSpringResponse(1f, 0.45f, 400f)
        assertTrue("Underdamped spring should overshoot > 1.0, got $peak", peak > 1.05f)
        assertTrue("Spring should settle near 1.0, got $end", end in 0.90f..1.05f)
    }

    @Test
    fun navigationLayoutStyleParsesBothAndDefaultsToExpressiveBento() {
        assertEquals(NavigationLayoutStyle.ExpressiveBento, NavigationLayoutStyle.fromId(null))
        assertEquals(NavigationLayoutStyle.ExpressiveBento, NavigationLayoutStyle.fromId("unknown"))
        assertEquals(NavigationLayoutStyle.ExpressiveBento, NavigationLayoutStyle.fromId("expressive_bento"))
        assertEquals(NavigationLayoutStyle.Classic, NavigationLayoutStyle.fromId("classic"))
    }

    @Test
    fun verticalIntensityMapsMonotonicallyFromAnticipationToOvershoot() {
        val base = IslandMotionPreset.Standard.defaultConfig() as MotionCurveConfig.Bezier
        val samples = listOf(-0.20f, 0.15f, 0.50f, 0.90f, 1.35f)
        val midValues = samples.map { applyBezierVerticalIntensity(base, it).evaluateAt(0.5f) }
        for (i in 1 until midValues.size) {
            assertTrue(
                "Midpoint should increase monotonically: $midValues",
                midValues[i] > midValues[i - 1],
            )
        }
        val overshootCurve = applyBezierVerticalIntensity(base, 1.35f)
        assertTrue(overshootCurve.hasPossibleOvershoot())
        val dipCurve = applyBezierVerticalIntensity(base, -0.20f)
        assertTrue(dipCurve.y1 < 0f)
    }
}
