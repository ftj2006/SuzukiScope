package com.suzukiscope.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.field.Transmission
import com.suzukiscope.core.fuel.FuelRefill
import com.suzukiscope.core.fuel.averageLitresPer100Km

/** Engine (and automatic gearbox) snapshots and the power reference, on the Diagnostics "Vehicle" page. */
@Composable
internal fun EcuToolsSection(viewModel: DashboardViewModel) {
    val vehicleProtocol by viewModel.vehicleProtocol.collectAsState()
    if (vehicleProtocol != Elm327Protocol.CAN_11BIT_500K) return
    val transmission by viewModel.transmission.collectAsState()
    val isAutomatic = transmission == Transmission.AUTOMATIC
    val powerReferenceStatus by viewModel.powerReferenceStatus.collectAsState()
    val usingBoosterReference by viewModel.usingBoosterReference.collectAsState()
    val status by viewModel.fieldProbeStatus.collectAsState()
    var resetAsked by remember { mutableStateOf(false) }
    if (resetAsked) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { resetAsked = false },
            title = { Text("Reset power reference?") },
            text = { Text("What has been learned for this car is cleared. This can't be undone; Export first to keep a copy.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { resetAsked = false; viewModel.resetPowerReference() }) { Text("Reset") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { resetAsked = false }) { Text("Cancel") } },
        )
    }
    SectionCard(
        icon = Icons.Outlined.Memory,
        title = "Engine ECU tools",
        summary = if (isAutomatic) "Snapshots, power reference" else "Snapshot, power reference",
        // Always open: with module identity on Faults, this and Output tests are all the Vehicle page holds.
        expanded = true,
        onToggle = null,
    ) {
        Text(
            "Engine running; live data pauses while these run.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        SettingRow("Save every ECU table to a file") {
            SmallAction("Snapshot") { viewModel.launch { saveEcuSnapshot() } }
        }
        if (isAutomatic) {
            SettingRow("Save every gearbox table to a file (in P, up to 4 min)") {
                SmallAction("Snapshot") { viewModel.launch { saveGearboxSnapshot() } }
            }
        }
        Text(powerReferenceStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            usingBoosterReference?.let { usingBooster ->
                SmallAction(if (usingBooster) "Use learned" else "Use booster") { viewModel.setBoosterReference(!usingBooster) }
            }
            SmallAction("Export") { viewModel.exportPowerReferences() }
            SmallAction("Reset") { resetAsked = true }
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** The Diagnostics "Fuel" page: the last tank, the average, every refill and the CSV to share. */
@Composable
internal fun FuelPage(
    refills: List<FuelRefill>,
    formatTime: (Long) -> String,
    onShare: (() -> Unit)?,
    onPumpLitres: (timeMs: Long, litres: Double?) -> Unit,
) {
    var editing by remember { mutableStateOf<FuelRefill?>(null) }
    val average = refills.averageLitresPer100Km()
    SectionCard(
        icon = Icons.Outlined.LocalGasStation,
        title = "Fuel",
        summary = refills.lastOrNull()?.let { tankEconomy(it) } ?: "No refills recorded yet",
        expanded = true,
        onToggle = null,
        info = "Estimated from the fuel level when the app next connects, so judge it over several tanks. " +
            "Top-ups under about 5 L are not counted. Tap a refill to enter the litres from the pump.",
    ) {
        average?.let {
            val tanks = refills.count { refill -> refill.litresPer100Km != null }
            Text(
                "Average: %.1f L/100 km (%.1f km/L) over %d tank(s)".format(it, 100 / it, tanks),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (refills.isEmpty()) {
            Text(
                "Refills appear here after you fill up",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (refills.isNotEmpty() && onShare != null) {
            Button(onClick = onShare, modifier = Modifier.padding(top = 8.dp)) { Text("Share CSV") }
        }
        refills.asReversed().forEach { refill ->
            HorizontalDivider(Modifier.padding(top = 6.dp))
            Column(Modifier.fillMaxWidth().clickable { editing = refill }.padding(top = 6.dp)) {
                Text(formatTime(refill.timeMs), style = MaterialTheme.typography.titleSmall)
                Text(refillTitle(refill), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                refill.litresPer100Km?.let {
                    Text("%.1f L/100 km over %,d km before this".format(it, refill.tankKm), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    editing?.let { refill ->
        PumpLitresDialog(
            refill = refill,
            onSave = { litres -> onPumpLitres(refill.timeMs, litres); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun PumpLitresDialog(refill: FuelRefill, onSave: (Double?) -> Unit, onDismiss: () -> Unit) {
    var text by remember(refill) { mutableStateOf(refill.pumpLitres?.toString().orEmpty()) }
    val litres = parsePumpLitres(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Litres from the pump") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Litres") },
                supportingText = { Text("Estimate: about %.0f L".format(refill.litresAfter - refill.litresBefore)) },
                isError = text.isNotBlank() && litres == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(litres) }, enabled = litres != null) { Text("Save") } },
        dismissButton = {
            if (refill.pumpLitres != null) TextButton(onClick = { onSave(null) }) { Text("Use estimate") }
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
