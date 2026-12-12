package com.suzukiscope.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NumberEntryTest {
    @Test
    fun aCommaIsADecimalPoint() {
        assertEquals(1.5, parseDecimal("1,5"))
        assertEquals(-0.8, parseDecimal(" -0.8 "))
        assertNull(parseDecimal(""))
        assertNull(parseDecimal("1.5.2"))
        assertNull(parseDecimal("NaN"))
    }

    @Test
    fun theSignButtonFlipsBothWays() {
        assertEquals("-20", flipSign("20"))
        assertEquals("20", flipSign("-20"))
    }
}
