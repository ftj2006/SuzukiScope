package com.suzukiscope.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.drive.Drive
import com.suzukiscope.core.drive.LastSeen

/** "12.3 km · 25 min", used in the list and the end-of-drive notification. */
fun driveHeadline(drive: Drive): String =
    "%.1f km \u00B7 %d min".format(drive.distanceKm, (drive.durationMs / 60_000L).coerceAtLeast(1))

/** The drive's figures as label and value; anything that wasn't measured is left out. */
fun driveDetails(drive: Drive): List<Pair<String, String>> = listOfNotNull(
    "Peak boost" to "%.2f bar".format(drive.peakBoostBar),
    drive.peakPowerKw?.let { "Peak power (est.)" to "%.0f kW".format(it) },
    "Top speed" to "%.0f km/h".format(drive.maxSpeedKmh),
    drive.maxWaterC?.let { "Highest water" to "%.0f \u00B0C".format(it) },
    drive.maxOilC?.let { "Highest oil" to "%.0f \u00B0C".format(it) },
    drive.fuelUsedLitres?.let { "Fuel used (est.)" to "%.1f L".format(it) },
    drive.powerLossEvents?.let { "Power loss events" to "$it" },
    drive.knockEvents?.let { "Knock events (est.)" to "$it" },
)

/** What the Vehicle section shows about a car: [headline] beside its name, [rows] when opened. */
data class VehicleExtras(val headline: String? = null, val rows: List<Pair<String, String>> = emptyList())

/** The car's saved values; anything not yet known is left out. [drives] are this car's, newest first. */
fun vehicleExtras(
    seen: LastSeen?,
    drives: List<Drive>,
    formatTime: (Long) -> String,
    lastTankLitresPer100Km: Double?,
    faults: String?,
): VehicleExtras {
    val lastPeak = drives.firstOrNull()?.peakPowerKw
    val bestPeak = drives.mapNotNull { it.peakPowerKw }.maxOrNull()
    return VehicleExtras(
        headline = seen?.fuelLitres?.let { "~%.0f L".format(it) },
        rows = listOfNotNull(
            seen?.let { "Last read" to formatTime(it.timeMs) },
            seen?.fuelLitres?.let { "Fuel (est.)" to "%.0f L".format(it) },
            lastTankLitresPer100Km?.let { "Last tank" to "%.1f L/100 km".format(it) },
            lastPeak?.let { "Peak power, last drive (est.)" to "%.0f kW".format(it) },
            bestPeak?.let { "Peak power, best (est.)" to "%.0f kW".format(it) },
            faults?.let { "Faults" to it },
            seen?.batteryVolts?.let { "Battery" to "%.1f V%s".format(it, if (seen.batteryEngineOff) " (engine off)" else " (running)") },
            seen?.longTrimPercent?.let { "Long term trim" to "%+.1f%%".format(it) },
        ),
    )
}

@Composable
internal fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.55f))
    }
}

/** The Diagnostics "Drives" page: this car's drives, newest first. */
@Composable
internal fun DrivesPage(drives: List<Drive>, formatTime: (Long) -> String) {
    if (drives.isEmpty()) {
        Text("No drives yet. One is saved a couple of minutes after the engine is switched off.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    drives.forEach { drive ->
        Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(formatTime(drive.startMs), style = MaterialTheme.typography.titleSmall)
                Text(driveHeadline(drive), style = MaterialTheme.typography.bodyMedium)
                driveDetails(drive).forEach { (label, value) -> DetailRow(label, value) }
            }
        }
    }
}
