package com.suzukiscope.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.suzukiscope.core.gforce.GPoint
import com.suzukiscope.core.gforce.G_METER_RANGE
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val FACE_COLOR = Color(0xFF1E1E1E)
private val RING_COLOR = Color(0xFF3A3A3A)
private val TRAIL_COLOR = Color(0xFF4FC3F7)
private val DOT_COLOR = Color(0xFF43A047)
private val STALE_DOT_COLOR = Color(0xFF757575)

/**
 * 2D G-meter: rings every 0.5 g, a live dot (placed by [GPoint.onScreen]),
 * a fading trail of the last few seconds and a white outline of the highest G per direction.
 */
@Composable
fun GMeter(
    lateral: Double?,
    longitudinal: Double?,
    trail: List<GPoint>,
    envelope: List<Double>,
    stale: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val radius = size.minDimension / 2 * 0.92f
                val centre = center
                val line = size.minDimension * 0.012f
                fun at(point: GPoint): Offset {
                    val (right, up) = point.onScreen()
                    var x = right / G_METER_RANGE
                    var y = up / G_METER_RANGE
                    val distance = hypot(x, y)
                    if (distance > 1) { x /= distance; y /= distance }
                    return Offset(centre.x + (x * radius).toFloat(), centre.y - (y * radius).toFloat())
                }

                drawCircle(FACE_COLOR, radius, centre)
                var ring = 0.5
                while (ring <= G_METER_RANGE + 1e-9) {
                    drawCircle(RING_COLOR, (radius * ring / G_METER_RANGE).toFloat(), centre, style = Stroke(line))
                    ring += 0.5
                }
                drawLine(RING_COLOR, Offset(centre.x - radius, centre.y), Offset(centre.x + radius, centre.y), line)
                drawLine(RING_COLOR, Offset(centre.x, centre.y - radius), Offset(centre.x, centre.y + radius), line)

                if (envelope.any { it > 0 }) {
                    val outline = Path()
                    envelope.forEachIndexed { index, magnitude ->
                        val angle = (index + 0.5) / envelope.size * 2 * PI
                        val point = at(GPoint(magnitude * cos(angle), magnitude * sin(angle)))
                        if (index == 0) outline.moveTo(point.x, point.y) else outline.lineTo(point.x, point.y)
                    }
                    outline.close()
                    drawPath(outline, Color.White.copy(alpha = 0.6f), style = Stroke(line * 1.2f))
                }

                if (!stale) {
                    trail.zipWithNext().forEachIndexed { index, (from, to) ->
                        val alpha = (index + 1f) / trail.size * 0.8f
                        drawLine(TRAIL_COLOR.copy(alpha = alpha), at(from), at(to), line * 2, StrokeCap.Round)
                    }
                }
                if (lateral != null) {
                    drawCircle(if (stale) STALE_DOT_COLOR else DOT_COLOR, size.minDimension * 0.05f, at(GPoint(lateral, longitudinal ?: 0.0)))
                }
            }
            val scaleStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Row(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Lat ${lateral?.let { "%+.2f".format(it) } ?: "\u2013"}", style = scaleStyle, color = Color(0xFFBDBDBD))
                Text("Lon ${longitudinal?.let { "%+.2f".format(it) } ?: "\u2013"}", style = scaleStyle, color = Color(0xFFBDBDBD))
            }
        }
        Text("G-meter", style = MaterialTheme.typography.titleSmall)
        val peak = envelope.maxOrNull()?.takeIf { it > 0 }
        Text(
            "Max ${peak?.let { "%.2f".format(it) } ?: "\u2013"} g",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
