package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertTrue

class WidestChipTextTest {
    @Test
    fun aReadingWithADecimalFitsTheHeldWidth() {
        val trim = FieldRegistry.withExampleDefaults().fields.first { !it.isClock && it.decode.valueLabels == null }.copy(gaugeMin = -30.0, gaugeMax = 30.0, decimals = null)
        assertTrue(widestChipText(trim).length >= chipText(trim, -29.9).length)
    }
}
