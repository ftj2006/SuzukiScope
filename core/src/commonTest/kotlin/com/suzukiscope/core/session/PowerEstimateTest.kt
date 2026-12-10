package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PowerEstimateTest {
    private val estimate = PowerEstimate()

    private fun kw(timeMs: Long, airflow: Double, cut: Boolean = false) = estimate.observe(timeMs, airflow, cut)

    @Test
    fun oneBadReplyDoesNotReachTheGauge() {
        assertNull(kw(0, 100.0))
        assertNull(kw(200, 100.0))
        assertEquals(105.0, kw(400, 100.0)!!, 0.001)
        assertEquals(105.0, kw(600, 600.0)!!, 0.001)
        assertEquals(105.0, kw(800, 100.0)!!, 0.001)
    }

    @Test
    fun noPowerWhileTheFuelIsCut() {
        kw(0, 100.0)
        assertEquals(0.0, kw(200, 80.0, cut = true))
    }

    @Test
    fun aGapStartsAgain() {
        repeat(3) { kw(it * 200L, 100.0) }
        assertNull(kw(60_000, 100.0))
    }

    @Test
    fun torqueComesFromThePowerFigureAndRpm() {
        // 127 kW at 5,105 rpm is about 238 Nm.
        assertEquals(237.6, PowerEstimate.torqueNm(127.0, 5105.0)!!, 0.1)
        assertEquals(null, PowerEstimate.torqueNm(10.0, 800.0))
        assertEquals(null, PowerEstimate.torqueNm(null, 3000.0))
    }
}
