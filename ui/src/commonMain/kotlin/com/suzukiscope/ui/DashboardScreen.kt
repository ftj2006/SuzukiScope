package com.suzukiscope.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as columnItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.Fullscreen

/** Grid of gauges for all enabled fields, plus start/stop logging + export controls. */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    recordings: RecordingsStore? = null,
    onOpenGraph: (fieldId: String) -> Unit = {},
    connectionBar: @Composable () -> Unit = {},
    /** Gauges only: no connection bar, buttons or vehicle line (the app hides its tabs too). */
    fullScreen: Boolean = false,
    onFullScreenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val fields by viewModel.fields.collectAsState()
    val values by viewModel.values.collectAsState()
    val peaks by viewModel.peaks.collectAsState()
    val autoLayout by viewModel.autoLayout.collectAsState()
    val staleFields by viewModel.staleFields.collectAsState()
    val heldAge by viewModel.powerReductionHeldAge.collectAsState()
    val isLogging by viewModel.isLogging.collectAsState()
    val timestampedHistory by viewModel.timestampedHistory.collectAsState()
    val gMeterEnvelope by viewModel.gMeterEnvelope.collectAsState()
    var showGraphs by rememberSaveable { mutableStateOf(false) }
    var showRecordings by rememberSaveable { mutableStateOf(false) }
    if (showRecordings && recordings != null) RecordingsDialog(recordings) { showRecordings = false }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
        // The connection bar gets the full width (its chip and status line sit under its buttons);
        // the dashboard's own buttons share its first line on the right.
        if (!fullScreen) Box(Modifier.fillMaxWidth()) {
            connectionBar()
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
            IconButton(onClick = { showGraphs = !showGraphs }) {
                Icon(
                    if (showGraphs) Icons.Outlined.Speed else Icons.AutoMirrored.Outlined.ShowChart,
                    contentDescription = if (showGraphs) "Show gauges" else "Show graphs",
                )
            }
            if (isLogging) {
                Text(
                    "${viewModel.recorder.readings().size} samples",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp),
                )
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
            if (recordings != null) {
                IconButton(onClick = { showRecordings = true }) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share recordings")
                }
            }
            IconButton(onClick = { onFullScreenChange(true) }) {
                Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen gauges")
            }
            }
        }
        val ecuTables by viewModel.ecuTables.collectAsState()
        val vehicleVin by viewModel.vehicleVin.collectAsState()
        val vehicleFriendlyName by viewModel.vehicleFriendlyName.collectAsState()
        val vehicleSummary = com.suzukiscope.core.ecu.EcuTables.summarise(ecuTables)
        if (!fullScreen) {
            VehicleRow(
                vehicleSummary,
                vehicleVin,
                vehicleFriendlyName,
                viewModel::setVehicleFriendlyName,
            )
        }
        val enabledFields = fields.filter { it.enabled }
        if (showGraphs) {
            val history by viewModel.history.collectAsState()
            LazyColumn(Modifier.fillMaxSize()) {
                columnItems(enabledFields, key = { it.id }) { field ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        val unit = displayUnit(field.unit)
                        Text(if (unit.isBlank()) field.label else "${field.label} ($unit)", style = MaterialTheme.typography.titleSmall)
                        HistoryChart(
                            values = history[field.id].orEmpty(),
                            min = field.gaugeMin,
                            max = field.gaugeMax,
                            modifier = Modifier.fillMaxWidth().height(64.dp).padding(top = 4.dp),
                        )
                    }
                }
            }
            return@Column
        }
        // Fields in an Android Auto Text row show as one line of chips above the gauges, as on the car.
        fun isTextField(field: com.suzukiscope.core.field.FieldDefinition) = !field.isGForceMeter &&
            field.autoRow?.let { autoLayout.rows.getOrNull(it)?.size } == com.suzukiscope.core.layout.TileSize.TEXT
        val textFields = enabledFields.filter(::isTextField).sortedWith(compareBy({ it.autoRow }, { it.autoSlot ?: Int.MAX_VALUE }))
        val gaugeFields = enabledFields.filterNot(::isTextField)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // Spread gauges evenly over the rows they need (6 across a 5-wide screen -> 3 + 3, not 5 + 1).
            val maxColumns = (maxWidth / 160.dp).toInt().coerceAtLeast(1)
            val rows = (gaugeFields.size + maxColumns - 1) / maxColumns
            val columns = if (rows == 0) 1 else (gaugeFields.size + rows - 1) / rows
            LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize()) {
                // The text chips scroll with the gauges, spanning the full width above them.
                if (textFields.isNotEmpty()) {
                    item(key = "textChips", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        TextChipRow(
                            textFields.map { field ->
                                field.id to chipText(field, values[field.id], available = field.derivedMetric == null || field.id in values)
                            },
                            onClick = onOpenGraph,
                        )
                    }
                }
                items(gaugeFields, key = { it.id }) { field ->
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
                        value = values[field.id] ?: field.restValue,
                        min = field.gaugeMin,
                        max = field.gaugeMax,
                        startAngleDeg = field.gaugeStartAngleDeg,
                        peak = peaks[field.id],
                        warningThreshold = field.warningThreshold,
                        criticalThreshold = field.criticalThreshold,
                        decimals = field.decimals,
                        stale = field.id in staleFields,
                        available = field.derivedMetric == null || field.id in values,
                        majorTickInterval = field.gaugeMajorTickInterval,
                        minorTickInterval = field.gaugeMinorTickInterval,
                        vacuumMajorTickInterval = field.gaugeVacuumMajorTickInterval,
                        labelDivisor = field.gaugeLabelDivisor,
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

/** A narrow info row's field shown as plain label+value text instead of a gauge dial — the phone's
 * equivalent of [com.suzukiscope.android.auto.GaugeIcon.textTile] on Android Auto, since the phone
 * can lay out real text and doesn't need a rendered bitmap tile to do it. */
/** One line of compact chips ("Gear: 5"); scrolls sideways if it runs past the screen width. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun TextChipRow(chips: List<Pair<String, String>>, onClick: (String) -> Unit) {
    // Wraps onto further lines rather than scrolling chips off the screen.
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chips.forEach { (id, text) ->
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable { onClick(id) },
            ) {
                Text(
                    text,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun HistoryChart(values: List<Double>, min: Double, max: Double, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val stepX = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = size.height - (((v - min) / range).coerceIn(0.0, 1.0) * size.height).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = Color(0xFF4FC3F7), style = Stroke(width = 4f))
    }
}
