package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals

class PowerBalanceTest {
    @Test
    fun cutsTheRightInjector() {
        assertEquals("300B0780800000", PowerBalance.cutCommand(1))
        assertEquals("300B0710100000", PowerBalance.cutCommand(4))
    }

    @Test
    fun rotatesTheOrderEachRound() {
        assertEquals(listOf(1, 2, 3, 4), PowerBalance.roundOrder(listOf(1, 2, 3, 4), 1))
        assertEquals(listOf(2, 3, 4, 1), PowerBalance.roundOrder(listOf(1, 2, 3, 4), 2))
    }

    @Test
    fun flagsOnlyAClearlyWeakCylinder() {
        // The 6 Dec laptop run: 115/114/129/128 rpm is balanced.
        assertEquals(emptyList(), PowerBalance.weakCylinders(mapOf(1 to 115.0, 2 to 114.0, 3 to 129.0, 4 to 128.0)))
        assertEquals(listOf(3), PowerBalance.weakCylinders(mapOf(1 to 120.0, 2 to 118.0, 3 to 40.0, 4 to 125.0)))
    }

    @Test
    fun averagesEachCylinder() {
        val cuts = listOf(BalanceCut(1, 1, 850.0, 740.0), BalanceCut(2, 1, 850.0, 720.0), BalanceCut(1, 2, 850.0, 750.0))
        assertEquals(mapOf(1 to 120.0, 2 to 100.0), PowerBalance.meanDips(cuts))
    }
}
