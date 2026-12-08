package com.suzukiscope.core.field

/**
 * When to warn that a cold engine is being pushed: once the push has lasted [HOLD_MS], then not again for
 * [QUIET_MS], so a blip or a run through the gears doesn't repeat it. What counts as cold and as pushing comes
 * from the fields' own limits.
 */
class ColdPushWarning {
    private var pushingSinceMs: Long? = null
    private var warnedAtMs: Long? = null

    /** True when a warning should sound now. */
    fun observe(timeMs: Long, pushingWhileCold: Boolean): Boolean {
        if (!pushingWhileCold) {
            pushingSinceMs = null
            return false
        }
        val since = pushingSinceMs ?: timeMs.also { pushingSinceMs = it }
        if (timeMs - since < HOLD_MS) return false
        if (warnedAtMs?.let { timeMs - it < QUIET_MS } == true) return false
        warnedAtMs = timeMs
        return true
    }

    companion object {
        const val HOLD_MS = 1_000L
        const val QUIET_MS = 30_000L
    }
}
