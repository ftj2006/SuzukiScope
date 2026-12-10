package com.suzukiscope.core.drive

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max

/** What one engine reply says, as far as drives are concerned. Null where the car or app (or an old log) gave nothing. */
data class DriveSample(
    val timeMs: Long,
    val rpm: Double,
    val speedKmh: Double,
    val boostBar: Double?,
    val powerKw: Double?,
    val waterC: Double?,
    val oilC: Double?,
    val batteryVolts: Double?,
    val longTrimPercent: Double?,
    val fuelLitres: Double?,
    /** Mass air flow, g/s; with [fuelCut] it gives fuel burned (see [FuelFromAir]). */
    val airFlowGs: Double? = null,
    val fuelCut: Boolean = false,
    /** The odometer as read at connect (table `21 34`); null when it wasn't read. */
    val odometerKm: Int? = null,
)

/**
 * Fuel burned worked out from the air the engine took in: petrol burns with about 14.7 g of air per gram, richer
 * (about 12.5) under boost, and none on fuel cut; petrol is about 745 g per litre. An estimate, to be checked against
 * refills.
 */
object FuelFromAir {
    const val CRUISE_AIR_FUEL = 14.7
    const val BOOST_AIR_FUEL = 12.5
    /** Boost above which the engine is taken to run rich. */
    const val RICH_ABOVE_BAR = 0.2
    const val PETROL_G_PER_LITRE = 745.0

    fun litres(airFlowGs: Double, seconds: Double, boostBar: Double?, fuelCut: Boolean): Double {
        if (fuelCut || airFlowGs <= 0) return 0.0
        val ratio = if ((boostBar ?: 0.0) > RICH_ABOVE_BAR) BOOST_AIR_FUEL else CRUISE_AIR_FUEL
        return airFlowGs * seconds / ratio / PETROL_G_PER_LITRE
    }
}

/** One drive, from the engine starting until it has been off (or out of reach) for [DriveTracker.END_AFTER_MS]. */
@Serializable
data class Drive(
    val vin: String,
    val startMs: Long,
    val endMs: Long,
    /** Worked out from road speed, so an estimate. */
    val distanceKm: Double = 0.0,
    val peakBoostBar: Double = 0.0,
    val peakPowerKw: Double? = null,
    val maxSpeedKmh: Double = 0.0,
    val maxWaterC: Double? = null,
    val maxOilC: Double? = null,
    val startFuelLitres: Double? = null,
    val endFuelLitres: Double? = null,
    /** Null when the power loss gauge wasn't running. */
    val powerLossEvents: Int? = null,
    val knockEvents: Int? = null,
    /** Set ("raw log") when rebuilt from a log saved before drives were recorded. */
    val source: String? = null,
    /** Fuel burned, worked out from air flow ([FuelFromAir]); null when air flow wasn't read. */
    val fuelFromAirLitres: Double? = null,
    /** The odometer at the start, from the read at connect; lets a gap between drives show as unrecorded distance. */
    val startOdometerKm: Int? = null,
) {
    /** Economy from [fuelFromAirLitres], L/100 km; null for drives under a kilometre. */
    val litresPer100Km: Double?
        get() = fuelFromAirLitres?.takeIf { distanceKm >= 1.0 }?.let { it / distanceKm * 100 }

    /** Fuel burned, from the tank level (estimated); null after a refill or without a level. */
    val fuelUsedLitres: Double?
        get() = if (startFuelLitres != null && endFuelLitres != null && startFuelLitres >= endFuelLitres) startFuelLitres - endFuelLitres else null
    val durationMs: Long get() = endMs - startMs
}

/** The latest values read from one car, shown while disconnected. */
@Serializable
data class LastSeen(
    val vin: String,
    val timeMs: Long,
    val fuelLitres: Double? = null,
    val batteryVolts: Double? = null,
    /** True when [batteryVolts] was read with the engine off. */
    val batteryEngineOff: Boolean = false,
    val longTrimPercent: Double? = null,
)

@Serializable
data class DriveLog(
    val lastSeen: List<LastSeen> = emptyList(),
    /** Newest first. */
    val drives: List<Drive> = emptyList(),
    /** The drive in progress, saved so it isn't lost if the app is closed. */
    val current: Drive? = null,
) {
    fun lastSeenFor(vin: String): LastSeen? = lastSeen.firstOrNull { it.vin == vin }

    /** One car's drives, matched by tag (see [com.suzukiscope.core.session.carTag]). */
    fun drivesFor(vin: String): List<Drive> = com.suzukiscope.core.session.carTag(vin).let { tag ->
        drives.filter { com.suzukiscope.core.session.carTag(it.vin) == tag }
    }

    /** Every car with drives here, by tag. */
    val carTags: List<String> get() = drives.map { com.suzukiscope.core.session.carTag(it.vin) }.distinct()

    /** Adds drives rebuilt from old logs, leaving out any that overlap one already kept for the same car. */
    fun withRebuilt(rebuilt: List<Drive>): DriveLog {
        val added = rebuilt.filter { new ->
            drives.none { com.suzukiscope.core.session.carTag(it.vin) == com.suzukiscope.core.session.carTag(new.vin) &&
                new.startMs <= it.endMs && it.startMs <= new.endMs }
        }
        if (added.isEmpty()) return this
        return copy(drives = (drives + added).sortedByDescending { it.startMs }.take(DriveTracker.MAX_DRIVES))
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): DriveLog = json.decodeFromString(serializer(), text)
    }
}

/** Builds [DriveLog] from engine replies. Not thread-safe: the caller serialises access. */
class DriveTracker(initial: DriveLog = DriveLog()) {
    var log: DriveLog = initial
        private set
    private var lastRunningSampleMs: Long? = null
    private var inPowerLoss = false

