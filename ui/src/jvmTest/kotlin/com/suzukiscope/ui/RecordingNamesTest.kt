package com.suzukiscope.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class RecordingNamesTest {
    private fun recording(name: String, modifiedMs: Long = 0) = Recording("1", name, "2026-12-12", "Logs", 8_388_608, modifiedMs)
    private val names = mapOf("000001" to "My Swift")

    @Test
    fun theListSaysWhatDiffersBetweenFiles() {
        val run = recording("suzukiscope-run-000001-20261212-100305.csv")
        assertEquals("Run 10:03:05", recordingTitle(run))
        assertEquals("My Swift \u00B7 8.0 MB", recordingDetails(run) { names[it] ?: it })
        assertEquals("Raw replies 10:03:05", recordingTitle(recording("suzukiscope-raw-20261212-100305.txt")))
        assertEquals("Connection log 10:03:05", recordingTitle(recording("suzukiscope-connection-log-000002-20261212-100305.txt")))
    }

    @Test
    fun aFileWithoutACarOrTimeInItsNameStillReads() {
        assertEquals("Car not known \u00B7 8.0 MB", recordingDetails(recording("suzukiscope-raw-20261212-100305.txt")) { it })
        val saved = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").parse("2026-12-12 14:20").time
        assertEquals("Android auto crash 14:20", recordingTitle(recording("android-auto-crash-000001-1765535200000.log", saved)))
    }
}
