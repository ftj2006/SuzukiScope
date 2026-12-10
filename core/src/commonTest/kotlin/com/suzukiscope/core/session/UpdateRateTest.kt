package com.suzukiscope.core.session

import com.suzukiscope.core.field.DecodeSpec
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.field.RequestSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateRateTest {
    @Test
    fun updateRateSurvivesSaveAndLoad() {
        val registry = FieldRegistry.withExampleDefaults()
        registry.setUpdateEveryMs("engine.rpm", 10_000L)
        val restored = FieldRegistry.withExampleDefaults().apply { loadFromJson(registry.toJson()) }
        assertEquals(10_000L, restored.get("engine.rpm")!!.updateEveryMs)
        assertEquals(0L, restored.get("engine.speed")!!.updateEveryMs)
    }

    @Test
    fun negativeRatesAreTreatedAsEveryCycle() {
        val registry = FieldRegistry.withExampleDefaults()
        registry.setUpdateEveryMs("engine.rpm", -5)
        assertEquals(0L, registry.get("engine.rpm")!!.updateEveryMs)
    }

    @Test
    fun anOlderSaveDoesNotMakeOutsideTemperatureEveryCycle() {
        val id = "bcm.can.08.outside_temperature_p0"
        val catalog = listOf(FieldDefinition(id = id, label = "Outside temperature", unit = "C",
            request = RequestSpec(targetAddress = 0x271, mode = 0x21, params = listOf(8)), decode = DecodeSpec()))
        fun load(json: String?) = FieldRegistry.withExampleDefaults().apply { json?.let(::loadFromJson); mergeCatalog(catalog) }
        val fresh = load(null)
        assertEquals(60_000L, fresh.get(id)!!.updateEveryMs)
        // Saved by an older version with the rate at "every cycle".
        val olderSave = fresh.toJson().replace(Regex("\"updateEveryMs\":\\s*60000"), "\"updateEveryMs\": 0")
        assertTrue("\"updateEveryMs\": 0" in olderSave)
        assertEquals(60_000L, load(olderSave).get(id)!!.updateEveryMs)
        // A rate the user sets, even every cycle, is kept.
        val mine = load(olderSave).apply { setUpdateEveryMs(id, 0) }
        assertEquals(0L, load(mine.toJson()).get(id)!!.updateEveryMs)
    }

    private fun field(id: String, address: Int, priority: com.suzukiscope.core.field.PollPriority? = null) = FieldDefinition(
        id = id, label = id, unit = "", request = RequestSpec(targetAddress = address, mode = 0x21, params = listOf(0)), decode = DecodeSpec(),
        priority = priority,
    )

    @Test
    fun engineAndGMeterAreFastByDefault() {
        assertEquals(com.suzukiscope.core.field.PollPriority.FAST, field("e", 0x7E0).pollPriority)
        assertEquals(com.suzukiscope.core.field.PollPriority.FAST, field(com.suzukiscope.core.gforce.GForceFieldIds.LATERAL, 0x261).pollPriority)
        assertEquals(com.suzukiscope.core.field.PollPriority.NORMAL, field("brake", 0x261).pollPriority)
        assertEquals(com.suzukiscope.core.field.PollPriority.SLOW, field("outside", 0x271).copy(updateEveryMs = 60_000).pollPriority)
    }

    @Test
    fun fastModulesEveryCycleNormalOnesTakeTurnsSlowOnesWait() {
        val turns = ModuleTurns()
        val due = listOf(
            field("e", 0x7E0), field(com.suzukiscope.core.gforce.GForceFieldIds.LATERAL, 0x261), field("brake", 0x261),
            field("tcm", 0x7E1), field("bcm", 0x271, com.suzukiscope.core.field.PollPriority.SLOW), field("csw", 0x79A),
        )
        // Which fields each cycle reads (their order is checked separately).
        val picked = (0..5).map { turns.pick(it * 400L, due).map { f -> f.id }.toSet() }
        val fast = setOf("e", com.suzukiscope.core.gforce.GForceFieldIds.LATERAL, "brake")
        assertEquals(fast + "bcm", picked[0])
        // Normal modules in address order: CSW (79A), then gearbox (7E1).
        assertEquals(fast + "csw", picked[1])
        assertEquals(fast, picked[2])
        assertEquals(fast + "tcm", picked[3])
        assertEquals(fast, picked[4])
        assertEquals(fast + "csw", picked[5])
        // The slow module again once its time is up.
        assertTrue("bcm" in turns.pick(6_000L, due).map { it.id })
    }

    @Test
    fun theUserCanMakeAModuleFastOrSlow() {
        val turns = ModuleTurns()
        val due = listOf(field("e", 0x7E0), field("tcm", 0x7E1, com.suzukiscope.core.field.PollPriority.FAST))
        assertEquals(setOf("e", "tcm"), turns.pick(0, due).map { it.id }.toSet())
        // One module alone, or nothing fast: everything due is read, as before.
        assertEquals(listOf("tcm", "bcm"), ModuleTurns().pick(0, listOf(field("tcm", 0x7E1), field("bcm", 0x271))).map { it.id })
        assertEquals(listOf("e"), ModuleTurns().pick(0, listOf(field("e", 0x7E0))).map { it.id })
    }

    @Test
    fun eachCycleStartsWithTheModuleTheLastOneEndedOn() {
        val turns = ModuleTurns()
        // Fields of the two modules interleaved, as the dashboard order might have them.
        val due = listOf(field("e1", 0x7E0), field(com.suzukiscope.core.gforce.GForceFieldIds.METER, 0x261), field("e2", 0x7E0))
        val modules = (1..4).map { turns.pick(0, due).map { it.request.targetAddress }.distinct() }
        assertEquals(listOf(listOf(0x7E0, 0x261), listOf(0x261, 0x7E0), listOf(0x7E0, 0x261), listOf(0x261, 0x7E0)), modules)
        // A module's fields are read together, so each is asked once a cycle.
        assertEquals(listOf("e1", "e2", com.suzukiscope.core.gforce.GForceFieldIds.METER), ModuleTurns().pick(0, due).map { it.id })
    }
}
