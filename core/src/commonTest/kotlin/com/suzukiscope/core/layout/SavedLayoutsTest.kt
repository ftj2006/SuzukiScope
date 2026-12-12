package com.suzukiscope.core.layout

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavedLayoutsTest {
    private fun two() = SavedLayouts.initial().addCopy("Track")!!

    @Test
    fun aNewLayoutIsACopyOfTheOneInUse() {
        val registry = FieldRegistry.withExampleDefaults()
        val config = AutoLayoutConfig(rows = listOf(AutoRow(TileSize.LARGE, 3)))
        val saved = SavedLayouts.initial().capture(config, registry.fields).addCopy(" Track ")!!
        assertEquals(listOf("Daily", "Track"), saved.names)
        assertEquals("Track", saved.active)
        assertEquals(saved.get("Daily")!!.fields, saved.get("Track")!!.fields)
        assertEquals(config, saved.get("Track")!!.config)
    }

    @Test
    fun namesMustBeFilledInAndDifferent() {
        val saved = two()
        assertNull(saved.validName("  "))
        assertNull(saved.validName("daily"))
        assertNull(saved.addCopy("TRACK"))
        // Changing only the case of its own name is fine.
        assertEquals("TRACK", saved.renameActive("TRACK")!!.active)
    }

    @Test
    fun deletingMovesToANeighbourAndTheLastOneStays() {
        val left = two().deleteActive()!!
        assertEquals("Daily", left.active)
        assertNull(left.deleteActive())
        assertEquals("Track", two().copy(active = "Daily").deleteActive()!!.active)
    }

    @Test
    fun savedTextRoundTripsAndBadTextIsIgnored() {
        assertEquals(two(), SavedLayouts.fromJson(two().toJson()))
        assertNull(SavedLayouts.fromJson("not json"))
        assertNull(SavedLayouts.fromJson(two().copy(active = "Gone").toJson()))
    }

    @Test
    fun applyingALayoutRestoresPicksPlacesAndOrderButKeepsLimits() {
        val registry = FieldRegistry.withExampleDefaults()
        val before = SavedLayouts.initial().capture(AutoLayoutConfig(), registry.fields).get("Daily")!!.fields
        registry.applyLayout(listOf(LayoutField("engine.rpm", 0, 1), LayoutField("engine.speed"), LayoutField("no.such.field", 0, 2)))
        assertEquals(listOf("engine.rpm", "engine.speed"), registry.fields.filter { it.enabled }.map { it.id })
        assertNull(registry.get("engine.speed")!!.autoRow)
        registry.setThresholds("engine.oil_temp", 111.0, 122.0)
        registry.applyLayout(before)
        val after = SavedLayouts.initial().capture(AutoLayoutConfig(), registry.fields).get("Daily")!!.fields
        assertEquals(before, after)
        assertEquals(111.0, registry.get("engine.oil_temp")!!.warningThreshold)
    }

    @Test
    fun fieldsUsedByAnotherLayoutSurviveACatalogueUpdate() {
        val registry = FieldRegistry.withExampleDefaults()
        val extra = registry.get("engine.rpm")!!.copy(id = "engine.can.00.old_p1", enabled = false, derivedMetric = null)
        registry.add(extra)
        registry.mergeCatalog(emptyList(), keep = setOf(extra.id))
        assertNotNull(registry.get(extra.id))
        registry.mergeCatalog(emptyList())
        assertNull(registry.get(extra.id))
    }

    @Test
    fun theClockShipsSwitchedOffAndUnrecorded() {
        val clock = FieldRegistry.withExampleDefaults().fields.single { it.isClock }
        assertTrue(!clock.enabled && !clock.recordEnabled)
    }
}
