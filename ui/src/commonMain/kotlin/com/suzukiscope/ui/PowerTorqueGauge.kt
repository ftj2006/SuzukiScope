package com.suzukiscope.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Power arc and torque line colours, shared with the recorded-run graph and Android Auto. */
val POWER_COLOR = Color(0xFFFFB300)
val TORQUE_COLOR = Color(0xFF42A5F5)
private val TWIN_TRACK = Color(0xFF3A3A3A)
private val TWIN_STALE = Color(0xFF757575)
private const val TWIN_START = 135f
private const val TWIN_SWEEP = 270f

/**
 * Power on the outer arc and torque on the inner one, both rising clockwise. Each has a white tick at its peak since
 * connecting and a faint tick at the car's best recorded pull. Both values are estimates from air flow.
 */
@Composable
fun PowerTorqueGauge(
    powerKw: Double?,
    torqueNm: Double?,
    powerMax: Double,
    torqueMax: Double,
    powerPeak: Double?,
    torquePeak: Double?,
    bestPowerKw: Double?,
    bestTorqueNm: Double?,
    stale: Boolean,
    modifier: Modifier = Modifier,
) {
    val shownPower by animateFloatAsState((powerKw ?: 0.0).toFloat(), spring(Spring.DampingRatioNoBouncy, 4 * Spring.StiffnessHigh), label = "kw")
    val shownTorque by animateFloatAsState((torqueNm ?: 0.0).toFloat(), spring(Spring.DampingRatioNoBouncy, 4 * Spring.StiffnessHigh), label = "nm")
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val outerStroke = size.minDimension * 0.08f
                val innerStroke = size.minDimension * 0.06f
                val outer = (min(size.width, size.height) - outerStroke) / 2
                val inner = outer - outerStroke * 1.6f
                twinArc(outer, outerStroke, shownPower / powerMax, if (stale) TWIN_STALE else POWER_COLOR)
                twinArc(inner, innerStroke, shownTorque / torqueMax, if (stale) TWIN_STALE else TORQUE_COLOR)
                bestPowerKw?.let { twinTick(outer, outerStroke, it / powerMax, Color.White.copy(alpha = 0.35f)) }
                bestTorqueNm?.let { twinTick(inner, innerStroke, it / torqueMax, Color.White.copy(alpha = 0.35f)) }
                powerPeak?.let { twinTick(outer, outerStroke, it / powerMax, Color.White) }
                torquePeak?.let { twinTick(inner, innerStroke, it / torqueMax, Color.White) }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(powerKw?.let { "%.0f".format(it) } ?: "–", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text("kW", style = MaterialTheme.typography.labelSmall, color = POWER_COLOR)
                Text(torqueNm?.let { "%.0f Nm".format(it) } ?: "– Nm", style = MaterialTheme.typography.titleSmall, color = TORQUE_COLOR)
            }
        }
        Text("Power and torque (est.)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        val peakText = listOfNotNull(powerPeak?.let { "%.0f kW".format(it) }, torquePeak?.let { "%.0f Nm".format(it) })
        if (peakText.isNotEmpty()) {
            Text("Peak " + peakText.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun DrawScope.twinArc(radius: Float, stroke: Float, fraction: Double, color: Color) {
    val center = Offset(size.width / 2, size.height / 2)
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arc = Size(radius * 2, radius * 2)
    drawArc(TWIN_TRACK, TWIN_START, TWIN_SWEEP, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
    val f = fraction.coerceIn(0.0, 1.0).toFloat()
    if (f > 0f) drawArc(color, TWIN_START, TWIN_SWEEP * f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
}

private fun DrawScope.twinTick(radius: Float, stroke: Float, fraction: Double, color: Color) {
    val center = Offset(size.width / 2, size.height / 2)
    val angle = Math.toRadians((TWIN_START + TWIN_SWEEP * fraction.coerceIn(0.0, 1.0)).toDouble())
    val from = radius - stroke * 0.8f
    val to = radius + stroke * 0.8f
    drawLine(
        color,
        Offset(center.x + from * cos(angle).toFloat(), center.y + from * sin(angle).toFloat()),
        Offset(center.x + to * cos(angle).toFloat(), center.y + to * sin(angle).toFloat()),
        strokeWidth = stroke * 0.3f,
        cap = StrokeCap.Round,
    )
}
