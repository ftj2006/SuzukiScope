package com.suzukiscope.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Clear
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.elm327.busProtocol
import com.suzukiscope.core.layout.AutoLayoutConfig
import com.suzukiscope.core.layout.AutoRow
import com.suzukiscope.core.layout.Placement
import com.suzukiscope.core.layout.TileSize
import com.suzukiscope.core.layout.middleOutOrder
import com.suzukiscope.core.layout.slotsForRow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem

/**
 * Lets the user choose which configured fields appear on the dashboard, reorder them, and
 * set per-field caution/warning thresholds (used by the Gauge to change colour/show tick marks).
 * Field definitions themselves (request/decode formulas) come from [DashboardViewModel.registry]
 * — either the small verified default set, or the full extracted catalog after
 * [DashboardViewModel.loadFullCatalog].
 */
@Composable
fun ConfigScreen(
    viewModel: DashboardViewModel,
    modifier: Modifier = Modifier,
    onShareLogs: (() -> Unit)? = null,
    onCheckForUpdates: (() -> Unit)? = null,
    onShowChangelog: (() -> Unit)? = null,
) {
    val fields by viewModel.fields.collectAsState()
    var filter by remember { mutableStateOf("") }
    var editingField by remember { mutableStateOf<FieldDefinition?>(null) }
    var moduleInfo by remember { mutableStateOf<String?>(null) }
    val tags = remember(fields) { tableTags(fields) }
    // How many enabled fields use each table, so a field on an already-used table is shown as free to add.
    val tagUse = remember(fields, tags) { fields.filter { it.enabled }.mapNotNull { tags[it.id]?.tag }.groupingBy { it }.eachCount() }
    var debugLogOpen by remember { mutableStateOf(false) }
    var showNoDataFields by remember { mutableStateOf(false) }
    val vehicleProtocol by viewModel.vehicleProtocol.collectAsState()
    val autoLayout by viewModel.autoLayout.collectAsState()
    var settingsExpanded by remember { mutableStateOf(false) }
    var diagnosticsExpanded by remember { mutableStateOf(false) }
    val busFields = fields.filter { it.busProtocol == vehicleProtocol }
    val filtered = (if (filter.isBlank()) busFields else busFields.filter {
        it.label.contains(filter, ignoreCase = true) || it.searchTerms.any { term -> term.contains(filter, ignoreCase = true) }
    })
        // Selected fields always stay listed, even if a field test once marked them "no data".
        .filter { it.enabled || showNoDataFields || !it.verifiedNoData }
    val visible = filtered.sortedByDescending { it.enabled }
    val debugLogsEnabled by viewModel.debugLogsEnabled.collectAsState()
    val testDataEnabled by viewModel.testDataEnabled.collectAsState()
    val rawRepliesEnabled by viewModel.rawRepliesEnabled.collectAsState()
    val fieldProbeStatus by viewModel.fieldProbeStatus.collectAsState()
    var noDataScanStarted by remember { mutableStateOf(false) }
    val powerReferenceStatus by viewModel.powerReferenceStatus.collectAsState()
    val usingBoosterReference by viewModel.usingBoosterReference.collectAsState()
    val noDataCount = busFields.count { it.verifiedNoData && !it.enabled }

    editingField?.let { field ->
        FieldSettingsDialog(
            field = field,
            onDismiss = { editingField = null },
            onResetLearned = { viewModel.resetLearnedRange(field.id); editingField = null },
            onSave = { shortName, min, max, warning, critical, flashMiOnCritical, updateEveryMs ->
                viewModel.setShortName(field.id, shortName)
                viewModel.setUpdateEveryMs(field.id, updateEveryMs)
                min?.let { viewModel.setGaugeMin(field.id, it) }
                max?.let { viewModel.setGaugeMax(field.id, it) }
                viewModel.setThresholds(field.id, warning, critical)
                viewModel.setFlashMiOnCritical(field.id, flashMiOnCritical)
                editingField = null
            },
        )
    }
    moduleInfo?.let { name ->
        AlertDialog(
            onDismissRequest = { moduleInfo = null },
            title = { Text("Where this field is read from") },
            text = { Text(name) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { moduleInfo = null }) { Text("OK") }
            },
        )
    }

    val density = LocalDensity.current
    val rowHeightPx = with(density) { 48.dp.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var dragMessage by remember { mutableStateOf<String?>(null) }
    // Dashboard fields are grouped under their Android Auto row headers; row layout is hidden during search.
    val showRows = filter.isBlank()
    val entries: List<ListEntry> = if (showRows) {
        val shown = visible.filter { it.enabled }
        buildList {
            val overflow = ArrayList<Int>()
            autoLayout.rows.indices.forEach { row ->
                add(ListEntry.Header(row))
                val members = shown.indices.filter { autoLayout.rowOf(shown[it].autoRow) == row }.map { it to shown[it].autoSlot }
                val (slots, extra) = autoLayout.slotsForRow(row, members)
                slots.forEachIndexed { slot, gauge ->
                    add(if (gauge == null) ListEntry.EmptySlot(row, slot) else ListEntry.Field(shown[gauge], Placement(row, slot)))
                }
                overflow.addAll(extra)
            }
            add(ListEntry.Header(null))
            (shown.indices.filter { autoLayout.rowOf(shown[it].autoRow) == null } + overflow).sorted()
                .forEach { add(ListEntry.Field(shown[it], Placement(null, null))) }
            val hidden = visible.filter { !it.enabled }
            if (hidden.isNotEmpty()) add(ListEntry.Divider)
            hidden.forEach { add(ListEntry.Field(it, null)) }
        }
    } else {
        visible.map { ListEntry.Field(it, null) }
    }

    LazyColumn(modifier.fillMaxSize().padding(12.dp)) {
        item {
        SectionCard(
            icon = Icons.Outlined.Settings,
            title = "Settings",
            summary = "${autoLayout.rows.size} Android Auto rows \u00B7 ${if (showNoDataFields) "showing" else "hiding"} $noDataCount no-data field(s)",
            expanded = settingsExpanded,
            onToggle = { settingsExpanded = !settingsExpanded },
        ) {
            onCheckForUpdates?.let { checkForUpdates ->
                ActionRow("Check Google Play for an app update", "Check", onClick = checkForUpdates)
            }
            onShowChangelog?.let { showChangelog ->
                ActionRow("What changed in each version", "Changelog", onClick = showChangelog)
            }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Android Auto rows", style = androidx.compose.material3.MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(
                onClick = { viewModel.setAutoLayout(autoLayout.copy(rows = autoLayout.rows.dropLast(1))) },
                enabled = autoLayout.rows.isNotEmpty(),
            ) { Text("\u2212") }
            Text("${autoLayout.rows.size}")
            TextButton(
                onClick = { viewModel.setAutoLayout(autoLayout.copy(rows = autoLayout.rows + AutoRow(TileSize.LARGE, 5))) },
                enabled = autoLayout.rows.size < MAX_AUTO_ROWS,
            ) { Text("+") }
        }
        if ((autoLayout.rows + autoLayout.remaining).count { it.size == TileSize.EXTRA_LARGE } >= 2) {
            Text(
                "Two or more X-Large rows may need a swipe to see on smaller car screens.",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            )
        }
        ToggleRow("Show $noDataCount field(s) with no data", showNoDataFields, trailing = {
            // Re-checks every field on the connected car; hidden "no data" fields can't clear themselves
            // because they aren't polled. The first connection runs the same scan automatically.
            IconButton(onClick = {
                noDataScanStarted = true
                viewModel.launch { probeAllFieldsForData() }
            }) {
                androidx.compose.material3.Icon(Icons.Outlined.Refresh, contentDescription = "Re-check which fields return data")
            }
        }) { showNoDataFields = it }
        if (noDataScanStarted) {
            fieldProbeStatus?.let {
                Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
        }
        }
        item {
        SectionCard(
            icon = Icons.Outlined.BugReport,
            title = "Diagnostics",
            summary = "Logs ${if (debugLogsEnabled) "on" else "off"} \u00B7 Test data ${if (testDataEnabled) "on" else "off"} \u00B7 ECU tools",
            expanded = diagnosticsExpanded,
            onToggle = { diagnosticsExpanded = !diagnosticsExpanded },
        ) {
            SubHeading("Logging")
            ToggleRow("Save connection logs", debugLogsEnabled) { viewModel.setDebugLogsEnabled(it) }
            TextButton(onClick = { debugLogOpen = true }, enabled = debugLogsEnabled) { Text("View connection logs") }
            ToggleRow("Save raw replies with recordings", rawRepliesEnabled) { viewModel.setRawRepliesEnabled(it) }
            SubHeading("Testing")
            ToggleRow("Show test data option", testDataEnabled) { viewModel.setTestDataEnabled(it) }
            if (vehicleProtocol == Elm327Protocol.CAN_11BIT_500K) {
                SubHeading("Engine ECU (engine running; live data pauses while these run)")
                ActionRow("Save every ECU table to a dated file", "Save snapshot") {
                    viewModel.launch { saveEcuSnapshot() }
                }
                SubHeading("Power reference (learned per vehicle on this phone)")
                Text(powerReferenceStatus, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                usingBoosterReference?.let { usingBooster ->
                    ActionRow(if (usingBooster) "Use the phone's learned reference" else "Use the 21 Nov booster reference", "Switch") {
                        viewModel.setBoosterReference(!usingBooster)
                    }
                }
                ActionRow("Share every vehicle's learned reference (VIN serials left out)", "Export") {
                    viewModel.exportPowerReferences()
                }
                ActionRow("Clear learned values; fixed historical baseline remains", "Reset") {
                    viewModel.resetPowerReference()
                }
            }
            fieldProbeStatus?.let {
                Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
        }
        item {
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            label = { Text("Search fields (${visible.size} listed, ${busFields.count { it.enabled }} selected)") },
            trailingIcon = if (filter.isEmpty()) null else {
                {
                    IconButton(onClick = { filter = "" }) {
                        androidx.compose.material3.Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        }
        item {
            Text(
                "The tag on each field (ENG1, BCM1...) is the read it comes from. Same tag = same read; more different tags = slower updates.",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        dragMessage?.let { message ->
            item {
                Text(message, color = androidx.compose.material3.MaterialTheme.colorScheme.error, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
        items(entries, key = { it.key }) { entry ->
                when (entry) {
                    is ListEntry.Header -> {
                        val placed = entries.filterIsInstance<ListEntry.Field>().filter { it.placement != null && it.placement.row == entry.row }
                        AutoRowHeader(
                            title = entry.row?.let { "Row ${it + 1}" } ?: "Remaining rows",
                            row = entry.row?.let { autoLayout.rows[it] } ?: autoLayout.remaining,
                            count = placed.size.takeIf { entry.row != null },
                            // Only empty slots at the right-hand end can be removed.
                            minWidth = maxOf(1, (placed.maxOfOrNull { it.placement?.slot ?: 0 } ?: -1) + 1),
                            onChange = { changed ->
                                viewModel.setAutoLayout(
                                    entry.row?.let { autoLayout.copy(rows = autoLayout.rows.toMutableList().also { list -> list[it] = changed }) }
                                        ?: autoLayout.copy(remaining = changed),
                                )
                            },
                        )
                    }
                    is ListEntry.EmptySlot -> Text(
                        "Empty slot ${entry.slot + 1} \u2014 drag a gauge here",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.height(48.dp).padding(start = 104.dp, top = 14.dp),
                    )
                    ListEntry.Divider -> Text(
                        "Not on the dashboard",
                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                        modifier = Modifier.height(48.dp).padding(top = 16.dp),
                    )
                    is ListEntry.Field -> {
                val field = entry.field
                val isDragging = field.id == draggingId
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(48.dp)
                        .padding(vertical = 2.dp)
                        .graphicsLayer { translationY = if (isDragging) dragOffsetY else 0f }
                        .zIndex(if (isDragging) 1f else 0f),
                ) {
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(end = 4.dp)) {
                            IconButton(
                                onClick = { viewModel.setFieldEnabled(field.id, !field.enabled) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (field.enabled) Icons.Filled.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = if (field.enabled) "Hide ${field.label} from dashboard" else "Show ${field.label} on dashboard",
                                    tint = if (field.enabled) androidx.compose.material3.MaterialTheme.colorScheme.primary
                                    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { viewModel.setRecordEnabled(field.id, !field.recordEnabled) },
                                modifier = Modifier.size(32.dp),
                                enabled = !field.isGForceMeter,
                            ) {
                                Icon(
                                    imageVector = if (field.recordEnabled) Icons.Filled.FiberManualRecord else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = if (field.isGForceMeter) "G-meter components are logged separately"
                                    else if (field.recordEnabled) "Recording ${field.label}: tap to stop" else "Not recording ${field.label}: tap to record",
                                    tint = if (field.recordEnabled) androidx.compose.ui.graphics.Color(0xFFE53935)
                                    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Text(
                        "\u2261", // drag handle — press and drag up/down to reorder
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .width(28.dp)
                            .pointerInput(field.id, entries, autoLayout) {
                                detectDragGestures(
                                    onDragStart = { draggingId = field.id; dragOffsetY = 0f; dragMessage = null },
                                    onDragEnd = {
                                        val shift = (dragOffsetY / rowHeightPx).let { if (it >= 0) kotlin.math.floor(it) else kotlin.math.ceil(it) }.toInt()
                                        if (shift != 0) {
                                            if (showRows && field.enabled) {
                                                dragMessage = dropIntoRow(entries, field, shift, autoLayout, viewModel)
                                            } else {
                                                viewModel.moveField(field.id, shift)
                                            }
                                        }
                                        draggingId = null
                                        dragOffsetY = 0f
                                    },
                                    onDragCancel = { draggingId = null; dragOffsetY = 0f },
                                ) { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                }
                            },
                    )
                    Column(Modifier.weight(1f).padding(start = 4.dp, end = 4.dp)) {
                        Text(
                            field.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                        )
                    }
                    Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                        if (field.unit.isNotBlank()) {
                            Text(
                                displayUnit(field.unit),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (field.decode.bit != null && field.decode.bitCount == 1) {
                            Icon(
                                imageVector = Icons.Outlined.ToggleOn,
                                contentDescription = "On/off status",
                                tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    // Table tag: a small outlined pill (not an icon). Same tag = same read; amber = an extra read per cycle.
                    val table = tags[field.id]
                    // Free to add when it's the main engine table or another enabled field already reads the same table.
                    val sharedByOthers = table != null && (tagUse[table.tag] ?: 0) - (if (field.enabled) 1 else 0) > 0
                    val extraRead = table != null && !table.isMainTable && !sharedByOthers
                    val tagColor = if (extraRead) androidx.compose.ui.graphics.Color(0xFFFFB300)
                    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .widthIn(min = 40.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .border(1.dp, if (extraRead) tagColor else androidx.compose.material3.MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.RoundedCornerShape(50))
                            .clickable(onClickLabel = "Where ${field.label} is read from") {
                                moduleInfo = (table?.description ?: fieldModuleName(field)) +
                                    (if (table != null && !table.isMainTable) {
                                        if (sharedByOthers) "\n\nAnother enabled field already uses this read, so this field adds nothing to the cycle."
                                        else "\n\nNo other enabled field uses this read, so this field adds one read to every cycle."
                                    } else "") +
                                    "\n\nModule: " + fieldModuleName(field)
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            table?.tag ?: fieldModuleTag(field),
                            maxLines = 1,
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            color = tagColor,
                        )
                    }
                    IconButton(onClick = { editingField = field }, modifier = Modifier.width(36.dp)) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = "Field settings",
                            tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                    }
                }
            }
        }

    if (debugLogOpen) {
        AlertDialog(
            onDismissRequest = { debugLogOpen = false },
            title = { Text("Connection logs") },
            text = {
                Text(
                    viewModel.connectionLogsForExport().joinToString("\n\n") { log ->
                        "Connection ${log.id}\n${log.contents}"
                    }.ifEmpty { "No connection logs recorded." },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { debugLogOpen = false }) { Text("Close") }
            },
            dismissButton = onShareLogs?.let { share ->
                { TextButton(onClick = share) { Text("Share") } }
            },
        )
    }
}

private const val MAX_AUTO_ROWS = 4

private sealed class ListEntry(val key: String) {
    /** Android Auto row header; [row] null = the remaining rows. */
    class Header(val row: Int?) : ListEntry("row:$row")
    class EmptySlot(val row: Int, val slot: Int) : ListEntry("slot:$row:$slot")
    object Divider : ListEntry("divider")
    /** [placement] is null for fields not on the dashboard, or when rows aren't shown. */
    class Field(val field: FieldDefinition, val placement: Placement?) : ListEntry(field.id)
}

/**
 * Drops a dashboard field [shift] places away in the grouped list: onto an empty slot it takes that
 * slot, onto a gauge in a configured row the two swap places, onto a row header it takes that
 * row's first free slot, and in the remaining rows it just moves. Returns an explanation if the
 * drop isn't possible.
 */
private fun dropIntoRow(
    entries: List<ListEntry>,
    field: FieldDefinition,
    shift: Int,
    layout: AutoLayoutConfig,
    viewModel: DashboardViewModel,
): String? {
    val from = entries.indexOfFirst { it is ListEntry.Field && it.field.id == field.id }
    if (from < 0) return null
    val boundary = entries.indexOfFirst { it is ListEntry.Divider }.let { if (it < 0) entries.size else it }
    val targetIndex = (from + shift).coerceIn(0, boundary - 1)
    val dashboard = entries.take(boundary).filterIsInstance<ListEntry.Field>()
    val placements = dashboard.associate { it.field.id to (it.placement ?: Placement(null, null)) }.toMutableMap()
    val own = placements.getValue(field.id)
    when (val target = entries[targetIndex]) {
        is ListEntry.EmptySlot -> placements[field.id] = Placement(target.row, target.slot)
        is ListEntry.Field -> {
            val theirs = placements.getValue(target.field.id)
            if (theirs.row != null) {
                placements[field.id] = theirs
                placements[target.field.id] = own
            } else {
                placements[field.id] = Placement(null, null)
            }
        }
        is ListEntry.Header -> {
            val row = target.row
            if (row == null) {
                placements[field.id] = Placement(null, null)
            } else if (own.row != row) {
                val taken = placements.filterKeys { it != field.id }.values.filter { it.row == row }.mapNotNull { it.slot }.toSet()
                val width = layout.rows[row].width
                val free = middleOutOrder(width).firstOrNull { it !in taken }
                if (free != null) {
                    placements[field.id] = Placement(row, free)
                } else {
                    // Rows aren't limited: a full row widens by one to take the gauge.
                    viewModel.setAutoLayout(layout.copy(rows = layout.rows.mapIndexed { i, r -> if (i == row) r.copy(width = width + 1) else r }))
                    placements[field.id] = Placement(row, width)
                }
            }
        }
        ListEntry.Divider -> Unit
    }
    // Order matters for the remaining rows (and the phone dashboard): put the field where it was dropped.
    val order = dashboard.map { it.field.id }.filter { it != field.id }.toMutableList()
    val insertAt = entries.take(targetIndex + if (shift > 0) 1 else 0).count { it is ListEntry.Field && it.field.id != field.id && it.field.id in placements }
    order.add(insertAt.coerceIn(0, order.size), field.id)
    viewModel.arrangeDashboard(order, placements)
    return null
}

/** Header for one Android Auto row: tile size and how many gauges fit across it. */
@Composable
private fun AutoRowHeader(title: String, row: AutoRow, count: Int?, minWidth: Int, onChange: (AutoRow) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp),
    ) {
        Text(title, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            val next = when (row.size) {
                TileSize.EXTRA_LARGE -> TileSize.LARGE
                TileSize.LARGE -> TileSize.TEXT
                TileSize.TEXT -> TileSize.EXTRA_LARGE
            }
            onChange(row.copy(size = next))
        }) {
            Text(
                when (row.size) {
                    TileSize.EXTRA_LARGE -> "X-Large \u21C4"
                    TileSize.LARGE -> "Large \u21C4"
                    TileSize.TEXT -> "Text \u21C4"
                },
            )
        }
        Text("Width", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
        TextButton(
            onClick = { onChange(row.copy(width = row.width - 1)) },
            enabled = row.width > minWidth,
        ) { Text("\u2212") }
        Text(count?.let { "$it/${row.width}" } ?: "${row.width}")
        TextButton(
            // No upper limit: gauge rows wrap on the car screen; text rows stay on one line.
            onClick = { onChange(row.copy(width = row.width + 1)) },
        ) { Text("+") }
    }
}

@Composable
internal fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            androidx.compose.material3.Icon(icon, contentDescription = null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                Text(summary, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
            Text(if (expanded) "\u25BE" else "\u25B8", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        }
        if (expanded) {
            androidx.compose.material3.HorizontalDivider()
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) { content() }
        }
    }
}

@Composable
internal fun SubHeading(text: String) {
    Text(
        text,
        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
        color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
    )
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, trailing: (@Composable () -> Unit)? = null, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp),
    ) {
        Text(label, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun ActionRow(description: String, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(description, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        androidx.compose.material3.OutlinedButton(onClick = onClick, enabled = enabled) { Text(action) }
    }
}

/**
 * Per-field settings, opened from the field list: a short name for tight spots (text chips and
 * Android Auto gauges), the gauge scale (hidden for percentages, which are always 0..100) and the
 * warning (mild) / critical (severe) limits.
 */
@Composable
private fun FieldSettingsDialog(
    field: FieldDefinition,
    onDismiss: () -> Unit,
    onResetLearned: () -> Unit,
    onSave: (shortName: String?, min: Double?, max: Double?, warning: Double?, critical: Double?, flashMiOnCritical: Boolean, updateEveryMs: Long) -> Unit,
) {
    var shortNameText by remember(field.id) { mutableStateOf(field.shortName.orEmpty()) }
    var minText by remember(field.id) { mutableStateOf(field.gaugeMin.toString()) }
    var maxText by remember(field.id) { mutableStateOf(field.gaugeMax.toString()) }
    var warningText by remember(field.id) { mutableStateOf(field.warningThreshold?.toString() ?: "") }
    var criticalText by remember(field.id) { mutableStateOf(field.criticalThreshold?.toString() ?: "") }
    var flashMiOnCritical by remember(field.id) { mutableStateOf(field.flashMiOnCritical) }
    var updateEveryMs by remember(field.id) { mutableStateOf(field.updateEveryMs) }
    val unit = displayUnit(field.unit)
    val isPercentage = unit == "%"
    val typography = androidx.compose.material3.MaterialTheme.typography

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Field settings", style = typography.titleLarge)
                        Text(field.label, style = typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = {
                        onSave(
                            shortNameText.trim().ifBlank { null },
                            if (isPercentage) null else minText.toDoubleOrNull(),
                            if (isPercentage) null else maxText.toDoubleOrNull(),
                            warningText.toDoubleOrNull(),
                            criticalText.toDoubleOrNull(),
                            flashMiOnCritical && criticalText.toDoubleOrNull() != null,
                            updateEveryMs,
                        )
                    }) { Text("Save") }
                }
                androidx.compose.material3.HorizontalDivider()
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SubHeading("Name")
                    OutlinedTextField(
                        value = shortNameText,
                        onValueChange = { shortNameText = it.take(16) },
                        label = { Text("Short name") },
                        placeholder = { Text("Default: ${chipLabel(field.label)}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Replaces the full name on gauges, text chips and Android Auto. Leave blank for \"${chipLabel(field.label)}\".",
                        style = typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )

                    if (!isPercentage) {
                        SubHeading("Gauge scale")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = minText,
                                onValueChange = { minText = it },
                                label = { Text("Minimum \u2014 $unit") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = maxText,
                                onValueChange = { maxText = it },
                                label = { Text("Maximum \u2014 $unit") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val learned = if (field.learnedMin != null && field.learnedMax != null) {
                        "Learned from your drives: ${"%.1f".format(field.learnedMin)} \u2013 ${"%.1f".format(field.learnedMax)} $unit"
                    } else {
                        "No range learned yet \u2014 the scale adjusts as you drive."
                    }
                    Text(learned, style = typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    if (field.learnedMin != null) {
                        TextButton(onClick = onResetLearned) { Text("Reset learned range") }
                    }

                    SubHeading("Limits")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = warningText,
                            onValueChange = { warningText = it },
                            label = { Text("Warning \u2014 $unit") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = criticalText,
                            onValueChange = { criticalText = it },
                            label = { Text("Critical \u2014 $unit") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Checkbox(
                            checked = flashMiOnCritical,
                            onCheckedChange = { flashMiOnCritical = it },
                            enabled = criticalText.toDoubleOrNull() != null,
                        )
                        Text("Flash check-engine lamp when critical (CAN engine ECU only)", style = typography.bodySmall)
                    }

                    SubHeading("Update rate")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0L to "Every cycle", 2_000L to "2 s", 10_000L to "10 s", 60_000L to "60 s").forEach { (ms, label) ->
                            androidx.compose.material3.FilterChip(
                                selected = updateEveryMs == ms,
                                onClick = { updateEveryMs = ms },
                                label = { Text(label) },
                            )
                        }
                    }
                    Text(
                        "Slower rates keep the fast gauges quick when this field is read from a table of its own (a tag other than ENG1). " +
                            "Fields that share the main ENG1 read cost nothing either way.",
                        style = typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
