package com.suzukiscope.core.session

/**
 * How long to wait for each live request's reply on this connection, learnt from its own replies. A reply either comes
 * back quickly or not at all (Norman's Wi-Fi adapter, Dec 2026: 0.2-0.4 s, almost nothing between 0.7 and 1.5 s), so
 * waiting the full [MAX_MS] for a lost one only lengthens the gap. Each request (module + payload) starts at [MAX_MS]
 * and, once it has [WARM_UP] successful replies, waits [FACTOR] x the slowest of its recent ones, kept within
 * [MIN_MS]..[MAX_MS]. Slow replies (e.g. a busy engine's 21 00) raise their own timeout again.
 * One instance per connection: a new connect, adapter or car starts over.
 */
class AdaptiveTimeout {
    private val recent = HashMap<String, ArrayDeque<Long>>()

    fun timeoutMs(key: String): Long {
        val times = recent[key] ?: return MAX_MS
        if (times.size < WARM_UP) return MAX_MS
        return (times.max() * FACTOR).toLong().coerceIn(MIN_MS, MAX_MS)
    }

    /** The current wait per request, for the connection log, e.g. "7E0 2100 650 ms". */
    fun summary(): String = recent.keys.sorted().joinToString(", ") { "$it ${timeoutMs(it)} ms" }

    /** A reply that answered the request, [elapsedMs] after it was sent. */
    fun onReply(key: String, elapsedMs: Long) {
        val times = recent.getOrPut(key) { ArrayDeque() }
        times.addLast(elapsedMs)
        if (times.size > WINDOW) times.removeFirst()
    }

    companion object {
        const val MIN_MS = 600L
        const val MAX_MS = 1500L
        const val WARM_UP = 20
        const val WINDOW = 50
        const val FACTOR = 2.0
    }
}
