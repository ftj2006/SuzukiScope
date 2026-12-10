package com.suzukiscope.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzukiscope.core.drive.Pull
import com.suzukiscope.core.drive.PullLog

/** "6.8 s" for a timed run. */
internal fun runSeconds(ms: Long): String = "%.1f s".format(ms / 1000.0)

/** One line about a run: peaks and any times, all estimated. */
internal fun runSummary(pull: Pull): String = listOfNotNull(
    pull.peakPowerKw?.let { "%.0f kW".format(it) },
    pull.peakTorqueNm?.let { "%.0f Nm".format(it) },
    pull.zeroTo100Ms?.let { "0-100 ${runSeconds(it)}" },
    pull.eightyTo120Ms?.let { "80-120 ${runSeconds(it)}" },
    pull.gears.takeIf { it.isNotEmpty() }?.let { gears -> "gear " + gears.joinToString("-") },
).joinToString(" · ")

/**
 * The Diagnostics "Drives" page's recorded runs: this car's recent pulls and best, drawn like a dyno sheet, with runs
 * imported from other phones to compare against.
 */
@Composable
internal fun RecordedRunsSection(
    log: PullLog,
    vin: String?,
    formatTime: (Long) -> String,
    onShare: ((Pull) -> Unit)?,
    onImport: (() -> Unit)?,
    onRemoveImported: (Pull) -> Unit,
    onReset: () -> Unit,
    /** A car's name by tag (its friendly name, else the tag), for comparing against other cars' best runs. */
    carName: (String) -> String = { it },
) {
    val mine = vin?.let { log.recentFor(it) }.orEmpty()
    val best = vin?.let { log.bestFor(it) }
    val bestLaunch = vin?.let { log.bestZeroTo100For(it) }
    var selected by remember(vin) { mutableStateOf(mine.firstOrNull() ?: best) }
    var compare by remember(vin) { mutableStateOf<Pull?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    SectionCard(
        icon = Icons.Outlined.ShowChart,
        title = "Recorded runs",
        summary = listOfNotNull(
            best?.peakPowerKw?.let { "Best %.0f kW".format(it) },
            bestLaunch?.zeroTo100Ms?.let { "0-100 ${runSeconds(it)}" },
        ).joinToString(" · ").ifEmpty { "Full-pedal runs are recorded on their own" },
        expanded = true,
        onToggle = null,
    ) {
        Text(
            "Recorded whenever the pedal is held down, through gear changes; a standing start also times 0-100 km/h. " +
                "Power, torque and times are estimates from air flow and road speed. Runs shared from another phone " +
                "are imported under the car they came from.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        selected?.let { run ->
            DynoGraph(run, compare, Modifier.fillMaxWidth().height(220.dp).padding(top = 8.dp))
            Text(
                (run.label?.let { "$it · " } ?: "") + formatTime(run.startMs) + " · " + runSummary(run),
                style = MaterialTheme.typography.labelMedium,
            )
            compare?.let {
                Text(
                    "Dashed: " + (it.label ?: carName(com.suzukiscope.core.session.carTag(it.vin))) + " · " + runSummary(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val tag = vin?.let { com.suzukiscope.core.session.carTag(it) }
            val otherCars = log.best.filter { com.suzukiscope.core.session.carTag(it.vin) != tag }
            val choices = listOfNotNull(best?.takeIf { it != run }) + otherCars + log.imported.filter { it != run }
            if (choices.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = compare == null, onClick = { compare = null }, label = { Text("No compare") })
                    choices.forEach { other ->
                        FilterChip(
                            selected = compare == other,
                            onClick = { compare = other },
                            label = {
                                Text(other.label ?: if (other in otherCars) carName(com.suzukiscope.core.session.carTag(other.vin)) + " best" else "Best")
                            },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (onShare != null && run.label == null) SmallAction("Share") { onShare(run) }
                if (run.label != null) SmallAction("Remove") { onRemoveImported(run); selected = mine.firstOrNull() ?: best }
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            onImport?.let { SmallAction("Import runs") { it() } }
            if (mine.isNotEmpty()) SmallAction("Reset") { confirmReset = true }
        }
        val rows = buildList {
            best?.let { add("Best" to it) }
            bestLaunch?.takeIf { it != best }?.let { add("Best 0-100" to it) }
            mine.forEach { add(formatTime(it.startMs) to it) }
            log.imported.forEach { add((it.label ?: it.vin) + " · " + formatTime(it.startMs) to it) }
        }
        rows.forEach { (title, run) ->
            HorizontalDivider(Modifier.padding(top = 6.dp))
            Column(Modifier.fillMaxWidth().clickable { selected = run }.padding(top = 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (run == selected) MaterialTheme.colorScheme.primary else Color.Unspecified)
                Text(runSummary(run), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset recorded runs?") },
            text = { Text("This car's runs and best times are deleted from this phone. Imported runs stay.") },
            confirmButton = { TextButton(onClick = { onReset(); confirmReset = false; selected = null }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Power (amber, left scale) and torque (blue, right scale) against rpm, like a dyno sheet. Each gear is its own line, so
 * a run through the gears doesn't join across a change. [compare] is drawn dashed behind.
 */
@Composable
internal fun DynoGraph(run: Pull, compare: Pull?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(fontSize = 10.sp, color = Color(0xFFBDBDBD))
    Canvas(modifier) {
        val all = run.points + compare?.points.orEmpty()
        val rpmMin = ((all.minOfOrNull { it.rpm } ?: 1000.0) / 500).toInt() * 500.0
        val rpmMax = (((all.maxOfOrNull { it.rpm } ?: 6500.0) / 500).toInt() + 1) * 500.0
        val kwMax = ((all.mapNotNull { it.powerKw }.maxOrNull() ?: 100.0) / 20 + 1).toInt() * 20.0
        val nmMax = ((all.mapNotNull { it.torqueNm }.maxOrNull() ?: 200.0) / 50 + 1).toInt() * 50.0
        val left = 34f
        val right = size.width - 38f
        val bottom = size.height - 18f
        fun x(rpm: Double) = (left + (right - left) * ((rpm - rpmMin) / (rpmMax - rpmMin))).toFloat()
        fun yKw(kw: Double) = (bottom - bottom * (kw / kwMax)).toFloat()
        fun yNm(nm: Double) = (bottom - bottom * (nm / nmMax)).toFloat()
        val grid = Color(0xFF3A3A3A)
        for (i in 0..4) {
            val y = bottom * i / 4
            drawLine(grid, Offset(left, y), Offset(right, y))
            drawText(measurer, "%.0f".format(kwMax * (4 - i) / 4), Offset(0f, y - 6f), axisStyle.copy(color = POWER_COLOR))
            drawText(measurer, "%.0f".format(nmMax * (4 - i) / 4), Offset(right + 4f, y - 6f), axisStyle.copy(color = TORQUE_COLOR))
        }
        var rpm = rpmMin
        while (rpm <= rpmMax) {
            drawLine(grid, Offset(x(rpm), 0f), Offset(x(rpm), bottom))
            if ((rpm.toInt() / 500) % 2 == 0) drawText(measurer, "%.0f".format(rpm / 1000) + "k", Offset(x(rpm) - 8f, bottom + 2f), axisStyle)
            rpm += 500
        }
        compare?.let { other ->
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            curves(other, { it.powerKw?.let(::yKw) }, ::x, POWER_COLOR.copy(alpha = 0.6f), dash)
            curves(other, { it.torqueNm?.let(::yNm) }, ::x, TORQUE_COLOR.copy(alpha = 0.6f), dash)
        }
        curves(run, { it.powerKw?.let(::yKw) }, ::x, POWER_COLOR, null)
        curves(run, { it.torqueNm?.let(::yNm) }, ::x, TORQUE_COLOR, null)
        // Where a standing start passed 100 km/h.
        run.hundredAtMs?.let { at ->
            run.points.minByOrNull { kotlin.math.abs(it.tMs - at) }?.let { point ->
                val px = x(point.rpm)
                drawLine(Color.White.copy(alpha = 0.7f), Offset(px, 0f), Offset(px, bottom), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
                drawText(measurer, "100 km/h", Offset(px + 3f, 2f), axisStyle.copy(color = Color.White))
            }
        }
    }
}

private fun DrawScope.curves(
    run: Pull,
    y: (com.suzukiscope.core.drive.PullPoint) -> Float?,
    x: (Double) -> Float,
    color: Color,
    effect: PathEffect?,
) {
    var path: Path? = null
    var previous: com.suzukiscope.core.drive.PullPoint? = null
    fun flush() { path?.let { drawPath(it, color, style = Stroke(width = 4f, pathEffect = effect)) }; path = null }
    for (point in run.points) {
        val py = y(point) ?: continue
        // A new gear, or rpm falling, starts a new line.
        if (previous != null && (point.gear != previous.gear || point.rpm < previous.rpm)) flush()
        val p = path
        if (p == null) path = Path().apply { moveTo(x(point.rpm), py) } else p.lineTo(x(point.rpm), py)
        previous = point
    }
    flush()
}
