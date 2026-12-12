package com.suzukiscope.ui

import com.suzukiscope.core.layout.shownFields
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.drawText
import androidx.compose.material.icons.outlined.Fullscreen

/** Grid of gauges for all enabled fields, plus start/stop logging + export controls. */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    recordings: RecordingsStore? = null,
    onOpenGraph: (fieldId: String) -> Unit = {},
    /** The connection controls; [trailing] (the dashboard's own buttons) goes at the end of their row. */
    connectionBar: @Composable (trailing: @Composable () -> Unit) -> Unit = {},
    /** Saved values for the Vehicle section. */
    vehicleExtras: VehicleExtras = VehicleExtras(),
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
    val pullLog by viewModel.pullLog.collectAsState()
    val vehicleVin by viewModel.vehicleVin.collectAsState()
    var showGraphs by rememberSaveable { mutableStateOf(false) }
    var showRecordings by rememberSaveable { mutableStateOf(false) }
    if (showRecordings && recordings != null) {
        RecordingsDialog(recordings, carName = { tag -> viewModel.friendlyNameForTag(tag) ?: tag }) { showRecordings = false }
    }

    // Header spacing: 4 dp within a block, 8 dp between blocks (toolbar, status, vehicle, chips), 12 dp at the edges.
    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // One toolbar: the connection bar's buttons on the left, record and share on the right. The
        // dashboard's buttons go in the connection bar's own row, so neither can slide over the other.
        if (!fullScreen) connectionBar {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        Icon(androidx.compose.material.icons.Icons.Filled.Stop, contentDescription = "Stop recording")
                    }
                } else {
                    IconButton(onClick = { viewModel.startLogging() }) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.FiberManualRecord,
                            contentDescription = "Start recording",
                            tint = Color(0xFFE53935),
                        )
                    }
                }
                if (recordings != null) {
                    IconButton(onClick = { showRecordings = true }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share recordings")
                    }
                }
            }
        }
        val ecuTables by viewModel.ecuTables.collectAsState()
        val vehicleVin by viewModel.vehicleVin.collectAsState()
        val vehicleFriendlyName by viewModel.vehicleFriendlyName.collectAsState()
        val vehicleUnconfirmed by viewModel.vehicleUnconfirmed.collectAsState()
        val liveOdometer by viewModel.odometerKm.collectAsState()
        val vehicleSummary = com.suzukiscope.core.ecu.EcuTables.summarise(ecuTables).let { saved ->
            // While connected, the odometer as it stands now rather than as read at connect.
            liveOdometer?.let { saved.copy(odometerKm = it) } ?: saved
        }
        if (!fullScreen) {
            // The vehicle on the left; on the right, the tools for the gauges just below it.
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    VehicleRow(
                        vehicleSummary,
                        vehicleVin,
                        vehicleFriendlyName,
                        viewModel::setVehicleFriendlyName,
                        vehicleExtras,
                        unconfirmed = vehicleUnconfirmed,
                    )
                }
                LayoutSwitchButton(viewModel)
                IconButton(onClick = { showGraphs = !showGraphs }) {
                    Icon(
                        if (showGraphs) Icons.Outlined.Speed else Icons.AutoMirrored.Outlined.ShowChart,
                        contentDescription = if (showGraphs) "Show gauges" else "Show graphs",
                    )
                }
                IconButton(onClick = { onFullScreenChange(true) }) {
                    Icon(Icons.Outlined.Fullscreen, contentDescription = "Full screen gauges")
                }
            }
            // A line between the header (connection, vehicle) and the gauges and their chips below.
            androidx.compose.material3.HorizontalDivider(
                Modifier.padding(top = 4.dp, bottom = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        // Only gauges in a row are on the dashboard; parked ones aren't shown.
        val enabledFields = autoLayout.shownFields(fields)
        if (showGraphs) {
            val history by viewModel.history.collectAsState()
            LazyColumn(Modifier.fillMaxSize()) {
                columnItems(enabledFields.filterNot { it.isAppItem }, key = { it.id }) { field ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { onOpenGraph(field.id) }) {
                        val unit = displayUnit(field.unit)
                        val current = values[field.id]
                        val shown = field.derivedMetric == null || field.id in values
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (unit.isBlank()) field.label else "${field.label} ($unit)",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            // The latest reading, coloured by the field's limits like the dials.
                            Text(
                                chipValue(field.unit, current, field.decimals, shown, text = { valueText(field, it) }),
                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                color = when (limitLevelOf(field, current, shown)) {
                                    LimitLevel.CRITICAL -> Color(0xFFE53935)
                                    LimitLevel.WARNING -> Color(0xFFFFB300)
                                    LimitLevel.COLD -> Color(0xFF42A5F5)
                                    null -> Color.Unspecified
                                },
                            )
                        }
                        HistoryChart(
                            values = history[field.id].orEmpty(),
                            min = field.gaugeMin,
                            max = field.gaugeMax,
                            decimals = field.decimals,
                            warningThreshold = field.warningThreshold,
                            criticalThreshold = field.criticalThreshold,
                            modifier = Modifier.fillMaxWidth().height(80.dp).padding(top = 4.dp),
                        )
                    }
                }
            }
            return@Column
        }
        // Fields in an Android Auto Text row show as a line of chips, in that row's place among the gauge rows.
        fun isTextField(field: com.suzukiscope.core.field.FieldDefinition) = !field.isGForceMeter &&
            field.autoRow?.let { autoLayout.rows.getOrNull(it)?.size } == com.suzukiscope.core.layout.TileSize.TEXT
        val gaugeFields = enabledFields.filterNot(::isTextField)
        val sections = dashboardSections(autoLayout.rows.size, enabledFields, ::isTextField)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // Spread gauges evenly over the rows they need (6 across a 5-wide screen -> 3 + 3, not 5 + 1).
            val maxColumns = (maxWidth / 160.dp).toInt().coerceAtLeast(1)
            val rows = (gaugeFields.size + maxColumns - 1) / maxColumns
            val columns = if (rows == 0) 1 else (gaugeFields.size + rows - 1) / rows
            val heldWidths = androidx.compose.runtime.remember { HeldChipWidths() }
            LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize()) {
                sections.forEachIndexed { index, section ->
                // A text row's chips span the full width and scroll with the gauges.
                if (section.isText) {
                    item(key = "textChips$index", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        // Redraws the chips when the minute changes, even with nothing being read.
                        if (section.fields.any { it.isClock }) clockParts()
                        TextChipRow(
                            widest = section.fields.filterNot { it.isClock }.associate {
                                it.id to heldWidths.hold(it, chipText(it, values[it.id], available = it.derivedMetric == null || it.id in values))
                            },
                            alignRight = section.fields.filter { it.isClock && it.spaceBefore > 0 }.map { it.id }.toSet(),
                            chips = section.fields.map { field ->
                                val shown = field.derivedMetric == null || field.id in values
                                Triple(field.id, chipText(field, values[field.id], available = shown), limitLevelOf(field, values[field.id], shown))
                            },
                            onClick = onOpenGraph,
                        )
                    }
                    return@forEachIndexed
                }
                items(section.fields, key = { it.id }) { field ->
                    if (field.isClock) {
                        ClockGauge()
                        return@items
                    }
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
                    if (field.id == com.suzukiscope.core.session.PowerTorqueGauge.ID) {
                        val torqueId = com.suzukiscope.core.session.PowerTorqueGauge.TORQUE_ID
                        val best = vehicleVin?.let { pullLog.bestFor(it) }
                        PowerTorqueGauge(
                            powerKw = values[field.id],
                            torqueNm = values[torqueId],
                            powerMax = field.gaugeMax,
                            torqueMax = viewModel.registry.get(torqueId)?.gaugeMax ?: 350.0,
                            powerPeak = peaks[field.id],
                            torquePeak = peaks[torqueId],
                            bestPowerKw = best?.peakPowerKw,
                            bestTorqueNm = best?.peakTorqueNm,
                            stale = field.id in staleFields,
                            // Opens the recorded runs (Diagnostics, Drives) rather than a history graph.
                            modifier = Modifier.clickable { onOpenGraph(field.id) },
                        )
                        return@items
                    }
                    Gauge(
                        label = if (field.hideTitle) "" else viewModel.gaugeLabel(field, heldAge),
                        unit = field.unit,
                        value = values[field.id] ?: field.restValue,
                        min = field.gaugeMin,
                        max = field.gaugeMax,
                        startAngleDeg = field.gaugeStartAngleDeg,
                        peak = peaks[field.id],
                        warningThreshold = field.warningThreshold,
                        criticalThreshold = field.criticalThreshold,
                        coldThreshold = field.coldThreshold.takeIf { field.id in values },
                        decimals = field.decimals,
                        stale = field.id in staleFields,
                        // A dash until it has been read, rather than the dial's resting value.
                        available = field.id in values,
                        majorTickInterval = field.gaugeMajorTickInterval,
                        minorTickInterval = field.gaugeMinorTickInterval,
                        vacuumMajorTickInterval = field.gaugeVacuumMajorTickInterval,
                        labelDivisor = field.gaugeLabelDivisor,
                        shortPeak = { viewModel.markers.shortPeak(field.id) },
                        limitHit = { viewModel.markers.limitHit(field.id) },
                        valueText = { valueText(field, it) },
                        modifier = Modifier.clickable { onOpenGraph(field.id) },
                    )
                }
                }
            }
        }
    }

}

