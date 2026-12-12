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
import androidx.compose.material.icons.automirrored.outlined.ShowChart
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

/** Which of the Drives page's cards are folded, kept with Configure's own folds. */
internal const val RUNS_FOLD = "page:runs"
internal const val DRIVES_FOLD = "page:drives"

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
    expanded: Boolean,
    onToggle: () -> Unit,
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
        icon = Icons.AutoMirrored.Outlined.ShowChart,
        title = "Recorded runs",
        summary = listOfNotNull(
            best?.peakPowerKw?.let { "Best %.0f kW".format(it) },
            bestLaunch?.zeroTo100Ms?.let { "0-100 ${runSeconds(it)}" },
        ).joinToString(" · ").ifEmpty { "Full-pedal runs are recorded on their own" },
        expanded = expanded,
        onToggle = onToggle,
        info = "A run is recorded whenever the pedal is held down, through gear changes. A standing start also times " +
            "0-100 km/h from the car moving off, marked on the graph; it counts when the pedal is fully down within 5 seconds.\n\nPower, torque and times are estimates from air flow and road speed.\n\n" +
            "By speed shows the run as driven, one line through the gears; by rpm shows each gear as its own curve, like " +
            "a dyno sheet. A run through several gears opens by speed.\n\n" +
            "Tap a run to graph it, and pick another to compare (dashed). Share saves a run file another phone can " +
            "import; imported runs go under the car they came from.",
    ) {
        selected?.let { run ->
            // Speed suits a run through the gears (one line, as driven); rpm a run in one gear (the engine's curve).
            var bySpeed by remember(run) { mutableStateOf(run.gears.size > 1) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !bySpeed, onClick = { bySpeed = false }, label = { Text("By rpm") })
                FilterChip(selected = bySpeed, onClick = { bySpeed = true }, label = { Text("By speed") })
            }
            DynoGraph(run, compare, bySpeed, Modifier.fillMaxWidth().height(220.dp).padding(top = 4.dp))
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
internal fun DynoGraph(run: Pull, compare: Pull?, bySpeed: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(fontSize = 10.sp, color = Color(0xFFBDBDBD))
    Canvas(modifier) {
        val all = run.points + compare?.points.orEmpty()
        // Along the bottom: rpm (each gear its own line, like a dyno sheet) or road speed (the run as driven).
        val xOf: (com.suzukiscope.core.drive.PullPoint) -> Double = if (bySpeed) { p -> p.speedKmh } else { p -> p.rpm }
        val step = if (bySpeed) 10.0 else 500.0
        val xMin = if (bySpeed) ((all.minOfOrNull(xOf) ?: 0.0) / 20).toInt() * 20.0 else ((all.minOfOrNull(xOf) ?: 1000.0) / step).toInt() * step
        val xMax = (((all.maxOfOrNull(xOf) ?: if (bySpeed) 160.0 else 6500.0) / step).toInt() + 1) * step
        val kwMax = ((all.mapNotNull { it.powerKw }.maxOrNull() ?: 100.0) / 20 + 1).toInt() * 20.0
        val nmMax = ((all.mapNotNull { it.torqueNm }.maxOrNull() ?: 200.0) / 50 + 1).toInt() * 50.0
        // Margins sized from the labels themselves (pixels differ by screen density), so the axes are never cut off.
        val label = measurer.measure("000", axisStyle).size
        val left = label.width + 6f
        val right = size.width - label.width - 8f
        val top = label.height / 2f
        val bottom = size.height - label.height - 4f
        fun x(value: Double) = (left + (right - left) * ((value - xMin) / (xMax - xMin))).toFloat()
        fun yKw(kw: Double) = (bottom - (bottom - top) * (kw / kwMax)).toFloat()
        fun yNm(nm: Double) = (bottom - (bottom - top) * (nm / nmMax)).toFloat()
        val grid = Color(0xFF3A3A3A)
        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4
            drawLine(grid, Offset(left, y), Offset(right, y))
            drawText(measurer, "%.0f".format(kwMax * (4 - i) / 4), Offset(0f, y - label.height / 2f), axisStyle.copy(color = POWER_COLOR))
            drawText(measurer, "%.0f".format(nmMax * (4 - i) / 4), Offset(right + 4f, y - label.height / 2f), axisStyle.copy(color = TORQUE_COLOR))
        }
        var mark = xMin
        while (mark <= xMax) {
            drawLine(grid, Offset(x(mark), top), Offset(x(mark), bottom))
            if ((mark / step).toInt() % 2 == 0) {
                val text = if (bySpeed) "%.0f".format(mark) else "%.0f".format(mark / 1000) + "k"
                val width = measurer.measure(text, axisStyle).size.width
                drawText(measurer, text, Offset((x(mark) - width / 2f).coerceIn(0f, right - width), bottom + 3f), axisStyle)
            }
            mark += step
        }
        compare?.let { other ->
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            curves(other, { it.powerKw?.let(::yKw) }, xOf, ::x, bySpeed, POWER_COLOR.copy(alpha = 0.6f), dash)
            curves(other, { it.torqueNm?.let(::yNm) }, xOf, ::x, bySpeed, TORQUE_COLOR.copy(alpha = 0.6f), dash)
        }
        curves(run, { it.powerKw?.let(::yKw) }, xOf, ::x, bySpeed, POWER_COLOR, null)
        curves(run, { it.torqueNm?.let(::yNm) }, xOf, ::x, bySpeed, TORQUE_COLOR, null)
        // Where a standing start passed 100 km/h: on the speed scale that's simply 100.
        run.hundredAtMs?.let { at ->
            val px = if (bySpeed) x(100.0) else run.points.minByOrNull { kotlin.math.abs(it.tMs - at) }?.let { x(it.rpm) } ?: return@let
            drawLine(Color.White.copy(alpha = 0.7f), Offset(px, top), Offset(px, bottom), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
            // Left of the line when it would run into the right-hand scale.
            val width = measurer.measure("100 km/h", axisStyle).size.width
            drawText(measurer, "100 km/h", Offset(if (px + 3f + width <= right) px + 3f else px - 3f - width, top), axisStyle.copy(color = Color.White))
        }
    }
}

private fun DrawScope.curves(
    run: Pull,
    y: (com.suzukiscope.core.drive.PullPoint) -> Float?,
    xOf: (com.suzukiscope.core.drive.PullPoint) -> Double,
    x: (Double) -> Float,
    bySpeed: Boolean,
    color: Color,
    effect: PathEffect?,
) {
    var path: Path? = null
    var previous: com.suzukiscope.core.drive.PullPoint? = null
    fun flush() { path?.let { drawPath(it, color, style = Stroke(width = 4f, pathEffect = effect)) }; path = null }
    for (point in run.points) {
        val py = y(point) ?: continue
        // By rpm a new gear (or rpm falling) starts a new line; by speed the run is one line unless the car slowed.
        val breaks = previous != null && if (bySpeed) point.speedKmh < previous.speedKmh - 2 else (point.gear != previous.gear || point.rpm < previous.rpm)
        if (breaks) flush()
        val p = path
        if (p == null) path = Path().apply { moveTo(x(xOf(point)), py) } else p.lineTo(x(xOf(point)), py)
        previous = point
    }
    flush()
}
