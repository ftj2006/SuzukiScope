package com.suzukiscope.core.fuel

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** One detected refill. Litres come from the fuel level sensor, so they are estimates. */
@Serializable
data class FuelRefill(
    val timeMs: Long,
    val odometerKm: Int?,
    val litresBefore: Double,
    val litresAfter: Double,
    /** Distance since the refill before this one; null for the first. */
    val tankKm: Int? = null,
    /** The level just after the refill before this one. */
    val previousLitresAfter: Double? = null,
) {
    val litresAdded: Double get() = litresAfter - litresBefore

    /** Fuel used since the previous refill. */
    val tankLitres: Double? get() = previousLitresAfter?.let { it - litresBefore }

    /** Null for the first refill, a short hop, or figures that don't add up (a missed refill, say). */
    val litresPer100Km: Double?
        get() {
            val km = tankKm ?: return null
            val used = tankLitres ?: return null
            if (km < MIN_TANK_KM || used < MIN_TANK_LITRES) return null
            return (used / km * 100).takeIf { it in 3.0..30.0 }
        }

    private companion object {
        const val MIN_TANK_KM = 50
        const val MIN_TANK_LITRES = 3.0
    }
}

/**
 * The refills as a spreadsheet, oldest first, for checking and correcting on a PC (the app does not read it back).
 * `receipt_litres` is left blank to fill in. Numbers always use a decimal point, whatever the phone's language.
 */
fun List<FuelRefill>.toCsv(formatTime: (Long) -> String): String {
    fun number(value: Double?) = value?.let { ((it * 10).roundToInt() / 10.0).toString() }.orEmpty()
    val header = "date_time,odometer_km,litres_added_estimate,receipt_litres,litres_before,litres_after," +
        "km_since_last_refill,litres_used,l_per_100km,km_per_l"
    val rows = map { refill ->
        val per100 = refill.litresPer100Km
        listOf(
            formatTime(refill.timeMs),
            refill.odometerKm?.toString().orEmpty(),
            number(refill.litresAdded),
            "",
            number(refill.litresBefore),
            number(refill.litresAfter),
            refill.tankKm?.toString().orEmpty(),
            number(refill.tankLitres),
            number(per100),
            number(per100?.let { 100 / it }),
        ).joinToString(",")
    }
    return (listOf(header) + rows).joinToString("\n", postfix = "\n")
}

/** One vehicle's fuel records, saved per VIN. */
@Serializable
data class FuelState(
    /** The last settled level, which the next connection is compared with. */
    val lastLitres: Double? = null,
    val refills: List<FuelRefill> = emptyList(),
)

/**
 * Smooths the sloshing fuel level in engine `21 00` byte 101 and spots refills.
 *
 * Single readings swing by many litres, so the level is a median: of the current stop once it has lasted long enough,
 * otherwise of the last [DRIVING_SAMPLES] readings. A refill is a settled level at the start of a session (a new
 * connection, or replies resuming after [GAP_MS]) at least [MIN_REFILL_LITRES] above the last saved one.
 */
class FuelTracker(initial: FuelState = FuelState()) {
    var state: FuelState = initial
        private set

    private val recent = ArrayDeque<Double>()
    private val stopped = ArrayDeque<Double>()
    private var stoppedSinceMs = 0L
    private var lastSampleMs: Long? = null
    private var checked = false

    data class Observation(
        /** Smoothed level for display; null until there are a few readings. */
        val litres: Double?,
        /** Set once, when this reading revealed a refill. */
        val refill: FuelRefill? = null,
    )

    fun observe(timeMs: Long, rawLevel: Int, speedKmh: Int, odometerKm: Int?): Observation {
        if (lastSampleMs?.let { timeMs - it > GAP_MS } == true) newSession()
        lastSampleMs = timeMs
        val litres = rawLevel * TANK_LITRES / 255
        recent.addLast(litres)
        if (recent.size > DRIVING_SAMPLES) recent.removeFirst()
        if (speedKmh == 0) {
            if (stopped.isEmpty()) stoppedSinceMs = timeMs
            stopped.addLast(litres)
            if (stopped.size > DRIVING_SAMPLES) stopped.removeFirst()
        } else {
            stopped.clear()
        }
        val settled = when {
            stopped.size >= STOPPED_SAMPLES && timeMs - stoppedSinceMs >= STOPPED_MS -> median(stopped)
            recent.size >= DRIVING_SAMPLES -> median(recent)
            else -> null
        }
        if (settled == null) {
            return Observation(if (recent.size >= SHOW_AFTER) median(recent) else null)
        }
        var refill: FuelRefill? = null
        if (!checked) {
            checked = true
            val before = state.lastLitres
            if (before != null && settled - before >= MIN_REFILL_LITRES) {
                refill = refill(timeMs, odometerKm, before, settled)
                state = state.copy(refills = (state.refills + refill).takeLast(MAX_REFILLS))
            }
        }
        state = state.copy(lastLitres = settled)
        return Observation(settled, refill)
    }

    /** Forget the readings in hand, so the next settled level is compared with the saved one again. */
    fun newSession() {
        recent.clear()
        stopped.clear()
        lastSampleMs = null
        checked = false
    }

    private fun refill(timeMs: Long, odometerKm: Int?, before: Double, after: Double): FuelRefill {
        val previous = state.refills.lastOrNull()
        val km = if (odometerKm != null && previous?.odometerKm != null) odometerKm - previous.odometerKm else null
        return FuelRefill(timeMs, odometerKm, before, after, km, previous?.litresAfter)
    }

    private fun median(values: Collection<Double>): Double {
        val sorted = values.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    companion object {
        /** Swift Sport ZC33S tank, per Suzuki's published specification (manual and automatic). */
        const val TANK_LITRES = 37.0
        const val MIN_REFILL_LITRES = 5.0
        const val GAP_MS = 60_000L
        private const val SHOW_AFTER = 5
        private const val STOPPED_SAMPLES = 30
        private const val STOPPED_MS = 10_000L
        private const val DRIVING_SAMPLES = 200
        private const val MAX_REFILLS = 200
    }
}
