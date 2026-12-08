package com.suzukiscope.core.field

/**
 * Names an automatic's "park or neutral" gear from the lever position. The engine reports the change before the lever
 * is read again, so the letter already on screen is held for up to [LEVER_WAIT_MS] before falling back to "P/N".
 */
class ParkNeutralGear {
    /** True while the engine's gear is park-or-neutral, which is when the lever is worth reading. */
    var needsLever = false
        private set
    private var lever: Int? = null
    private var leverAtMs = 0L
    private var shown: Double? = null
    private var waitingSinceMs: Long? = null

    /** The gear to show for a gear value from the engine. */
    fun onGear(value: Double, nowMs: Long): Double {
        needsLever = value == FieldCodec.GEAR_PARK_OR_NEUTRAL
        val named = if (needsLever) freshName(nowMs) else value
        if (named != null) {
            waitingSinceMs = null
            shown = named
            return named
        }
        val since = waitingSinceMs ?: nowMs.also { waitingSinceMs = it }
        return shown?.takeIf { nowMs - since < LEVER_WAIT_MS } ?: value
    }

    /** A new lever position; returns the gear to show now, or null to leave the gauge as it is. */
    fun onLever(position: Int, nowMs: Long): Double? {
        lever = position
        leverAtMs = nowMs
        if (!needsLever) return null
        return freshName(nowMs)?.also {
            waitingSinceMs = null
            shown = it
        }
    }

    fun reset() {
        needsLever = false
        lever = null
        shown = null
        waitingSinceMs = null
    }

    private fun freshName(nowMs: Long): Double? = lever
        ?.takeIf { nowMs - leverAtMs < LEVER_FRESH_MS }
        ?.let(FieldCodec::parkOrNeutral)
        ?.takeIf { it != FieldCodec.GEAR_PARK_OR_NEUTRAL }

    private companion object {
        const val LEVER_FRESH_MS = 2_000L
        const val LEVER_WAIT_MS = 3_000L
    }
}
