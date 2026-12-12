package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClockTextTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val afternoon = (14 * 60 + 32) * 60_000L

    @Test
    fun followsThe12Or24HourSetting() {
        assertEquals("14:32" to null, ClockText.parts(afternoon, hours24 = true, zone = utc))
        assertEquals("2:32" to "PM", ClockText.parts(afternoon, hours24 = false, zone = utc))
        assertEquals("00:00" to null, ClockText.parts(0, hours24 = true, zone = utc))
        assertEquals("12:00" to "AM", ClockText.parts(0, hours24 = false, zone = utc))
    }

    @Test
    fun theClockIsNotACarModule() {
        val fields = FieldRegistry.withExampleDefaults().fields
        assertTrue(fields.any { it.isClock })
        assertFalse(moduleOptionsFrom(fields).any { it.label.equals("App", ignoreCase = true) })
        assertFalse(tableTags(fields).containsKey(com.suzukiscope.core.field.FieldDefinition.CLOCK_ID))
        // A text row shows just the time, without a label.
        assertFalse("Clock" in chipText(fields.single { it.isClock }, null))
    }
}