/** A run of the dashboard in row order: one text row's chips, or the gauges of consecutive gauge rows. */
internal data class DashboardSection(val isText: Boolean, val fields: List<com.suzukiscope.core.field.FieldDefinition>)

/**
 * Splits the shown fields into [DashboardSection]s following the layout's row order, so a text row sits where it is
 * in the layout (e.g. between two gauge rows) rather than always on top. Gauge rows next to each other stay one
 * section, so the phone can still spread their gauges evenly; chips keep their slot order.
 */
internal fun dashboardSections(
    rowCount: Int,
    fields: List<com.suzukiscope.core.field.FieldDefinition>,
    isText: (com.suzukiscope.core.field.FieldDefinition) -> Boolean,
): List<DashboardSection> {
    val sections = ArrayList<DashboardSection>()
    val placed = HashSet<String>()
    for (row in 0 until rowCount) {
        val members = fields.filter { it.autoRow == row }
        placed += members.map { it.id }
        val text = members.filter(isText).sortedBy { it.autoSlot ?: Int.MAX_VALUE }
        val gauges = members.filterNot(isText)
        if (text.isNotEmpty()) sections += DashboardSection(true, text)
        if (gauges.isEmpty()) continue
        val last = sections.lastOrNull()
        if (last != null && !last.isText) sections[sections.size - 1] = last.copy(fields = last.fields + gauges)
        else sections += DashboardSection(false, gauges)
    }
    val rest = fields.filter { it.id !in placed }
    if (rest.isNotEmpty()) {
        val last = sections.lastOrNull()
        if (last != null && !last.isText) sections[sections.size - 1] = last.copy(fields = last.fields + rest)
        else sections += DashboardSection(false, rest)
    }
    return sections
}

