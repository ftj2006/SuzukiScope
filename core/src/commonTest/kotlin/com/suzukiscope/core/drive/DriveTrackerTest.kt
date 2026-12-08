package com.suzukiscope.core.drive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DriveTrackerTest {
    private fun sample(timeMs: Long, rpm: Double = 2000.0, speed: Double = 72.0, fuel: Double = 30.0, volts: Double = 14.1) =
        DriveSample(timeMs, rpm, speed, boostBar = 0.5, powerKw = 40.0, waterC = 90.0, oilC = 95.0, batteryVolts = volts, longTrimPercent = 2.0, fuelLitres = fuel)

    private fun drive(tracker: DriveTracker, seconds: Int) {
        for (s in 0..seconds) tracker.observe("VIN", sample(s * 1000L, fuel = 30.0 - s * 0.01))
    }

    @Test
    fun aDriveEndsAfterTwoMinutesOfSilence() {
        val tracker = DriveTracker()
        drive(tracker, 100)
        assertNull(tracker.finishIfIdle(150_000L))
        val finished = assertNotNull(tracker.finishIfIdle(220_000L))
        assertTrue(finished.distanceKm in 1.99..2.01)
        assertTrue(finished.fuelUsedLitres!! in 0.99..1.01)
        assertEquals(listOf(finished), tracker.log.drives)
        assertNull(tracker.log.current)
    }

    @Test
    fun aQuickRestartStaysTheSameDrive() {
        val tracker = DriveTracker()
        drive(tracker, 60)
        tracker.observe("VIN", sample(90_000L, rpm = 0.0, speed = 0.0))
        tracker.observe("VIN", sample(100_000L))
        assertEquals(0L, tracker.log.current!!.startMs)
        assertTrue(tracker.log.drives.isEmpty())
    }

    @Test
    fun barelyMovingIsNotADriveButIsRemembered() {
        val tracker = DriveTracker()
        tracker.observe("VIN", sample(0L, rpm = 0.0, speed = 0.0, volts = 12.4))
        tracker.observe("VIN", sample(5_000L, speed = 0.0))
        assertNull(tracker.finishIfIdle(500_000L))
        assertTrue(tracker.log.drives.isEmpty())
        val seen = tracker.log.lastSeenFor("VIN")!!
        assertEquals(12.4, seen.batteryVolts)
        assertTrue(seen.batteryEngineOff)
    }

    @Test
    fun powerLossIsCountedOncePerEpisodeAndSurvivesSaving() {
        val tracker = DriveTracker()
        drive(tracker, 60)
        listOf(0.0, 12.0, 15.0, 0.0, 11.0).forEach { tracker.observeDetector(it, 10.0, knock = false) }
        assertEquals(2, tracker.log.current!!.powerLossEvents)
        assertEquals(tracker.log, DriveLog.fromJson(tracker.log.toJson()))
    }
}
