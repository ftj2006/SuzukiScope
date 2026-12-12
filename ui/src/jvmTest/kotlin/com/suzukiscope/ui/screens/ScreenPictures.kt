package com.suzukiscope.ui.screens

import com.suzukiscope.core.drive.Drive
import com.suzukiscope.core.drive.DriveLog
import com.suzukiscope.core.drive.Pull
import com.suzukiscope.core.drive.PullLog
import com.suzukiscope.core.drive.PullPoint
import com.suzukiscope.core.field.FieldCatalogLoader
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.layout.AutoLayoutConfig
import com.suzukiscope.core.session.SimulatedLiveDataSource
import com.suzukiscope.ui.AppScreen
import com.suzukiscope.ui.ConnectionBar
import com.suzukiscope.ui.ConnectionIndicator
import com.suzukiscope.ui.ConnectionKind
import com.suzukiscope.ui.ConnectionPhase
import com.suzukiscope.ui.DashboardViewModel
import com.suzukiscope.ui.DtcViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.Test

/**
 * Pictures of the main screens with made-up data, for looking at a layout without a phone. Not a check: it only runs
 * when asked, with `./gradlew :ui:jvmTest --tests '*ScreenPictures*' -Pscreens`, and saves to ui/build/screens.
 */
class ScreenPictures {
    private val folder = System.getProperty("screens.dir").orEmpty()
    private val phones = listOf(
        // The Honor Magic 7 Pro comes first: it's the one to judge layouts by (its density is a guess).
        // The small 16:9 phone, with normal and large text, catches what only goes wrong when space is short.
        Phone("honor", 1280, 2800, 3f),
        Phone("small", 1080, 1920, 3f),
        Phone("small-large-text", 1080, 1920, 3f, fontScale = 1.3f),
    )
    private val vin = "JSAAZC33S00000001"
    private val start = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("2026-12-12 10:03").time

    @Test
    fun draw() {
        if (folder.isEmpty()) return
        File(folder).deleteRecursively()
        println("Phone font: " + ScreenRenderer.fontName)
        phones.forEach { phone ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val viewModel = viewModel(scope)
            ScreenRenderer(phone, File(folder)) { App(viewModel) }.use { screen ->
                Thread.sleep(2_500) // Long enough for readings on every gauge.
                screen.settle()
                screen.save("1-dashboard")
                screen.press("Configure fields")
                screen.save("2-configure")
                screen.press("How this list works")
                screen.save("2b-list-info")
                screen.press("OK")
                screen.press("Choose a layout")
                screen.save("3-layout-menu")
                screen.press("Daily")
                screen.scroll(0.9f)
                screen.save("4-configure-rows")
                screen.press("Clock settings")
                screen.save("4b-clock-settings")
                screen.press("Done")
                screen.press("Diagnostics")
                screen.press("Drives")
                screen.save("5-runs")
                screen.press("By rpm")
                screen.save("5b-runs-rpm")
                screen.press("Recorded runs")
                screen.press("49.5 km")
                screen.save("6-drives")
                screen.press("About Drives")
                screen.save("7-drives-info")
                screen.press("OK")
                screen.press("Vehicle")
                screen.save("8-vehicle")
                screen.press("Faults")
                screen.save("9-faults")
                screen.press("not read yet)")
                screen.save("9b-faults-all")
                screen.press("Earlier scans")
                screen.save("9c-faults-earlier")
                screen.press("Other car")
                screen.save("9d-faults-other-car")
                screen.press("Back to latest")
                screen.press("Fuel")
                screen.save("9e-fuel")
                screen.press("Vehicle")
                screen.press("Open")
                screen.save("9f-outputs-not-connected")
                screen.press("Back")
                screen.press("Configure fields")
                screen.press("Field settings")
                screen.save("9g-field-settings")
                screen.press("Back")
                screen.press("Dashboard")
                screen.press("Share recordings")
                screen.save("9h-recordings")
                screen.press("Close")
                kotlinx.coroutines.runBlocking { connectWithoutVin(viewModel) }
                screen.settle()
                screen.save("10-car-not-confirmed")
                screen.press("not confirmed")
                screen.save("10b-car-not-confirmed-details")
            }
            scope.cancel()
        }
    }

    @androidx.compose.runtime.Composable
    private fun App(viewModel: DashboardViewModel) = AppScreen(
        dashboardViewModel = viewModel,
        dtcViewModel = androidx.compose.runtime.remember { DtcViewModel().apply { loadScanHistory(scans()) } },
        recordings = recordings,
        connectionBar = { trailing ->
            ConnectionBar(
                status = "Connected: test data", onToggleConnection = {}, onSelectWifi = {}, onSelectBluetooth = {},
                indicator = ConnectionIndicator(ConnectionKind.TEST_DATA, "Test data", ConnectionPhase.CONNECTED), trailing = trailing,
            )
        },
        appVersion = "test",
        formatTime = { SimpleDateFormat("d MMM. yyyy HH:mm", Locale.UK).format(Date(it)) },
        onShareJson = { _, _ -> },
        onPickFiles = { },
    )

