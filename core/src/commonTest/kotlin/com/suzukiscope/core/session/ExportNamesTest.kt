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

    @Test
    fun olderFilesSortIntoTheirCarAndStampDate() {
        assertEquals("SuzukiScope/117221/Logs/2026-12-04", exportFolder("suzukiscope-run-117221-20261204-120844.csv", "2026-12-08"))
        assertEquals("SuzukiScope/No VIN/Debug/2026-11-08", exportFolder("suzukiscope-connection-log-20261108-110057.txt", "2026-12-08"))
        assertEquals("SuzukiScope/117221/Debug/2026-12-08", exportFolder("android-auto-crash-117221-1796830564989.log", "2026-12-08"))
        // Untagged files from older versions go to the phone's main car when it's known.
        assertEquals("SuzukiScope/117221/Debug/2026-11-08", exportFolder("suzukiscope-connection-log-20261108-110057.txt", "2026-12-08", "117221"))
        assertEquals("SuzukiScope/117221/Logs/2026-12-04", exportFolder("suzukiscope-run-117221-20261204-120844.csv", "2026-12-08", "403051"))
    }
}
