package com.suzukiscope.core.gforce

import com.suzukiscope.core.field.FieldCodec
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.log.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GForceTest {

    @Test
    fun longitudinalGFollowsTheSpeedSlope() {
        val estimator = LongitudinalAccelerationEstimator()
        // 0 -> 36 km/h in 1 s is 10 m/s², about 1.02 g.
        var result: Double? = null
        for (step in 0..5) result = estimator.add(step * 200L, step * 7.2)
        assertEquals(10 / 9.80665, result!!, 0.001)
    }

    @Test
    fun longitudinalGWaitsForHalfAWindowAndRestartsAfterAGap() {
        val estimator = LongitudinalAccelerationEstimator()
        assertNull(estimator.add(0, 50.0))
        assertNull(estimator.add(200, 50.0))
        assertNull(estimator.add(400, 50.0))
        assertEquals(0.0, estimator.add(600, 50.0)!!, 1e-9)
        assertNull(estimator.add(5_000, 80.0))
    }

    @Test
    fun envelopeKeepsTheHighestGPerDirection() {
        val envelope = GEnvelope(sectors = 4)
        envelope.add(GPoint(0.4, 0.1))
        envelope.add(GPoint(0.9, 0.1))
        envelope.add(GPoint(0.5, 0.1))
        envelope.add(GPoint(-0.2, -0.8))
        val maxima = envelope.snapshot()
        assertEquals(0.9055, maxima[0], 0.001)
        assertEquals(0.8246, maxima[2], 0.001)
        assertEquals(0.0, maxima[1])
        envelope.reset()
        assertTrue(envelope.snapshot().all { it == 0.0 })
    }

    @Test
    fun trailPairsLateralWithTheLatestLongitudinalWithinTheWindow() {
        val lateral = listOf(0L, 1_000L, 3_000L, 4_000L).map { Reading(GForceFieldIds.LATERAL, it, it / 1000.0) }
        val longitudinal = listOf(Reading(GForceFieldIds.LONGITUDINAL, 900, -0.5), Reading(GForceFieldIds.LONGITUDINAL, 3_500, 0.3))
        assertEquals(
            listOf(GPoint(1.0, -0.5), GPoint(3.0, -0.5), GPoint(4.0, 0.3)),
            gTrail(lateral, longitudinal, windowMs = 3_000),
        )
    }

    @Test
    fun longitudinalFieldsAreLoggedButHaveNoTileOfTheirOwn() {
        val registry = FieldRegistry.withExampleDefaults()
        val speedBased = registry.get(GForceFieldIds.LONGITUDINAL)!!
        val candidate = registry.get(GForceFieldIds.LONGITUDINAL_CANDIDATE)!!
        assertFalse(speedBased.enabled)
        assertTrue(speedBased.recordEnabled)
        assertFalse(candidate.enabled)
        assertTrue(candidate.recordEnabled)
        assertTrue(candidate.label.startsWith("Unconfirmed:"))
        val atRest = ByteArray(14).apply { this[13] = 0x80.toByte() }
        assertEquals(0.0, FieldCodec.decode(candidate.decode, atRest), 1e-9)
    }
}
