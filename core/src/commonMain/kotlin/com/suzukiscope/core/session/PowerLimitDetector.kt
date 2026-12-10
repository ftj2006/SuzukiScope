package com.suzukiscope.core.session

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.sqrt

/** Decoded channels from one Suzuki engine `21 00` reply. */
data class PowerLimitSample(
    val timestampMs: Long,
    val rpm: Double,
    val speedKmh: Double,
    val gear: Int,
    val pedalPercent: Double,
    val targetThrottlePercent: Double,
    val manifoldKpa: Double,
    val airflowGps: Double,
    val advanceDegrees: Double,
    val fuelCut: Boolean,
    val chargeAirTempC: Double,
    val baroKpa: Double,
    val actualThrottlePercent: Double? = null,
)

data class PowerLimitValues(
    val reductionPercent: Double?,
    val longTermReductionPercent: Double?,
    val airflowAvailablePercent: Double? = null,
    val throttleReductionPercent: Double = 0.0,
    val timingDeficitDegrees: Double? = null,
    val longTermTimingDeficitDegrees: Double? = null,
    val boostDeficitKpa: Double? = null,
    val reductionHeldAgeSeconds: Long? = null,
    /** A sudden timing pull at settled full boost, as knock control makes; inferred, the ECU reports no knock. */
    val knockEvent: Boolean = false,
    val referenceChanged: Boolean,
)

data class PowerReferenceCoverage(val airflowCells: Int, val timingCells: Int)

/**
 * Learns this vehicle's best full-pedal airflow, timing and boost per operating cell, continuously and only upwards.
 * The reference is the third-best value once a cell has enough samples, so one glitch can't set it.
 * Airflow is a relative power proxy, not measured power; the cause of a reduction is never inferred here.
 */
class PowerLimitDetector {
    @Serializable
    data class Cell(
        val top: List<Double> = emptyList(),
        val sampleCount: Int = 0,
        val chargeAirTempCAtBest: Double? = null,
        val baroKpaAtBest: Double? = null,
    ) {
        val reference: Double? get() = top.getOrNull(TOP_VALUES - 1)?.takeIf { sampleCount >= MIN_REFERENCE_SAMPLES }
    }

