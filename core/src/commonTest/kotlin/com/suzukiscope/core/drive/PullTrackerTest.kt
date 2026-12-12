package com.suzukiscope.core.drive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PullTrackerTest {
    private val vin = "JSAAZC33S00000001"

    private fun sample(t: Long, kmh: Double, rpm: Double, pedal: Double = 100.0, gear: Int? = 2, kw: Double? = 80.0, cut: Boolean = false) =
        PullSample(t, rpm, kmh, gear, pedal, cut, kw, 1.0, 30.0, 10.0)

    @Test
    fun standingStartTimesZeroTo100AndCarriesOnThroughAGearChange() {
        val tracker = PullTracker()
        // Pedal down at 0.2 s, moving from 0.4 s at 10 km/h per 200 ms reply: 0.5 km/h at 0.41 s, 100 km/h at 2.4 s.
        tracker.observe(vin, sample(0, 0.0, 900.0, pedal = 0.0))
        var finished: Pull? = null
        for (i in 1..20) {
            val t = i * 200L
            val kmh = ((i - 2) * 10.0).coerceAtLeast(0.0)
            // The driver lifts for the 2-3 change between 90 and 110 km/h.
            val pedal = if (kmh in 95.0..105.0) 0.0 else 100.0
            finished = tracker.observe(vin, sample(t, kmh, 2000.0 + i * 200, pedal = pedal, gear = if (kmh < 100) 2 else 3)) ?: finished
        }
        assertNull(finished)
        assertNull(tracker.observe(vin, sample(4_200, 180.0, 6000.0, pedal = 0.0)))
        val pull = assertNotNull(tracker.observe(vin, sample(5_800, 175.0, 5800.0, pedal = 0.0)))
        assertTrue(pull.standingStart)
        assertEquals(1_990L, pull.zeroTo100Ms)
        assertEquals(listOf(2, 3), pull.gears)
        assertNotNull(pull.eightyTo120Ms)
        assertEquals(pull, tracker.log.bestZeroTo100For(vin))
    }

    @Test
    fun aLaunchCountsWhenThePedalReachesTheFloorAfterMovingOff() {
        // Speeds, pedal and timing as an automatic recorded a real one, with over a second between replies.
        val tracker = PullTracker()
        listOf(
            Triple(0L, 0.0, 24.0), Triple(1_200L, 12.0, 40.0), Triple(2_400L, 29.0, 69.0), Triple(3_700L, 49.0, 100.0),
            Triple(6_000L, 78.0, 100.0), Triple(7_200L, 90.0, 100.0), Triple(8_400L, 101.0, 100.0), Triple(9_600L, 111.0, 100.0),
        ).forEach { (t, kmh, pedal) -> assertNull(tracker.observe(vin, sample(t, kmh, 1500.0 + kmh * 40, pedal = pedal))) }
        tracker.observe(vin, sample(10_800, 112.0, 3000.0, pedal = 0.0))
        val pull = assertNotNull(tracker.observe(vin, sample(12_000, 110.0, 3000.0, pedal = 0.0)))
        assertTrue(pull.standingStart)
        assertEquals(0.0, pull.points.first().speedKmh)
        // Moving at 0.05 s, 100 km/h at about 8.29 s.
        assertEquals(8_240L, pull.zeroTo100Ms!!, 20L)
        assertEquals(8_290L, pull.hundredAtMs!!, 20L)
    }

    private fun assertEquals(expected: Long, actual: Long, within: Long) =
        assertTrue(kotlin.math.abs(expected - actual) <= within, "expected about $expected, was $actual")

    @Test
    fun pullingAwayGentlyThenFlooringItIsNotAStandingStart() {
        val tracker = PullTracker()
        for (i in 0..10) tracker.observe(vin, sample(i * 1_000L, i * 3.0, 1500.0, pedal = 15.0))
        for (i in 0..10) tracker.observe(vin, sample(11_000L + i * 1_000, 40.0 + i * 8, 2500.0 + i * 300))
        val pull = assertNotNull(tracker.finishNow())
        assertTrue(!pull.standingStart)
        assertNull(pull.zeroTo100Ms)
        assertEquals(40.0, pull.points.first().speedKmh)
    }

    @Test
    fun aLostReplyDoesNotCutARunInTwo() {
        val tracker = PullTracker()
        tracker.observe(vin, sample(0, 0.0, 900.0))
        // Nothing heard between 3 and 5.5 seconds.
        for (t in listOf(500L, 1_000L, 2_000L, 3_000L, 5_500L, 6_500L, 7_500L)) {
            assertNull(tracker.observe(vin, sample(t, t * 0.015, 1500.0 + t / 2)))
        }
        val pull = assertNotNull(tracker.finishNow())
        assertEquals(1, tracker.log.recentFor(vin).size)
        assertNotNull(pull.zeroTo100Ms)
    }

    @Test
    fun aShortStabIsNotAPull() {
        val tracker = PullTracker()
        tracker.observe(vin, sample(0, 60.0, 2500.0))
        tracker.observe(vin, sample(500, 62.0, 2600.0))
        assertNull(tracker.observe(vin, sample(3_000, 62.0, 2600.0, pedal = 0.0)))
        assertTrue(tracker.log.recent.isEmpty())
    }

    @Test
    fun rollingPullKeepsTheBestByPeakPower() {
        val tracker = PullTracker()
        fun pull(start: Long, kw: Double) {
            for (i in 0..15) tracker.observe(vin, sample(start + i * 200L, 60.0 + i, 2500.0 + i * 150, kw = kw))
            tracker.observe(vin, sample(start + 5_000, 80.0, 3000.0, pedal = 0.0))
        }
        pull(0, 100.0)
        pull(20_000, 90.0)
        assertEquals(2, tracker.log.recentFor(vin).size)
        assertEquals(100.0, tracker.log.bestFor(vin)!!.peakPowerKw)
        assertNull(tracker.log.bestZeroTo100For(vin))
        assertEquals(tracker.log, PullLog.fromJson(tracker.log.toJson()))
    }

    @Test
    fun sharedRunLeavesOutTheVinAndImportsOnce() {
        val pull = Pull(vin, 1_000, listOf(PullPoint(0, 3000.0, 60.0, 2, 80.0, 255.0, 1.0, 30.0, 10.0)))
        val text = PullExport.of(pull, "Paul", "MANUAL").toJson()
        assertTrue(vin !in text && "000001" in text)
        val imported = assertNotNull(PullExport.fromJson(text)).toImported()
        assertEquals("Paul", imported.label)
        val log = PullLog().withImported(imported).withImported(imported)
        assertEquals(1, log.imported.size)
        assertTrue(log.withoutImported(imported).imported.isEmpty())
        assertNull(PullExport.fromJson("{}"))
    }

    @Test
    fun runsAndDrivesGroupByTag() {
        val live = Drive(vin, 1_000, 600_000, distanceKm = 5.0)
        val tag = vin.takeLast(6)
        // A drive kept under the tag alone (as older imports were) belongs to the same car.
        val later = Drive(tag, 2_000_000, 2_600_000, distanceKm = 7.0, source = "raw log")
        val log = DriveLog(drives = listOf(later, live))
        assertEquals(listOf(later, live), log.drivesFor(vin))
        assertEquals(listOf(tag), log.carTags)
        val pull = Pull(tag, 5_000, emptyList())
        assertEquals(listOf(pull), PullLog().withPull(pull).recentFor(vin))
    }

    @Test
    fun fuelFromAirFlowAddsUpOverADriveAndGivesEconomy() {
        // 10 g/s for an hour at cruise: 36 kg of air, about 2.45 kg of petrol, about 3.29 L.
        assertEquals(3.287, FuelFromAir.litres(10.0, 3600.0, 0.0, false), 0.01)
        assertEquals(0.0, FuelFromAir.litres(10.0, 3600.0, 0.0, fuelCut = true))
        // Richer under boost.
        assertEquals(true, FuelFromAir.litres(10.0, 1.0, 0.8, false) > FuelFromAir.litres(10.0, 1.0, 0.0, false))
        val tracker = DriveTracker()
        for (i in 0..600) {
            tracker.observe(vin, DriveSample(i * 1000L, 2500.0, 72.0, 0.0, null, 90.0, 95.0, 14.0, 0.0, null, airFlowGs = 10.0))
        }
        val drive = tracker.finishNow()!!
        assertEquals(12.0, drive.distanceKm, 0.01)
        assertEquals(10.0 * 600 / 14.7 / 745, drive.fuelFromAirLitres!!, 0.001)
        assertEquals(drive.fuelFromAirLitres!! / 12.0 * 100, drive.litresPer100Km!!, 0.001)
    }
}
