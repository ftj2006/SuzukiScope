package com.suzukiscope.core.session

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The odometer as it stands now: the engine ECU's figure (table `21 34`, read at connect and then about once a minute)
 * plus the distance driven since that figure last changed, worked out from road speed. The ECU's copy may only move
 * now and then, so a read that hasn't changed keeps the distance added since; one that has changed starts again from
 * it. What's shown never goes backwards within a connection.
 */
class OdometerEstimate {
    private var readKm: Int? = null
    private var sinceReadKm = 0.0
    private var lastSpeedAtMs: Long? = null
    private var shownKm: Double? = null

    /** The odometer now, to the nearest km; null until the ECU has been read this connection. */
    val km: Int? get() = shownKm?.roundToInt()

    /** A new connection (or another car): start again from the next read. */
    fun reset() {
        readKm = null
        sinceReadKm = 0.0
        lastSpeedAtMs = null
        shownKm = null
    }

    fun onRead(km: Int) {
        if (km <= 0) return
        if (km != readKm) {
            readKm = km
            sinceReadKm = 0.0
        }
        update()
    }

    /** One road-speed reading; gaps of more than a few seconds aren't counted as distance. */
    fun onSpeed(timeMs: Long, speedKmh: Double) {
        val last = lastSpeedAtMs
        lastSpeedAtMs = timeMs
        if (last == null || readKm == null) return
        val seconds = ((timeMs - last).coerceIn(0L, MAX_STEP_MS)) / 1000.0
        sinceReadKm += speedKmh * seconds / 3600
        update()
    }

    private fun update() {
        val now = (readKm ?: return) + sinceReadKm
        shownKm = shownKm?.let { max(it, now) } ?: now
    }

    private companion object {
        const val MAX_STEP_MS = 5_000L
    }
}
