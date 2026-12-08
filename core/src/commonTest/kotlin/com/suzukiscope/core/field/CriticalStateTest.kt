package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals

class CriticalStateTest {
    private val oil = FieldRegistry.withExampleDefaults().get("engine.oil_temp")!!
        .copy(gaugeMin = 0.0, gaugeMax = 120.0, criticalThreshold = 115.0)

    private fun alerts(readings: List<Double>): Int {
        var critical = false
        var count = 0
        for (value in readings) {
            val now = oil.isCritical(value, critical)
            if (now && !critical) count++
            critical = now
        }
        return count
    }

    @Test
    fun hoveringAtTheLimitAlertsOnce() {
        assertEquals(1, alerts(listOf(114.0, 115.0, 114.0, 115.0, 113.0, 116.0, 112.0, 115.0)))
    }

    @Test
    fun aRealDropReArmsTheAlert() {
        assertEquals(2, alerts(listOf(115.0, 111.0, 115.0)))
    }

    @Test
    fun noThresholdMeansNeverCritical() {
        assertEquals(false, oil.copy(criticalThreshold = null).isCritical(500.0, wasCritical = true))
    }
}
