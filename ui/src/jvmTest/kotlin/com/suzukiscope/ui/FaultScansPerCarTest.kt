package com.suzukiscope.ui

import com.suzukiscope.core.dtc.DtcScanReport
import com.suzukiscope.core.dtc.ScanCode
import com.suzukiscope.core.dtc.ScanModule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Scans are kept per car; one car's codes must never show as, or be cleared from, another's. */
class FaultScansPerCarTest {
    private val mine = "JSAAZC33S00000001"
    private val other = "JSAAZC33S00000002"
    private fun scan(timeMs: Long, vin: String?, vararg codes: String) =
        DtcScanReport(timeMs, vin, null, listOf(ScanModule("Engine", codes.map { ScanCode(it, null, null) }, answered = true)))

    private val myScan = scan(1_000, mine)
    private val otherScan = scan(2_000, other, "P0300")

    @Test
    fun theLatestScanShownIsThisCarsEvenWhenAnotherCarsIsNewer() {
        val history = listOf(otherScan, myScan)
        assertEquals(myScan, DtcViewModel.shownScan(history, picked = null, vin = mine))
        assertNull(DtcViewModel.shownScan(listOf(otherScan), picked = null, vin = mine))
        assertEquals(otherScan, DtcViewModel.shownScan(history, picked = otherScan, vin = mine))
    }

    @Test
    fun clearAllOnlyCoversThisCarsCodes() {
        val viewModel = DtcViewModel()
        viewModel.loadScanHistory(listOf(otherScan, myScan))
        assertTrue(viewModel.modulesWithCodes(emptyList(), mine).isEmpty())
        assertEquals(listOf(DtcViewModel.ENGINE), viewModel.modulesWithCodes(emptyList(), other))
    }

    @Test
    fun aClearIsSavedUnderTheConnectedCar() = runBlocking {
        val viewModel = DtcViewModel(snapshot = { "snapshot.txt" })
        viewModel.loadScanHistory(listOf(otherScan, scan(1_000, mine, "P0171")))
        viewModel.attachClient(clearingClient())
        val outcome = withTimeout(30_000) { viewModel.clearEngine(mine, 45_000) }
        assertTrue(outcome.startsWith("Cleared"), outcome)
        val history = viewModel.scanHistory.value
        assertEquals(otherScan, history.first { it.vin == other })
        assertEquals(listOf("P0171"), history.first { it.vin == mine }.modules.single().clearedCodes.map { it.code })
    }

    @Test
    fun aClearWithNoAdapterSaysSo() = runBlocking {
        assertEquals("Connect to the adapter first", DtcViewModel().clearEngine(mine, null))
    }

    @Test
    fun anotherCarsProgressTextGoesWhenTheCarChanges() {
        val viewModel = DtcViewModel()
        viewModel.loadScanHistory(listOf(otherScan, myScan))
        viewModel.onCar(other)
        viewModel.showScan(myScan)
        viewModel.onCar(other)
        assertEquals(myScan, viewModel.picked.value)
        viewModel.onCar(mine)
        assertNull(viewModel.picked.value)
    }

    /** An adapter on a car with no codes, whose engine accepts the clear. */
    private fun clearingClient(): com.suzukiscope.core.elm327.Elm327Client {
        val loop = com.suzukiscope.core.transport.LoopbackTransport { sent ->
            val command = sent.decodeToString().trim().replace(" ", "")
            when {
                command.startsWith("AT") -> "OK\r>"
                command.startsWith("14") -> "54FF00\r>"
                else -> "NO DATA\r>"
            }.encodeToByteArray()
        }
        runBlocking { loop.connect() }
        return com.suzukiscope.core.elm327.Elm327Client(loop)
    }
}
