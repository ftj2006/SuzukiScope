package com.suzukiscope.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val DEFAULT_START_ANGLE = 135f
private const val SWEEP_ANGLE = 270f
private val STALE_COLOR = Color(0xFF757575)
private val SHORT_PEAK_COLOR = Color(0xFF4FC3F7)

/** The "Peak" word in the peak badge, relative to the value under it (phone and Android Auto). */
const val PEAK_LABEL_SCALE = 0.7f
private val WARNING_COLOR = Color(0xFFFFB300)
private val CRITICAL_COLOR = Color(0xFFE53935)
private val COLD_COLOR = Color(0xFF42A5F5)
// Background track after a recent limit hit: dim enough that the live value arc still stands out.
private val TRACK_COLOR = Color(0xFF3A3A3A)
// Vacuum side of a zero-origin gauge (e.g. a boost gauge below 0): a cool blue, distinct from the boost arc.
private val VACUUM_COLOR = Color(0xFF42A5F5)
private val WARNING_TRACK_COLOR = Color(0xFF6B4E00)
private val CRITICAL_TRACK_COLOR = Color(0xFF6B1F1D)

/**
 * A circular gauge showing the current value, a coloured arc for min..max, a tick mark for
 * the recorded peak value, a blue short-term peak that holds then falls back, a yellow/red tinted
 * track after a recent warning/critical hit, and (if set) tick marks + colour changes at the warning/critical
 * thresholds instead of the generic min/max-fraction colouring.
 */
