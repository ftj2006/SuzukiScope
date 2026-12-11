package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals

class AdaptiveTimeoutTest {
    @Test
    fun waitsTheFullTimeUntilItHasLearnt() {
        val timeout = AdaptiveTimeout()
        assertEquals(AdaptiveTimeout.MAX_MS, timeout.timeoutMs("7E0 2100"))
        repeat(AdaptiveTimeout.WARM_UP - 1) { timeout.onReply("7E0 2100", 250) }
        assertEquals(AdaptiveTimeout.MAX_MS, timeout.timeoutMs("7E0 2100"))
    }

    @Test
    fun fastRepliesShortenTheWaitButNotBelowTheFloor() {
        val timeout = AdaptiveTimeout()
        repeat(AdaptiveTimeout.WARM_UP) { timeout.onReply("261 2100", 200) }
        assertEquals(AdaptiveTimeout.MIN_MS, timeout.timeoutMs("261 2100"))
        timeout.onReply("261 2100", 400)
        assertEquals(800, timeout.timeoutMs("261 2100"))
    }

    @Test
    fun slowRepliesKeepTheirLongerWaitAndRequestsLearnSeparately() {
        val timeout = AdaptiveTimeout()
        repeat(AdaptiveTimeout.WARM_UP) { timeout.onReply("7E0 2100", 900) }
        assertEquals(AdaptiveTimeout.MAX_MS, timeout.timeoutMs("7E0 2100"))
        assertEquals(AdaptiveTimeout.MAX_MS, timeout.timeoutMs("7E1 2105"))
    }

    @Test
    fun anOldSlowReplyStopsCountingOnceOutOfTheWindow() {
        val timeout = AdaptiveTimeout()
        timeout.onReply("7E1 2105", 700)
        repeat(AdaptiveTimeout.WINDOW) { timeout.onReply("7E1 2105", 300) }
        assertEquals(AdaptiveTimeout.MIN_MS, timeout.timeoutMs("7E1 2105"))
    }
}
