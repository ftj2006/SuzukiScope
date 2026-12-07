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

    @Test
    fun aModuleWithOneReadOnTheBusGetsNoNumber() {
        val catalog = com.suzukiscope.core.field.FieldCatalogLoader.loadFullCatalog()
        val tags = tableTags(catalog)
        fun tagOf(address: Int, table: Int) = catalog.first { it.request.targetAddress == address && it.request.params == listOf(table) }
            .let { tags.getValue(it.id).tag }
        // CAN BCM 0x271 has one table; the K-Line BCM's two tables don't count against it.
        assertEquals("BCM", tagOf(0x271, 0x08))
        assertEquals("IPC", tagOf(0x274, 0x01))
        // ABS has two CAN units (0x261 and 0x784), so it stays numbered.
        assertTrue(tagOf(0x261, 0x00).matches(Regex("ABS\\d")))
        assertEquals("ENG1", tagOf(0x7E0, 0x00))
    }
}
