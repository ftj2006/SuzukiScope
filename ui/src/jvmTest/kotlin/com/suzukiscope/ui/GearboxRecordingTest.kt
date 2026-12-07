package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldCatalogLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GearboxRecordingTest {
    private val all = FieldCatalogLoader.loadFullCatalog()

    @Test
    fun automaticRawRecordingsAlsoReadTheGearboxTableTwiceASecond() {
        val polled = all.filter { it.id == "engine.rpm" }
        val withTable = withGearboxTable(polled, all, record = true)
        val added = withTable.single { it.id == GEARBOX_TABLE_FIELD_ID }
        assertEquals(0x7E1, added.request.targetAddress)
        assertEquals(listOf(0x21, 0x05), listOf(added.request.mode) + added.request.params)
        assertEquals(500L, added.updateEveryMs)
        assertEquals(polled, withGearboxTable(polled, all, record = false))
    }

    @Test
    fun theTableIsNotReadTwiceWhenAGearboxGaugeIsAlreadyPolled() {
        val selector = all.filter { it.id == "at.can.05.selector_position_sensor_1_p7" }
        assertTrue(selector.isNotEmpty())
        assertEquals(selector, withGearboxTable(selector, all, record = true))
    }

    @Test
    fun theBuiltInCopyMatchesTheCatalogueWhenItHasNotBeenLoaded() {
        val fromCatalogue = withGearboxTable(emptyList(), all, record = true).single()
        val builtIn = withGearboxTable(emptyList(), emptyList(), record = true).single()
        assertEquals(fromCatalogue.request, builtIn.request)
        assertEquals(fromCatalogue.decode, builtIn.decode)
    }

    @Test
    fun theLeverPositionIsReadFromTheGearboxOnlyWhenNeeded() {
        val polled = all.filter { it.id == "engine.rpm" }
        assertEquals(polled, withLeverPosition(polled, need = false))
        val lever = withLeverPosition(polled, need = true).single { it.id == GEAR_LEVER_FIELD_ID }
        assertEquals(0x7E1, lever.request.targetAddress)
        assertEquals(listOf(0x21, 0x05), listOf(lever.request.mode) + lever.request.params)
        assertEquals(83, lever.decode.skipBytes)
    }
}
