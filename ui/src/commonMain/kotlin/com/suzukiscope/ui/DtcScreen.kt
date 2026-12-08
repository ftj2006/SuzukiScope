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
import com.suzukiscope.core.dtc.toReportText
import com.suzukiscope.core.ecu.EcuTables

/**
 * Fault codes: the engine ECU (read every way it might answer, with a confirmed clear), the stored
 * fault history from the last ECU snapshot, and the other modules found in the field catalogue.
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
    /** The Fuel page; null (fuel tracking off) hides its sub-tab. */
    fuelPage: (@Composable () -> Unit)? = null,
) {
    val scan by viewModel.scan.collectAsState()
    val scanStatus by viewModel.scanStatus.collectAsState()
    val scanHistory by viewModel.scanHistory.collectAsState()
    var scanExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var includeSilent by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var earlierOpen by remember { mutableStateOf(false) }
    val clearOutcomes by viewModel.clearOutcomes.collectAsState()
    /** The module waiting for the user to confirm a clear, with how many codes it showed. */
    var pendingClear by remember { mutableStateOf<Pair<ModuleOption, Int>?>(null) }
    val busy by viewModel.busy.collectAsState()
    val engineResults by viewModel.engineResults.collectAsState()
    val engineStatus by viewModel.engineStatus.collectAsState()
    val codes by viewModel.codes.collectAsState()
    val status by viewModel.status.collectAsState()
    val unresponsiveModules by viewModel.unresponsiveModules.collectAsState()
    val probeStatus by viewModel.probeStatus.collectAsState()
    var engineExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var historyExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var modulesExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var idsExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val moduleIds by viewModel.moduleIds.collectAsState()
    val moduleIdStatus by viewModel.moduleIdStatus.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var showUnresponsive by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // The engine has its own card; on CAN the catalogue's engine entry is the same ECU.
    val otherModules = moduleOptions.filterNot { it.isCan && it.targetAddress == DtcSession.ENGINE_ECU }
    val answering = otherModules.filter { DtcViewModel.moduleKey(it) !in unresponsiveModules }
    val visibleModules = if (showUnresponsive) otherModules else answering
    var selectedIndex by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    val selected = visibleModules.getOrNull(selectedIndex)

    if (confirmClear) {
        ClearCodesDialog(
            onDismiss = { confirmClear = false },
            onConfirm = { snapshotFirst -> confirmClear = false; viewModel.launch { clearEngine(snapshotFirst) } },
        )
    }

    pendingClear?.let { (module, count) ->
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
                    viewModel.launch { clearModule(module) }
                }) { Text("Clear codes") }
            },
            dismissButton = { TextButton(onClick = { pendingClear = null }) { Text("Cancel") } },
        )
    }
    if (earlierOpen) {
        EarlierScansDialog(
            scans = scanHistory,
            current = scan,
            formatTime = formatTime,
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
            Tab(selected = entry == shownPage, onClick = { onPageChange(entry) }, text = { Text(entry.title) })
        }
    }
    val scroll = androidx.compose.runtime.key(shownPage) { rememberScrollState() }
    Column(Modifier.fillMaxWidth().weight(1f).padding(12.dp).verticalScroll(scroll)) {
        if (shownPage == DiagnosticsPage.FUEL) fuelPage?.invoke()
        if (shownPage == DiagnosticsPage.FAULTS) {
        // Whole-car scan first: the one button most visits need.
        val scanModules = (if (includeSilent) otherModules else answering)
        SectionCard(
            icon = Icons.Outlined.Search,
            title = "Full scan",
            summary = scanStatus ?: scan?.let { "${it.totalCodes} code(s) \u00B7 ${formatTime(it.timeMs)}" } ?: "Read every module in one go",
            expanded = scanExpanded,
            onToggle = { scanExpanded = !scanExpanded },
        ) {
            Text(
                "Reads the engine and ${scanModules.size} other module(s)${if (includeSilent) "" else " that answer on this car"}. Live data pauses while it runs.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            ToggleRow("Include modules that didn't answer before (slower)", includeSilent) { includeSilent = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { viewModel.launch { scanAll(scanModules, vin, odometerKm, nowMs()) } },
                    enabled = !busy,
                ) { Text("Scan all modules") }
                if (scan != null && onShareText != null) {
                    OutlinedButton(
                        onClick = { scan?.let { onShareText(it.toText(formatTime(it.timeMs))) } },
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text("Share report") }
                }
            }
            scan?.let { report ->
                // Compared with the scan before it, so a code can be marked new.
                val older = scanHistory.filter { it.timeMs < report.timeMs }
                val previousKeys = older.firstOrNull()?.codeKeys()
                Text(
                    "Scan of ${formatTime(report.timeMs)}" + (report.odometerKm?.let { " at %,d km".format(it) } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                for (module in report.modules) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(module.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            when {
                                !module.answered -> "Didn't answer"
                                module.error != null -> module.error!!
                                module.codes.isEmpty() -> "No codes"
                                else -> "${module.codes.size} code(s)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (module.codes.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (module.codes.isNotEmpty()) {
                        // Engine codes go through the engine's own clear (with the snapshot option); others one module at a time.
                        val option = otherModules.firstOrNull { it.label == module.name }
                        if (module.name == "Engine" || option != null) {
                            TextButton(
                                onClick = { if (option == null) confirmClear = true else pendingClear = option to module.codes.size },
                                enabled = !busy,
                            ) { Text("Clear ${module.name} codes") }
                        }
                    }
                    clearOutcomes[module.name]?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    for (code in module.codes) {
                        val key = "${module.name}|${code.code}"
                        val seenBefore = older.count { key in it.codeKeys() }
                        ScanCodeRow(
                            code = code,
                            note = when {
                                previousKeys == null -> null
                                key !in previousKeys -> "New since the last scan"
                                else -> "Also in $seenBefore earlier scan(s)"
                            },
                        )
                    }
                }
                if (scanHistory.size > 1) {
                    TextButton(onClick = { earlierOpen = true }) { Text("Earlier scans (${scanHistory.size})") }
                }
            }
        }

        val engineCodeCount = engineResults?.sumOf { it.codes.size }
        SectionCard(
            icon = Icons.Outlined.Warning,
            title = "Engine",
            summary = if (engineCodeCount == null) engineStatus else "$engineCodeCount code(s) \u00B7 $engineStatus",
            expanded = engineExpanded,
            onToggle = { engineExpanded = !engineExpanded },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = { viewModel.launch { readEngine() } }, enabled = !busy) { Text("Read codes") }
                OutlinedButton(
                    onClick = { confirmClear = true },
                    enabled = !busy && engineResults != null,
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Clear codes") }
            }
            engineResults?.forEach { result ->
                SubHeading(result.source.label + if (result.error == null) " (${result.codes.size})" else "")
                val error = result.error
                when {
                    error != null -> Text(error.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall)
                    result.codes.isEmpty() -> Text("None", style = MaterialTheme.typography.bodySmall)
                    else -> result.codes.forEach { CodeRow(it) }
                }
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

        SectionCard(
            icon = Icons.Outlined.Memory,
            title = "Other modules",
            summary = "${answering.size} of ${otherModules.size} answering",
            expanded = modulesExpanded,
            onToggle = { modulesExpanded = !modulesExpanded },
        ) {
            ActionRow("Try every module to find which ones answer on this car", "Scan modules", enabled = !busy) {
                viewModel.launch { probeModules(otherModules) }
            }
            probeStatus?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            ToggleRow("Show ${otherModules.size - answering.size} module(s) that didn't answer", showUnresponsive) {
                showUnresponsive = it
                selectedIndex = 0
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                OutlinedButton(onClick = { menuOpen = true }, enabled = visibleModules.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text(selected?.label ?: "No answering modules \u2014 scan first")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                        visibleModules.forEachIndexed { index, option ->
                            DropdownMenuItem(text = { Text(option.label) }, onClick = { selectedIndex = index; menuOpen = false; viewModel.forgetModuleCodes() })
                        }
                    }
                }
                Button(
                    onClick = { selected?.let { viewModel.launch { readCodes(it.targetAddress, it.isFunctionalAddress, it.isCan) } } },
                    enabled = !busy && selected != null,
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Read") }
            }
            if (selected != null && codes.isNotEmpty()) {
                OutlinedButton(
                    onClick = { pendingClear = selected to codes.size },
                    enabled = !busy,
                    modifier = Modifier.padding(top = 4.dp),
                ) { Text("Clear ${selected.label} codes") }
            }
            Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
            codes.forEach { CodeRow(it) }
        }

        }
        if (shownPage == DiagnosticsPage.VEHICLE) {
        SectionCard(
            icon = Icons.Outlined.Info,
            title = "Module identity",
            summary = moduleIdStatus ?: "Part and software numbers",
            expanded = idsExpanded,
            onToggle = { idsExpanded = !idsExpanded },
        ) {
            Text(
                "Reads each module's part, software and calibration numbers. Shows whether a module has been replaced or " +
                    "reprogrammed, and lets you compare cars. Live data pauses while it runs.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Button(onClick = { viewModel.launch { readModuleIds(answering) } }, enabled = !busy) { Text("Read module IDs") }
                val ids = moduleIds
                if (ids != null && onShareText != null) {
                    OutlinedButton(
                        onClick = { onShareText(ids.toReportText("SuzukiScope module identity" + (vin?.let { " \u00B7 $it" } ?: ""))) },
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text("Share") }
                }
            }
            moduleIds?.forEach { module ->
                Text(
                    "${module.name} (0x%03X)".format(module.address),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                val rows = module.shown
                when {
                    module.error != null -> Text(module.error.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    rows.isEmpty() -> Text("No identification", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for ((label, value) in rows) {
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.6f))
                    }
                }
            }
        }
        vehicleTools()
        OutlinedButton(onClick = onOpenOutputs, modifier = Modifier.fillMaxWidth()) { Text("Output tests") }
        }
    }
    }
}

/** The Diagnostics sub-tabs. */
enum class DiagnosticsPage(val title: String) { FAULTS("Faults"), VEHICLE("Vehicle"), FUEL("Fuel") }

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

@Composable
private fun CodeRow(code: DtcCode) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(code.code, style = MaterialTheme.typography.titleSmall)
        Text(code.description ?: "No description in the Suzuki list", style = MaterialTheme.typography.bodySmall)
        code.statusByte?.let { Text(com.suzukiscope.core.dtc.plainDtcStatus(it), style = MaterialTheme.typography.labelSmall) }
    }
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
                                "${report.totalCodes} code(s)" + (report.odometerKm?.let { " \u00B7 %,d km".format(it) } ?: ""),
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