    /** The default dashboard plus the clock, pushed right by its space before, and a second layout. */
    private fun viewModel(scope: CoroutineScope): DashboardViewModel {
        val viewModel = DashboardViewModel(scope, SimulatedLiveDataSource(), FieldRegistry.withExampleDefaults())
        viewModel.resetToDefaultLayout(FieldCatalogLoader.loadFullCatalog())
        val textRow = viewModel.dashboardFields().filter { it.autoRow == 0 }
        textRow.drop(2).forEach { viewModel.stepFieldOff(it.id) }
        viewModel.setFieldEnabled(FieldDefinition.CLOCK_ID, true)
        viewModel.registry.setAutoPlacement(FieldDefinition.CLOCK_ID, 0, 4)
        viewModel.setClockSpaceBefore(20)
        viewModel.setAutoLayout(AutoLayoutConfig())
        viewModel.refreshFields()
        viewModel.addLayout("Track")
        viewModel.selectLayout("Daily")
        viewModel.loadVehicleProfiles("""{"activeVin":"$vin","vehicles":{"$vin":{"friendlyName":"My Swift"},"JSAAZC33S00000002":{"friendlyName":"Other car"}}}""")
        viewModel.loadDriveLog(DriveLog(drives = drives()).toJson())
        viewModel.loadPullLog(listOf(launch(start + 780_000, 7_400, 107.0), launch(start + 3_000_000, 8_200, 101.0)).fold(PullLog()) { log, pull -> log.withPull(pull) }.toJson())
        viewModel.setFuelTrackingEnabled(true)
        viewModel.start()
        return viewModel
    }

    /** Connects to an adapter whose engine ECU says nothing, on a phone that already knows a car. */
    private suspend fun connectWithoutVin(viewModel: DashboardViewModel) {
        viewModel.loadVehicleProfiles("""{"activeVin":"$vin","vehicles":{"$vin":{"friendlyName":"My Swift"}}}""")
        val silent = com.suzukiscope.core.transport.LoopbackTransport { command ->
            (if (command.decodeToString().startsWith("AT")) "OK\r>" else "NO DATA\r>").encodeToByteArray()
        }
        val source = com.suzukiscope.core.session.Elm327LiveDataSource(silent, com.suzukiscope.core.elm327.Elm327Protocol.CAN_11BIT_500K)
        source.connect()
        viewModel.useSource(source, startPolling = false)
    }

    /** This car's scan, and a newer one from another car. */
    private fun scans(): List<com.suzukiscope.core.dtc.DtcScanReport> {
        fun scan(at: Long, car: String, vararg codes: String) = com.suzukiscope.core.dtc.DtcScanReport(
            at, car, 45_000,
            listOf(com.suzukiscope.core.dtc.ScanModule("Engine", codes.map { com.suzukiscope.core.dtc.ScanCode(it, 0x20, "Made-up description") }, answered = true)),
        )
        return listOf(scan(start, vin, "P0171"), scan(start + 60_000, "JSAAZC33S00000002", "P0300", "P0301"))
    }

    private val recordings = object : com.suzukiscope.ui.RecordingsStore {
        override fun list() = listOf("run-000001-20261212-100305.csv", "raw-000001-20261212-100305.txt", "run-000002-20261211-181200.csv").mapIndexed { i, name ->
            com.suzukiscope.ui.Recording("$i", "suzukiscope-$name", if (i < 2) "2026-12-12" else "2026-12-11", "Logs", 8_000_000L / (i + 1), start - i)
        }
        override fun preview(id: String) = "time_ms,field,value"
        override fun share(ids: List<String>) = Unit
        override fun delete(ids: List<String>) = Unit
    }

    private fun drives() = listOf(
        Drive(vin, start, start + 57 * 60_000, distanceKm = 49.5, peakBoostBar = 1.15, peakPowerKw = 110.0, maxSpeedKmh = 118.0,
            maxWaterC = 100.0, maxOilC = 103.0, startFuelLitres = 30.0, endFuelLitres = 26.0, knockEvents = 0, powerLossEvents = 0, fuelFromAirLitres = 3.7),
        Drive(vin, start - 150_000_000, start - 149_100_000, distanceKm = 6.0, peakBoostBar = 0.4, maxSpeedKmh = 62.0),
    )

    /** A made-up standing start through three gears. */
    private fun launch(at: Long, hundredMs: Long, kw: Double): Pull {
        val points = (0..24).map { i ->
            val t = i * 400L
            val kmh = 118.0 * (1 - Math.pow(1 - i / 24.0, 1.6))
            val gear = if (kmh < 45) 1 else if (kmh < 85) 2 else 3
            val rpm = 1_500 + kmh * (if (gear == 1) 100 else if (gear == 2) 55 else 38)
            val power = kw * (rpm / 6_000).coerceAtMost(1.0)
            PullPoint(t, rpm, kmh, gear, power, power * 9549 / rpm, 1.0, 35.0, 8.0)
        }
        return Pull(vin, at, points, standingStart = true, zeroTo100Ms = hundredMs, hundredAtMs = hundredMs)
    }
}
