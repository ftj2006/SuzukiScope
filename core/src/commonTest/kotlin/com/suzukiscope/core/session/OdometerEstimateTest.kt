package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OdometerEstimateTest {
    private fun drive(odometer: OdometerEstimate, fromMs: Long, seconds: Int, kmh: Double) {
        for (i in 0..seconds) odometer.onSpeed(fromMs + i * 1000L, kmh)
    }

    @Test
    fun distanceDrivenSinceTheReadIsAdded() {
        val odometer = OdometerEstimate()
        assertNull(odometer.km)
        odometer.onRead(79_354)
        drive(odometer, 0, 600, 60.0) // 10 km
        assertEquals(79_364, odometer.km)
    }

    @Test
    fun anUnchangedReadKeepsTheDistanceAndAChangedOneTakesOver() {
        val odometer = OdometerEstimate()
        odometer.onRead(79_354)
        drive(odometer, 0, 300, 60.0) // 5 km
        // The ECU's copy hasn't moved yet: keep counting from the first read.
        odometer.onRead(79_354)
        assertEquals(79_359, odometer.km)
        // It has moved: start again from it, but never show less than before.
        odometer.onRead(79_358)
        assertEquals(79_359, odometer.km)
        drive(odometer, 301_000, 120, 60.0) // 2 km more
        assertEquals(79_360, odometer.km)
    }

    @Test
    fun aGapInRepliesIsNotCountedAndResetStartsAgain() {
        val odometer = OdometerEstimate()
        odometer.onRead(1_000)
        odometer.onSpeed(0, 100.0)
        odometer.onSpeed(600_000, 100.0) // ten minutes without replies: at most 5 s counted
        assertEquals(1_000, odometer.km)
        odometer.reset()
        assertNull(odometer.km)
    }
}