@Composable
fun Gauge(
    label: String,
    unit: String,
    value: Double,
    min: Double,
    max: Double,
    /** Degrees clockwise from 3 o'clock where [min] sits; see [com.suzukiscope.core.field.FieldDefinition.gaugeStartAngleDeg]. */
    startAngleDeg: Float = DEFAULT_START_ANGLE,
    peak: Double? = null,
    warningThreshold: Double? = null,
    criticalThreshold: Double? = null,
    /** Fill and number are blue below this; pass null when there is no real reading. */
    coldThreshold: Double? = null,
    decimals: Int? = null,
    /** No recent reading: drawn grey so a frozen feed isn't mistaken for a steady value. */
    stale: Boolean = false,
    available: Boolean = true,
    /** Numbered ticks drawn all around the dial instead of just min/max text at the ends; see
     * [com.suzukiscope.core.field.FieldDefinition.gaugeMajorTickInterval]. */
    majorTickInterval: Double? = null,
    /** Unlabeled ticks between the numbered ones. Ignored unless [majorTickInterval] is set. */
    minorTickInterval: Double? = null,
    /** Numbered spacing below zero on a numbered dial (vacuum); null = same as [majorTickInterval]. */
    vacuumMajorTickInterval: Double? = null,
    /** Numbers on a numbered dial are the value divided by this (1000 for a tachometer). */
    labelDivisor: Double = 1.0,
    /** Queried every frame, so the short-term peak can fall and the halo expire between readings. */
    shortPeak: () -> Double? = { null },
    limitHit: () -> LimitLevel? = { null },
    /** The centre value as text, e.g. "R"/"P" on an automatic's gear; null = the number. */
    valueText: ((Double) -> String)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // A critically damped spring follows rapid new readings smoothly; a restarted tween kept
        // re-entering its slow ease-in and barely moved. 4x StiffnessHigh settles in ~25 ms (was ~50).
        val shownValue by animateFloatAsState(
            value.toFloat(),
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 4 * Spring.StiffnessHigh),
            label = "gaugeValue",
        )
        val latestShortPeak by rememberUpdatedState(shortPeak)
        val latestLimitHit by rememberUpdatedState(limitHit)
        var shortPeakNow by remember { mutableStateOf<Double?>(null) }
        var limitHitNow by remember { mutableStateOf<LimitLevel?>(null) }
        val textMeasurer = rememberTextMeasurer()
        val scaleTextStyle = androidx.compose.material3.MaterialTheme.typography.labelSmall
            .copy(fontFeatureSettings = "tnum", color = Color(0xFFBDBDBD))
        LaunchedEffect(Unit) {
            while (true) {
                withFrameMillis {
                    shortPeakNow = latestShortPeak()
                    limitHitNow = latestLimitHit()
                }
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            val gapAngle = gaugeGapAngleDeg(startAngleDeg, SWEEP_ANGLE)
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val stroke = size.minDimension * 0.09f
                val radius = (min(size.width, size.height) - stroke) / 2
                val center = Offset(size.width / 2, size.height / 2)
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = androidx.compose.ui.geometry.Size(radius * 2, radius * 2)

                drawArc(
                    color = when (limitHitNow) {
                        LimitLevel.CRITICAL -> CRITICAL_TRACK_COLOR
                        LimitLevel.WARNING -> WARNING_TRACK_COLOR
                        else -> TRACK_COLOR
                    },
                    startAngle = startAngleDeg,
                    sweepAngle = SWEEP_ANGLE,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )

                // A numbered dial paints its amber and red zones on the track, wherever the limits are set.
                if (majorTickInterval != null) {
                    fun zone(from: Double, color: Color) {
                        val a = ((from - min) / (max - min)).coerceIn(0.0, 1.0).toFloat()
                        if (a < 1f) drawArc(color = color, startAngle = startAngleDeg + SWEEP_ANGLE * a, sweepAngle = SWEEP_ANGLE * (1f - a),
                            useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(width = stroke, cap = StrokeCap.Butt))
                    }
                    warningThreshold?.let { zone(it, WARNING_TRACK_COLOR) }
                    criticalThreshold?.let { zone(it, CRITICAL_TRACK_COLOR) }
                }

                // A gauge whose range crosses zero (e.g. a boost gauge) reads like the real thing: the fill
                // grows from the 0 mark — clockwise into boost, counter-clockwise into vacuum (a cool blue).
                val zeroOrigin = min < 0.0 && max > 0.0
                val valueFraction = ((shownValue - min) / (max - min)).coerceIn(0.0, 1.0).toFloat()
                val originFraction = if (zeroOrigin) ((0.0 - min) / (max - min)).coerceIn(0.0, 1.0).toFloat() else 0f
                val boostColor = if (stale) STALE_COLOR else gaugeColor(value, warningThreshold, criticalThreshold, coldThreshold)
                if (zeroOrigin && valueFraction < originFraction) {
                    drawArc(
                        color = if (stale) STALE_COLOR else VACUUM_COLOR,
                        startAngle = startAngleDeg + SWEEP_ANGLE * valueFraction,
                        sweepAngle = SWEEP_ANGLE * (originFraction - valueFraction),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                } else {
                    drawArc(
                        color = boostColor,
                        startAngle = startAngleDeg + SWEEP_ANGLE * originFraction,
                        sweepAngle = SWEEP_ANGLE * (valueFraction - originFraction),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }

                fun tick(at: Double, color: Color, widthFactor: Float) {
                    val tickFraction = ((at - min) / (max - min)).coerceIn(0.0, 1.0)
                    val angle = Math.toRadians((startAngleDeg + SWEEP_ANGLE * tickFraction).toDouble())
                    val inner = radius - stroke
                    val outer = radius + stroke * 0.6f
                    drawLine(
                        color = color,
                        start = Offset(center.x + inner * cos(angle).toFloat(), center.y + inner * sin(angle).toFloat()),
                        end = Offset(center.x + outer * cos(angle).toFloat(), center.y + outer * sin(angle).toFloat()),
                        strokeWidth = stroke * widthFactor,
                        cap = StrokeCap.Round,
                    )
                }

                // Bold "0" reference, like the zero mark on a real boost gauge.
                if (zeroOrigin) tick(0.0, Color(0xFFECEFF1), 0.16f)
                warningThreshold?.let { tick(it, WARNING_COLOR.copy(alpha = 0.55f), 0.1f) }
                criticalThreshold?.let { tick(it, CRITICAL_COLOR.copy(alpha = 0.55f), 0.1f) }
                peak?.let { tick(it, Color(0xFFFFFFFF), 0.28f) }
                if (!stale) shortPeakNow?.let { tick(it, SHORT_PEAK_COLOR, 0.23f) }

                // Numbered scale all the way round, like a real gauge's printed face, instead of
                // just min/max text at the two arc ends.
                if (majorTickInterval != null) {
                    fun angleFor(v: Double) = Math.toRadians((startAngleDeg + SWEEP_ANGLE * ((v - min) / (max - min))).toDouble())
                    val minorInner = radius - stroke * 0.60f
                    val minorOuter = radius - stroke * 0.12f
                    val majorInner = radius - stroke * 0.95f
                    val majorOuter = radius - stroke * 0.05f
                    val minorColor = Color(0xFFC8C8C8).copy(alpha = 0.82f)
                    val majorColor = Color.White
                    val labelStyle = scaleTextStyle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Color.White)
                    for (mark in dialTicks(min, max, majorTickInterval, minorTickInterval, vacuumMajorTickInterval, labelDivisor)) {
                        val angle = angleFor(mark.value)
                        // The vacuum side is drawn smaller: shorter, thinner ticks and a smaller font.
                        val shrink = if (mark.vacuum) 0.75f else 1f
                        val inner = if (mark.major) radius - stroke * 0.95f * shrink else minorInner + (if (mark.vacuum) stroke * 0.12f else 0f)
                        val outer = if (mark.major) majorOuter else minorOuter
                        drawLine(
                            color = if (mark.major) majorColor else minorColor,
                            start = Offset(center.x + inner * cos(angle).toFloat(), center.y + inner * sin(angle).toFloat()),
                            end = Offset(center.x + outer * cos(angle).toFloat(), center.y + outer * sin(angle).toFloat()),
                            strokeWidth = stroke * (if (mark.major) 0.13f * shrink else 0.06f),
                            cap = StrokeCap.Round,
                        )
                        mark.label?.let { text ->
                            val style = if (mark.vacuum) labelStyle.copy(fontSize = labelStyle.fontSize * 0.8f) else labelStyle
                            val layout = textMeasurer.measure(text, style)
                            // Sit just inside the tick: push the label's centre in by its own half-extent along the radius.
                            val extent = kotlin.math.abs(cos(angle)).toFloat() * layout.size.width / 2f +
                                kotlin.math.abs(sin(angle)).toFloat() * layout.size.height / 2f
                            val labelRadius = inner - 2.5f - extent
                            val lx = center.x + labelRadius * cos(angle).toFloat()
                            val ly = center.y + labelRadius * sin(angle).toFloat()
                            drawText(layout, topLeft = Offset(lx - layout.size.width / 2f, ly - layout.size.height / 2f))
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // White digits for readability; only warning/critical recolour the number.
                val valueColor = when {
                    stale -> STALE_COLOR
                    criticalThreshold != null && value >= criticalThreshold -> Color(0xFFE53935)
                    warningThreshold != null && value >= warningThreshold -> Color(0xFFFFB300)
                    coldThreshold != null && value < coldThreshold -> COLD_COLOR
                    else -> Color.White
                }
                // Title above the value and unit below it, inside the dial, like the Android Auto tile. The unit
                // line keeps its height when blank so the value stays centred.
                Text(
                    label,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFD2D2D2),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * 0.62f),
                )
                Text(
                    if (available) valueText?.invoke(value) ?: formatValue(value, decimals) else "\u2013",
                    // Tabular digits keep the number from shifting as individual digits change.
                    style = androidx.compose.material3.MaterialTheme.typography.headlineMedium
                        .copy(fontFeatureSettings = "tnum", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                    color = valueColor,
                )
                // The RPM title already says the unit, as on the Android Auto tile.
                Text(displayUnit(unit).takeUnless { label.trim().equals("RPM", ignoreCase = true) && it == "rpm" }.orEmpty().ifBlank { " " }, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = Color(0xFFBEBEBE))
            }
            if (peak != null) {
                // A small round badge in the dial's empty gap (bottom centre, or bottom-right on the boost gauge),
                // clear of the value and the scale numbers; one decimal keeps it compact.
                val stroke = maxWidth * 0.09f
                val badge = maxWidth * 0.22f
                val r = (maxWidth - stroke) / 2 + stroke / 2 - badge / 2 - maxWidth * 0.01f
                val angle = Math.toRadians((gapAngle ?: 90f).toDouble())
                Box(
                    Modifier.align(Alignment.Center)
                        .offset(x = r * kotlin.math.cos(angle).toFloat(), y = r * kotlin.math.sin(angle).toFloat())
                        .size(badge)
                        .background(Color.White.copy(alpha = 0.16f), androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    // Every badge is a peak, so the word is small and dim; the value keeps its size.
                    val badgeStyle = androidx.compose.material3.MaterialTheme.typography.labelSmall
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(fontSize = badgeStyle.fontSize * PEAK_LABEL_SCALE, color = Color(0xFFBDBDBD)))
                            append("Peak")
                            pop()
                            append("\n")
                            append(formatValue(peak, if (gapAngle == null) decimals else 1))
                        },
                        style = badgeStyle.copy(fontFeatureSettings = "tnum", lineHeight = badgeStyle.fontSize * 1.15f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = Color.White,
                    )
                }
            }
            // Scale ends under the two ends of the arc, like the markings on a real gauge — skipped
            // when majorTickInterval already draws a full numbered scale around the dial.
            if (majorTickInterval == null) {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 24.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    val scaleStyle = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                    Text(formatValue(min, decimals), style = scaleStyle, color = Color(0xFFBDBDBD))
                    Text(formatValue(max, decimals), style = scaleStyle, color = Color(0xFFBDBDBD))
                }
            }
        }
    }
}

/** Colours by warning/critical thresholds; without any, the gauge stays green so orange/red always mean a set limit. */
private fun gaugeColor(value: Double, warningThreshold: Double?, criticalThreshold: Double?, coldThreshold: Double?): Color = when {
    criticalThreshold != null && value >= criticalThreshold -> CRITICAL_COLOR
    warningThreshold != null && value >= warningThreshold -> WARNING_COLOR
    coldThreshold != null && value < coldThreshold -> COLD_COLOR
    else -> Color(0xFF43A047)
}

internal fun formatValue(v: Double, decimals: Int?): String = when {
    decimals != null -> "%.${decimals}f".format(v)
    v == v.toLong().toDouble() -> v.toLong().toString()
    else -> "%.1f".format(v)
}