    /** Adds one reply; returns a drive if this one ended it. */
    fun observe(vin: String, sample: DriveSample): Drive? {
        var finished = finishIfIdle(sample.timeMs)
        if (log.current?.let { it.vin != vin } == true) finished = finish()
        val running = sample.rpm > RUNNING_RPM
        remember(vin, sample, running)
        if (!running) return finished
        val drive = log.current ?: Drive(vin, sample.timeMs, sample.timeMs, startFuelLitres = sample.fuelLitres, startOdometerKm = sample.odometerKm)
        // A gap in replies isn't counted as distance beyond a few seconds.
        val step = lastRunningSampleMs?.let { (sample.timeMs - it).coerceIn(0L, MAX_STEP_MS) } ?: 0L
        lastRunningSampleMs = sample.timeMs
        log = log.copy(
            current = drive.copy(
                endMs = sample.timeMs,
                distanceKm = drive.distanceKm + sample.speedKmh * step / 3_600_000.0,
                peakBoostBar = max(drive.peakBoostBar, sample.boostBar ?: 0.0),
                peakPowerKw = highest(drive.peakPowerKw, sample.powerKw),
                maxSpeedKmh = max(drive.maxSpeedKmh, sample.speedKmh),
                maxWaterC = highest(drive.maxWaterC, sample.waterC),
                maxOilC = highest(drive.maxOilC, sample.oilC),
                startFuelLitres = drive.startFuelLitres ?: sample.fuelLitres,
                endFuelLitres = sample.fuelLitres ?: drive.endFuelLitres,
                // The odometer is read just after connecting; a reading arriving that early still marks the start.
                startOdometerKm = drive.startOdometerKm ?: sample.odometerKm?.takeIf { drive.distanceKm < 1.0 },
                fuelFromAirLitres = sample.airFlowGs?.let {
                    (drive.fuelFromAirLitres ?: 0.0) + FuelFromAir.litres(it, step / 1000.0, sample.boostBar, sample.fuelCut)
                } ?: drive.fuelFromAirLitres,
            ),
        )
        return finished
    }

    /** Power loss and knock, when the app is working them out. [powerLossLimit] is the gauge's warning level. */
    fun observeDetector(powerLossPercent: Double?, powerLossLimit: Double?, knock: Boolean) {
        val drive = log.current ?: return
        var losses = drive.powerLossEvents
        if (powerLossPercent != null && powerLossLimit != null) {
            val over = powerLossPercent >= powerLossLimit
            losses = (losses ?: 0) + if (over && !inPowerLoss) 1 else 0
            inPowerLoss = over
        }
        log = log.copy(current = drive.copy(powerLossEvents = losses, knockEvents = (drive.knockEvents ?: 0) + if (knock) 1 else 0))
    }

    /** Ends the drive once the engine has been off or silent long enough; returns it if it was worth keeping. */
    fun finishIfIdle(nowMs: Long): Drive? =
        log.current?.takeIf { nowMs - it.endMs >= END_AFTER_MS }?.let { finish() }

    /** Ends whatever drive is in progress (the end of an old log); returns it if it was worth keeping. */
    fun finishNow(): Drive? = finish()

    private fun finish(): Drive? {
        val drive = log.current ?: return null
        lastRunningSampleMs = null
        inPowerLoss = false
        // Moving the car a few metres or a quick start to check something isn't a drive.
        val kept = drive.takeIf { it.distanceKm >= MIN_DISTANCE_KM }
        log = log.copy(current = null, drives = (listOfNotNull(kept) + log.drives).take(MAX_DRIVES))
        return kept
    }

    private fun remember(vin: String, sample: DriveSample, running: Boolean) {
        val before = log.lastSeenFor(vin)
        // An engine-off voltage says more about the battery, so a charging voltage doesn't replace it for a while.
        val keepResting = running && before?.batteryEngineOff == true && sample.timeMs - before.timeMs < END_AFTER_MS
        val seen = LastSeen(
            vin = vin,
            timeMs = sample.timeMs,
            fuelLitres = sample.fuelLitres ?: before?.fuelLitres,
            batteryVolts = if (keepResting) before?.batteryVolts else sample.batteryVolts ?: before?.batteryVolts,
            batteryEngineOff = keepResting || !running,
            longTrimPercent = sample.longTrimPercent ?: before?.longTrimPercent,
        )
        log = log.copy(lastSeen = log.lastSeen.filterNot { it.vin == vin } + seen)
    }

    private fun highest(a: Double?, b: Double?): Double? = if (a == null) b else if (b == null) a else max(a, b)

    companion object {
        const val END_AFTER_MS = 2 * 60_000L
        private const val RUNNING_RPM = 400.0
        private const val MAX_STEP_MS = 5_000L
        private const val MIN_DISTANCE_KM = 0.3
        const val MAX_DRIVES = 100
    }
}

/**
 * Distance driven between two recorded drives of the same car that neither recorded: the odometer at [newer]'s start
 * against where [older] should have ended. Null when either odometer is unknown or the gap is within the distance
 * estimate's error (2 km or 5%, whichever is more).
 */
fun unrecordedKmBetween(older: Drive, newer: Drive): Int? {
    val olderStart = older.startOdometerKm ?: return null
    val newerStart = newer.startOdometerKm ?: return null
    val gap = newerStart - (olderStart + older.distanceKm)
    return gap.takeIf { it > maxOf(2.0, older.distanceKm * 0.05) }?.let { kotlin.math.round(it).toInt() }
}
