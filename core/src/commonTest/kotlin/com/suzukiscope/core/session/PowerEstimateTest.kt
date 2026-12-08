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
}
