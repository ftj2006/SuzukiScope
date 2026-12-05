package com.suzukiscope.core.gforce

import com.suzukiscope.core.field.FieldCodec
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.log.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GForceTest {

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
    fun longitudinalComesFromTheAbsSensorAndTheSpeedEstimateIsGone() {
        val registry = FieldRegistry.withExampleDefaults()
        val field = registry.get(GForceFieldIds.LONGITUDINAL)!!
        assertEquals("Longitudinal G", field.label)
        assertEquals(0x261, field.request.targetAddress)
        assertFalse(field.enabled)
        assertTrue(field.recordEnabled)
        val atRest = ByteArray(14).apply { this[13] = 0x80.toByte() }
        assertEquals(0.0, FieldCodec.decode(field.decode, atRest), 1e-9)
        assertNull(registry.get(GForceFieldIds.RETIRED_SPEED_LONGITUDINAL))

        val saved = FieldRegistry(listOf(field.copy(id = GForceFieldIds.RETIRED_SPEED_LONGITUDINAL))).toJson()
        registry.loadFromJson(saved)
        assertNull(registry.get(GForceFieldIds.RETIRED_SPEED_LONGITUDINAL))
    }

    @Test
    fun dotIsDrawnOppositeToTheSensorOnBothAxes() {
        assertEquals(-0.4 to 0.7, GPoint(0.4, -0.7).onScreen())
    }
}
