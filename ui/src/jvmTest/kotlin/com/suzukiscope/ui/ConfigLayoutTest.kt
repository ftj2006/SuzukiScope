package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.layout.AutoLayoutConfig
import com.suzukiscope.core.layout.AutoRow
import com.suzukiscope.core.layout.TileSize
import com.suzukiscope.core.layout.shownFields
import com.suzukiscope.core.session.SimulatedLiveDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConfigLayoutTest {
    private val layout = AutoLayoutConfig(rows = listOf(AutoRow(TileSize.LARGE, 3), AutoRow(TileSize.LARGE, 3)), remaining = AutoRow(TileSize.EXTRA_LARGE, 4))

    /** Oil and Water in row 1 (slots 0, 1), RPM in row 2 slot 0, the rest of the enabled defaults parked. */
    private fun model(): DashboardViewModel {
        val registry = FieldRegistry.withExampleDefaults()
        registry.fields.forEach { registry.setAutoPlacement(it.id, null, null) }
        registry.setAutoPlacement("engine.oil_temp", 0, 0)
        registry.setAutoPlacement("engine.water_temp", 0, 1)
        registry.setAutoPlacement("engine.rpm", 1, 0)
        return DashboardViewModel(CoroutineScope(Dispatchers.Unconfined), SimulatedLiveDataSource(), registry).also { it.setAutoLayout(layout) }
    }

    private fun entries(vm: DashboardViewModel, folded: Set<String> = emptySet()) =
        configEntries(vm.fields.value, vm.autoLayout.value, folded, showRows = true)

    @Test
    fun rowsListTheirSlotsAndFoldedRowsOnlyTheirHeader() {
        val vm = model()
        val open = entries(vm)
        assertEquals(listOf("row:0", "engine.oil_temp", "engine.water_temp", "slot:0:2"), open.take(4).map { it.key })
        val folded = entries(vm, setOf("row:0"))
        assertEquals("row:0", folded[0].key)
        assertEquals("row:1", folded[1].key)
        val header = folded[0] as ListEntry.Header
        assertTrue(header.collapsed)
        assertEquals(listOf("engine.oil_temp", "engine.water_temp"), header.members.map { it.id })
    }

    @Test
    fun droppingOnAnotherGaugeSwapsThem() {
        val vm = model()
        val list = entries(vm)
        val rpm = vm.registry.get("engine.rpm")!!
        val oilIndex = list.indexOfFirst { it.key == "engine.oil_temp" }
        assertEquals("Swap", dropHint(list, rpm, oilIndex, showRows = true))
        dropIntoRow(list, rpm, oilIndex, vm.autoLayout.value, vm)
        assertEquals(0 to 0, vm.registry.get("engine.rpm")!!.let { it.autoRow to it.autoSlot })
        assertEquals(1 to 0, vm.registry.get("engine.oil_temp")!!.let { it.autoRow to it.autoSlot })
    }

    @Test
    fun droppingOnAnEmptySlotTakesIt() {
        val vm = model()
        val list = entries(vm)
        val rpm = vm.registry.get("engine.rpm")!!
        val slot = list.indexOfFirst { it.key == "slot:0:2" }
        assertEquals("Slot 3", dropHint(list, rpm, slot, showRows = true))
        dropIntoRow(list, rpm, slot, vm.autoLayout.value, vm)
        assertEquals(0 to 2, vm.registry.get("engine.rpm")!!.let { it.autoRow to it.autoSlot })
    }

    @Test
    fun droppingOnAFoldedRowsHeaderAddsToItsFirstFreeSlot() {
        val vm = model()
        // Decided on the unfolded list, as the screen does, so gauges in the folded row keep their slots.
        val full = entries(vm)
        val rpm = vm.registry.get("engine.rpm")!!
        dropIntoRow(full, rpm, full.indexOfFirst { it.key == "row:0" }, vm.autoLayout.value, vm)
        assertEquals(0 to 2, vm.registry.get("engine.rpm")!!.let { it.autoRow to it.autoSlot })
        assertEquals(0 to 0, vm.registry.get("engine.oil_temp")!!.let { it.autoRow to it.autoSlot })
    }

    @Test
    fun movingARowTakesItsGaugesWithIt() {
        val vm = model()
        vm.moveAutoRow(0, 1)
        assertEquals(1, vm.registry.get("engine.oil_temp")!!.autoRow)
        assertEquals(0, vm.registry.get("engine.rpm")!!.autoRow)
    }

    private fun placementOf(vm: DashboardViewModel, id: String) = vm.registry.get(id)!!.let { Triple(it.enabled, it.autoRow, it.autoSlot) }

    @Test
    fun onlyGaugesInARowAreOnTheDashboard() {
        val vm = model()
        assertEquals(setOf("engine.oil_temp", "engine.water_temp", "engine.rpm"), vm.dashboardFields().map { it.id }.toSet())
        // Parked gauges (enabled, no row) are listed under the Parked header, not shown.
        val parkedHeader = entries(vm).first { it is ListEntry.Header && it.row == null } as ListEntry.Header
        assertTrue(parkedHeader.members.any { it.id == "engine.boost_pressure" })
        assertTrue(vm.dashboardFields().none { it.id == "engine.boost_pressure" })
    }

    @Test
    fun freshInstallDefaultsAreInRowsApartFromTheParkedOnes() {
        val registry = FieldRegistry.withExampleDefaults()
        val parked = setOf("engine.throttle", "engine.boost_pressure")
        val enabled = registry.fields.filter { it.enabled && it.id !in parked }.map { it.id }
        assertEquals(enabled, AutoLayoutConfig().shownFields(registry.fields).map { it.id })
    }

    @Test
    fun crossStepsBackFromRowToParkedToAllFields() {
        val vm = model()
        vm.stepFieldOff("engine.rpm")
        assertEquals(Triple(true, null, null), placementOf(vm, "engine.rpm"))
        vm.stepFieldOff("engine.rpm")
        assertEquals(false, placementOf(vm, "engine.rpm").first)
    }

    @Test
    fun draggingFromAllFieldsOntoARowGaugeParksTheOneItReplaces() {
        val vm = model()
        val list = entries(vm)
        val unpicked = vm.registry.get("engine.knock_events")!!
        assertEquals(false, unpicked.enabled)
        val oilIndex = list.indexOfFirst { it.key == "engine.oil_temp" }
        assertEquals("Swap", dropHint(list, unpicked, oilIndex, showRows = true))
        dropIntoRow(list, unpicked, oilIndex, vm.autoLayout.value, vm)
        assertEquals(Triple(true, 0, 0), placementOf(vm, "engine.knock_events"))
        assertEquals(Triple(true, null, null), placementOf(vm, "engine.oil_temp"))
    }

    @Test
    fun droppingOnParkedOrAllFieldsMovesItThere() {
        val vm = model()
        var list = entries(vm)
        val rpm = vm.registry.get("engine.rpm")!!
        val parkedHeader = list.indexOfFirst { it.key == "row:null" }
        assertEquals("Park", dropHint(list, rpm, parkedHeader, showRows = true))
        dropIntoRow(list, rpm, parkedHeader, vm.autoLayout.value, vm)
        assertEquals(Triple(true, null, null), placementOf(vm, "engine.rpm"))
        list = entries(vm)
        val allFields = list.indexOfFirst { it is ListEntry.Divider } + 1
        assertEquals("Back to All fields", dropHint(list, vm.registry.get("engine.rpm")!!, allFields, showRows = true))
        dropIntoRow(list, vm.registry.get("engine.rpm")!!, allFields, vm.autoLayout.value, vm)
        assertEquals(false, placementOf(vm, "engine.rpm").first)
    }

    @Test
    fun droppingOnAddRowStartsANewRowWithTheGauge() {
        val vm = model()
        val list = entries(vm)
        val add = list.indexOfFirst { it is ListEntry.AddRow }
        val boost = vm.registry.get("engine.boost_pressure")!!
        assertEquals("New row", dropHint(list, boost, add, showRows = true))
        dropIntoRow(list, boost, add, vm.autoLayout.value, vm)
        assertEquals(3, vm.autoLayout.value.rows.size)
        assertEquals(Triple(true, 2, 2), placementOf(vm, "engine.boost_pressure"))
    }

    @Test
    fun removingARowMovesLaterRowsUp() {
        val vm = model()
        vm.stepFieldOff("engine.oil_temp")
        vm.stepFieldOff("engine.water_temp")
        vm.removeAutoRow(0)
        assertEquals(1, vm.autoLayout.value.rows.size)
        assertEquals(Triple(true, 0, 0), placementOf(vm, "engine.rpm"))
    }
}
