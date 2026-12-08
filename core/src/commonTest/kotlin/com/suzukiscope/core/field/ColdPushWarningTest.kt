package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ColdPushWarningTest {
    @Test
    fun aShortBlipDoesNotWarn() {
        val warning = ColdPushWarning()
        assertFalse(warning.observe(0, true))
        assertFalse(warning.observe(600, true))
        assertFalse(warning.observe(800, false))
        assertFalse(warning.observe(1_200, true))
    }

    @Test
    fun aHeldPushWarnsOnceThenStaysQuiet() {
        val warning = ColdPushWarning()
        warning.observe(0, true)
        assertTrue(warning.observe(1_000, true))
        assertFalse(warning.observe(5_000, true))
        warning.observe(6_000, false)
        warning.observe(31_000, true)
        assertTrue(warning.observe(32_000, true))
    }
}
