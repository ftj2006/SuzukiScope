package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OdometerEstimateTest {
    @Test
    fun followsTheReadsAndNeverGoesBackwards() {
        val odometer = OdometerEstimate()
        assertNull(odometer.km)
        odometer.onRead(79_471)
        odometer.onRead(79_473)
        assertEquals(79_473, odometer.km)
        // A stale or odd read doesn't take the figure back.
        odometer.onRead(79_472)
        odometer.onRead(0)
        assertEquals(79_473, odometer.km)
    }

    @Test
    fun resetStartsAgainFromTheNextRead() {
        val odometer = OdometerEstimate()
        odometer.onRead(79_471)
        odometer.reset()
        assertNull(odometer.km)
        odometer.onRead(52_098)
        assertEquals(52_098, odometer.km)
    }
}
