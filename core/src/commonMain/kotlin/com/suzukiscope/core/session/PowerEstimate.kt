package com.suzukiscope.core.session

/**
 * A rough engine power figure from the air the engine is taking in. [KW_PER_GRAM_PER_SECOND] was fitted to a ZC33S dyno
 * run without its weather correction, so it is power as made where the car is, at full load; part-throttle readings are
 * only a guide. Not a measurement.
 */
class PowerEstimate {
    private val recent = ArrayDeque<Double>()
    private var lastMs = 0L

    /**
     * Estimated kW for one engine reply: the middle of the last three, so a single bad reply can't set the peak, and 0
     * while the fuel is cut. Null until there are three replies in a row.
     */
    fun observe(timeMs: Long, airflowGps: Double, fuelCut: Boolean): Double? {
        if (timeMs - lastMs > GAP_MS) recent.clear()
        lastMs = timeMs
        recent.addLast(if (fuelCut) 0.0 else airflowGps * KW_PER_GRAM_PER_SECOND)
        if (recent.size > SAMPLES) recent.removeFirst()
        if (fuelCut) return 0.0
        return if (recent.size < SAMPLES) null else recent.sorted()[SAMPLES / 2]
    }

    private companion object {
        const val KW_PER_GRAM_PER_SECOND = 1.05
        const val SAMPLES = 3
        const val GAP_MS = 3_000L
    }
}
