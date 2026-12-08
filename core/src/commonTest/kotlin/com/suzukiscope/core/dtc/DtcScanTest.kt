package com.suzukiscope.core.dtc

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DtcScanTest {
    private val report = DtcScanReport(
        timeMs = 1_000L,
        vin = "JSAAZC33S00117221",
        odometerKm = 41230,
        modules = listOf(
            ScanModule("Engine", listOf(ScanCode("P0171", 0xE0, "System too lean")), answered = true),
            ScanModule("ABS / Brakes", emptyList(), answered = true),
            ScanModule("Body Control Module", emptyList(), answered = false, error = "no reply"),
        ),
    )

    @Test
    fun roundTripsThroughJson() {
        assertEquals(listOf(report), DtcScanReport.listFromJson(DtcScanReport.listToJson(listOf(report))))
    }

    @Test
    fun textReportListsEveryModule() {
        val text = report.toText("6 Dec 2026 19:40")
        assertTrue("Odometer: 41,230 km" in text)
        assertTrue("P0171  System too lean - Present now, warning light on" in text)
        assertTrue("ABS / Brakes: no codes" in text)
        assertTrue("Body Control Module: didn't answer (no reply)" in text)
    }

    @Test
    fun countsAndKeysCodes() {
        assertEquals(1, report.totalCodes)
        assertEquals(setOf("Engine|P0171"), report.codeKeys())
    }

    @Test
    fun aSingleReadReplacesOnlyItsOwnModule() {
        val reread = ScanModule("ABS / Brakes", listOf(ScanCode("C1021")), answered = true, readAtMs = 5_000L)
        val updated = report.withModule(reread)
        assertEquals(listOf("Engine", "ABS / Brakes", "Body Control Module"), updated.modules.map { it.name })
        assertEquals(reread, updated.modules[1])
        assertEquals(report.modules[0], updated.modules[0])
        assertEquals(1_000L, updated.timeMs)
        assertTrue("ABS / Brakes: 1 code(s) (read again 5000)" in updated.toText("t"))
    }

    @Test
    fun aClearShowsWhatWasThereBefore() {
        val cleared = report.modules[0].copy(codes = emptyList(), clearedAtMs = 7_000L, clearedCodes = report.modules[0].codes)
        assertTrue("Cleared 7000; before that it showed: P0171" in report.withModule(cleared).toText("t"))
    }

    @Test
    fun partNumbersCanGoUnderTheirModule() {
        val ids = listOf(SavedModuleIds("JSAAZC33S00117221", "Engine", 0x7E0, 2_000L, listOf(IdField("Part number", "33910-53S00"))))
        val text = report.toText("t", ids = ids)
        assertTrue("P0171  System too lean - Present now, warning light on\n  Part number: 33910-53S00" in text)
        assertEquals(ids, SavedModuleIds.listFromJson(SavedModuleIds.listToJson(ids)))
    }
}
