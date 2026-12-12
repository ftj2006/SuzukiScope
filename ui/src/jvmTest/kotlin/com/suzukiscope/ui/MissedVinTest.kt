package com.suzukiscope.ui

import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.field.DecodeSpec
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.RequestSpec
import com.suzukiscope.core.session.Elm327LiveDataSource
import com.suzukiscope.core.session.SimulatedLiveDataSource
import com.suzukiscope.core.transport.LoopbackTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A VIN read that gets no answer at connect: the last car stays on screen, and the app asks until it's read. */
@OptIn(ExperimentalCoroutinesApi::class)
class MissedVinTest {
    private val car = "JSAAZC33S00000001"
    private val otherCar = "JSAAZC33S00000002"
    private var connectedCar = car
    private var engineAwake = true
    private var vinAnswered = true
    private var vinRequests = 0
    private var saved = ""

    /** An adapter whose engine ECU answers only while [engineAwake]. */
    private suspend fun adapter(protocol: Elm327Protocol): Elm327LiveDataSource {
        val source = Elm327LiveDataSource(
            LoopbackTransport { bytes ->
                val cmd = bytes.decodeToString().trim()
                if (cmd.startsWith("1A90")) vinRequests++
                when {
                    cmd.startsWith("1A90") && engineAwake && vinAnswered ->
                        "5A 90 " + connectedCar.encodeToByteArray().joinToString("") { "%02X".format(it) } + "\r>"
                    cmd.startsWith("2100") && engineAwake -> "61 00 01 02 03 04\r>"
                    cmd.startsWith("1A") || cmd.startsWith("21") -> "NO DATA\r>"
                    else -> "OK\r>"
                }.encodeToByteArray()
            },
            protocol,
        )
        source.connect()
        return source
    }

    private fun TestScope.viewModel() = DashboardViewModel(backgroundScope, SimulatedLiveDataSource()).apply {
        if (saved.isNotEmpty()) loadVehicleProfiles(saved)
        vehicleProfilesSink = { saved = it }
    }

    private suspend fun DashboardViewModel.connect(protocol: Elm327Protocol = Elm327Protocol.CAN_11BIT_500K): Elm327LiveDataSource {
        val source = adapter(protocol)
        useSource(source, startPolling = false)
        retryVinWhileMissing()
        return source
    }

    /** One live-data read of the engine ECU, as polling would do. */
    private suspend fun Elm327LiveDataSource.pollEngine() {
        val field = FieldDefinition(
            "test.engine", "Test", "", RequestSpec(targetAddress = 0x7E0, mode = 0x21, params = listOf(0x00)),
            DecodeSpec(skipBytes = 2, byteLength = 1),
        )
        beginCycle(listOf(field)) // Otherwise the last cycle's reply is reused.
        runCatching { poll(field) }
    }

    /** Leaves [car] saved as this phone's last car. */
    private suspend fun TestScope.driveTheUsualCar() {
        viewModel().connect()
        assertTrue(car in saved)
    }

    @Test
    fun theLastCarStaysOnScreenUnconfirmedAfterAnAppRestart() = runTest {
        driveTheUsualCar()
        engineAwake = false
        val viewModel = viewModel()
        viewModel.connect()
        assertEquals(car, viewModel.vehicleVin.value)
        assertTrue(viewModel.vehicleUnconfirmed.value)
        assertNull(viewModel.connectedVin, "nothing may be saved against a car that isn't confirmed")
    }

    @Test
    fun theVinIsReadAsSoonAsTheEngineAnswersHoweverLate() = runTest {
        driveTheUsualCar()
        engineAwake = false
        val viewModel = viewModel()
        val source = viewModel.connect()
        advanceTimeBy(60 * 60_000L)
        runCurrent()
        engineAwake = true
        source.pollEngine()
        runCurrent()
        assertEquals(car, viewModel.connectedVin)
        assertEquals(false, viewModel.vehicleUnconfirmed.value)
    }

    @Test
    fun itKeepsAskingAnEngineThatAnswersEverythingButTheVin() = runTest {
        vinAnswered = false
        val viewModel = viewModel()
        val source = viewModel.connect()
        repeat(60) {
            source.pollEngine()
            advanceTimeBy(60_000L)
        }
        // Ten quick tries, then one every two minutes: still going, but not holding up the gauges.
        assertTrue(vinRequests in 30..45, "asked $vinRequests times in an hour")
        vinAnswered = true
        source.pollEngine()
        advanceTimeBy(3 * 60_000L)
        assertEquals(car, viewModel.connectedVin)
    }

    @Test
    fun aDifferentCarReplacesTheLastOneOnceItsVinIsRead() = runTest {
        driveTheUsualCar()
        engineAwake = false
        connectedCar = otherCar
        val viewModel = viewModel()
        val source = viewModel.connect()
        assertEquals(car, viewModel.vehicleVin.value)
        engineAwake = true
        source.pollEngine()
        runCurrent()
        assertEquals(otherCar, viewModel.vehicleVin.value)
        assertEquals(false, viewModel.vehicleUnconfirmed.value)
    }

    @Test
    fun kLineCarsNeverGiveAVinSoNoCarIsShown() = runTest {
        driveTheUsualCar()
        val viewModel = viewModel()
        val before = vinRequests
        viewModel.connect(Elm327Protocol.KWP_FAST)
        advanceTimeBy(60 * 60_000L)
        assertNull(viewModel.vehicleVin.value)
        assertEquals(before, vinRequests)
    }
}
