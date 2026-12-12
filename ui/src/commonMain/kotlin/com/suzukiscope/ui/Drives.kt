package com.suzukiscope.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.drive.Drive
import com.suzukiscope.core.drive.LastSeen

/** "12.3 km · 25 min", used in the list and the end-of-drive notification. */
fun driveHeadline(drive: Drive): String =
    "%.1f km \u00B7 %d min".format(drive.distanceKm, (drive.durationMs / 60_000L).coerceAtLeast(1))

/**
 * The drive's figures as label and value; anything that wasn't measured is left out. Air-flow fuel is scaled by
 * [fuelCalibration] when refills have calibrated it.
 */
fun driveDetails(drive: Drive, fuelCalibration: com.suzukiscope.core.fuel.FuelCalibration.Calibration? = null): List<Pair<String, String>> = listOfNotNull(
    "Peak boost" to "%.2f bar".format(drive.peakBoostBar),
    drive.peakPowerKw?.let { "Peak power (est.)" to "%.0f kW".format(it) },
    "Top speed" to "%.0f km/h".format(drive.maxSpeedKmh),
    drive.maxWaterC?.let { "Highest water" to "%.0f \u00B0C".format(it) },
    drive.maxOilC?.let { "Highest oil" to "%.0f \u00B0C".format(it) },
    drive.fuelFromAirLitres?.let { "Fuel used (${fuelSource(fuelCalibration)})" to "%.1f L".format(it * (fuelCalibration?.factor ?: 1.0)) },
    drive.litresPer100Km?.let { "Economy (${fuelSource(fuelCalibration)})" to "%.1f L/100 km".format(it * (fuelCalibration?.factor ?: 1.0)) },
    drive.fuelUsedLitres?.let { "Fuel used (tank level)" to "%.1f L".format(it) },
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
            // "(est.)" with the figure, so the labels stay short enough for one line in the pop-up.
            lastPeak?.let { "Peak power, last drive" to "%.0f kW (est.)".format(it) },
            bestPeak?.let { "Peak power, best" to "%.0f kW (est.)".format(it) },
            faults?.let { "Faults" to it },
            seen?.batteryVolts?.let { "Battery" to "%.1f V%s".format(it, if (seen.batteryEngineOff) " (engine off)" else " (running)") },
            seen?.longTrimPercent?.let { "Long term trim" to "%+.1f%%".format(it) },
        ),
    )
}

@Composable
internal fun DetailRow(label: String, value: String, labelShare: Float = 0.45f) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(labelShare).padding(end = 8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f - labelShare))
    }
}

private fun fuelSource(calibration: com.suzukiscope.core.fuel.FuelCalibration.Calibration?) =
    if (calibration == null) "est." else "calibrated, ${calibration.tanks} tank(s)"

/** The Diagnostics "Drives" page: this car's drives, newest first, each opening to its figures. */
@Composable
internal fun DrivesPage(
    drives: List<Drive>,
    expanded: Boolean,
    onToggle: () -> Unit,
    formatTime: (Long) -> String,
    fuelCalibration: com.suzukiscope.core.fuel.FuelCalibration.Calibration? = null,
    /** This car's tanks checked against the recorded drives, newest last; empty without fuel tracking. */
    tanks: List<com.suzukiscope.core.fuel.FuelCalibration.Tank> = emptyList(),
) {
    var open by remember { mutableStateOf(emptySet<Long>()) }
    SectionCard(
        icon = Icons.Outlined.Route,
        title = "Drives",
        summary = if (drives.isEmpty()) "None yet" else "%d drive(s) \u00B7 %.0f km".format(drives.size, drives.sumOf { it.distanceKm }),
        expanded = expanded,
        onToggle = onToggle,
        info = DRIVES_HELP,
    ) {
        tanks.lastOrNull()?.let { tank ->
            Text(
                "Last tank: %.0f%% of its %d km recorded".format(tank.coverage * 100, tank.tankKm) +
                    if (tank.factor == null) " \u00B7 not enough to calibrate fuel" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (drives.isEmpty()) {
            Text(
                "A drive is saved a couple of minutes after the engine is switched off.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        drives.forEachIndexed { index, drive ->
            val isOpen = drive.startMs in open
            if (index > 0) HorizontalDivider(Modifier.padding(top = 6.dp))
            Column(
                Modifier.fillMaxWidth()
                    .clickable { open = if (isOpen) open - drive.startMs else open + drive.startMs }
                    .padding(top = 6.dp),
            ) {
                Text(
                    formatTime(drive.startMs) + (drive.source?.let { " \u00B7 from a $it" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(driveHeadline(drive), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Large text needs a wider label column, or the longest label wraps.
                val labelShare = if (LocalDensity.current.fontScale > 1.15f) 0.62f else 0.52f
                if (isOpen) driveDetails(drive, fuelCalibration).forEach { (label, value) -> DetailRow(label, value, labelShare) }
            }
            // The list is newest first, so the drive after this one in the list came before it.
            drives.getOrNull(index + 1)?.let { older -> com.suzukiscope.core.drive.unrecordedKmBetween(older, drive) }?.let { km ->
                Text(
                    "\u26A0 About $km km driven before this weren't recorded",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private const val DRIVES_HELP =
    "A drive runs from the engine starting until it has been off (or the adapter out of reach) for two minutes. " +
        "Drives rebuilt from older raw logs are marked.\n\n" +
        "Fuel used (est.) and Economy (est.) are worked out from air flow, the air the engine takes in. With fuel " +
        "tracking on, refills calibrate them against whole tanks and they say \"calibrated\" instead. A tank counts " +
        "when at least 90% of its distance was recorded.\n\n" +
        "Fuel used (tank level) is the drop in the fuel gauge's reading, which is rough on short drives.\n\n" +
        "Distance driven without the app is marked between drives, from the odometer."
