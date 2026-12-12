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

    @Test
    fun onlyModulesWithAResultForThisCarAreShownUntilAsked() {
        val abs = ModuleOption("ABS / Brakes", 0x261, isFunctionalAddress = false, isCan = true)
        val bcm = ModuleOption("Body Control Module", 0x271, isFunctionalAddress = false, isCan = true)
        val fourWd = ModuleOption("4WD", 0x265, isFunctionalAddress = false, isCan = true)
        val listed = listOf(DtcViewModel.ENGINE, abs, bcm, fourWd)
        fun report(vin: String, vararg modules: Pair<String, Boolean>) = com.suzukiscope.core.dtc.DtcScanReport(
            1, vin, modules = modules.map { (name, answered) -> com.suzukiscope.core.dtc.ScanModule(name, emptyList(), answered) },
        )
        // Nothing read: only the engine is known to be there.
        assertEquals(listOf(abs, bcm, fourWd), neverReadModules(listed, null, emptyList(), "A", emptySet()))
        // In the scan on screen, or answered in an earlier one of the same car. Another car's scan says nothing.
        val shown = report("A", "ABS / Brakes" to false)
        val history = listOf(shown, report("A", "Body Control Module" to true), report("B", "4WD" to true))
        assertEquals(listOf(fourWd), neverReadModules(listed, shown, history, "A", emptySet()))
        // One that stayed silent is listed only when asked for, so it isn't folded away as well.
        assertEquals(emptyList(), neverReadModules(listed, shown, history, "A", setOf(DtcViewModel.moduleKey(fourWd))))
    }
}
