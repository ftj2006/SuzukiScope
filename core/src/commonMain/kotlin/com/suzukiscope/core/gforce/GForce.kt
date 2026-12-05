package com.suzukiscope.core.gforce

import com.suzukiscope.core.log.Reading
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

object GForceFieldIds {
    const val METER = "abs.g_meter"
    const val LATERAL = "abs.can.261_56100_61mb_00.g_sensor_lateral_p18"
    /** ABS byte 13. The id predates its confirmation and is kept so saved settings and logs still match. */
    const val LONGITUDINAL = "abs.longitudinal_g_candidate"
    /** The former speed-derived estimate, dropped from saved settings on load. */
    const val RETIRED_SPEED_LONGITUDINAL = "engine.longitudinal_g"
}

/** Outer ring of the G-meter; readings beyond it are pinned to the rim. */
const val G_METER_RANGE = 1.5

/** Sensor values: positive longitudinal is accelerating. */
data class GPoint(val lateral: Double, val longitudinal: Double) {
    /** Where the point is drawn (right and up positive): opposite to the sensor on both axes, as checked in the car. */
    fun onScreen(): Pair<Double, Double> = -lateral to -longitudinal
}

/** Highest combined G reached in each direction, for the outline drawn around the G-meter. */
class GEnvelope(private val sectors: Int = 16) {
    private val maxima = DoubleArray(sectors)

    fun add(point: GPoint) {
        val magnitude = hypot(point.lateral, point.longitudinal)
        if (magnitude == 0.0) return
        val angle = (atan2(point.longitudinal, point.lateral) + 2 * PI) % (2 * PI)
        val index = (angle / (2 * PI) * sectors).toInt().coerceIn(0, sectors - 1)
        if (magnitude > maxima[index]) maxima[index] = magnitude
    }

    /** Maximum per sector; sector i is centred on angle (i + 0.5) / size * 360°, counter-clockwise from the right. */
    fun snapshot(): List<Double> = maxima.toList()

    fun reset() = maxima.fill(0.0)
}

/** Recent G points for the fading trail, pairing each lateral reading with the latest longitudinal value at that time. */
fun gTrail(lateral: List<Reading>, longitudinal: List<Reading>, windowMs: Long = 3_000): List<GPoint> {
    val end = lateral.lastOrNull()?.timestampMs ?: return emptyList()
    var index = 0
    var current: Double? = null
    return lateral.filter { it.timestampMs >= end - windowMs }.map { reading ->
        while (index < longitudinal.size && longitudinal[index].timestampMs <= reading.timestampMs) {
            current = longitudinal[index].value
            index++
        }
        GPoint(reading.value, current ?: 0.0)
    }
}
