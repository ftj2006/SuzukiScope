package com.suzukiscope.ui

import kotlinx.coroutines.launch
import com.suzukiscope.core.fuel.toCsv
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import com.suzukiscope.core.field.FieldCatalogLoader

/**
 * Ties Dashboard/Config/Diagnostic-codes together with a tab row so both apps get the
 * same navigation for free instead of duplicating it per platform.
 */
@Composable
fun AppScreen(
    dashboardViewModel: DashboardViewModel,
    dtcViewModel: DtcViewModel,
    recordings: RecordingsStore? = null,
    connectionBar: @Composable (trailing: @Composable () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    onShareLogs: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onShowChangelog: (() -> Unit)? = null,
    /** "1.6.46 (111)", shown in Configure fields → Settings. */
    appVersion: String? = null,
    fullScreenGraphFieldId: String? = null,
    onOpenFullScreenGraph: (String) -> Unit = {},
    onCloseFullScreenGraph: () -> Unit = {},
    onLandscapeGraphChange: (Boolean) -> Unit = {},
    /** Dashboard gauges only, without tabs or controls; the activity also hides the system bars. */
    gaugesFullScreen: Boolean = false,
    onGaugesFullScreenChange: (Boolean) -> Unit = {},
    /** The platform's system Back handling (Android's BackHandler), so Back closes in-app screens instead of leaving the app. */
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
    /** Formats a time for display ("6 Dec 2026 19:40") and gives the current time, for fault scans. */
    formatTime: (Long) -> String = { it.toString() },
    nowMs: () -> Long = { 0L },
    /** Shares plain text (a fault scan report) through the platform's share sheet. */
    onShareText: ((String) -> Unit)? = null,
    /** Shares a CSV file (the fuel list) as (name, contents). */
    onShareCsv: ((String, String) -> Unit)? = null,
    /** Shares a recorded run as (name, contents), a JSON file. */
    onShareJson: ((String, String) -> Unit)? = null,
    /** Lets the user pick files and hands back each one's (name, text); null hides importing. */
    onPickFiles: (((List<Pair<String, String>>) -> Unit) -> Unit)? = null,
    /** A short message for the user, e.g. after importing. */
    onToast: (String) -> Unit = {},
) {
    val vehicleVin by dashboardViewModel.vehicleVin.collectAsState()
    val vehicleUnconfirmed by dashboardViewModel.vehicleUnconfirmed.collectAsState()
    // Saveable, so rotating the phone (which recreates the activity) keeps the open tab.
    var tab by rememberSaveable { mutableStateOf(0) }
    var showOutputs by rememberSaveable { mutableStateOf(false) }
    val fields by dashboardViewModel.fields.collectAsState()
    val ecuTables by dashboardViewModel.ecuTables.collectAsState()
    val refillNotice by dashboardViewModel.refillNotice.collectAsState()
    val fuelTracking by dashboardViewModel.fuelTrackingEnabled.collectAsState()
    val fuelRefills by dashboardViewModel.fuelRefills.collectAsState()
    val liveOdometer by dashboardViewModel.odometerKm.collectAsState()
    var diagnosticsPage by rememberSaveable { mutableStateOf(DiagnosticsPage.FAULTS) }
    val driveLog by dashboardViewModel.driveLog.collectAsState()
    val pullLog by dashboardViewModel.pullLog.collectAsState()
    val importScope = androidx.compose.runtime.rememberCoroutineScope()
    val friendlyName by dashboardViewModel.vehicleFriendlyName.collectAsState()
    val scans by dtcViewModel.scanHistory.collectAsState()
    val liveValues by dashboardViewModel.values.collectAsState()
    val staleFields by dashboardViewModel.staleFields.collectAsState()
    val hardwareConnected by dashboardViewModel.hardwareConnected.collectAsState()
    // Fail safe: engine-running-only outputs stay greyed unless we see a positive live RPM, read just now from the car.
    val rpm = liveValues["engine.rpm"]
    val engineRunning = rpm != null && rpm > 0.0 && "engine.rpm" !in staleFields
    val graphField = fullScreenGraphFieldId?.let(dashboardViewModel.registry::get)
    // The power and torque gauge opens the recorded runs instead of a history graph.
    val openGraph: (String) -> Unit = { id ->
        if (dashboardViewModel.registry.get(id)?.isAppItem == true) Unit // Nothing to graph.
        else if (id == com.suzukiscope.core.session.PowerTorqueGauge.ID) {
            onGaugesFullScreenChange(false)
            tab = 2
            diagnosticsPage = DiagnosticsPage.DRIVES
            dashboardViewModel.setConfigFolds(dashboardViewModel.configFolds.value - RUNS_FOLD)
        } else onOpenFullScreenGraph(id)
    }
    LaunchedEffect(fullScreenGraphFieldId) {
        onLandscapeGraphChange(fullScreenGraphFieldId != null)
    }

    // The full 588-field extraction catalog loads in (disabled by default) the first time the
    // Configure fields tab is opened, instead of requiring a manual button press.
    LaunchedEffect(tab) {
        if (tab == 1) dashboardViewModel.loadFullCatalog(FieldCatalogLoader.loadFullCatalog())
    }

    // Back from the other tabs goes to the dashboard first, rather than leaving the app. The graph and full screen
    // have their own Back handling in the activity.
    backHandler(tab != 0 && !showOutputs && graphField == null && !gaugesFullScreen) { tab = 0 }
    backHandler(showOutputs) { showOutputs = false }
    androidx.compose.runtime.DisposableEffect(showOutputs) {
        dashboardViewModel.outputTestsOpen = showOutputs
        onDispose { dashboardViewModel.outputTestsOpen = false }
    }
    LaunchedEffect(Unit) { dashboardViewModel.recordingNotices.collect { onToast(it) } }

    if (showOutputs) {
        OutputControlsScreen(
            dtcViewModel = dtcViewModel,
            engineRunning = engineRunning,
            coolantC = liveValues["engine.water_temp"],
            connected = hardwareConnected,
            rpm = rpm,
            onClose = { showOutputs = false },
            modifier = modifier.fillMaxSize(),
        )
    } else if (graphField != null) {
        val history by dashboardViewModel.timestampedHistory.collectAsState()
        val values by dashboardViewModel.values.collectAsState()
        FullScreenHistoryGraph(
            field = graphField,
            points = history[graphField.id].orEmpty(),
            currentValue = values[graphField.id],
            onClose = onCloseFullScreenGraph,
            modifier = modifier.fillMaxSize(),
        )
    } else if (gaugesFullScreen) {
        // The exit button shows on entering full screen and after any tap, then fades out so it doesn't cover the
        // chips or gauges underneath. Taps still reach the gauges (watched, not consumed).
        var taps by remember { mutableStateOf(0) }
        var exitShown by remember { mutableStateOf(true) }
        LaunchedEffect(taps) {
            exitShown = true
            kotlinx.coroutines.delay(EXIT_BUTTON_SHOWN_MS)
            exitShown = false
        }
        Box(
            modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    taps++
                }
            },
        ) {
            DashboardScreen(
                dashboardViewModel,
                recordings,
                onOpenGraph = openGraph,
                fullScreen = true,
                modifier = Modifier.fillMaxSize(),
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = exitShown,
                enter = androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.fadeOut(),
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            ) {
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = { onGaugesFullScreenChange(false) },
                    modifier = Modifier.size(36.dp).alpha(0.7f),
                ) {
                    Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit full screen", modifier = Modifier.size(20.dp))
                }
            }
        }
    } else Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(
                selected = tab == 0,
                onClick = { tab = 0 },
                icon = { Icon(Icons.Outlined.Speed, contentDescription = "Dashboard") },
            )
            Tab(
                selected = tab == 1,
                onClick = { tab = 1 },
                icon = { Icon(Icons.Outlined.Tune, contentDescription = "Configure fields") },
            )
            Tab(
                selected = tab == 2,
                onClick = { tab = 2 },
                icon = { Icon(Icons.Outlined.DirectionsCar, contentDescription = "Diagnostics") },
            )
        }
        // A card above the page rather than a dialog, so it never covers the gauges or needs an answer.
        refillNotice?.let { refill ->
            androidx.compose.material3.Card(Modifier.fillMaxWidth().padding(8.dp)) {
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        androidx.compose.material3.Text(refillTitle(refill), style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                        androidx.compose.material3.Text(tankEconomy(refill), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.TextButton(onClick = dashboardViewModel::dismissRefillNotice) {
                        androidx.compose.material3.Text("OK")
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> DashboardScreen(
                    dashboardViewModel,
                    recordings,
                    onOpenGraph = openGraph,
                    connectionBar = connectionBar,
                    vehicleExtras = vehicleExtras(
                        seen = vehicleVin?.let { driveLog.lastSeenFor(it) },
                        // The drive in progress counts towards the peak figures too.
                        drives = (listOfNotNull(driveLog.current) + driveLog.drives).filter { it.vin == vehicleVin },
                        formatTime = formatTime,
                        lastTankLitresPer100Km = fuelRefills.lastOrNull()?.litresPer100Km?.takeIf { fuelTracking },
                        faults = scans.firstOrNull { it.vin == vehicleVin }?.let {
                            (if (it.totalCodes == 0) "None" else "${it.totalCodes} code(s)") + " \u00B7 " + formatTime(it.timeMs)
                        },
                    ),
                    onFullScreenChange = onGaugesFullScreenChange,
                    modifier = Modifier.fillMaxSize(),
                )
                1 -> ConfigScreen(
                    dashboardViewModel,
                    modifier = Modifier.fillMaxSize(),
                    onShareLogs = onShareLogs,
                    onCheckForUpdates = onCheckForUpdates,
                    onShowChangelog = onShowChangelog,
                    appVersion = appVersion,
                )
                else -> DtcScreen(
                    dtcViewModel,
                    moduleOptionsFrom(fields),
                    Modifier.fillMaxSize(),
                    // Scans are saved under this car, so not the last one while the connected car's VIN is unread.
                    faultHistory = com.suzukiscope.core.ecu.EcuTables.faultHistory(if (vehicleUnconfirmed) emptyMap() else ecuTables),
                    onOpenOutputs = { showOutputs = true },
                    vin = vehicleVin.takeUnless { vehicleUnconfirmed },
                    odometerKm = liveOdometer ?: com.suzukiscope.core.ecu.EcuTables.summarise(ecuTables).odometerKm.takeUnless { vehicleUnconfirmed },
                    formatTime = formatTime,
                    nowMs = nowMs,
                    onShareText = onShareText,
                    carName = { other -> com.suzukiscope.core.session.carTag(other).let { dashboardViewModel.friendlyNameForTag(it) ?: it } },
                    page = diagnosticsPage,
                    onPageChange = { diagnosticsPage = it },
                    vehicleTools = { EcuToolsSection(dashboardViewModel) },
                    drivesPage = {
                        // Runs and drives are grouped by car tag; the connected car (or the phone's main car) comes first.
                        val tags = remember(driveLog, pullLog, vehicleVin) { dashboardViewModel.carTagsWithHistory(vehicleVin ?: dashboardViewModel.mainVehicleVin()) }
                        var chosenTag by remember { mutableStateOf<String?>(null) }
                        val shownTag = chosenTag?.takeIf { it in tags } ?: tags.firstOrNull()
                        val carName = { tag: String -> dashboardViewModel.friendlyNameForTag(tag) ?: tag }
                        if (tags.size > 1) {
                            androidx.compose.foundation.layout.Row(
                                Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                            ) {
                                tags.forEach { tag ->
                                    androidx.compose.material3.FilterChip(
                                        selected = tag == shownTag,
                                        onClick = { chosenTag = tag },
                                        label = { androidx.compose.material3.Text(carName(tag)) },
                                    )
                                }
                            }
                        }
                        val folds by dashboardViewModel.configFolds.collectAsState()
                        val toggleFold = { key: String -> dashboardViewModel.setConfigFolds(if (key in folds) folds - key else folds + key) }
                        RecordedRunsSection(
                            expanded = RUNS_FOLD !in folds,
                            onToggle = { toggleFold(RUNS_FOLD) },
                            log = pullLog,
                            // Not connected and no car chosen yet: the car this phone is mostly used with.
                            vin = shownTag,
                            formatTime = formatTime,
                            onShare = onShareJson?.let { share -> { pull -> dashboardViewModel.pullFile(pull).let { (name, text) -> share(name, text) } } },
                            onImport = onPickFiles?.let { pick ->
                                {
                                    pick { files ->
                                        importScope.launch {
                                            onToast(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { dashboardViewModel.importRunFiles(files) })
                                        }
                                    }
                                }
                            },
                            onRemoveImported = dashboardViewModel::removeImportedPull,
                            onReset = { shownTag?.let(dashboardViewModel::resetPulls) },
                            carName = carName,
                        )
                        val shownDrives = shownTag?.let { driveLog.drivesFor(it) }.orEmpty()
                        // Refills belong to the selected car's profile, so they only calibrate that car's drives.
                        val refillsApply = shownTag != null && vehicleVin?.let { com.suzukiscope.core.session.carTag(it) } == shownTag
                        val tanks = remember(fuelRefills, shownDrives, refillsApply) {
                            if (refillsApply) com.suzukiscope.core.fuel.FuelCalibration.tanks(fuelRefills, shownDrives) else emptyList()
                        }
                        val calibration = remember(fuelRefills, shownDrives, refillsApply) {
                            if (refillsApply) com.suzukiscope.core.fuel.FuelCalibration.of(fuelRefills, shownDrives) else null
                        }
                        DrivesPage(shownDrives, DRIVES_FOLD !in folds, { toggleFold(DRIVES_FOLD) }, formatTime, calibration, tanks)
                    },
                    fuelPage = if (!fuelTracking) null else {
                        {
                            FuelPage(
                                fuelRefills,
                                formatTime,
                                onShare = onShareCsv?.let { share ->
                                    {
                                        share(
                                            com.suzukiscope.core.session.carFileName(
                                                "suzukiscope-fuel", vehicleVin, com.suzukiscope.core.session.newSessionId(), ".csv",
                                            ),
                                            fuelRefills.toCsv { com.suzukiscope.core.session.formatDateTime(it) },
                                        )
                                    }
                                },
                                onPumpLitres = dashboardViewModel::setRefillPumpLitres,
                            )
                        }
                    },
                )
            }
        }
    }
}

/** How long the full-screen exit button stays after entering full screen or a tap. */
private const val EXIT_BUTTON_SHOWN_MS = 4000L
