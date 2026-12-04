package com.suzukiscope.core.gforce

import com.suzukiscope.core.log.Reading
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

object GForceFieldIds {
    const val METER = "abs.g_meter"
    const val LATERAL = "abs.can.261_56100_61mb_00.g_sensor_lateral_p18"
    const val LONGITUDINAL = "engine.longitudinal_g"
    const val LONGITUDINAL_CANDIDATE = "abs.longitudinal_g_candidate"
}

/** Outer ring of the G-meter; readings beyond it are pinned to the rim. */
const val G_METER_RANGE = 1.5

/** Positive lateral is drawn to the right, positive longitudinal (accelerating) upwards. */
data class GPoint(val lateral: Double, val longitudinal: Double)

/** Longitudinal G from the slope of vehicle speed; whole-km/h readings at ~5 Hz need about a second to settle. */
class LongitudinalAccelerationEstimator(private val windowMs: Long = 1_000) {
    private val samples = ArrayDeque<Pair<Long, Double>>()

    fun add(timeMs: Long, speedKmh: Double): Double? {
        val last = samples.lastOrNull()
        if (last != null && (timeMs < last.first || timeMs - last.first > MAX_GAP_MS)) samples.clear()
        samples.addLast(timeMs to speedKmh)
        while (timeMs - samples.first().first > windowMs) samples.removeFirst()
        if (samples.size < 3 || timeMs - samples.first().first < windowMs / 2) return null
        val start = samples.first().first
        val meanT = samples.sumOf { (it.first - start) / 1000.0 } / samples.size
        val meanV = samples.sumOf { it.second } / samples.size
        var covariance = 0.0
        var variance = 0.0
        for ((at, kmh) in samples) {
            val dt = (at - start) / 1000.0 - meanT
            covariance += dt * (kmh - meanV)
            variance += dt * dt
        }
        if (variance == 0.0) return null
        return covariance / variance / 3.6 / STANDARD_GRAVITY
    }

    fun reset() = samples.clear()

    private companion object {
        const val MAX_GAP_MS = 1_500L
        const val STANDARD_GRAVITY = 9.80665
    }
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
