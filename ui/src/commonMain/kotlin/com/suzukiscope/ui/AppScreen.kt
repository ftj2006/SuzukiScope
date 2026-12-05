package com.suzukiscope.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.suzukiscope.core.field.FieldCatalogLoader

/**
 * Ties Dashboard/Config/Diagnostic-codes together with a tab row so both apps get the
 * same navigation for free instead of duplicating it per platform.
 */
@Composable
fun AppScreen(
    dashboardViewModel: DashboardViewModel,
    dtcViewModel: DtcViewModel,
    onExportCsv: (files: List<DashboardViewModel.ExportFile>) -> Unit,
    connectionBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onShareLogs: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    fullScreenGraphFieldId: String? = null,
    onOpenFullScreenGraph: (String) -> Unit = {},
    onCloseFullScreenGraph: () -> Unit = {},
    onLandscapeGraphChange: (Boolean) -> Unit = {},
) {
    var tab by remember { mutableStateOf(0) }
    var confirmClearCodes by remember { mutableStateOf(false) }
    var showOutputs by rememberSaveable { mutableStateOf(false) }
    val fields by dashboardViewModel.fields.collectAsState()
    val ecuTables by dashboardViewModel.ecuTables.collectAsState()
    val liveValues by dashboardViewModel.values.collectAsState()
    // Fail safe: engine-running-only outputs stay greyed unless we see a positive live RPM.
    val rpm = liveValues["engine.rpm"]
    val engineRunning = rpm != null && rpm > 0.0
    val graphField = fullScreenGraphFieldId?.let(dashboardViewModel.registry::get)
    LaunchedEffect(fullScreenGraphFieldId) {
        onLandscapeGraphChange(fullScreenGraphFieldId != null)
    }

    // The full 588-field extraction catalog loads in (disabled by default) the first time the
    // Configure fields tab is opened, instead of requiring a manual button press.
    LaunchedEffect(tab) {
        if (tab == 2) dashboardViewModel.loadFullCatalog(FieldCatalogLoader.loadFullCatalog())
    }

    if (showOutputs) {
        OutputControlsScreen(
            dtcViewModel = dtcViewModel,
            engineRunning = engineRunning,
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
    } else Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(
                selected = tab == 0,
                onClick = { tab = 0 },
                icon = { Icon(Icons.Outlined.Dashboard, contentDescription = "Dashboard") },
            )
            Tab(
                selected = tab == 1,
                onClick = { tab = 1 },
                icon = { Icon(Icons.Outlined.History, contentDescription = "History") },
            )
            Tab(
                selected = tab == 2,
                onClick = { tab = 2 },
                icon = { Icon(Icons.Outlined.Tune, contentDescription = "Configure fields") },
            )
            Tab(
                selected = tab == 3,
                onClick = { tab = 3 },
                icon = { Icon(Icons.Outlined.Warning, contentDescription = "Diagnostic trouble codes") },
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> DashboardScreen(
                    dashboardViewModel,
                    onExportCsv,
                    onOpenGraph = onOpenFullScreenGraph,
                    onClearCodes = { confirmClearCodes = true },
                    onOpenOutputs = { showOutputs = true },
                    connectionBar = connectionBar,
                    modifier = Modifier.fillMaxSize(),
                )
                1 -> HistoryScreen(dashboardViewModel, Modifier.fillMaxSize())
                2 -> ConfigScreen(
                    dashboardViewModel,
                    modifier = Modifier.fillMaxSize(),
                    onShareLogs = onShareLogs,
                    onCheckForUpdates = onCheckForUpdates,
                )
                else -> DtcScreen(
                    dtcViewModel,
                    moduleOptionsFrom(fields),
                    Modifier.fillMaxSize(),
                    faultHistory = com.suzukiscope.core.ecu.EcuTables.faultHistory(ecuTables),
                )
            }
        }
        if (confirmClearCodes) {
            AlertDialog(
                onDismissRequest = { confirmClearCodes = false },
                title = { Text("Clear engine codes?") },
                text = {
                    Text(
                        "Clearing also erases freeze-frame data and resets the readiness monitors, which then need a " +
                            "full drive cycle before an emissions or roadworthy test will pass. Codes for faults that " +
                            "are still present will come back. An ECU snapshot is saved first.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClearCodes = false
                        dtcViewModel.launch { clearEngine(snapshotFirst = true) }
                    }) { Text("Clear codes") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearCodes = false }) { Text("Cancel") }
                },
            )
        }
    }
}
