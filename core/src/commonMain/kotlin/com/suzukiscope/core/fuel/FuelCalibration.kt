package com.suzukiscope.core.fuel

import com.suzukiscope.core.drive.Drive

/**
 * Calibrates fuel worked out from air flow ([com.suzukiscope.core.drive.FuelFromAir]) against whole tanks: the fuel a
 * tank used (refill to refill, from the level sensor or the pump litres) over the air-flow total of the drives in
 * between. One drive's tank-level change is too noisy to use, but a whole tank's is not.
 *
 * A tank only counts when the recorded drives cover most of its distance ([MIN_COVERAGE]): a drive made without the
 * app burned fuel that air flow never saw. The factor is the median of the last [MAX_TANKS] usable tanks, kept within
 * [MIN_FACTOR]..[MAX_FACTOR] so one odd tank can't swing it far.
 */
object FuelCalibration {
    const val MIN_COVERAGE = 0.9
    const val MIN_FACTOR = 0.8
    const val MAX_FACTOR = 1.3
    const val MAX_TANKS = 5

    /** One tank (the refill that ended it) checked against the drives recorded during it. */
    data class Tank(
        val refill: FuelRefill,
        val tankKm: Int,
        val recordedKm: Double,
        val airLitres: Double,
        val tankLitres: Double,
    ) {
        val coverage: Double get() = if (tankKm > 0) recordedKm / tankKm else 0.0
        /** Null when too little of the tank was recorded to trust. */
        val factor: Double? get() = if (coverage >= MIN_COVERAGE && airLitres > 0) tankLitres / airLitres else null
    }

    data class Calibration(val factor: Double, val tanks: Int)

    /** Each tank with a fuel figure, oldest first; [drives] are this car's. */
    fun tanks(refills: List<FuelRefill>, drives: List<Drive>): List<Tank> {
        val sorted = refills.sortedBy { it.timeMs }
        return sorted.zipWithNext().mapNotNull { (previous, refill) ->
            val km = refill.tankKm ?: return@mapNotNull null
            val litres = refill.tankLitres?.takeIf { it >= 3.0 } ?: return@mapNotNull null
            val during = drives.filter { it.startMs > previous.timeMs && it.startMs <= refill.timeMs && it.fuelFromAirLitres != null }
            Tank(refill, km, during.sumOf { it.distanceKm }, during.sumOf { it.fuelFromAirLitres!! }, litres)
        }
    }

    /** The factor to multiply air-flow fuel by; null until a tank was recorded well enough. */
    fun of(refills: List<FuelRefill>, drives: List<Drive>): Calibration? {
        val factors = tanks(refills, drives).mapNotNull { it.factor }.takeLast(MAX_TANKS)
        if (factors.isEmpty()) return null
        val sorted = factors.sorted()
        val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        return Calibration(median.coerceIn(MIN_FACTOR, MAX_FACTOR), factors.size)
    }
}
