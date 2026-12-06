package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals

class BoostRelativeTest {
    @Test
    fun relativeBoostFallbackUsesManifoldPressureSoIdleShowsVacuum() {
        val field = requireNotNull(FieldRegistry.withExampleDefaults().get("engine.boost_relative"))
        val decode = field.decode
        val reply = ByteArray(160)
        reply[43] = 28   // manifold pressure at idle, kPa
        reply[46] = 85   // barometric pressure, kPa
        reply[149] = 85  // charge pressure before the throttle sits at baro at idle
        assertEquals(-0.57, FieldCodec.decode(decode, reply), 0.001)
        reply[43] = 230.toByte() // full throttle: manifold equals charge pressure
        assertEquals(1.45, FieldCodec.decode(decode, reply), 0.001)
    }
}
