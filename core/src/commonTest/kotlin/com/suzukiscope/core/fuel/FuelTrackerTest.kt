package com.suzukiscope.core.fuel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuelTrackerTest {
    private var now = 0L

    private fun raw(litres: Double) = (litres / FuelTracker.TANK_LITRES * 255).toInt()

    /** A stationary connection at [litres], with a couple of litres of slosh either way. */
    private fun connect(tracker: FuelTracker, litres: Double, odometer: Int?): List<FuelRefill> {
        tracker.newSession()
        return (0 until 80).mapNotNull {
            now += 200
            tracker.observe(now, raw(litres + (it % 5 - 2)), 0, odometer).refill
        }
    }

    @Test
    fun aRefillIsLoggedOnceWithTheOdometerAndTheFirstHasNoEconomy() {
        val tracker = FuelTracker()
        assertTrue(connect(tracker, 8.0, 52_000).isEmpty())
        val refill = connect(tracker, 33.0, 52_100).single()
        assertEquals(52_100, refill.odometerKm)
        assertEquals(25.0, refill.litresAdded, 0.5)
        assertNull(refill.litresPer100Km)
    }

    @Test
    fun theNextRefillReportsWhatThePreviousTankDid() {
        val tracker = FuelTracker(FuelState(lastLitres = 8.0))
        connect(tracker, 33.0, 52_000)
        connect(tracker, 9.0, 52_320)
        val refill = connect(tracker, 35.0, 52_330).single()
        assertEquals(330, refill.tankKm)
        assertEquals(24.0 / 330 * 100, assertNotNull(refill.litresPer100Km), 0.3)
    }

    @Test
    fun sloshAndSmallTopUpsAreNotRefills() {
        val tracker = FuelTracker(FuelState(lastLitres = 15.0))
        assertTrue(connect(tracker, 18.0, 52_000).isEmpty())
        assertTrue(connect(tracker, 15.0, 52_001).isEmpty())
    }

    @Test
    fun theSavedLevelIsKeptUntilTheNewOneHasSettled() {
        val tracker = FuelTracker(FuelState(lastLitres = 8.0))
        repeat(10) {
            now += 200
            tracker.observe(now, raw(33.0), 0, 52_000)
        }
        assertEquals(8.0, tracker.state.lastLitres)
    }

    @Test
    fun repliesResumingAfterAGapAreCheckedAgain() {
        val tracker = FuelTracker(FuelState(lastLitres = 8.0))
        connect(tracker, 8.0, 52_000)
        now += 5 * 60_000
        val refills = (0 until 80).mapNotNull {
            now += 200
            tracker.observe(now, raw(30.0), 0, 52_000).refill
        }
        assertEquals(1, refills.size)
    }

    @Test
    fun pumpLitresReplaceTheEstimateAndChangeTheNextTank() {
        val tracker = FuelTracker(FuelState(lastLitres = 8.0))
        val first = connect(tracker, 33.0, 52_000).single()
        connect(tracker, 9.0, 52_320)

        tracker.setPumpLitres(first.timeMs, 20.0)
        val second = connect(tracker, 35.0, 52_330).single()

        assertEquals(20.0, tracker.state.refills.first().litresAdded)
        val used = first.litresBefore + 20.0 - second.litresBefore
        assertEquals(used / 330 * 100, assertNotNull(second.litresPer100Km), 0.001)

        tracker.setPumpLitres(first.timeMs, null)
        val relinked = tracker.state.refills
        assertEquals(first.litresAdded, relinked.first().litresAdded)
        assertEquals(first.litresAfter, assertNotNull(relinked.last().previousLitresAfter), 0.001)
    }

    @Test
    fun theExportListsEveryRefillWithABlankReceiptColumn() {
        val tracker = FuelTracker(FuelState(lastLitres = 8.0))
        connect(tracker, 33.0, 52_000)
        connect(tracker, 9.0, 52_320)
        connect(tracker, 35.0, 52_330)

        val lines = tracker.state.refills.toCsv { "when" }.trim().lines()

        assertEquals(3, lines.size)
        val columns = lines.first().split(',')
        val last = lines.last().split(',')
        assertEquals(columns.size, last.size)
        assertEquals("52330", last[columns.indexOf("odometer_km")])
        assertEquals("", last[columns.indexOf("receipt_litres")])
        assertEquals("330", last[columns.indexOf("km_since_last_refill")])
    }
}
