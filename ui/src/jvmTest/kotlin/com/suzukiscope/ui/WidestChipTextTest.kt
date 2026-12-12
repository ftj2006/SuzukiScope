package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WidestChipTextTest {
    private val field = FieldRegistry.withExampleDefaults().fields
        .first { !it.isClock && it.decode.valueLabels == null }.copy(gaugeMin = -30.0, gaugeMax = 30.0, decimals = null)

    @Test
    fun aReadingWithADecimalFitsTheHeldWidth() {
        assertTrue(widestChipText(field).length >= chipText(field, -29.9).length)
    }

    @Test
    fun aReadingPastTheScaleWidensItsItemAndItStaysWide() {
        val held = HeldChipWidths()
        val long = chipText(field, -12345.6)
        assertEquals(long, held.hold(field, long))
        assertEquals(long, held.hold(field, chipText(field, 1.0)))
    }
}
