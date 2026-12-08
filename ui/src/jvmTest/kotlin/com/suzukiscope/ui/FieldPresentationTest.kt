package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FieldPresentationTest {
    private val defaults = FieldRegistry.withExampleDefaults()
    private fun field(id: String) = defaults.get(id)!!

    @Test
    fun boostDialNumbersBothSidesLikeARealGauge() {
        val ticks = dialTicks(min = -1.0, max = 2.0, major = 0.5, minor = 0.1, vacuumMajor = 0.2)
        val labels = ticks.filter { it.major }.sortedBy { it.value }.map { it.label }
        assertEquals(listOf("1.0", "0.8", "0.6", "0.4", "0.2", "0", "0.5", "1.0", "1.5", "2.0"), labels)
        // Minor ticks every 0.1, never on top of a numbered one.
        val minors = ticks.filter { !it.major }.map { it.value }
        assertTrue(minors.none { m -> ticks.any { it.major && kotlin.math.abs(it.value - m) < 1e-6 } })
        assertTrue(ticks.filter { it.vacuum }.all { it.value < 0 })
    }

    @Test
    fun tachometerNumbersInThousands() {
        val ticks = dialTicks(min = 0.0, max = 7000.0, major = 1000.0, minor = 250.0, vacuumMajor = null, labelDivisor = 1000.0)
        assertEquals((0..7).map { it.toString() }, ticks.filter { it.major }.sortedBy { it.value }.map { it.label })
        assertEquals(21, ticks.count { !it.major })
    }

    @Test
    fun rpmFieldUsesTheTachometerFace() {
        val rpm = field("engine.rpm")
        assertEquals(1000.0, rpm.gaugeMajorTickInterval)
        assertEquals(1000.0, rpm.gaugeLabelDivisor)
    }

    @Test
    fun aTemperatureIsColdBelowItsColdLimitOnly() {
        val oil = com.suzukiscope.core.field.FieldRegistry.withExampleDefaults().get("engine.oil_temp")!!
        assertEquals(LimitLevel.COLD, limitLevelOf(oil, 69.0))
        assertNull(limitLevelOf(oil, 70.0))
        assertNull(limitLevelOf(oil, 20.0, available = false))
    }

    @Test
    fun limitLevelFollowsTheFieldsOwnThresholds() {
        val rpm = field("engine.rpm") // warning 6000, critical 6500
        assertNull(limitLevelOf(rpm, 5999.0))
        assertEquals(LimitLevel.WARNING, limitLevelOf(rpm, 6000.0))
        assertEquals(LimitLevel.CRITICAL, limitLevelOf(rpm, 6800.0))
        assertNull(limitLevelOf(rpm, 6800.0, available = false))
        assertNull(limitLevelOf(rpm, null))
    }

    @Test
    fun chipValuesJoinUnitsTheWayTheyAreWritten() {
        assertEquals("24.5\u00B0C", chipValue("celsius", 24.5, 1))
        assertEquals("63%", chipValue("%", 63.0, 0))
        assertEquals("14.2 V", chipValue("V", 14.2, 1))
        // No reading: a dash, still with its unit.
        assertEquals("\u2013 V", chipValue("V", null, 1))
    }

    @Test
    fun defaultShortNamesApplyUntilTheUserSetsOne() {
        assertEquals("RPM", compactLabel(field("engine.rpm")))
        assertEquals("Pedal", compactLabel(field("engine.accelerator_pedal")))
        assertEquals("Revs", compactLabel(field("engine.rpm").copy(shortName = "Revs")))
    }

    @Test
    fun onlyTheBoostStyleDialHasItsGapOffTheBottom() {
        assertNull(gaugeGapAngleDeg(135f))
        // Clockwise from 3 o'clock, so 45 is the bottom-right corner.
        assertEquals(45f, gaugeGapAngleDeg(90f))
    }

    @Test
    fun valuesFormatWithTheirDecimals() {
        assertEquals("1.48", formatValue(1.48, 2))
        assertEquals("850", formatValue(850.0, null))
        assertEquals("10.2", formatValue(10.24, null))
    }
}
