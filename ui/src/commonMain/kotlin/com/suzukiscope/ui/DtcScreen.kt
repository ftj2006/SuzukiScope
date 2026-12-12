package com.suzukiscope.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.dtc.DtcCode
import com.suzukiscope.core.dtc.DtcSession
import com.suzukiscope.core.dtc.describeDtcStatus
import com.suzukiscope.core.ecu.EcuTables

/**
 * Fault codes: one list of the engine and the other modules, each read or cleared on its own or all together,
 * plus the stored fault history from the last ECU snapshot.
 */
@Composable
fun DtcScreen(
    viewModel: DtcViewModel,
    moduleOptions: List<ModuleOption>,
    modifier: Modifier = Modifier,
    faultHistory: List<EcuTables.FaultEntry> = emptyList(),
    onOpenOutputs: () -> Unit = {},
    /** For stamping scans and showing how long ago a stored fault was set. */
    vin: String? = null,
    odometerKm: Int? = null,
    /** Formats a scan's time for display, e.g. "6 Dec 2026 19:40". */
    formatTime: (Long) -> String = { it.toString() },
    nowMs: () -> Long = { 0L },
    /** Shares a scan report as plain text; null hides the share button. */
    onShareText: ((String) -> Unit)? = null,
    /** Which sub-tab is open (see [DiagnosticsPage]); held by the caller so it survives leaving the tab. */
    page: DiagnosticsPage = DiagnosticsPage.FAULTS,
    onPageChange: (DiagnosticsPage) -> Unit = {},
    /** Engine ECU tools, on the Vehicle page. */
    vehicleTools: @Composable () -> Unit = {},
    drivesPage: @Composable () -> Unit = {},
    /** The Fuel page; null (fuel tracking off) hides its sub-tab. */
    fuelPage: (@Composable () -> Unit)? = null,
    /** A car's name from its VIN, for scans of other cars. */
    carName: (String) -> String = { it },
) {
    val picked by viewModel.picked.collectAsState()
    val scanStatus by viewModel.scanStatus.collectAsState()
    val scanHistory by viewModel.scanHistory.collectAsState()
    val scan = DtcViewModel.shownScan(scanHistory, picked, vin)
    // Codes can only be cleared from the car they were read from.
    val otherCar = scan != null && scan.vin != vin
    val scanCarName = { report: com.suzukiscope.core.dtc.DtcScanReport -> report.vin?.let(carName) ?: "Car not known" }
    androidx.compose.runtime.LaunchedEffect(vin) { viewModel.onCar(vin) }
    var scanExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var includeSilent by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showUnseen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var earlierOpen by remember { mutableStateOf(false) }
    val clearOutcomes by viewModel.clearOutcomes.collectAsState()
    val working by viewModel.working.collectAsState()
    /** The module waiting for the user to confirm a clear, with how many codes it showed. */
    var pendingClear by remember { mutableStateOf<Pair<ModuleOption, Int>?>(null) }
    var clearAllAsked by remember { mutableStateOf(false) }
    val busy by viewModel.busy.collectAsState()
    val unresponsiveModules by viewModel.unresponsiveModules.collectAsState()
    var historyExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val moduleIds by viewModel.moduleIds.collectAsState()
    val carIds = moduleIds.filter { it.vin == vin }
    val scanIds = if (scan == null) emptyList() else moduleIds.filter { it.vin == scan.vin }
    var withIds by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var shareAsked by remember { mutableStateOf(false) }
    var openRows by remember { mutableStateOf(emptySet<String>()) }
    // On CAN the catalogue's engine entry is the same ECU as the engine row.
    val otherModules = moduleOptions.filterNot { it.isCan && it.targetAddress == DtcSession.ENGINE_ECU }
    val answering = otherModules.filter { DtcViewModel.moduleKey(it) !in unresponsiveModules }
    val withCodes = remember(scanHistory, vin, moduleOptions) { viewModel.modulesWithCodes(otherModules, vin) }
    val ownLatest = scanHistory.firstOrNull { it.vin == vin }

    pendingClear?.let { (module, count) ->
        if (module == DtcViewModel.ENGINE) {
            ClearCodesDialog(
                onDismiss = { pendingClear = null },
                onConfirm = { snapshotFirst ->
                    pendingClear = null
                    viewModel.launch { clearModule(module, vin, odometerKm, nowMs(), snapshotFirst) }
                },
            )
            return@let
        }
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("Clear ${module.label} codes?") },
            text = {
                Text(
                    "This sends the Suzuki clear command (14 FF 00) to ${module.label} only, then reads its codes again" +
                        (if (count > 0) " (it showed $count)" else "") +
                        ". Codes for faults that are still present will come back. Live data pauses briefly.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingClear = null
                    viewModel.launch { clearModule(module, vin, odometerKm, nowMs()) }
                }) { Text("Clear codes") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = null }) { Text("Cancel") } },
        )
    }
    if (clearAllAsked) {
        ClearAllDialog(
            modules = withCodes.map { module -> module.label to (ownLatest?.modules?.firstOrNull { it.name == module.label }?.codes?.size ?: 0) },
            includesEngine = DtcViewModel.ENGINE in withCodes,
            onDismiss = { clearAllAsked = false },
            onConfirm = { snapshotFirst ->
                clearAllAsked = false
                viewModel.launch { clearAll(otherModules, vin, odometerKm, nowMs(), snapshotFirst) }
            },
        )
    }
    if (shareAsked) {
        var includeIds by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { shareAsked = false },
            title = { Text("Share fault report") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeIds, onCheckedChange = { includeIds = it })
                    Text("Include part and software numbers")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    shareAsked = false
                    scan?.let { onShareText?.invoke(it.toText(formatTime(it.timeMs), formatTime, if (includeIds) scanIds else emptyList())) }
                }) { Text("Share") }
            },
            dismissButton = { TextButton(onClick = { shareAsked = false }) { Text("Cancel") } },
        )
    }
    if (earlierOpen) {
        EarlierScansDialog(
            scans = scanHistory,
            current = scan,
            formatTime = formatTime,
            carName = scanCarName,
            onShow = { viewModel.showScan(it); earlierOpen = false },
            onDelete = viewModel::deleteScan,
            onDismiss = { earlierOpen = false },
        )
    }

    val pages = DiagnosticsPage.entries.filter { it != DiagnosticsPage.FUEL || fuelPage != null }
    val shownPage = if (page in pages) page else DiagnosticsPage.FAULTS
    Column(modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = pages.indexOf(shownPage)) {
        pages.forEach { entry ->
            Tab(selected = entry == shownPage, onClick = { onPageChange(entry) }, text = { Text(entry.title, maxLines = 1, softWrap = false) })
        }
    }
    val scroll = androidx.compose.runtime.key(shownPage) { rememberScrollState() }
    Column(Modifier.fillMaxWidth().weight(1f).padding(12.dp).verticalScroll(scroll)) {
        if (shownPage == DiagnosticsPage.FUEL) fuelPage?.invoke()
        if (shownPage == DiagnosticsPage.DRIVES) drivesPage()
        if (shownPage == DiagnosticsPage.FAULTS) {
        // One list of modules: read or clear any one of them, or all at once.
        val scanModules = if (includeSilent) otherModules else answering
        val listed = listOf(DtcViewModel.ENGINE) + (if (includeSilent) otherModules else answering) +
            otherModules.filter { m -> m !in answering && !includeSilent && scan?.modules?.any { it.name == m.label } == true }
        // Until a module has been read it may not be in this car at all, so those wait behind a button.
        val unseen = if (otherCar) emptyList() else neverReadModules(listed, scan, scanHistory, vin, unresponsiveModules)
        val shownModules = when {
            // Another car's scan is only for looking at: just what was read then, with nothing to press.
            otherCar -> (listOf(DtcViewModel.ENGINE) + otherModules).filter { m -> scan?.modules?.any { it.name == m.label } == true }
            showUnseen -> listed
            else -> listed - unseen.toSet()
        }
        SectionCard(
            icon = Icons.Outlined.Search,
            title = "Faults",
            summary = scanStatus ?: scan?.let { "${it.totalCodes} code(s) \u00B7 ${formatTime(it.timeMs)}" } ?: "Read every module, or one at a time",
            expanded = scanExpanded,
            onToggle = { scanExpanded = !scanExpanded },
            info = "Scan all reads the engine and ${scanModules.size} other module(s). Read on a row reads just that module. " +
                "Live data pauses while either runs.\n\n" +
                "Scans are kept per car: this page shows the latest for the car on the dashboard, and Earlier scans has the rest.",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = { viewModel.launch { scanAll(scanModules, vin, odometerKm, nowMs(), withIds) } }, enabled = !busy) { Text("Scan all") }
                OutlinedButton(
                    onClick = { clearAllAsked = true },
                    enabled = !busy && !otherCar && withCodes.isNotEmpty(),
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Clear all") }
                if (scan != null && onShareText != null) {
                    OutlinedButton(
                        onClick = {
                            if (scanIds.isNotEmpty()) shareAsked = true
                            else scan?.let { onShareText(it.toText(formatTime(it.timeMs), formatTime)) }
                        },
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text("Share") }
                }
            }
            ToggleRow("Include modules that didn't answer before (slower)", includeSilent) { includeSilent = it }
            ToggleRow("Also read part and software numbers (slower)", withIds) { withIds = it }
            val report = scan
            // New codes are judged against the full scan before this one.
            val older = report?.let { r -> scanHistory.filter { it.vin == r.vin && it.timeMs < r.timeMs && !it.partial } }.orEmpty()
            val previousKeys = older.firstOrNull()?.codeKeys()
            if (report != null) {
                Text(
                    (if (report.partial) "First read " else "Last full scan ") + formatTime(report.timeMs) +
                        (report.odometerKm?.let { " at %,d km".format(it) } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (picked != null && report != ownLatest) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (otherCar) "Another car: ${scanCarName(report)}" else "An earlier scan",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { viewModel.showScan(null) }) { Text("Back to latest") }
                    }
                }
            }
            for (option in shownModules) {
                val entry = report?.modules?.firstOrNull { it.name == option.label }
                val open = option.label in openRows
                androidx.compose.material3.HorizontalDivider(Modifier.padding(top = 6.dp))
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = entry != null || viewModel.canReadIds(option)) {
                        openRows = if (open) openRows - option.label else openRows + option.label
                    }.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            when {
                                working == option.label -> "Working\u2026"
                                entry == null -> "Not read yet"
                                !entry.answered -> "Didn't answer"
                                entry.error != null -> entry.error!!
                                entry.codes.isEmpty() -> "No codes"
                                else -> "${entry.codes.size} code(s)"
                            } + (entry?.let { " \u00B7 ${formatTime(it.readAtMs ?: report.timeMs)}" } ?: ""),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (entry?.codes?.isNotEmpty() == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!otherCar) TextButton(onClick = { viewModel.launch { readModule(option, vin, odometerKm, nowMs()) } }, enabled = !busy) { Text("Read") }
                    if (!otherCar && entry?.codes?.isNotEmpty() == true) {
                        TextButton(onClick = { pendingClear = option to entry.codes.size }, enabled = !busy) { Text("Clear") }
                    }
                }
                clearOutcomes[option.label]?.takeUnless { otherCar }?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (open && entry == null) {
                    Text("No codes read yet", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 12.dp))
                }
                if (open && entry != null) {
                    entry.clearedAtMs?.let { at ->
                        Text(
                            "Cleared ${formatTime(at)}; before that: " + entry.clearedCodes.joinToString(" ") { it.code }.ifEmpty { "no codes" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                    for (code in entry.codes) {
                        val key = "${option.label}|${code.code}"
                        ScanCodeRow(
                            code = code,
                            note = when {
                                previousKeys == null -> null
                                key !in previousKeys -> "New since the last scan"
                                else -> "Also in ${older.count { key in it.codeKeys() }} earlier scan(s)"
                            },
                        )
                    }
                }
                if (open && viewModel.canReadIds(option)) {
                    val ids = (if (otherCar) scanIds else carIds).firstOrNull { it.name == option.label }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
                        Text(
                            ids?.let { "Part numbers \u00B7 ${formatTime(it.readAtMs)}" } ?: "Part numbers not read yet",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (!otherCar) TextButton(onClick = { viewModel.launch { readModuleIds(option, vin, nowMs()) } }, enabled = !busy) {
                            Text(if (ids == null) "Read IDs" else "Read again")
                        }
                    }
                    ids?.error?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                    }
                    ids?.fields?.forEach { field ->
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp)) {
                            Text(field.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                            Text(field.value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.6f))
                        }
                    }
                }
            }
            if (unseen.isNotEmpty()) {
                TextButton(onClick = { showUnseen = !showUnseen }) {
                    Text(if (showUnseen) "Hide modules not read yet" else "Show all (${unseen.size} not read yet)")
                }
            }
            if (scanHistory.any { it != scan }) {
                TextButton(onClick = { earlierOpen = true }) { Text("Earlier scans (${scanHistory.size})") }
            }
        }

        if (faultHistory.isNotEmpty()) {
            SectionCard(
                icon = Icons.Outlined.History,
                title = "Fault history",
                summary = "${faultHistory.size} entr${if (faultHistory.size == 1) "y" else "ies"} from the last ECU snapshot",
                expanded = historyExpanded,
                onToggle = { historyExpanded = !historyExpanded },
            ) {
                Text(
                    "Faults the engine ECU recorded, with the odometer reading at the time.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                faultHistory.forEach { entry ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(entry.code, style = MaterialTheme.typography.titleSmall)
                        Text(
                            com.suzukiscope.core.dtc.DtcDescriptions.describe(entry.code) ?: "No description in the Suzuki list",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            entry.odometerKm.let { setAt ->
                                when {
                                    setAt == null -> "Freeze-frame slot, no odometer recorded"
                                    odometerKm != null && odometerKm >= setAt ->
                                        "Set at %,d km (%,d km ago)".format(setAt, odometerKm - setAt)
                                    else -> "Set at %,d km".format(setAt)
                                }
                            } + " \u00B7 table ${entry.source}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        }
        if (shownPage == DiagnosticsPage.VEHICLE) {
        vehicleTools()
        SectionCard(
            icon = Icons.Outlined.Bolt,
            title = "Output tests",
            summary = "Switch lamps, fans, pumps and injectors briefly",
            expanded = true,
            onToggle = null,
        ) {
            Button(onClick = onOpenOutputs, modifier = Modifier.padding(top = 8.dp)) { Text("Open") }
        }
        }
    }
    }
}

/** The Diagnostics sub-tabs. */
enum class DiagnosticsPage(val title: String) { FAULTS("Faults"), VEHICLE("Vehicle"), DRIVES("Drives"), FUEL("Fuel") }

/** Shared "clear engine codes" confirmation, with an opt-out snapshot checkbox; used from both the DTC tab and the AA dashboard's quick action. */
@Composable
internal fun ClearCodesDialog(onDismiss: () -> Unit, onConfirm: (snapshotFirst: Boolean) -> Unit) {
    var snapshotFirst by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear engine codes?") },
        text = {
            Column {
                Text(
                    "Clearing also erases freeze-frame data and resets the readiness monitors, which then need a " +
                        "full drive cycle before an emissions or roadworthy test will pass. Codes for faults that " +
                        "are still present will come back.",
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Checkbox(checked = snapshotFirst, onCheckedChange = { snapshotFirst = it })
                    Text("Save an ECU snapshot first")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(snapshotFirst) }) { Text("Clear codes") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Confirms clearing every module that showed codes, listing them, with the engine's snapshot option. */
@Composable
private fun ClearAllDialog(
    modules: List<Pair<String, Int>>,
    includesEngine: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (snapshotFirst: Boolean) -> Unit,
) {
    var snapshotFirst by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear codes in ${modules.size} module(s)?") },
        text = {
            Column {
                Text(modules.joinToString(", ") { (name, count) -> "$name ($count)" }, style = MaterialTheme.typography.titleSmall)
                Text(
                    "Each module is cleared and read again in turn, which takes a few seconds each. Codes for faults that " +
                        "are still present will come back." +
                        if (includesEngine) " Clearing the engine also erases freeze-frame data and resets the readiness monitors." else "",
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (includesEngine) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Checkbox(checked = snapshotFirst, onCheckedChange = { snapshotFirst = it })
                        Text("Save an ECU snapshot first")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(snapshotFirst) }) { Text("Clear all") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One code in a scan: code, description, plain status and whether it's new since the previous scan. */
@Composable
private fun ScanCodeRow(code: com.suzukiscope.core.dtc.ScanCode, note: String?) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp, bottom = 4.dp)) {
        Text(code.code, style = MaterialTheme.typography.bodyMedium)
        Text(code.description ?: "No description in the Suzuki list", style = MaterialTheme.typography.bodySmall)
        val details = listOfNotNull(code.status?.let { com.suzukiscope.core.dtc.plainDtcStatus(it) }, note)
        if (details.isNotEmpty()) {
            Text(details.joinToString(" \u00B7 "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The scans kept on the phone: tap one to show it, or delete it. */
@Composable
private fun EarlierScansDialog(
    scans: List<com.suzukiscope.core.dtc.DtcScanReport>,
    current: com.suzukiscope.core.dtc.DtcScanReport?,
    formatTime: (Long) -> String,
    carName: (com.suzukiscope.core.dtc.DtcScanReport) -> String,
    onShow: (com.suzukiscope.core.dtc.DtcScanReport) -> Unit,
    onDelete: (com.suzukiscope.core.dtc.DtcScanReport) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Earlier scans") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for (report in scans) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onShow(report) }.padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                formatTime(report.timeMs) + if (report == current) " (shown)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "${carName(report)} \u00B7 ${report.totalCodes} code(s)" + (report.odometerKm?.let { " \u00B7 %,d km".format(it) } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        TextButton(onClick = { onDelete(report) }) { Text("Delete") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