    @Serializable
    data class Snapshot(
        val airflowCells: Map<String, Cell> = emptyMap(),
        val timingCells: Map<String, Cell> = emptyMap(),
        val boostCells: Map<String, Cell> = emptyMap(),
        val recentReductions: List<Double> = emptyList(),
        val recentTimingDeficits: List<Double> = emptyList(),
        val trendReference: String? = null,
        val trendSamplingVersion: Int = 0,
        val preferLearnedReference: Boolean = false,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val airflowCells = HashMap<String, Cell>()
    private val timingCells = HashMap<String, Cell>()
    private val boostCells = HashMap<String, Cell>()
    private val recentReductions = ArrayDeque<Double>()
    private val recentTimingDeficits = ArrayDeque<Double>()
    private var previousManifoldKpa: Double? = null
    private var lastTrendSampleMs: Long? = null
    private var comparisonBaseline: Snapshot? = null
    var referenceName: String? = null
        private set
    private var trendReference: String? = null
    private var lastReduction: Pair<Long, Double>? = null
    private var lastQualifyingTimeMs: Long? = null
    private var lastQualifyingGear: Int? = null
    private var qualifyingSamples = 0
    private var previousAdvanceDegrees: Double? = null
    var preferLearnedReference: Boolean = false
        private set

    fun coverage() = PowerReferenceCoverage(
        (comparisonBaseline?.airflowCells ?: airflowCells).values.count { it.reference != null },
        (comparisonBaseline?.timingCells ?: timingCells).values.count { it.reference != null },
    )

    fun useComparisonBaseline(name: String, baseline: Snapshot) {
        if (trendReference != name) {
            recentReductions.clear()
            recentTimingDeficits.clear()
            lastTrendSampleMs = null
            lastReduction = null
        }
        trendReference = name
        referenceName = name
        comparisonBaseline = baseline
        preferLearnedReference = false
    }

    fun useLearnedBaseline() {
        if (referenceName != null) {
            recentReductions.clear()
            recentTimingDeficits.clear()
            lastTrendSampleMs = null
            lastReduction = null
        }
        trendReference = null
        referenceName = null
        comparisonBaseline = null
        preferLearnedReference = true
    }

    fun reset() {
        airflowCells.clear()
        timingCells.clear()
        boostCells.clear()
        recentReductions.clear()
        recentTimingDeficits.clear()
        lastTrendSampleMs = null
        lastReduction = null
        previousManifoldKpa = null
        previousAdvanceDegrees = null
        lastQualifyingTimeMs = null
        lastQualifyingGear = null
        qualifyingSamples = 0
    }

    fun observe(sample: PowerLimitSample, learn: Boolean): PowerLimitValues? {
        val manifoldRise = previousManifoldKpa?.let { sample.manifoldKpa - it } ?: 0.0
        previousManifoldKpa = sample.manifoldKpa
        val previousAdvance = previousAdvanceDegrees
        previousAdvanceDegrees = sample.advanceDegrees
        val longTerm = longTermMedian(recentReductions)
        val longTiming = longTermMedian(recentTimingDeficits)
        val actualThrottle = sample.actualThrottlePercent ?: sample.targetThrottlePercent
        val throttleReduction =
            if (sample.pedalPercent >= 80.0) (sample.pedalPercent - actualThrottle).coerceAtLeast(0.0) else 0.0
        val held = lastReduction?.takeIf { sample.timestampMs - it.first in 0..HOLD_MS }
        val heldAge = held?.let { (sample.timestampMs - it.first) / 1000 }
        if (sample.pedalPercent < DEMAND_PEDAL) {
            qualifyingSamples = 0
            return PowerLimitValues(
                held?.second, longTerm, throttleReductionPercent = throttleReduction,
                longTermTimingDeficitDegrees = longTiming,
                reductionHeldAgeSeconds = heldAge,
                referenceChanged = false,
            )
        }
        if (sample.gear !in 2..6 || sample.rpm !in 1800.0..6500.0 || sample.speedKmh < 10) {
            qualifyingSamples = 0
            return PowerLimitValues(held?.second, longTerm, reductionHeldAgeSeconds = heldAge, referenceChanged = false)
        }

        val fullPedal = sample.pedalPercent >= 95.0 && sample.targetThrottlePercent >= 95.0 && actualThrottle >= 95.0 && !sample.fuelCut
        // Only a low floor: each tune runs its own boost, so "established" means settled (below), not a fixed pressure.
        val boostEstablished = sample.manifoldKpa - sample.baroKpa >= MIN_BOOST_ABOVE_BARO_KPA
        val previousTime = lastQualifyingTimeMs
        qualifyingSamples = if (fullPedal && boostEstablished) {
            if (previousTime != null && sample.timestampMs - previousTime in 0..MAX_QUALIFYING_GAP_MS &&
                lastQualifyingGear == sample.gear && kotlin.math.abs(manifoldRise) < SPOOL_RISE_KPA
            ) qualifyingSamples + 1 else 1
        } else 0
        lastQualifyingTimeMs = sample.timestampMs
        lastQualifyingGear = sample.gear
        val airflow = correctedAirflow(sample)
        val airflowKey = airflowCell(sample)
        val timingKey = timingCell(sample)

        var changed = false
        // Learn only once boost has stopped rising for a few replies, so spool-up never becomes part of the reference.
        if (learn && fullPedal && boostEstablished && qualifyingSamples >= MIN_SETTLED_SAMPLES && airflow > 0.0) {
            changed = record(airflowCells, airflowKey, airflow, sample) or
                record(timingCells, timingKey, sample.advanceDegrees, sample) or
                record(boostCells, airflowKey, sample.manifoldKpa, sample)
        }

        if (!fullPedal || !boostEstablished) {
            return PowerLimitValues(
                held?.second, longTerm, throttleReductionPercent = throttleReduction,
                longTermTimingDeficitDegrees = longTiming, reductionHeldAgeSeconds = heldAge,
                referenceChanged = changed,
            )
        }

        if (qualifyingSamples < MIN_SETTLED_SAMPLES) {
            return PowerLimitValues(held?.second, longTerm, reductionHeldAgeSeconds = heldAge, referenceChanged = changed)
        }

        val airRatio = (comparisonBaseline?.airflowCells ?: airflowCells)[airflowKey]?.reference?.let { (airflow / it).coerceIn(0.0, 1.0) }
        val timingDeficit = (comparisonBaseline?.timingCells ?: timingCells)[timingKey]?.reference
            ?.let { max(0.0, it - sample.advanceDegrees) }
            ?.takeIf { boostEstablished && !sample.fuelCut }
        // The drop has to be new since the last reply and leave timing well under the best, so one pull counts once.
        val knockEvent = timingDeficit != null && timingDeficit >= KNOCK_DEGREES &&
            previousAdvance != null && previousAdvance - sample.advanceDegrees >= KNOCK_DEGREES
        val boostDeficit = (comparisonBaseline?.boostCells ?: boostCells)[airflowKey]?.reference
            ?.let { max(0.0, it - sample.manifoldKpa) }
        if (airRatio == null) {
            return PowerLimitValues(
                held?.second, longTerm, throttleReductionPercent = throttleReduction,
                timingDeficitDegrees = timingDeficit, longTermTimingDeficitDegrees = longTiming,
                boostDeficitKpa = boostDeficit, reductionHeldAgeSeconds = heldAge, knockEvent = knockEvent,
                referenceChanged = changed,
            )
        }
        val sparkEfficiency = (1.0 - SPARK_LOSS_PER_DEG2 * (timingDeficit ?: 0.0).let { it * it }).coerceAtLeast(0.0)
        val reduction = 100.0 * (1.0 - airRatio * sparkEfficiency)

        // Only settled full-pedal readings say what the car can deliver; part pedal and throttle cuts are short-term.
        val lastSampleMs = lastTrendSampleMs
        if (qualifyingSamples >= MIN_SETTLED_SAMPLES &&
            (lastSampleMs == null || sample.timestampMs < lastSampleMs || sample.timestampMs - lastSampleMs >= TREND_SAMPLE_INTERVAL_MS)
        ) {
            remember(recentReductions, reduction)
            timingDeficit?.let { remember(recentTimingDeficits, it) }
            lastTrendSampleMs = sample.timestampMs
        }
        if (fullPedal && boostEstablished) lastReduction = sample.timestampMs to reduction

        return PowerLimitValues(
            reductionPercent = reduction,
            longTermReductionPercent = longTermMedian(recentReductions),
            airflowAvailablePercent = airRatio?.let { 100.0 * it },
            throttleReductionPercent = throttleReduction,
            timingDeficitDegrees = timingDeficit,
            longTermTimingDeficitDegrees = longTermMedian(recentTimingDeficits),
            boostDeficitKpa = boostDeficit,
            knockEvent = knockEvent,
            referenceChanged = true,
        )
    }

    fun snapshot() = Snapshot(
        airflowCells.toMap(), timingCells.toMap(), boostCells.toMap(),
        recentReductions = recentReductions.toList(), recentTimingDeficits = recentTimingDeficits.toList(),
        trendReference = trendReference,
        trendSamplingVersion = 1,
        preferLearnedReference = preferLearnedReference,
    )

    fun toJson(): String = json.encodeToString(Snapshot.serializer(), snapshot())

    fun loadJson(text: String) = load(json.decodeFromString(Snapshot.serializer(), text))

    fun load(snapshot: Snapshot) {
        reset()
        airflowCells.putAll(snapshot.airflowCells)
        timingCells.putAll(snapshot.timingCells)
        boostCells.putAll(snapshot.boostCells)
        if (snapshot.trendSamplingVersion == 1) {
            snapshot.recentReductions.takeLast(LONG_TERM_SAMPLES).forEach(recentReductions::addLast)
            snapshot.recentTimingDeficits.takeLast(LONG_TERM_SAMPLES).forEach(recentTimingDeficits::addLast)
        }
        trendReference = snapshot.trendReference
        preferLearnedReference = snapshot.preferLearnedReference
    }

    private fun remember(buffer: ArrayDeque<Double>, value: Double) {
        buffer.addLast(value)
        while (buffer.size > LONG_TERM_SAMPLES) buffer.removeFirst()
    }

    private fun longTermMedian(buffer: ArrayDeque<Double>): Double? =
        buffer.takeIf { it.size >= MIN_LONG_TERM_SAMPLES }?.sorted()?.let { it[it.size / 2] }

    private fun record(cells: MutableMap<String, Cell>, key: String, value: Double, sample: PowerLimitSample): Boolean {
        val previous = cells[key] ?: Cell()
        val top = (previous.top + value).sortedDescending().take(TOP_VALUES)
        val newBest = previous.top.isEmpty() || value > previous.top.first()
        cells[key] = previous.copy(
            top = top,
            sampleCount = previous.sampleCount + 1,
            chargeAirTempCAtBest = if (newBest) sample.chargeAirTempC else previous.chargeAirTempCAtBest,
            baroKpaAtBest = if (newBest) sample.baroKpa else previous.baroKpaAtBest,
        )
        return true
    }

    companion object {
        const val TOP_VALUES = 3
        const val MIN_REFERENCE_SAMPLES = 8
        const val MIN_LONG_TERM_SAMPLES = 50
        const val TREND_SAMPLE_INTERVAL_MS = 1_000L
        const val MAX_QUALIFYING_GAP_MS = 1_500L
        const val MIN_SETTLED_SAMPLES = 3
        const val LONG_TERM_SAMPLES = 300
        const val HOLD_MS = 60_000L
        const val MIN_BOOST_ABOVE_BARO_KPA = 50.0
        const val DEMAND_PEDAL = 90.0
        const val SPOOL_RISE_KPA = 8.0
        const val KNOCK_DEGREES = 3.0
        // Generic ignition-efficiency approximation (~2% at 3°, ~9% at 6° retard), not a Suzuki figure.
        const val SPARK_LOSS_PER_DEG2 = 0.0025
        const val AIRFLOW_RPM_BIN = 500
        const val TIMING_RPM_BIN = 250
        const val TIMING_MAP_BIN = 10
        const val REFERENCE_CHARGE_AIR_K = 298.15

        // Weekend logs: at fixed boost, full-pedal airflow fell ~0.16%/°C of charge air, matching a square-root law.
        fun correctedAirflow(sample: PowerLimitSample): Double =
            sample.airflowGps * sqrt((sample.chargeAirTempC + 273.15) / REFERENCE_CHARGE_AIR_K)

        fun airflowCell(sample: PowerLimitSample) = "${sample.gear}/${sample.rpm.toInt() / AIRFLOW_RPM_BIN * AIRFLOW_RPM_BIN}"

        fun timingCell(sample: PowerLimitSample) =
            "${sample.gear}/${sample.rpm.toInt() / TIMING_RPM_BIN * TIMING_RPM_BIN}/${sample.manifoldKpa.toInt() / TIMING_MAP_BIN * TIMING_MAP_BIN}"
    }
}