/** The car and values the engine ECU stores (from the last snapshot); says when no vehicle has been read. */
@Composable
private fun VehicleRow(
    summary: com.suzukiscope.core.ecu.EcuTables.VehicleSummary,
    vin: String?,
    friendlyName: String?,
    onFriendlyNameChange: (String) -> Unit,
    extras: VehicleExtras,
    /** Connected, but the VIN isn't read yet: this is the last car, which may not be the one connected. */
    unconfirmed: Boolean,
) {
    // Kept on screen with nothing read, so it says so rather than vanishing.
    val nothingLoaded = vin == null && summary.odometerKm == null && summary.engineStarts == null && summary.learnedTrims.isEmpty() && summary.latestFault == null
    var detailsOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var nameDialogOpen by androidx.compose.runtime.saveable.rememberSaveable(vin) { androidx.compose.runtime.mutableStateOf(false) }
    var editingName by androidx.compose.runtime.remember(vin, friendlyName) { androidx.compose.runtime.mutableStateOf(friendlyName.orEmpty()) }
    val name = friendlyName?.takeIf { it.isNotBlank() }
    // A pill like the connection chip above it: car icon, the car, and a chevron for the details pop-up.
    val accent = if (nothingLoaded || unconfirmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .background(accent.copy(alpha = 0.15f), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable(enabled = !nothingLoaded) { detailsOpen = true }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(androidx.compose.material.icons.Icons.Outlined.DirectionsCar, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Text(
            if (nothingLoaded) "No vehicle loaded" else listOfNotNull(
                name ?: "Vehicle",
                "not confirmed".takeIf { unconfirmed },
                summary.odometerKm?.let { "%,d km".format(it) },
                extras.headline,
            ).joinToString(" \u00B7 "),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        // No chevron with nothing to open.
        if (!nothingLoaded) Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Vehicle details",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
    // The details open in a pop-up rather than pushing the gauges down; every line is a label and value alike.
    if (detailsOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { detailsOpen = false },
            title = { Text(name ?: "Vehicle") },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    if (unconfirmed) Text(
                        "This is the last car the app knew. The connected car hasn't given its VIN yet; the app keeps " +
                            "asking, and saves nothing to this car until it answers.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    vehicleDetailRows(summary, vin, extras).forEach { (label, value) -> DetailRow(label, value, labelShare = 0.5f) }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { detailsOpen = false }) { Text("Close") } },
            // No renaming the last car when another may be connected.
            dismissButton = if (vin == null || unconfirmed) null else {
                {
                    androidx.compose.material3.TextButton(onClick = { detailsOpen = false; nameDialogOpen = true }) {
                        Text(if (name == null) "Set name" else "Rename")
                    }
                }
            },
        )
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

/** The Vehicle pop-up's lines: what the car is, then the saved values. */
internal fun vehicleDetailRows(
    summary: com.suzukiscope.core.ecu.EcuTables.VehicleSummary,
    vin: String?,
    extras: VehicleExtras,
): List<Pair<String, String>> = listOfNotNull(
    "VIN" to (vin ?: "Unavailable"),
    summary.odometerKm?.let { "Odometer" to "%,d km".format(it) },
) + extras.rows

/** A narrow info row's field shown as plain label+value text instead of a gauge dial — the phone's
 * equivalent of [com.suzukiscope.android.auto.GaugeIcon.textTile] on Android Auto, since the phone
 * can lay out real text and doesn't need a rendered bitmap tile to do it. */
/** One line of compact chips ("Gear: 5"); scrolls sideways if it runs past the screen width. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun TextChipRow(chips: List<Triple<String, String, LimitLevel?>>, alignRight: Set<String>, widest: Map<String, String>, onClick: (String) -> Unit) {
    // Wraps onto further lines rather than scrolling chips off the screen.
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chips.forEach { (id, text, level) ->
            // Takes up the rest of the line, so this chip and any after it sit at the right edge.
            if (id in alignRight) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable { onClick(id) },
            ) {
                Box(Modifier.padding(horizontal = 9.dp, vertical = 4.dp)) {
                    // Unseen, and only there to hold the chip at the width of its longest reading.
                    widest[id]?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1, color = Color.Transparent, modifier = Modifier.clearAndSetSemantics {})
                    }
                    Text(
                        text,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        // Amber and red from the field's own warning and critical limits, as on the dials.
                        color = when (level) {
                            LimitLevel.CRITICAL -> Color(0xFFE53935)
                            LimitLevel.WARNING -> Color(0xFFFFB300)
                            LimitLevel.COLD -> Color(0xFF42A5F5)
                            null -> Color.Unspecified
                        },
                    )
                }
            }
        }
    }
}

/** A field's recent readings with a labelled scale (max, middle, min), faint gridlines and its warning/critical lines. */
@Composable
private fun HistoryChart(
    values: List<Double>,
    min: Double,
    max: Double,
    decimals: Int?,
    warningThreshold: Double?,
    criticalThreshold: Double?,
    modifier: Modifier = Modifier,
) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum", color = Color(0xFFBDBDBD))
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    // Whole numbers drop their decimals on the scale (0, 50, 100), fractions keep theirs.
    fun scaleText(v: Double) = if (kotlin.math.abs(v - Math.rint(v)) < 1e-6) Math.rint(v).toLong().toString() else formatValue(v, decimals ?: 1)
    val marks = listOf(max, (min + max) / 2, min)
    Canvas(modifier) {
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val layouts = marks.map { measurer.measure(scaleText(it), labelStyle) }
        val gutter = layouts.maxOf { it.size.width } + 6.dp.toPx()
        val top = layouts.first().size.height / 2f
        val bottom = size.height - layouts.last().size.height / 2f
        fun yFor(v: Double) = bottom - (((v - min) / range).coerceIn(0.0, 1.0) * (bottom - top)).toFloat()
        marks.forEachIndexed { i, v ->
            val y = yFor(v)
            drawLine(gridColor, androidx.compose.ui.geometry.Offset(gutter, y), androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1f)
            val layout = layouts[i]
            drawText(layout, topLeft = androidx.compose.ui.geometry.Offset(gutter - 6.dp.toPx() - layout.size.width, y - layout.size.height / 2f))
        }
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
        warningThreshold?.takeIf { it in min..max }?.let {
            drawLine(Color(0xFFFFB300).copy(alpha = 0.7f), androidx.compose.ui.geometry.Offset(gutter, yFor(it)), androidx.compose.ui.geometry.Offset(size.width, yFor(it)), strokeWidth = 2f, pathEffect = dash)
        }
        criticalThreshold?.takeIf { it in min..max }?.let {
            drawLine(Color(0xFFE53935).copy(alpha = 0.7f), androidx.compose.ui.geometry.Offset(gutter, yFor(it)), androidx.compose.ui.geometry.Offset(size.width, yFor(it)), strokeWidth = 2f, pathEffect = dash)
        }
        if (values.size < 2) return@Canvas
        val stepX = (size.width - gutter) / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = gutter + i * stepX
            val y = yFor(v)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = Color(0xFF4FC3F7), style = Stroke(width = 4f))
    }
}
