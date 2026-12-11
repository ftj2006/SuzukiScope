package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardSectionsTest {
    private val base = FieldRegistry.withExampleDefaults().fields.take(6)
    private fun at(index: Int, row: Int, slot: Int) = base[index].copy(autoRow = row, autoSlot = slot)

    @Test
    fun aTextRowInTheMiddleStaysBetweenItsGaugeRows() {
        // Row 0 gauges, row 1 text, row 2 gauges.
        val fields = listOf(at(0, 0, 0), at(1, 0, 1), at(2, 1, 1), at(3, 1, 0), at(4, 2, 0))
        val textRow = setOf(base[2].id, base[3].id)
        val sections = dashboardSections(3, fields) { it.id in textRow }
        assertEquals(listOf(false, true, false), sections.map { it.isText })
        assertEquals(listOf(base[0].id, base[1].id), sections[0].fields.map { it.id })
        // Chips in slot order.
        assertEquals(listOf(base[3].id, base[2].id), sections[1].fields.map { it.id })
        assertEquals(listOf(base[4].id), sections[2].fields.map { it.id })
    }

    @Test
    fun neighbouringGaugeRowsStayOneSectionBelowATopTextRow() {
        val fields = listOf(at(0, 0, 0), at(1, 1, 0), at(2, 2, 0))
        val sections = dashboardSections(3, fields) { it.id == base[0].id }
        assertEquals(listOf(true, false), sections.map { it.isText })
        assertEquals(listOf(base[1].id, base[2].id), sections[1].fields.map { it.id })
    }
}
