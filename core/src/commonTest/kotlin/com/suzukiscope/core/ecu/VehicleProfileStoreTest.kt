package com.suzukiscope.core.ecu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VehicleProfileStoreTest {
    @Test
    fun keepsMileageAndFriendlyNamesSeparateByVinAcrossReloads() {
        val firstVin = "JSAAZC33S00117221"
        val secondVin = "JSAAZC33S00403051"
        val store = VehicleProfileStore()
        store.select(firstVin)
        store.setFriendlyName(firstVin, "Blue Swift")
        store.setEcuTables(firstVin, "34=first vehicle mileage")
        store.select(secondVin)
        store.setFriendlyName(secondVin, "Red Swift")
        store.setEcuTables(secondVin, "34=second vehicle mileage")

        val restored = VehicleProfileStore().apply { loadJson(store.toJson()) }

        assertEquals(secondVin, restored.activeVin)
        assertEquals("Blue Swift", restored.profileFor(firstVin)?.friendlyName)
        assertEquals("34=first vehicle mileage", restored.profileFor(firstVin)?.ecuTables)
        assertEquals("Red Swift", restored.profileFor(secondVin)?.friendlyName)
        assertEquals("34=second vehicle mileage", restored.profileFor(secondVin)?.ecuTables)
        assertNull(restored.profileFor("not-a-vin"))
    }
}