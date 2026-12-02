package com.suzukiscope.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.log.Reading
import com.suzukiscope.core.session.currentTimeMillis
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

@Composable
internal fun FullScreenHistoryGraph(
    field: FieldDefinition,
    points: List<Reading>,
    currentValue: Double?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = currentTimeMillis()
        }
    }
    val start = now - GRAPH_WINDOW_MS
    val visible = points.filter { it.timestampMs in start..now }
    val values = visible.map { it.value }
    val anchor = currentValue ?: values.lastOrNull() ?: field.gaugeMin
    val dataMin = values.minOrNull() ?: anchor
    val dataMax = values.maxOrNull() ?: anchor
    val span = dataMax - dataMin
    val padding = if (span > 0.0) span * 0.08 else max(abs(anchor) * 0.08, 1.0)
    val low = dataMin - padding
    val high = dataMax + padding
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val lineColor = MaterialTheme.colorScheme.primary

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to dashboard")
            }
            Column(Modifier.weight(1f)) {
                Text(field.label, style = MaterialTheme.typography.titleMedium)
                Text(if (field.unit.isBlank()) "Last 30 seconds" else "Last 30 seconds · ${field.unit}", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                currentValue?.let { formatGraphValue(it, field) } ?: "Waiting",
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                color = lineColor,
            )
        }
        Row(
            modifier = Modifier.fillMaxSize().padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.width(72.dp).fillMaxSize().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(formatAxis(high), style = MaterialTheme.typography.labelMedium, color = axisColor)
                Text(formatAxis((high + low) / 2), style = MaterialTheme.typography.labelMedium, color = axisColor)
                Text(formatAxis(low), style = MaterialTheme.typography.labelMedium, color = axisColor)
            }
            Column(Modifier.weight(1f).fillMaxSize().padding(start = 12.dp)) {
                Canvas(Modifier.weight(1f).fillMaxWidth()) {
                    for (fraction in listOf(0f, 0.5f, 1f)) {
                        val y = size.height * fraction
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    if (visible.size == 1) {
                        val reading = visible.single()
                        val x = ((reading.timestampMs - start).toFloat() / GRAPH_WINDOW_MS.toFloat()).coerceIn(0f, 1f) * size.width
                        val y = size.height - ((reading.value - low) / (high - low)).toFloat().coerceIn(0f, 1f) * size.height
                        drawCircle(lineColor, radius = 6.dp.toPx(), center = Offset(x, y))
                    } else if (visible.size > 1) {
                        val path = Path()
                        visible.forEachIndexed { index, reading ->
                            val x = ((reading.timestampMs - start).toFloat() / GRAPH_WINDOW_MS.toFloat()).coerceIn(0f, 1f) * size.width
                            val y = size.height - ((reading.value - low) / (high - low)).toFloat().coerceIn(0f, 1f) * size.height
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, lineColor, style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("-30 s", style = MaterialTheme.typography.labelMedium, color = axisColor)
                    Text("-20 s", style = MaterialTheme.typography.labelMedium, color = axisColor)
                    Text("-10 s", style = MaterialTheme.typography.labelMedium, color = axisColor)
                    Text("Now", style = MaterialTheme.typography.labelMedium, color = axisColor)
                }
            }
        }
    }
}

private const val GRAPH_WINDOW_MS = 30_000L

private fun formatAxis(value: Double): String = "%.1f".format(value)

private fun formatGraphValue(value: Double, field: FieldDefinition): String {
    val number = field.decimals?.let { "%.${it}f".format(value) } ?: "%.1f".format(value)
    return if (field.unit.isBlank()) number else "$number ${field.unit}"
}