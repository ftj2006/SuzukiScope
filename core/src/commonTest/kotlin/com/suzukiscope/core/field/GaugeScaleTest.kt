package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GaugeScaleTest {
    @Test
    fun learnedRangeRoundsOutwardsToHalfDecadeSteps() {
        assertEquals(20.0 to 100.0, learnedGaugeRange(22.0, 96.0))
        assertEquals(500.0 to 6500.0, learnedGaugeRange(780.0, 6420.0))
    }

    @Test
    fun learnedRangeKeepsThresholdsVisibleAndHasMinimumSpan() {
        assertEquals(80.0 to 120.0, learnedGaugeRange(84.0, 96.0, listOf(110.0, 120.0)))
        assertEquals(85.0 to 95.0, learnedGaugeRange(88.0, 88.0))
    }

    @Test
    fun relativeBoostCanUseTenthsInsteadOfHalfBarSteps() {
        assertEquals(-0.1 to 1.8, learnedGaugeRange(-0.1, 1.8, stepSize = 0.1))
        assertEquals(-0.1 to 1.9, learnedGaugeRange(-0.1, 1.81, stepSize = 0.1))
    }

    @Test
    fun roundsUpToNiceStepForItsMagnitude() {
        assertEquals(6500.0, niceScaleMax(6420.0))
        assertTrue(kotlin.math.abs(niceScaleMax(1.55) - 1.6) < 1e-9)
        assertEquals(110.0, niceScaleMax(105.0))
        assertEquals(1000.0, niceScaleMax(999.0))
    }

    @Test
    fun leavesExactMultiplesUnchanged() {
        assertEquals(6400.0, niceScaleMax(6400.0))
        assertEquals(100.0, niceScaleMax(100.0))
    }

    @Test
    fun roundsDownToNiceStepForItsMagnitude() {
        assertEquals(-6500.0, niceScaleMin(-6420.0))
        assertEquals(100.0, niceScaleMin(105.0))
        assertTrue(kotlin.math.abs(niceScaleMin(-1.55) - -1.6) < 1e-9)
    }

    @Test
    fun leavesExactMultiplesUnchangedForMin() {
        assertEquals(-6400.0, niceScaleMin(-6400.0))
        assertEquals(100.0, niceScaleMin(100.0))
    }

    @Test
    fun historyRangeStartsAtGaugeLimitsAndExpandsForOutliers() {
        assertEquals(0.0 to 6.0, historyGraphRange(0.0, 6.0, emptyList()))
        assertEquals(0.0 to 6.0, historyGraphRange(0.0, 6.0, listOf(0.0, 1.0)))
        val expanded = historyGraphRange(0.0, 6.0, listOf(-1.91, 7.81))
        assertEquals(-2.0, expanded.first, 1e-9)
        assertEquals(7.9, expanded.second, 1e-9)
        val boost = historyGraphRange(-0.1, 1.8, listOf(1.81))
        assertEquals(-0.1, boost.first, 1e-9)
        assertEquals(1.9, boost.second, 1e-9)
        assertEquals(0.0 to 6.0, historyGraphRange(0.0, 6.0, listOf(Double.NaN)))
    }
}

