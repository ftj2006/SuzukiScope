package com.suzukiscope.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Grid of gauges for all enabled fields, plus start/stop logging + export controls. */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onExport: (files: List<DashboardViewModel.ExportFile>) -> Unit,
    onOpenGraph: (fieldId: String) -> Unit = {},
    onClearCodes: () -> Unit = {},
    onOpenOutputs: () -> Unit = {},
    connectionBar: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val fields by viewModel.fields.collectAsState()
    val values by viewModel.values.collectAsState()
    val peaks by viewModel.peaks.collectAsState()
    val staleFields by viewModel.staleFields.collectAsState()
    val heldAge by viewModel.powerReductionHeldAge.collectAsState()
    val isLogging by viewModel.isLogging.collectAsState()
    val timestampedHistory by viewModel.timestampedHistory.collectAsState()
    val gMeterEnvelope by viewModel.gMeterEnvelope.collectAsState()

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.weight(1f)) { connectionBar() }
            // Collapsed by default: a single small dot that fans out into the actions when tapped.
            var actionsExpanded by rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            if (isLogging) {
                Text(
                    "${viewModel.recorder.readings().size} samples",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            if (actionsExpanded) {
                // Record / Stop (unfilled until actually recording so it doesn't look pre-selected when idle).
                if (isLogging) {
                    val pulse by rememberInfiniteTransition(label = "recording").animateFloat(
                        initialValue = 1f,
                        targetValue = 0.3f,
                        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
                        label = "recordingPulse",
                    )
                    FilledIconButton(
                        onClick = { viewModel.stopLogging() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = pulse),
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("\u23F9") // stop icon
                    }
                } else {
                    IconButton(onClick = { viewModel.startLogging() }) {
                        Text("\u23FA") // record icon
                    }
                }
                IconButton(onClick = { onExport(emptyList()) }) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = "Export")
                }
                IconButton(onClick = { onClearCodes() }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear codes")
                }
                IconButton(onClick = { onOpenOutputs() }) {
                    Icon(Icons.Outlined.Build, contentDescription = "Outputs")
                }
            }
            // The toggle dot. Turns red while recording so the collapsed state still signals activity.
            FilledIconButton(
                onClick = { actionsExpanded = !actionsExpanded },
                modifier = Modifier.size(24.dp),
                colors = if (isLogging) {
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    IconButtonDefaults.filledIconButtonColors()
                },
            ) {}
        }
        val ecuTables by viewModel.ecuTables.collectAsState()
        val vehicleVin by viewModel.vehicleVin.collectAsState()
        val vehicleFriendlyName by viewModel.vehicleFriendlyName.collectAsState()
        val vehicleSummary = com.suzukiscope.core.ecu.EcuTables.summarise(ecuTables)
        VehicleRow(
            vehicleSummary,
            vehicleVin,
            vehicleFriendlyName,
            viewModel::setVehicleFriendlyName,
        )
        // Compact always-visible fuel-learning line; renders nothing (no gap) when there's nothing to show.
        if (vehicleSummary.learnedTrims.isNotEmpty()) {
            Text(
                "Trims: " + vehicleSummary.learnedTrims.joinToString(" / ") { "%+.1f%%".format(it) },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            )
        }
        val enabledFields = fields.filter { it.enabled }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // Spread gauges evenly over the rows they need (6 across a 5-wide screen -> 3 + 3, not 5 + 1).
            val maxColumns = (maxWidth / 160.dp).toInt().coerceAtLeast(1)
            val rows = (enabledFields.size + maxColumns - 1) / maxColumns
            val columns = if (rows == 0) 1 else (enabledFields.size + rows - 1) / rows
            LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize()) {
                items(enabledFields, key = { it.id }) { field ->
                    if (field.isGForceMeter) {
                        GMeter(
                            lateral = values[com.suzukiscope.core.gforce.GForceFieldIds.LATERAL],
                            longitudinal = values[com.suzukiscope.core.gforce.GForceFieldIds.LONGITUDINAL],
                            trail = com.suzukiscope.core.gforce.gTrail(
                                timestampedHistory[com.suzukiscope.core.gforce.GForceFieldIds.LATERAL].orEmpty(),
                                timestampedHistory[com.suzukiscope.core.gforce.GForceFieldIds.LONGITUDINAL].orEmpty(),
                            ),
                            envelope = gMeterEnvelope,
                            stale = com.suzukiscope.core.gforce.GForceFieldIds.LATERAL in staleFields,
                            modifier = Modifier.clickable { onOpenGraph(com.suzukiscope.core.gforce.GForceFieldIds.LATERAL) },
                        )
                        return@items
                    }
                    Gauge(
                        label = viewModel.gaugeLabel(field, heldAge),
                        unit = field.unit,
                        value = values[field.id] ?: field.gaugeMin,
                        min = field.gaugeMin,
                        max = field.gaugeMax,
                        peak = peaks[field.id],
                        warningThreshold = field.warningThreshold,
                        criticalThreshold = field.criticalThreshold,
                        decimals = field.decimals,
                        stale = field.id in staleFields,
                        available = field.derivedMetric == null || field.id in values,
                        shortPeak = { viewModel.markers.shortPeak(field.id) },
                        limitHit = { viewModel.markers.limitHit(field.id) },
                        modifier = Modifier.clickable { onOpenGraph(field.id) },
                    )
                }
            }
        }
    }

}

