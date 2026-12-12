package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.layout.AutoLayoutConfig
import com.suzukiscope.core.layout.AutoRow
import com.suzukiscope.core.layout.SavedLayouts
import com.suzukiscope.core.layout.TileSize
import com.suzukiscope.core.session.SimulatedLiveDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutSwitchTest {
    private fun viewModel() =
        DashboardViewModel(CoroutineScope(Dispatchers.Unconfined), SimulatedLiveDataSource(), FieldRegistry.withExampleDefaults())

    private fun DashboardViewModel.shown() = dashboardFields().map { it.id to (it.autoRow to it.autoSlot) }

    @Test
    fun editsStayWithTheLayoutTheyWereMadeIn() {
        val vm = viewModel()
        var written: SavedLayouts? = null
        vm.savedLayoutsSink = { written = it }
        val daily = vm.shown()
        vm.addLayout("Track")
        assertEquals(daily, vm.shown())

        vm.stepFieldOff("engine.speed")
        vm.removeAutoRow(2)
        val track = vm.shown()
        assertTrue(track != daily)

        vm.selectLayout("Daily")
        assertEquals(daily, vm.shown())
        assertEquals(3, vm.autoLayout.value.rows.size)
        assertEquals("Daily", written!!.active)

        vm.selectLayout("Track")
        assertEquals(track, vm.shown())
        assertEquals(2, vm.autoLayout.value.rows.size)

        vm.deleteLayout()
        assertEquals(listOf("Daily"), vm.savedLayouts.value.names)
        assertEquals(daily, vm.shown())
    }

    @Test
    fun theClockIsShownButNeverReadFromTheCar() {
        val vm = viewModel()
        vm.registry.fields.forEach { vm.setFieldEnabled(it.id, false) }
        vm.setAutoLayout(AutoLayoutConfig(rows = listOf(AutoRow(TileSize.LARGE, 5))))
        vm.setFieldEnabled(FieldDefinition.CLOCK_ID, true)
        vm.registry.setAutoPlacement(FieldDefinition.CLOCK_ID, 0, 0)
        vm.refreshFields()
        assertEquals(listOf(FieldDefinition.CLOCK_ID), vm.dashboardFields().map { it.id })
        // So a clock on its own can't look like a stalled connection.
        assertFalse(vm.hasPollableFields())
    }

    @Test
    fun theSpaceBeforeTheClockIsKeptAndTheOldSpacerIsDropped() {
        val vm = viewModel()
        vm.setClockSpaceBefore(45)
        val restored = FieldRegistry.withExampleDefaults().also { it.loadFromJson(vm.registry.toJson()) }
        assertEquals(45, restored.get(FieldDefinition.CLOCK_ID)!!.spaceBefore)
        vm.setClockSpaceBefore(-1)
        assertEquals(0, vm.registry.get(FieldDefinition.CLOCK_ID)!!.spaceBefore)
        // A save from 1.6.73, which had the spacer as an item of its own.
        val old = vm.registry.toJson().replace("\"${FieldDefinition.CLOCK_ID}\"", "\"app.spacer\"")
        assertNull(FieldRegistry.withExampleDefaults().also { it.loadFromJson(old) }.get("app.spacer"))
    }
}
