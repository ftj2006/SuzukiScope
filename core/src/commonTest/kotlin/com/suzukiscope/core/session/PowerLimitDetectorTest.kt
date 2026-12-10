package com.suzukiscope.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PowerLimitDetectorTest {

    private fun pull(airflow: Double, advance: Double = 5.0, pedal: Double = 100.0, target: Double = 100.0, chargeAirC: Double = 25.0) =
        PowerLimitSample(
            timestampMs = 0, rpm = 4100.0, speedKmh = 100.0, gear = 3, pedalPercent = pedal,
            targetThrottlePercent = target, manifoldKpa = 220.0, airflowGps = airflow, advanceDegrees = advance,
            fuelCut = false, chargeAirTempC = chargeAirC, baroKpa = 84.0,
        )

    /** Learns [values] as one settled pull: the first replies only let boost settle, as on the road. */
    private fun PowerLimitDetector.feed(values: List<Double>) {
        repeat(PowerLimitDetector.MIN_SETTLED_SAMPLES - 1) { observe(pull(values.first()), learn = false) }
        values.forEach { observe(pull(it), learn = true) }
    }

    @Test
    fun referenceIsTheThirdBestSoOneGlitchCannotSetIt() {
        val detector = PowerLimitDetector()
        detector.feed(listOf(100.0, 101.0, 102.0, 99.0, 100.0, 98.0, 100.0, 250.0))
        // Third-best of 250, 102, 101 is 101; the 250 glitch alone doesn't set the reference.
        val result = detector.observe(pull(101.0), learn = false)!!
        assertEquals(100.0, result.airflowAvailablePercent!!, 0.5)
    }

    @Test
    fun weakerPullsNeverLowerTheReference() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 110.0 })
        detector.feed(List(20) { 90.0 })
        assertEquals(90.0 / 110.0 * 100, detector.observe(pull(90.0), learn = false)!!.airflowAvailablePercent!!, 0.5)
    }

    @Test
    fun noReferenceUntilEnoughSamplesAndNothingLearnedWithoutPermission() {
        val detector = PowerLimitDetector()
        repeat(20) { detector.observe(pull(110.0), learn = false) }
        assertNull(detector.observe(pull(110.0), learn = false)!!.airflowAvailablePercent)
        detector.feed(List(7) { 110.0 })
        assertNull(detector.observe(pull(110.0), learn = false)!!.airflowAvailablePercent)
    }

    @Test
    fun partPedalIsNotLearnedAndThrottleReductionIsReported() {
        val detector = PowerLimitDetector()
        repeat(20) { detector.observe(pull(60.0, pedal = 85.0, target = 50.0), learn = true) }
        assertEquals(0, detector.coverage().airflowCells)
        assertEquals(35.0, detector.observe(pull(60.0, pedal = 100.0, target = 65.0), learn = true)!!.throttleReductionPercent, 0.01)
    }

    @Test
    fun warmerChargeAirIsCorrectedUpwards() {
        val cool = PowerLimitDetector.correctedAirflow(pull(100.0, chargeAirC = 25.0))
        val hot = PowerLimitDetector.correctedAirflow(pull(100.0, chargeAirC = 55.0))
        assertTrue(hot > cool * 1.04 && hot < cool * 1.06)
    }

    @Test
    fun storeKeepsVehiclesApartAndExportsWithoutAnyOfTheVin() {
        val store = PowerReferenceStore()
        store.detectorFor("JSAAZC33S00117221").feed(List(8) { 110.0 })
        store.detectorFor("JSAAZC33S00403051").feed(List(8) { 90.0 })
        val restored = PowerReferenceStore().apply { loadJson(store.toJson()) }
        repeat(2) { restored.detectorFor("JSAAZC33S00117221").observe(pull(110.0), learn = false) }
        val mine = restored.detectorFor("JSAAZC33S00117221").observe(pull(110.0), learn = false)!!
        assertEquals(110.0 / BoosterPowerReference.snapshot.airflowCells.getValue("3/4000").reference!! * 100, mine.airflowAvailablePercent!!, 0.5)
        assertEquals(BoosterPowerReference.NAME, restored.detectorFor("JSAAZC33S00117221").referenceName)
        assertNull(restored.detectorFor("JSAAZC33S00403051").referenceName)

        val exports = store.exportJsonByVin(0)
        assertEquals(setOf("JSAAZC33S00117221", "JSAAZC33S00403051"), exports.keys)
        exports.values.forEach { export ->
            assertTrue("117221" !in export && "403051" !in export)
            assertTrue("JSAAZC33S00" !in export)
        }
        assertNotEquals(PowerReferenceStore.anonymousId("JSAAZC33S00117221"), PowerReferenceStore.anonymousId("JSAAZC33S00403051"))
    }

    @Test
    fun overallReductionCombinesAirflowAndTiming() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 100.0 })
        // 90% airflow and 4 degrees below best timing: 1 - 0.9 * (1 - 0.0025 * 16) = 13.6%.
        assertEquals(13.6, detector.observe(pull(90.0, advance = 1.0), learn = false)!!.reductionPercent!!, 0.05)
        assertEquals(13.6, detector.observe(pull(40.0, pedal = 50.0, target = 50.0).copy(timestampMs = 1000), learn = false)!!.reductionPercent!!, 0.05)
    }

    @Test
    fun lowerBoostTuneIsLearnedButSpoolUpIsNot() {
        // A tune holding 172 kPa (88 above ambient), as the lower-boost automatic does above 5,000 rpm.
        val detector = PowerLimitDetector()
        repeat(10) { detector.observe(pull(100.0).copy(manifoldKpa = 172.0, timestampMs = it * 500L), learn = true) }
        assertEquals(10 - (PowerLimitDetector.MIN_SETTLED_SAMPLES - 1), detector.snapshot().airflowCells.values.single().sampleCount)
        // Boost still climbing 20 kPa a reply never settles, so nothing is learned.
        val spool = PowerLimitDetector()
        repeat(6) { spool.observe(pull(100.0).copy(manifoldKpa = 140.0 + it * 20, timestampMs = it * 500L), learn = true) }
        assertTrue(spool.snapshot().airflowCells.isEmpty())
    }

    @Test
    fun spoolUpIsNotCountedAsAReduction() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 100.0 })
        detector.observe(pull(60.0).copy(manifoldKpa = 150.0), learn = false)
        assertEquals(0, detector.observe(pull(80.0).copy(manifoldKpa = 185.0), learn = false)!!.reductionHeldAgeSeconds)
    }

    @Test
    fun longTermIgnoresOccasionalCutsButShowsAConstantShortfall() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 100.0 })
        repeat(80) { index -> detector.observe(pull(if (index % 10 == 0) 50.0 else 100.0).copy(timestampMs = (index + 1) * 1000L), learn = false) }
        assertEquals(0.0, detector.observe(pull(100.0).copy(timestampMs = 81_000), learn = false)!!.longTermReductionPercent!!, 0.5)
        repeat(300) { index -> detector.observe(pull(92.0).copy(timestampMs = (index + 82) * 1000L), learn = false) }
        assertEquals(8.0, detector.observe(pull(92.0).copy(timestampMs = 382_000), learn = false)!!.longTermReductionPercent!!, 0.5)
    }

    @Test
    fun trendSamplesAtMostOncePerSecondAndRetainsFiveMinutes() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 100.0 })
        repeat(1500) { index ->
            detector.observe(pull(90.0).copy(timestampMs = (index + 1) * 200L), learn = false)
        }
        assertEquals(300, detector.snapshot().recentReductions.size)
        assertEquals(10.0, detector.observe(pull(90.0).copy(timestampMs = 301_000), learn = false)!!.longTermReductionPercent!!, 0.5)
    }

    @Test
    fun comparisonBaselineIsFixedAndMissingCellsRemainUnavailable() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 90.0 })
        val learned = detector.snapshot()
        val reference = PowerLimitDetector().apply { feed(List(8) { 100.0 }) }.snapshot()
        detector.useComparisonBaseline("booster", reference)
        repeat(10) { detector.observe(pull(120.0), learn = true) }
        assertEquals(10.0, detector.observe(pull(90.0), learn = false)!!.reductionPercent!!, 0.1)
        assertNull(detector.observe(pull(90.0).copy(gear = 5, timestampMs = 60_001), learn = false)!!.reductionPercent)
        assertEquals(90.0, learned.airflowCells.getValue("3/4000").reference!!, 0.01)
    }

    @Test
    fun holdsLastValidReductionForOneMinuteWithoutFillingTrend() {
        val detector = PowerLimitDetector()
        detector.feed(List(8) { 100.0 })
        detector.observe(pull(90.0).copy(timestampMs = 1_000), learn = false)
        val count = detector.snapshot().recentReductions.size
        val held = detector.observe(pull(30.0, pedal = 20.0).copy(timestampMs = 31_000), learn = false)!!
        assertEquals(10.0, held.reductionPercent!!, 0.1)
        assertEquals(30, held.reductionHeldAgeSeconds)
        assertEquals(count, detector.snapshot().recentReductions.size)
        assertNull(detector.observe(pull(30.0, pedal = 20.0).copy(timestampMs = 61_001), learn = false)!!.reductionPercent)
    }

    @Test
    fun baselineChoicePersistsAndSwitchingClearsTheOldTrend() {
        val vin = "JSAAZC33S00117221"
        val store = PowerReferenceStore()
        val detector = store.detectorFor(vin)
        repeat(60) { index -> detector.observe(pull(90.0).copy(timestampMs = index * 1000L), learn = false) }
        assertTrue(detector.snapshot().recentReductions.isNotEmpty())
        store.setBoosterReference(vin, false)
        assertTrue(detector.snapshot().recentReductions.isEmpty())
        val restored = PowerReferenceStore().apply { loadJson(store.toJson()) }
        assertNull(restored.detectorFor(vin).referenceName)
        restored.setBoosterReference(vin, true)
        assertEquals(BoosterPowerReference.NAME, PowerReferenceStore().apply { loadJson(restored.toJson()) }.detectorFor(vin).referenceName)
    }

    @Test
    fun oldTrendSamplingIsDiscardedWithoutLosingLearnedCells() {
        val detector = PowerLimitDetector()
        detector.load(PowerLimitDetector.Snapshot(
            airflowCells = mapOf("3/4000" to PowerLimitDetector.Cell(listOf(100.0, 100.0, 100.0), 8)),
            recentReductions = List(100) { 5.0 },
        ))
        assertTrue(detector.snapshot().recentReductions.isEmpty())
        assertEquals(100.0, detector.snapshot().airflowCells.getValue("3/4000").reference!!)
    }

    @Test
    fun boosterBaselineDetectsRecordedFifthGearShortfall() {
        val detector = PowerLimitDetector().apply { useComparisonBaseline(BoosterPowerReference.NAME, BoosterPowerReference.snapshot) }
        val sample = pull(104.0, advance = 6.5, chargeAirC = 44.0).copy(
            gear = 5, rpm = 4100.0, manifoldKpa = 211.0,
        )
        repeat(2) { detector.observe(sample, learn = false) }
        val result = detector.observe(sample, learn = false)!!
        assertTrue(result.reductionPercent!! in 6.0..8.5)
        assertEquals(10.0, result.boostDeficitKpa!!, 0.1)
    }

    @Test
    fun trendExcludesBriefDemandAndActualThrottleClosure() {
        val detector = PowerLimitDetector().apply { useComparisonBaseline("booster", BoosterPowerReference.snapshot) }
        val sample = pull(100.0).copy(timestampMs = 1000, actualThrottlePercent = 100.0)
        detector.observe(sample, learn = false)
        detector.observe(sample.copy(timestampMs = 1200, actualThrottlePercent = 50.0), learn = false)
        detector.observe(sample.copy(timestampMs = 1400), learn = false)
        assertTrue(detector.snapshot().recentReductions.isEmpty())
        val closed = detector.observe(sample.copy(timestampMs = 1600, actualThrottlePercent = 50.0), learn = false)!!
        assertEquals(50.0, closed.throttleReductionPercent, 0.01)
        assertTrue(detector.snapshot().recentReductions.isEmpty())
    }

    @Test
    fun aSuddenTimingPullAtSettledBoostCountsOnce() {
        val detector = PowerLimitDetector()
        var time = 0L
        fun step(advance: Double, learn: Boolean = false): PowerLimitValues {
            time += 200
            return detector.observe(pull(110.0, advance = advance).copy(timestampMs = time), learn)!!
        }
        repeat(10) { step(5.0, learn = true) }

        assertTrue(step(0.0).knockEvent)
        // Still low, then recovering: the same pull.
        assertTrue(!step(0.0).knockEvent && !step(3.0).knockEvent && !step(5.0).knockEvent)
        // A small dip is not an event.
        assertTrue(!step(3.0).knockEvent)
    }

    @Test
    fun timingTakenOutAtPartPedalIsNotKnock() {
        val detector = PowerLimitDetector()
        repeat(10) { index -> detector.observe(pull(110.0).copy(timestampMs = (index + 1) * 200L), learn = true) }
        val lifted = pull(110.0, advance = -2.0, pedal = 80.0, target = 60.0).copy(timestampMs = 2_200)
        assertTrue(!detector.observe(lifted, learn = false)!!.knockEvent)
    }
}
