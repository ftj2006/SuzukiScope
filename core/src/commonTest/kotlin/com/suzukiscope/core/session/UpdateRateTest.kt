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
}
