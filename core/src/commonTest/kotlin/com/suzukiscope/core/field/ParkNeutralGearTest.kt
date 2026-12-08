package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ParkNeutralGearTest {
    private val either = FieldCodec.GEAR_PARK_OR_NEUTRAL
    private val gear = ParkNeutralGear()

    @Test
    fun theOldGearIsHeldUntilTheLeverCatchesUp() {
        gear.onLever(11, 0)
        assertEquals(1.0, gear.onGear(1.0, 100))
        assertEquals(1.0, gear.onGear(either, 500))
        assertEquals(FieldCodec.GEAR_NEUTRAL, gear.onLever(9, 900))
        assertEquals(FieldCodec.GEAR_NEUTRAL, gear.onGear(either, 1_000))
    }

    @Test
    fun leavingParkDoesNotShowEitherWhenTheLeverArrivesFirst() {
        gear.onLever(10, 0)
        assertEquals(FieldCodec.GEAR_PARK, gear.onGear(either, 100))
        assertNull(gear.onLever(8, 500))
        assertEquals(FieldCodec.GEAR_REVERSE, gear.onGear(FieldCodec.GEAR_REVERSE, 700))
    }

    @Test
    fun anUnknownLeverFallsBackToEither() {
        assertEquals(either, gear.onGear(either, 0))
        gear.onLever(10, 100)
        assertEquals(FieldCodec.GEAR_PARK, gear.onGear(either, 200))
        assertEquals(FieldCodec.GEAR_PARK, gear.onGear(either, 3_000))
        assertEquals(either, gear.onGear(either, 6_000))
    }
}
