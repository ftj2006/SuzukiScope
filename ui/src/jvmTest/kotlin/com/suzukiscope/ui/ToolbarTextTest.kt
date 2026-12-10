package com.suzukiscope.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ToolbarTextTest {
    @Test
    fun aLongBracketedNoteMovesOutOfTheStatusLine() {
        assertEquals(
            "Connected: Wi-Fi" to "Turn on Location to see the network name.",
            splitStatusNote("Connected: Wi-Fi (turn on Location to see the network name)"),
        )
        // Short brackets are part of the status itself.
        assertEquals("Waiting for Wi-Fi 'V-LINK' (phone on 'HOME')" to null, splitStatusNote("Waiting for Wi-Fi 'V-LINK' (phone on 'HOME')"))
        assertEquals("Connected: Wi-Fi HOME" to null, splitStatusNote("Connected: Wi-Fi HOME"))
    }

    @Test
    fun vehiclePopUpStartsWithVinAndOdometerThenSavedValues() {
        val summary = com.suzukiscope.core.ecu.EcuTables.summarise(emptyMap()).copy(odometerKm = 79_471)
        val rows = vehicleDetailRows(summary, "JSAAZC33S00000000", VehicleExtras(rows = listOf("Fuel (est.)" to "33 L")))
        assertEquals(listOf("VIN", "Odometer", "Fuel (est.)"), rows.map { it.first })
        assertEquals("79,471 km", rows[1].second)
    }
}
