package com.suzukiscope.core.log

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveDataRecorderTest {

    @Test
    fun timestampedHistoryKeepsThirtySecondsAtFiveSamplesPerSecond() {
        var history = emptyList<Reading>()
        repeat(3501) { index ->
            history = appendRecentHistory(history, Reading("engine.gear", index * 10L, index.toDouble()))
        }

        assertEquals(151, history.size)
        assertEquals(30_000L, history.last().timestampMs - history.first().timestampMs)
        assertEquals(3500.0, history.last().value)
    }

    @Test
    fun timestampedHistoryDropsValuesOutsideWindowAndIgnoresRapidPolls() {
        val first = Reading("engine.rpm", 1000, 1000.0)
        val retained = appendRecentHistory(listOf(first), Reading("engine.rpm", 1199, 1199.0))
        assertEquals(listOf(first), retained)
        val windowed = appendRecentHistory(listOf(Reading("engine.rpm", 999, 999.0), Reading("engine.rpm", 20_000, 20_000.0)), Reading("engine.rpm", 31_000, 31_000.0))
        assertEquals(listOf(Reading("engine.rpm", 20_000, 20_000.0), Reading("engine.rpm", 31_000, 31_000.0)), windowed)
    }

    @Test
    fun tracksPeakAndMinAcrossReadings() {
        val recorder = LiveDataRecorder()
        recorder.record(Reading("engine.oil_temp", 1L, 80.0))
        recorder.record(Reading("engine.oil_temp", 2L, 95.0))
        recorder.record(Reading("engine.oil_temp", 3L, 60.0))

        assertEquals(95.0, recorder.peak("engine.oil_temp"))
        assertEquals(60.0, recorder.min("engine.oil_temp"))
    }

    @Test
    fun exportsCsvWithHeaderAndRows() {
        val recorder = LiveDataRecorder()
        recorder.record(Reading("engine.oil_temp", 1000L, 80.0))
        val csv = recorder.toCsv(labelFor = { "Oil Temperature" }, unitFor = { "\u00B0C" })
        val lines = csv.trim().lines()
        assertEquals("timestamp_ms,field_id,label,value,unit", lines[0])
        assertEquals("1000,engine.oil_temp,Oil Temperature,80.0,\u00B0C", lines[1])
    }
}
