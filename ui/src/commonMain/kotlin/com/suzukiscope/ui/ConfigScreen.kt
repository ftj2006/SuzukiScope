package com.suzukiscope.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.suzukiscope.core.layout.shownFields
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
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
    appVersion: String? = null,
) {
    val fields by viewModel.fields.collectAsState()
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var editingField by remember { mutableStateOf<FieldDefinition?>(null) }
    var moduleInfo by remember { mutableStateOf<String?>(null) }
    var listHelpOpen by remember { mutableStateOf(false) }
    val tags = remember(fields) { tableTags(fields) }
    val autoLayout by viewModel.autoLayout.collectAsState()
    // The gauges in a row: the only ones shown and polled (parked ones aren't).
    val shownIds = remember(fields, autoLayout) { autoLayout.shownFields(fields).mapTo(HashSet()) { it.id } }
    // How many dashboard fields use each table, so a field on an already-read table is shown as free to add.
    val tagUse = remember(fields, tags, shownIds) { fields.filter { it.id in shownIds }.mapNotNull { tags[it.id]?.tag }.groupingBy { it }.eachCount() }
    var debugLogOpen by remember { mutableStateOf(false) }
    var showNoDataFields by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val vehicleProtocol by viewModel.vehicleProtocol.collectAsState()
    var settingsExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val busFields = fields.filter { it.busProtocol == vehicleProtocol }
    val filtered = (if (filter.isBlank()) busFields else busFields.filter {
        val query = filter.trim()
        // Also matches the read tag ("ENG2", or "ENG" for all engine reads), the module name and the short name.
        it.label.contains(query, ignoreCase = true) || it.searchTerms.any { term -> term.contains(query, ignoreCase = true) } ||
            (tags[it.id]?.tag ?: fieldModuleTag(it)).startsWith(query, ignoreCase = true) ||
            fieldModuleName(it).contains(query, ignoreCase = true) ||
            it.shortName?.contains(query, ignoreCase = true) == true
    })
        // Picked fields (in a row or parked) always stay listed, even if a field test once marked them "no data".
        .filter { it.enabled || showNoDataFields || !it.verifiedNoData }
    val visible = filtered.sortedByDescending { it.enabled }
    val debugLogsEnabled by viewModel.debugLogsEnabled.collectAsState()
    val testDataEnabled by viewModel.testDataEnabled.collectAsState()
    val fuelTrackingEnabled by viewModel.fuelTrackingEnabled.collectAsState()
    val rawRepliesEnabled by viewModel.rawRepliesEnabled.collectAsState()
    val fieldProbeStatus by viewModel.fieldProbeStatus.collectAsState()
    var noDataScanStarted by remember { mutableStateOf(false) }
    val noDataCount = busFields.count { it.verifiedNoData && !it.enabled }

    if (editingField?.isClock == true) ClockDialog(viewModel) { editingField = null }
    editingField?.takeIf { !it.isClock }?.let { field ->
        FieldSettingsDialog(
            field = field,
            onDismiss = { editingField = null },
            onResetLearned = { viewModel.resetLearnedRange(field.id); editingField = null },
            onSave = { shortName, hideTitle, min, max, cold, warning, critical, flashMiOnCritical, chime, speak, coldEngineLimit, updateEveryMs, priority ->
                viewModel.setShortName(field.id, shortName)
                viewModel.setHideTitle(field.id, hideTitle)
                viewModel.setUpdateEveryMs(field.id, updateEveryMs)
                viewModel.setPriority(field.id, priority)
                min?.let { viewModel.setGaugeMin(field.id, it) }
                max?.let { viewModel.setGaugeMax(field.id, it) }
                viewModel.setColdThreshold(field.id, cold)
                viewModel.setThresholds(field.id, warning, critical)
                viewModel.setFlashMiOnCritical(field.id, flashMiOnCritical)
                viewModel.setAlertSounds(field.id, chime, speak)
                viewModel.setColdEngineLimit(field.id, coldEngineLimit)
                editingField = null
            },
        )
    }
    if (listHelpOpen) {
        InfoPopup(
            "How this list works",
            "Only gauges in a row are shown on the dashboard (phone and Android Auto) and read from the car.\n\n" +
                "+ parks a field: it waits in Parked gauges, not shown, ready to drag into a row. " +
                "\u00D7 steps it back: row \u2192 Parked \u2192 All fields.\n\n" +
                "Drag \u2261 (or long-press a field) to move it between rows, Parked and All fields; " +
                "drop it on another gauge to swap the two, or on Add row to start a new row with it.\n\n" +
                "The tag on each field (ENG1, BCM...) is the read it comes from; a number means the module has more than one. Same tag = same read; " +
                "more different tags = slower updates. Amber = a read nothing on the dashboard uses yet.",
        ) { listHelpOpen = false }
    }
    moduleInfo?.let { InfoPopup("Where this field is read from", it) { moduleInfo = null } }

    val density = LocalDensity.current
    val rowHeightPx = with(density) { 48.dp.toPx() }
    // Dragging is tracked on the list itself, not on the row, so the gesture survives the list scrolling
    // under the finger (a dragged row that scrolls out of view would otherwise be disposed and drop the drag).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var pointerY by remember { mutableStateOf(0f) }
    var grabOffset by remember { mutableStateOf(0f) }
    var draggedHeight by remember { mutableStateOf(0) }
    var dragMessage by remember { mutableStateOf<String?>(null) }
    var listWindowX by remember { mutableStateOf(0f) }
    var handleRange by remember { mutableStateOf<ClosedFloatingPointRange<Float>?>(null) }
    // Dashboard fields are grouped under their Android Auto row headers; row layout is hidden during search.
    val showRows = filter.isBlank()
    // Each section (a row, Parked gauges, All fields) folds away; kept between launches.
    val collapsed by viewModel.configFolds.collectAsState()
    fun setCollapsed(key: String, folded: Boolean) {
        viewModel.setConfigFolds(if (folded) collapsed + key else collapsed - key)
    }
    fun buildEntries(folded: Set<String>): List<ListEntry> = configEntries(visible, autoLayout, folded, showRows)
    // What's on screen, and the same list fully unfolded: drops are worked out on the full one so gauges in
    // folded rows keep their places.
    val entries = buildEntries(collapsed)
    val fullEntries = buildEntries(emptySet())
    var draggingRow by remember { mutableStateOf<Int?>(null) }
    var rowHandleRange by remember { mutableStateOf<ClosedFloatingPointRange<Float>?>(null) }

    // The entry under the middle of the dragged row: where it would land if dropped now.
    // Read through updated state so live updates to the field list don't restart (and drop) a drag in progress.
    val latestEntries by androidx.compose.runtime.rememberUpdatedState(entries)
    val dropTarget by remember {
        androidx.compose.runtime.derivedStateOf {
            val entries = latestEntries
            val id = draggingId
            val row = draggingRow
            if (id == null && row == null) return@derivedStateOf null
            val centre = pointerY - grabOffset + draggedHeight / 2f
            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { centre >= it.offset && centre < it.offset + it.size }
                ?: return@derivedStateOf null
            entries.indexOfFirst { it.key == hit.key }.takeIf {
                it >= 0 && (id == null || (entries[it] as? ListEntry.Field)?.field?.id != id) &&
                    (row == null || (entries[it] as? ListEntry.Header)?.row != row)
            }
        }
    }
    // Near the top or bottom edge the list scrolls on its own, faster the closer the finger is to the edge.
    androidx.compose.runtime.LaunchedEffect(draggingId, draggingRow) {
        if (draggingId == null && draggingRow == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (draggingId != null || draggingRow != null) {
            val height = listState.layoutInfo.viewportSize.height
            val speed = when {
                pointerY < edge -> -(edge - pointerY) / edge
                pointerY > height - edge -> (pointerY - (height - edge)) / edge
                else -> 0f
            }.coerceIn(-1f, 1f)
            if (speed != 0f) listState.scrollBy(speed * 28f)
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // Holding a dragged gauge over a folded row (or folded Parked gauges) for a moment unfolds it;
    // it stays open afterwards so you can see where the gauge landed.
    val hoverKey = dropTarget?.let { entries.getOrNull(it) }?.takeIf { it is ListEntry.Header && it.collapsed }?.key
    androidx.compose.runtime.LaunchedEffect(hoverKey, draggingId) {
        if (hoverKey == null || draggingId == null) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        setCollapsed(hoverKey, false)
    }
    fun finishDrag() {
        val id = draggingId
        val movingRow = draggingRow
        val target = dropTarget
        draggingId = null
        draggingRow = null
        if (target == null) return
        if (movingRow != null) {
            // The row lands where the section under the finger starts; past the configured rows it goes last.
            var dest = autoLayout.rows.lastIndex
            for (i in target downTo 0) {
                val e = entries[i]
                if (e is ListEntry.Header) { dest = e.row ?: autoLayout.rows.lastIndex; break }
                if (e is ListEntry.Divider) break
            }
            if (dest != movingRow) {
                val mapping = com.suzukiscope.core.layout.moveRowMapping(autoLayout.rows.size, movingRow, dest)
                // Folded rows stay folded after the move.
                viewModel.setConfigFolds(collapsed.map { key ->
                    key.removePrefix("row:").toIntOrNull()?.let { "row:${mapping.getOrElse(it) { it }}" } ?: key
                }.toSet())
                viewModel.moveAutoRow(movingRow, dest)
            }
            return
        }
        val field = fullEntries.filterIsInstance<ListEntry.Field>().firstOrNull { it.field.id == id }?.field ?: return
        val from = fullEntries.indexOfFirst { it is ListEntry.Field && it.field.id == id }
        val fullTarget = entries.getOrNull(target)?.key?.let { key -> fullEntries.indexOfFirst { it.key == key } } ?: -1
        if (from < 0 || fullTarget < 0) return
        if (showRows) {
            dragMessage = dropIntoRow(fullEntries, field, fullTarget, autoLayout, viewModel)
        } else {
            viewModel.moveField(field.id, fullTarget - from)
        }
    }

    val latestFinishDrag by androidx.compose.runtime.rememberUpdatedState<() -> Unit> { finishDrag() }

    Box(modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.fillMaxSize().padding(12.dp)
            .onGloballyPositioned { listWindowX = it.positionInWindow().x }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val entries = latestEntries
                    // Initial pass, so a drag from the handle wins over the list's own scrolling.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { down.position.y >= it.offset && down.position.y < it.offset + it.size }
                        ?: return@awaitEachGesture
                    val entry = entries.firstOrNull { it.key == hit.key }
                    // Gauges and configured rows can be dragged; the Parked and All fields headings can't.
                    if (entry !is ListEntry.Field && !(entry is ListEntry.Header && entry.row != null)) return@awaitEachGesture
                    val onHandle = (if (entry is ListEntry.Header) rowHandleRange else handleRange)?.let { down.position.x in it } == true
                    // The handle drags straight away; anywhere else on the row needs a long press first.
                    val start = if (onHandle) down else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    if (entry is ListEntry.Field) draggingId = entry.field.id
                    if (entry is ListEntry.Header) draggingRow = entry.row
                    draggedHeight = hit.size
                    grabOffset = start.position.y - hit.offset
                    pointerY = start.position.y
                    dragMessage = null
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) break
                        pointerY = change.position.y
                        change.consume()
                    }
                    latestFinishDrag()
                }
            },
        state = listState,
    ) {
        item {
        SectionCard(
            icon = Icons.Outlined.Settings,
            title = "Settings",
            summary = listOfNotNull(
                appVersion?.substringBefore(' '),
                "Logs ${if (debugLogsEnabled) "on" else "off"}",
                "$noDataCount no-data ${if (showNoDataFields) "shown" else "hidden"}",
            ).joinToString(" \u00B7 "),
            expanded = settingsExpanded,
            onToggle = { settingsExpanded = !settingsExpanded },
        ) {
            // Two groups split by a line, no headings: app and fields, then logs and testing.
            if (appVersion != null || onCheckForUpdates != null || onShowChangelog != null) {
                SettingRow(appVersion?.let { "Version $it" } ?: "SuzukiScope") {
                    onCheckForUpdates?.let { SmallAction("Update", onClick = it) }
                    onShowChangelog?.let { SmallAction("What's new", onClick = it) }
                }
            }
            // Re-checks every field on the connected car; hidden "no data" fields can't clear themselves
            // because they aren't polled. The first connection runs the same scan automatically.
            ToggleRow("Show $noDataCount field(s) with no data", showNoDataFields, trailing = {
                SmallAction("Re-check") {
                    noDataScanStarted = true
                    viewModel.launch { probeAllFieldsForData() }
                }
            }) { showNoDataFields = it }
            if (noDataScanStarted) {
                fieldProbeStatus?.let {
                    Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
            }
            SettingRow("Alert sound") {
                SmallAction("Test") { viewModel.testAlertSound() }
            }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
            ToggleRow("Fuel tracking (refills and economy)", fuelTrackingEnabled) { viewModel.setFuelTrackingEnabled(it) }
            ToggleRow("Save connection logs", debugLogsEnabled, trailing = {
                SmallAction("View", enabled = debugLogsEnabled) { debugLogOpen = true }
            }) { viewModel.setDebugLogsEnabled(it) }
            ToggleRow("Save raw replies with recordings", rawRepliesEnabled) { viewModel.setRawRepliesEnabled(it) }
            ToggleRow("Show test data option", testDataEnabled) { viewModel.setTestDataEnabled(it) }
        }
        }
        item { LayoutPickerRow(viewModel) }
        item {
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            label = { Text("Search fields") },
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
            // Counts, with the how-to behind the info button instead of a paragraph over the list.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "${visible.size} listed \u00B7 ${busFields.count { it.id in shownIds }} on the dashboard",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                IconButton(onClick = { listHelpOpen = true }) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.Info,
                        contentDescription = "How this list works",
                        tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        dragMessage?.let { message ->
            item {
                Text(message, color = androidx.compose.material3.MaterialTheme.colorScheme.error, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }
        items(entries, key = { it.key }) { entry ->
            val isTarget = dropTarget != null && entries.getOrNull(dropTarget!!)?.key == entry.key
            Box(
                Modifier.fillMaxWidth().then(
                    if (isTarget) Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                        .border(2.dp, androidx.compose.material3.MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    else Modifier,
                ),
            ) {
                when (entry) {
                    is ListEntry.Header -> {
                        val placed = fullEntries.filterIsInstance<ListEntry.Field>().filter { it.placement != null && it.placement.row == entry.row }
                        AutoRowHeader(
                            row = entry.row?.let { autoLayout.rows[it] } ?: autoLayout.remaining,
                            isRemaining = entry.row == null,
                            members = entry.members,
                            collapsed = entry.collapsed,
                            // Only empty slots at the right-hand end can be removed.
                            minWidth = maxOf(1, (placed.maxOfOrNull { it.placement?.slot ?: 0 } ?: -1) + 1),
                            fading = entry.row != null && entry.row == draggingRow,
                            onToggle = { setCollapsed(entry.key, !entry.collapsed) },
                            onHandlePositioned = { x, width ->
                                val slack = with(density) { 8.dp.toPx() }
                                rowHandleRange = (x - listWindowX - slack)..(x - listWindowX + width + slack)
                            },
                            onRemove = entry.row?.takeIf { placed.isEmpty() }?.let { row ->
                                {
                                    // Later rows move up one; their fold state goes with them.
                                    viewModel.setConfigFolds(collapsed.mapNotNull { key ->
                                        val n = key.removePrefix("row:").toIntOrNull() ?: return@mapNotNull key
                                        when {
                                            n == row -> null
                                            n > row -> "row:${n - 1}"
                                            else -> key
                                        }
                                    }.toSet())
                                    viewModel.removeAutoRow(row)
                                }
                            },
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
                    is ListEntry.AddRow -> Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                .border(1.dp, androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                .then(
                                    if (entry.canAdd) Modifier.clickable {
                                        // A new row opens unfolded, ready to fill.
                                        viewModel.setConfigFolds(collapsed - "row:${autoLayout.rows.size}")
                                        viewModel.setAutoLayout(autoLayout.copy(rows = autoLayout.rows + AutoRow(TileSize.LARGE, 5)))
                                    } else Modifier,
                                ),
                        ) {
                            Text(
                                if (entry.canAdd) "+ Add row" else "$MAX_AUTO_ROWS rows (the most the car shows)",
                                style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                                color = if (entry.canAdd) androidx.compose.material3.MaterialTheme.colorScheme.primary
                                else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (autoLayout.rows.count { it.size == TileSize.EXTRA_LARGE } >= 2) {
                            Text(
                                "Two or more X-Large rows may need a swipe to see on smaller car screens.",
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    is ListEntry.Divider -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)
                            .clickable { setCollapsed(entry.key, !entry.collapsed) },
                    ) {
                        Text(if (entry.collapsed) "\u25B8" else "\u25BE", modifier = Modifier.width(28.dp), textAlign = TextAlign.Center)
                        Text(
                            "All fields (${entry.count})",
                            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                        )
                    }
                    is ListEntry.Field -> {
                val field = entry.field
                val isDragging = field.id == draggingId
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(48.dp)
                        .padding(vertical = 2.dp)
                        // The row stays in place, faded, while a floating copy follows the finger.
                        .graphicsLayer { alpha = if (isDragging) 0.3f else 1f },
                ) {
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(end = 4.dp)) {
                            // + parks a field from All fields; \u00D7 steps it back: row -> Parked -> All fields.
                            val inRow = field.id in shownIds
                            IconButton(
                                onClick = { if (field.enabled) viewModel.stepFieldOff(field.id) else viewModel.setFieldEnabled(field.id, true) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (field.enabled) Icons.Filled.Close else Icons.Filled.Add,
                                    contentDescription = when {
                                        inRow -> "Park ${field.label} (take it off the dashboard)"
                                        field.enabled -> "Send ${field.label} back to All fields"
                                        else -> "Park ${field.label}, ready to drag into a row"
                                    },
                                    tint = if (field.enabled) androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                                    else androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { viewModel.setRecordEnabled(field.id, !field.recordEnabled) },
                                modifier = Modifier.size(32.dp),
                                enabled = !field.isGForceMeter && !field.isAppItem,
                            ) {
                                Icon(
                                    imageVector = if (field.recordEnabled) Icons.Filled.FiberManualRecord else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = if (field.isGForceMeter) "G-meter components are logged separately"
                                    else if (field.isClock) "The clock isn't recorded: every reading already has its time"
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
                            // Dragging itself is handled by the list; it only needs to know where the handle is.
                            .onGloballyPositioned { coords ->
                                val x = coords.positionInWindow().x - listWindowX
                                val slack = with(density) { 8.dp.toPx() }
                                handleRange = (x - slack)..(x + coords.size.width + slack)
                            }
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
                    val sharedByOthers = table != null && (tagUse[table.tag] ?: 0) - (if (field.id in shownIds) 1 else 0) > 0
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
                                moduleInfo = if (field.isClock) "The phone's own time. Nothing is read from the car."
                                else (table?.description ?: fieldModuleName(field)) +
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
                    // For the clock this opens its spacing; it has no scale or limits to set.
                    IconButton(onClick = { editingField = field }, modifier = Modifier.width(36.dp)) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = if (field.isClock) "Clock settings" else "Field settings",
                            tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                    }
                }
            }
            }
        }
        // The floating copy of the dragged row, with what dropping it here would do.
        val draggedField = draggingId?.let { id -> entries.filterIsInstance<ListEntry.Field>().firstOrNull { it.field.id == id }?.field }
        val draggedRowTitle = draggingRow?.let { autoLayout.rows.getOrNull(it) }?.let { rowTitle(it, false) }
        if (draggedField != null || draggedRowTitle != null) {
            Box(Modifier.fillMaxSize().padding(12.dp)) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                    shadowElevation = 8.dp,
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(0, (pointerY - grabOffset).toInt()) }
                        .fillMaxWidth()
                        .height(with(density) { draggedHeight.toDp() }),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("\u2261  ${draggedField?.label ?: draggedRowTitle}", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            if (draggedField != null) dropHint(entries, draggedField, dropTarget, showRows) else if (dropTarget != null) "Move row here" else "",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (debugLogOpen) ConnectionLogDialog(viewModel, onShare = onShareLogs) { debugLogOpen = false }
}

private const val MAX_AUTO_ROWS = 4

internal sealed class ListEntry(val key: String) {
    /** Row header; [row] null = Parked gauges. [members] are the gauges in it, for the collapsed summary. */
    class Header(val row: Int?, val members: List<FieldDefinition>, val collapsed: Boolean) : ListEntry("row:$row")
    class EmptySlot(val row: Int, val slot: Int) : ListEntry("slot:$row:$slot")
    /** Under the last row: tap to add an empty row, or drop a gauge on it to start a new row with it. */
    class AddRow(val canAdd: Boolean) : ListEntry("addrow")
    /** The "All fields" heading over the fields not picked (neither in a row nor parked). */
    class Divider(val count: Int, val collapsed: Boolean) : ListEntry("divider")
    /** [placement] is null for fields in All fields, or when rows aren't shown; row null = parked. */
    class Field(val field: FieldDefinition, val placement: Placement?) : ListEntry(field.id)
}

/**
 * Drops [field] onto the entry at [dropIndex] in the grouped list, which decides where it lives:
 * - onto an empty slot it takes that slot; onto a row header it takes that row's first free slot (a full row widens);
 * - onto a gauge in a row the two swap (a gauge dragged up from All fields sends the one it replaces to Parked);
 * - onto Parked gauges (header or a parked gauge) it's parked, or swaps with that gauge if it came from a row;
 * - anywhere in All fields it goes back there.
 * Fields from All fields are picked on the way in. Returns an explanation if the drop isn't possible.
 */
internal fun dropIntoRow(
    entries: List<ListEntry>,
    field: FieldDefinition,
    dropIndex: Int,
    layout: AutoLayoutConfig,
    viewModel: DashboardViewModel,
): String? {
    val from = entries.indexOfFirst { it is ListEntry.Field && it.field.id == field.id }
    if (from < 0) return null
    val boundary = entries.indexOfFirst { it is ListEntry.Divider }.let { if (it < 0) entries.size else it }
    val picked = entries.take(boundary).filterIsInstance<ListEntry.Field>()
    val placements = picked.associate { it.field.id to (it.placement ?: Placement(null, null)) }.toMutableMap()
    // null = the field is in All fields.
    val own: Placement? = placements[field.id]
    if (dropIndex >= boundary) {
        if (own != null) viewModel.setFieldEnabled(field.id, false)
        return null
    }
    val parked = Placement(null, null)
    when (val target = entries[dropIndex]) {
        is ListEntry.EmptySlot -> placements[field.id] = Placement(target.row, target.slot)
        is ListEntry.Field -> {
            val theirs = placements.getValue(target.field.id)
            when {
                target.field.id == field.id -> return null
                theirs.row != null || own?.row != null -> {
                    placements[field.id] = theirs
                    placements[target.field.id] = own ?: parked
                }
                else -> placements[field.id] = parked
            }
        }
        is ListEntry.Header -> {
            val row = target.row
            if (row == null) {
                placements[field.id] = parked
            } else if (own?.row != row) {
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
            } else {
                return null
            }
        }
        is ListEntry.AddRow -> {
            if (!target.canAdd) return "Up to $MAX_AUTO_ROWS rows"
            val newRow = AutoRow(TileSize.LARGE, 5)
            viewModel.setAutoLayout(layout.copy(rows = layout.rows + newRow))
            placements[field.id] = Placement(layout.rows.size, middleOutOrder(newRow.width).first())
        }
        is ListEntry.Divider -> return null
    }
    if (own == null) viewModel.setFieldEnabled(field.id, true)
    // Order matters for the phone dashboard: put the field where it was dropped.
    val order = picked.map { it.field.id }.filter { it != field.id }.toMutableList()
    val shift = dropIndex - from
    val insertAt = entries.take(dropIndex + if (shift > 0 && own != null) 1 else 0)
        .count { it is ListEntry.Field && it.field.id != field.id && it.field.id in placements }
    order.add(insertAt.coerceIn(0, order.size), field.id)
    viewModel.arrangeDashboard(order, placements)
    return null
}

/**
 * The Configure-fields list: with [showRows], each row's header and its slots (gauges or empty), then
 * Parked gauges (picked but not shown, including any that don't fit their row), then All fields; folded sections ([folded] keys) show only
 * their header. Without [showRows] (while searching) just the matching fields.
 */
internal fun configEntries(visible: List<FieldDefinition>, autoLayout: AutoLayoutConfig, folded: Set<String>, showRows: Boolean): List<ListEntry> = if (showRows) {
        val shown = visible.filter { it.enabled }
        buildList {
            val overflow = ArrayList<Int>()
            autoLayout.rows.indices.forEach { row ->
                val members = shown.indices.filter { autoLayout.rowOf(shown[it].autoRow) == row }.map { it to shown[it].autoSlot }
                val (slots, extra) = autoLayout.slotsForRow(row, members)
                val isFolded = "row:$row" in folded
                add(ListEntry.Header(row, slots.filterNotNull().map { shown[it] }, isFolded))
                if (!isFolded) slots.forEachIndexed { slot, gauge ->
                    add(if (gauge == null) ListEntry.EmptySlot(row, slot) else ListEntry.Field(shown[gauge], Placement(row, slot)))
                }
                overflow.addAll(extra)
            }
            add(ListEntry.AddRow(autoLayout.rows.size < MAX_AUTO_ROWS))
            // Parked: picked, but in no row (or not fitting theirs).
            val remaining = (shown.indices.filter { autoLayout.rowOf(shown[it].autoRow) == null } + overflow).sorted()
            val remainingFolded = "row:null" in folded
            add(ListEntry.Header(null, remaining.map { shown[it] }, remainingFolded))
            if (!remainingFolded) remaining.forEach { add(ListEntry.Field(shown[it], Placement(null, null))) }
            val hidden = visible.filter { !it.enabled }
            if (hidden.isNotEmpty()) {
                val hiddenFolded = "divider" in folded
                add(ListEntry.Divider(hidden.size, hiddenFolded))
                if (!hiddenFolded) hidden.forEach { add(ListEntry.Field(it, null)) }
            }
        }
    } else {
        visible.map { ListEntry.Field(it, null) }
    }

/** What dropping the dragged field on [target] would do, shown on the floating row while dragging. */
internal fun dropHint(entries: List<ListEntry>, field: FieldDefinition, target: Int?, showRows: Boolean): String {
    val entry = target?.let(entries::getOrNull) ?: return ""
    if (!showRows) return "Move here"
    val boundary = entries.indexOfFirst { it is ListEntry.Divider }.let { if (it < 0) entries.size else it }
    val ownRow = entries.take(boundary).filterIsInstance<ListEntry.Field>().firstOrNull { it.field.id == field.id }?.placement
    return when {
        target >= boundary -> if (ownRow != null) "Back to All fields" else ""
        entry is ListEntry.Field && entry.field.id == field.id -> ""
        entry is ListEntry.EmptySlot -> "Slot ${entry.slot + 1}"
        entry is ListEntry.AddRow -> if (entry.canAdd) "New row" else "Up to $MAX_AUTO_ROWS rows"
        entry is ListEntry.Field && entry.placement?.row != null -> "Swap"
        entry is ListEntry.Field -> if (ownRow?.row != null) "Swap" else "Park"
        entry is ListEntry.Header && entry.row != null -> "Add to this row"
        entry is ListEntry.Header -> "Park"
        else -> ""
    }
}

/** "Large gauges", "X-Large gauges", "Text row": what a row holds, instead of a row number. */
private fun rowTitle(row: AutoRow, isRemaining: Boolean): String = when {
    isRemaining -> "Parked gauges"
    row.size == TileSize.TEXT -> "Text row"
    row.size == TileSize.LARGE -> "Large gauges"
    else -> "X-Large gauges"
}

/** A small picture of the row: one mark per slot, round for gauges (bigger for X-Large), flat for text; filled when used. */
@Composable
private fun RowPreview(row: AutoRow, used: Int) {
    val shown = row.width.coerceAtMost(8)
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(shown) { i ->
            val colour = if (i < used) androidx.compose.material3.MaterialTheme.colorScheme.primary
            else androidx.compose.material3.MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            val shape = if (row.size == TileSize.TEXT) androidx.compose.foundation.shape.RoundedCornerShape(2.dp) else androidx.compose.foundation.shape.CircleShape
            val markSize = when (row.size) {
                TileSize.EXTRA_LARGE -> Modifier.size(14.dp)
                TileSize.LARGE -> Modifier.size(10.dp)
                TileSize.TEXT -> Modifier.width(14.dp).height(6.dp)
            }
            Box(markSize.clip(shape).background(colour))
        }
        if (row.width > shown) Text("+${row.width - shown}", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
    }
}

/**
 * Header for one row (or Parked gauges): what kind of row it is, a picture of its slots,
 * and, unfolded, its tile size and width (rows only). Tapping it folds the row; the handle drags the whole row.
 */
@Composable
private fun AutoRowHeader(
    row: AutoRow,
    isRemaining: Boolean,
    members: List<FieldDefinition>,
    collapsed: Boolean,
    minWidth: Int,
    fading: Boolean,
    onToggle: () -> Unit,
    onHandlePositioned: (x: Float, width: Int) -> Unit,
    onChange: (AutoRow) -> Unit,
    /** Set for an empty row: removes it. */
    onRemove: (() -> Unit)? = null,
) {
    val typography = androidx.compose.material3.MaterialTheme.typography
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .graphicsLayer { alpha = if (fading) 0.3f else 1f },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 6.dp),
        ) {
            if (!isRemaining) {
                Text(
                    "\u2261",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(28.dp).onGloballyPositioned { onHandlePositioned(it.positionInWindow().x, it.size.width) },
                )
            } else {
                Box(Modifier.width(28.dp))
            }
            Text(if (collapsed) "\u25B8" else "\u25BE", modifier = Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(rowTitle(row, isRemaining), style = typography.labelLarge)
                Text(
                    when {
                        collapsed && members.isNotEmpty() -> members.joinToString(", ") { compactLabel(it) }
                        isRemaining -> "Not shown \u00B7 ${members.size} gauge(s) ready to drag into a row"
                        else -> "${members.size} of ${row.width} slots used"
                    },
                    style = typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!isRemaining) Box(Modifier.padding(horizontal = 8.dp)) { RowPreview(row, members.size) }
        }
        if (!collapsed && !isRemaining) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 4.dp, bottom = 4.dp),
            ) {
                for ((size, name) in listOf(TileSize.EXTRA_LARGE to "X-Large", TileSize.LARGE to "Large", TileSize.TEXT to "Text")) {
                    androidx.compose.material3.FilterChip(
                        selected = row.size == size,
                        onClick = { onChange(row.copy(size = size)) },
                        label = { Text(name, style = typography.labelSmall) },
                    )
                }
                Box(Modifier.weight(1f))
                onRemove?.let { SmallAction("Remove", onClick = it) }
                StepButton("\u2212", enabled = row.width > minWidth) { onChange(row.copy(width = row.width - 1)) }
                Text("${row.width}", style = typography.labelLarge)
                // No upper limit: gauge rows wrap on the car screen; text rows stay on one line.
                StepButton("+") { onChange(row.copy(width = row.width + 1)) }
            }
        }
    }
}

/** A narrow − or + button: a normal text button is too wide to fit beside the size chips. */
@Composable
private fun StepButton(symbol: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = androidx.compose.material3.MaterialTheme.colorScheme
    Box(
        Modifier.size(32.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            color = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
        )
    }
}

@Composable
internal fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    /** Null makes a card that is always open, with no fold arrow. */
    onToggle: (() -> Unit)?,
    /** Explanation shown in a pop-up from an info icon in the header, instead of as text in the card. */
    info: String? = null,
    content: @Composable () -> Unit,
) {
    var infoOpen by remember { mutableStateOf(false) }
    if (infoOpen && info != null) InfoPopup(title, info) { infoOpen = false }
    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable(enabled = onToggle != null) { onToggle?.invoke() }.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            androidx.compose.material3.Icon(icon, contentDescription = null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                Text(summary, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
            if (info != null) InfoButton("About $title") { infoOpen = true }
            if (onToggle != null) Text(if (expanded) "\u25BE" else "\u25B8", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        }
        if (expanded) {
            androidx.compose.material3.HorizontalDivider()
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) { content() }
        }
    }
}

/**
 * The app's rule for explanations: anything longer than a line goes in a pop-up behind an info icon, not as text on the
 * screen.
 */
@Composable
internal fun InfoButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        androidx.compose.material3.Icon(
            Icons.Outlined.Info,
            contentDescription = description,
            tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun InfoPopup(title: String, text: String, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        title = { Text(title) },
        // Scrolls, as a long explanation doesn't fit a small phone or large text.
        text = { Text(text, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) },
    )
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

/** A settings line: [label] on the left, compact actions on the right. */
@Composable
internal fun SettingRow(label: String, actions: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)) {
        Text(label, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        actions()
    }
}

/** The one button style used in Settings: a short verb as a compact text button. */
@Composable
internal fun SmallAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) { Text(label, style = androidx.compose.material3.MaterialTheme.typography.labelLarge) }
}

@Composable
internal fun ActionRow(description: String, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(description, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        androidx.compose.material3.OutlinedButton(onClick = onClick, enabled = enabled) { Text(action) }
    }
}

/** The space before the clock. Each tap applies at once, so it can be set while watching the car's screen. */
@Composable
private fun ClockDialog(viewModel: DashboardViewModel, onDismiss: () -> Unit) {
    val fields by viewModel.fields.collectAsState()
    val space = fields.firstOrNull { it.isClock }?.spaceBefore ?: return
    var infoOpen by remember { mutableStateOf(false) }
    if (infoOpen) {
        InfoPopup(
            "Space before the clock",
            "For a clock in a text row. On Android Auto it's counted in blank characters, so set it while parked, watching " +
                "the car's screen. On the phone, anything above 0 puts the clock at the right edge.",
        ) { infoOpen = false }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Space before the clock", modifier = Modifier.weight(1f))
                InfoButton("About the space") { infoOpen = true }
            }
        },
        text = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(-10, -1).forEach { step -> SmallAction(if (step == -1) "\u22121" else "\u221210", enabled = space > 0) { viewModel.setClockSpaceBefore(space + step) } }
                    Text("$space", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    listOf(1, 10).forEach { step ->
                        SmallAction("+$step", enabled = space < FieldDefinition.MAX_SPACE_BEFORE) { viewModel.setClockSpaceBefore(space + step) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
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
    onSave: (shortName: String?, hideTitle: Boolean, min: Double?, max: Double?, cold: Double?, warning: Double?, critical: Double?, flashMiOnCritical: Boolean, chime: Boolean, speak: Boolean, coldEngineLimit: Double?, updateEveryMs: Long, priority: com.suzukiscope.core.field.PollPriority?) -> Unit,
) {
    var shortNameText by remember(field.id) { mutableStateOf(field.shortName.orEmpty()) }
    var hideTitle by remember(field.id) { mutableStateOf(field.hideTitle) }
    var minText by remember(field.id) { mutableStateOf(field.gaugeMin.toString()) }
    var maxText by remember(field.id) { mutableStateOf(field.gaugeMax.toString()) }
    var coldText by remember(field.id) { mutableStateOf(field.coldThreshold?.toString() ?: "") }
    var warningText by remember(field.id) { mutableStateOf(field.warningThreshold?.toString() ?: "") }
    var criticalText by remember(field.id) { mutableStateOf(field.criticalThreshold?.toString() ?: "") }
    var flashMiOnCritical by remember(field.id) { mutableStateOf(field.flashMiOnCritical) }
    var chime by remember(field.id) { mutableStateOf(field.chimeOnCritical) }
    var speak by remember(field.id) { mutableStateOf(field.speakOnCritical) }
    var coldEngineText by remember(field.id) { mutableStateOf(field.coldEngineLimit?.toString() ?: "") }
    var updateEveryMs by remember(field.id) { mutableStateOf(field.updateEveryMs) }
    // Null follows the field's default, which depends on the update rate chosen above it.
    var priority by remember(field.id) { mutableStateOf(field.priority) }
    var help by remember { mutableStateOf<Pair<String, String>?>(null) }
    val entered = listOf(
        shortNameText, hideTitle, minText, maxText, coldText, warningText, criticalText, flashMiOnCritical, chime, speak,
        coldEngineText, updateEveryMs, priority,
    )
    val original = remember(field.id) { entered }
    var discardAsked by remember { mutableStateOf(false) }
    val close = { if (entered != original) discardAsked = true else onDismiss() }
    val unit = displayUnit(field.unit)
    val isPercentage = unit == "%"
    val typography = androidx.compose.material3.MaterialTheme.typography

    // Anything typed that isn't a number stops Save, rather than being saved as no limit at all.
    fun wrong(text: String) = text.isNotBlank() && parseDecimal(text) == null
    val scaleError = if (isPercentage) null else {
        val low = parseDecimal(minText)
        val high = parseDecimal(maxText)
        when {
            low == null || high == null -> "Enter a number for both"
            low >= high -> "Minimum must be below maximum"
            else -> null
        }
    }
    // Fields that can read below zero get a sign button, as number keyboards often have no minus key.
    val signed = (parseDecimal(minText) ?: 0.0) < 0.0 || unit == "\u00B0C"
    val canSave = scaleError == null && listOf(coldText, warningText, criticalText, coldEngineText).none(::wrong)

    help?.let { (title, text) -> InfoPopup(title, text) { help = null } }
    if (discardAsked) {
        AlertDialog(
            onDismissRequest = { discardAsked = false },
            title = { Text("Discard your changes?") },
            confirmButton = { TextButton(onClick = { discardAsked = false; onDismiss() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discardAsked = false }) { Text("Keep editing") } },
        )
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Field settings", style = typography.titleLarge)
                        Text(field.label, style = typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(enabled = canSave, onClick = {
                        onSave(
                            shortNameText.trim().ifBlank { null },
                            hideTitle,
                            if (isPercentage) null else parseDecimal(minText),
                            if (isPercentage) null else parseDecimal(maxText),
                            parseDecimal(coldText),
                            parseDecimal(warningText),
                            parseDecimal(criticalText),
                            flashMiOnCritical && parseDecimal(criticalText) != null,
                            chime,
                            speak,
                            parseDecimal(coldEngineText),
                            updateEveryMs,
                            priority,
                        )
                    }) { Text("Save") }
                }
                androidx.compose.material3.HorizontalDivider()
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    HelpHeading("Name") {
                        help = "Short name" to "Replaces the full name on gauges, text chips and Android Auto. Leave it blank for \"${chipLabel(field.label)}\"."
                    }
                    OutlinedTextField(
                        value = shortNameText,
                        onValueChange = { shortNameText = it.take(16) },
                        label = { Text("Short name") },
                        placeholder = { Text("Default: ${chipLabel(field.label)}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // The G-meter and power dial have their names underneath, not on the dial.
                    if (!field.isGForceMeter && field.id != com.suzukiscope.core.session.PowerTorqueGauge.ID) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { hideTitle = !hideTitle }) {
                            androidx.compose.material3.Checkbox(checked = hideTitle, onCheckedChange = { hideTitle = it })
                            Text("Hide the title on the gauge", style = typography.bodyMedium)
                        }
                    }

                    if (!isPercentage) {
                        SubHeading("Gauge scale")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumberField(
                                value = minText,
                                onChange = { minText = it },
                                label = "Minimum \u2014 $unit",
                                signed = (parseDecimal(minText) ?: 0.0) <= 0.0 || signed,
                                modifier = Modifier.weight(1f),
                            )
                            NumberField(
                                value = maxText,
                                onChange = { maxText = it },
                                label = "Maximum \u2014 $unit",
                                signed = signed,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    scaleError?.let {
                        Text(it, style = typography.bodySmall, color = androidx.compose.material3.MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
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
                    if (unit == "\u00B0C") {
                        NumberField(
                            value = coldText,
                            onChange = { coldText = it },
                            label = "Cold below \u2014 $unit",
                            signed = signed,
                            modifier = Modifier.fillMaxWidth(),
                            support = "Shown in blue while warming up. Leave blank for none.",
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(
                            value = warningText,
                            onChange = { warningText = it },
                            label = "Warning \u2014 $unit",
                            signed = signed,
                            modifier = Modifier.weight(1f),
                        )
                        NumberField(
                            value = criticalText,
                            onChange = { criticalText = it },
                            label = "Critical \u2014 $unit",
                            signed = signed,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text("When critical", style = typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                    val hasCritical = parseDecimal(criticalText) != null
                    listOf(
                        Triple("Engine light (CAN engine ECU only)", flashMiOnCritical) { on: Boolean -> flashMiOnCritical = on },
                        Triple("Chime", chime) { on: Boolean -> chime = on },
                        Triple("Spoken", speak) { on: Boolean -> speak = on },
                    ).forEach { (label, checked, onChange) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = onChange, enabled = hasCritical)
                            Text(label, style = typography.bodySmall)
                        }
                    }
                    // Only gauges read with the engine's own table can be checked against its oil temperature.
                    val onEngineTable = field.request.targetAddress == 0x7E0 && field.request.mode == 0x21 && field.request.params == listOf(0x00)
                    if (onEngineTable && field.derivedMetric == null && (unit == "rpm" || unit == "bar")) {
                        NumberField(
                            value = coldEngineText,
                            onChange = { coldEngineText = it },
                            label = "Limit while engine is cold \u2014 $unit",
                            signed = signed,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            support = "Says \"Engine cold\" above this until the oil is warm. Leave blank for none.",
                        )
                    }

                    HelpHeading("Update rate") {
                        help = "Update rate" to "Slower rates keep the fast gauges quick when this field is read from a table of its own " +
                            "(a tag other than ENG1). Fields that share the main ENG1 read cost nothing either way."
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0L to "Every cycle", 2_000L to "2 s", 10_000L to "10 s", 60_000L to "60 s").forEach { (ms, label) ->
                            androidx.compose.material3.FilterChip(
                                selected = updateEveryMs == ms,
                                onClick = { updateEveryMs = ms },
                                label = { Text(label) },
                            )
                        }
                    }

                    val defaultPriority = com.suzukiscope.core.field.defaultPollPriority(field.copy(updateEveryMs = updateEveryMs))
                    HelpHeading("Priority") {
                        help = "Priority" to "This sets the whole module (${moduleName(field)}): it runs at the priority of its fastest field in use.\n\n" + PRIORITY_HELP
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.suzukiscope.core.field.PollPriority.entries.forEach { choice ->
                            androidx.compose.material3.FilterChip(
                                selected = (priority ?: defaultPriority) == choice,
                                // Picking the default again goes back to following it.
                                onClick = { priority = choice.takeIf { it != defaultPriority } },
                                label = { Text(choice.label + if (choice == defaultPriority) " (default)" else "") },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A [SubHeading] with an info icon beside it. */
@Composable
private fun HelpHeading(text: String, onHelp: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SubHeading(text)
        // Level with the heading's words, which sit low in their row.
        Box(Modifier.padding(top = 8.dp)) { InfoButton("About $text", onHelp) }
    }
}

/** A number box with the number keyboard: takes a decimal point or comma, and goes red on anything else. */
@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    signed: Boolean,
    modifier: Modifier = Modifier,
    support: String? = null,
) {
    val wrong = value.isNotBlank() && parseDecimal(value) == null
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        isError = wrong,
        supportingText = if (wrong) ({ Text("Not a number") }) else support?.let { { Text(it) } },
        trailingIcon = if (!signed) null else ({ TextButton(onClick = { onChange(flipSign(value)) }) { Text("\u00B1") } }),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier,
    )
}

internal const val PRIORITY_HELP =
    "The adapter asks one module at a time, and each question takes about a quarter of a second, a bit more when it " +
        "changes module. So the more modules your gauges come from, the slower each one updates.\n\n" +
        "Priority decides who goes first:\n" +
        "\u2022 Fast: read every cycle.\n" +
        "\u2022 Normal: takes turns with the other normal modules while anything is fast.\n" +
        "\u2022 Slow: read every few seconds at most.\n\n" +
        "One read returns a module's whole table, so priority works per module: one fast field makes its whole module " +
        "fast, and every field from it updates together. By default engine fields and the G-meter's sensors (ABS) are " +
        "fast, and fields set to update every 10 s or slower are slow.\n\n" +
        "With only one module in use, everything is read every cycle whatever the priority."

/** A short name for the module a field is read from, for the priority note. */
internal fun moduleName(field: FieldDefinition): String = when (field.request.targetAddress) {
    0x7E0, 0x10 -> "engine"
    0x7E1 -> "gearbox"
    0x261 -> "ABS/ESP"
    0x263 -> "power steering"
    0x271 -> "body module"
    0x274 -> "instrument cluster"
    0x79A -> "steering wheel switches"
    else -> "module %03X".format(field.request.targetAddress)
}