/** Collapsible line of values the engine ECU stores (from the last snapshot); hidden until one has been read. */
@Composable
private fun VehicleRow(
    summary: com.suzukiscope.core.ecu.EcuTables.VehicleSummary,
    vin: String?,
    friendlyName: String?,
    onFriendlyNameChange: (String) -> Unit,
) {
    if (vin == null && summary.odometerKm == null && summary.engineStarts == null && summary.learnedTrims.isEmpty() && summary.latestFault == null) return
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var nameDialogOpen by androidx.compose.runtime.saveable.rememberSaveable(vin) { androidx.compose.runtime.mutableStateOf(false) }
    var editingName by androidx.compose.runtime.remember(vin, friendlyName) { androidx.compose.runtime.mutableStateOf(friendlyName.orEmpty()) }
    Column(
        Modifier.fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 4.dp),
    ) {
        Text(
            buildString {
                append(if (expanded) "\u25BE " else "\u25B8 ")
                append("Vehicle")
                friendlyName?.takeIf { it.isNotBlank() }?.let { append(": $it") }
                summary.odometerKm?.let {
                    append(if (friendlyName.isNullOrBlank()) ": " else " \u00B7 ")
                    append("%,d km".format(it))
                }
            },
            style = MaterialTheme.typography.labelLarge,
        )
        if (expanded) {
            val style = MaterialTheme.typography.bodySmall
            if (vin != null) {
                Text("VIN: $vin", style = style)
                androidx.compose.material3.TextButton(onClick = { nameDialogOpen = true }) {
                    Text(if (friendlyName.isNullOrBlank()) "Set friendly name" else "Edit friendly name")
                }
            } else {
                Text("VIN unavailable", style = style)
            }
            summary.engineStarts?.let { Text("Engine starts: %,d".format(it), style = style) }
            if (summary.learnedTrims.isNotEmpty()) {
                Text("Possible fuel-learning values: " + summary.learnedTrims.joinToString(" / ") { "%+.1f%%".format(it) }, style = style)
            }
            Text(
                "Latest stored fault: " + (summary.latestFault?.let { f ->
                    f.code + (f.odometerKm?.let { " at %,d km".format(it) } ?: "")
                } ?: "none"),
                style = style,
            )
        }
    }
    if (nameDialogOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { nameDialogOpen = false },
            title = { Text("Friendly vehicle name") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = editingName,
                    onValueChange = { editingName = it },
                    singleLine = true,
                    label = { Text("Name") },
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    onFriendlyNameChange(editingName)
                    nameDialogOpen = false
                }) { Text("Save") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { nameDialogOpen = false }) { Text("Cancel") }
            },
        )
    }
}
