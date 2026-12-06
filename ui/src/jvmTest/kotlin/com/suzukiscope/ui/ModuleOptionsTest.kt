package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleOptionsTest {
    @Test
    fun theFastEngineTableIsEng1AndOtherTablesCountUp() {
        val defaults = FieldRegistry.withExampleDefaults().fields
        val rpm = defaults.first { it.id == "engine.rpm" }
        val other = rpm.copy(id = "engine.other_table", request = rpm.request.copy(params = listOf(0x34)))
        val tags = tableTags(defaults + other)
        assertEquals("ENG1", tags.getValue("engine.rpm").tag)
        assertTrue(tags.getValue("engine.rpm").isMainTable)
        assertEquals("ENG2", tags.getValue("engine.other_table").tag)
        assertFalse(tags.getValue("engine.other_table").isMainTable)
    }
}
