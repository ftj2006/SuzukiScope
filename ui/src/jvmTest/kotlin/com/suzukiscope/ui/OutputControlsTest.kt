package com.suzukiscope.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutputControlsTest {
    @Test
    fun everyOutputHasAHeading() {
        val labels = ENGINE_OUTPUT_CONTROLS.map { it.label } + RANGED_ENGINE_OUTPUT_CONTROLS.map { it.label }
        assertTrue(labels.none { outputGroup(it) == "Other" }, labels.filter { outputGroup(it) == "Other" }.toString())
        assertEquals(4, ENGINE_OUTPUT_CONTROLS.count { outputGroup(it.label) == "Injectors" })
    }

    @Test
    fun injectorCutsNeedAWarmEngine() {
        assertTrue(ENGINE_OUTPUT_CONTROLS.filter { outputGroup(it.label) == "Injectors" }.all { it.minCoolantC == INJECTOR_MIN_COOLANT_C })
    }

    @Test
    fun repliesReadPlainly() {
        assertEquals("Accepted", interpretOutputReply("70 0B 07"))
        assertTrue(interpretOutputReply("7F 30 22").contains("warm"))
    }
}
