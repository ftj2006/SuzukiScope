package com.suzukiscope.core.fuel

import com.suzukiscope.core.drive.Drive
import com.suzukiscope.core.drive.unrecordedKmBetween
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FuelCalibrationTest {
    private val vin = "JSAAZC33S00000000"
    private fun refill(day: Long, km: Int?, used: Double?) =
        FuelRefill(day * DAY, 50_000 + (km ?: 0), 8.0, 35.0, tankKm = km, previousLitresAfter = used?.let { 8.0 + it })
    private fun drive(day: Long, km: Double, air: Double) = Drive(vin, day * DAY, day * DAY + 3_600_000, distanceKm = km, fuelFromAirLitres = air)

    @Test
    fun aWellRecordedTankCalibratesAirFlowFuel() {
        val refills = listOf(refill(1, null, null), refill(10, 400, 30.0))
        // 380 of 400 km recorded (95%), 25 L by air flow against 30 L from the tank.
        val drives = listOf(drive(3, 200.0, 13.0), drive(6, 180.0, 12.0))
        val calibration = FuelCalibration.of(refills, drives)!!
        assertEquals(1.2, calibration.factor, 0.001)
        assertEquals(1, calibration.tanks)
    }

    @Test
    fun aTankWithUnrecordedDrivesIsLeftOut() {
        val refills = listOf(refill(1, null, null), refill(10, 400, 30.0))
        val drives = listOf(drive(3, 200.0, 13.0))
        val tank = FuelCalibration.tanks(refills, drives).single()
        assertEquals(0.5, tank.coverage, 0.001)
        assertNull(tank.factor)
        assertNull(FuelCalibration.of(refills, drives))
    }

    @Test
    fun anOddTankCannotSwingTheFactorFar() {
        val refills = listOf(refill(1, null, null), refill(10, 400, 60.0))
        assertEquals(FuelCalibration.MAX_FACTOR, FuelCalibration.of(refills, listOf(drive(3, 400.0, 25.0)))!!.factor)
    }

    @Test
    fun theOdometerShowsDistanceThatWasntRecorded() {
        val older = Drive(vin, 0, 1, distanceKm = 20.0, startOdometerKm = 50_000)
        assertEquals(30, unrecordedKmBetween(older, Drive(vin, 2, 3, startOdometerKm = 50_050)))
        // Within the distance estimate's error: nothing flagged.
        assertNull(unrecordedKmBetween(older, Drive(vin, 2, 3, startOdometerKm = 50_021)))
        assertNull(unrecordedKmBetween(older, Drive(vin, 2, 3)))
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
