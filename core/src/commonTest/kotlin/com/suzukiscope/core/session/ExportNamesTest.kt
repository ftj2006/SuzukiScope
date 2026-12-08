package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals

class ExportNamesTest {
    @Test
    fun theCarTagIsTheEndOfTheVinBeforeTheStamp() {
        assertEquals(
            "suzukiscope-run-123456-20261208-091500.csv",
            carFileName("suzukiscope-run", "JSAAZC33S00123456", "20261208-091500", ".csv"),
        )
    }

    @Test
    fun noUsableVinMeansNoTag() {
        listOf(null, "", "SHORT").forEach { vin ->
            assertEquals("suzukiscope-raw-20261208-091500.txt", carFileName("suzukiscope-raw", vin, "20261208-091500", ".txt"))
        }
    }

    @Test
    fun eachCarGetsItsOwnFolder() {
        val vin = "JSAAZC33S00123456"
        assertEquals("123456", carFolderName(carFileName("suzukiscope-run", vin, "20261208-091500", ".csv")))
        assertEquals("123456", carFolderName(carFileName("android-auto-crash", vin, "1796720000000", ".log")))
        assertEquals("No VIN", carFolderName(carFileName("suzukiscope-raw", null, "20261208-091500", ".txt")))
        assertEquals("No VIN", carFolderName(carFileName("suzukiscope-ecu-snapshot", null, "20261208-091500-2", ".txt")))
    }
}
