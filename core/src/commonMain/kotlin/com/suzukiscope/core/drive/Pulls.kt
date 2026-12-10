package com.suzukiscope.core.drive

import com.suzukiscope.core.session.PowerEstimate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What one engine reply says, as far as pulls are concerned. */
data class PullSample(
    val timeMs: Long,
    val rpm: Double,
    val speedKmh: Double,
    /** 1-6 when known (an automatic's own gear, or worked out from rpm and speed); null when changing or unknown. */
    val gear: Int?,
    val pedalPercent: Double,
    val fuelCut: Boolean,
    /** Estimated, from air flow. */
    val powerKw: Double?,
    val boostBar: Double,
    val intakeC: Double,
    val advanceDegrees: Double,
)

/**
 * A pull sample from one engine `21 00` reply (offsets from the reply's start, as everywhere else). [gearRatios] work
 * out a manual's gear; an automatic reports its own in byte 108.
 */
fun pullSampleFromEngineReply(timeMs: Long, reply: ByteArray, powerKw: Double?, gearRatios: List<Double>): PullSample {
    fun u(at: Int) = reply[at].toInt() and 0xFF
    val rpm = ((u(37) shl 8) or u(38)) * 0.25
    val kmh = u(42).toDouble()
    return PullSample(
        timeMs = timeMs,
        rpm = rpm,
        speedKmh = kmh,
        gear = (u(108).takeIf { it in 1..6 } ?: com.suzukiscope.core.field.FieldCodec.gear(rpm, kmh, gearRatios)).takeIf { it in 1..6 },
        pedalPercent = u(65) / 2.55,
        fuelCut = u(138) and 1 == 1,
        powerKw = powerKw,
        boostBar = (u(43) - u(46)) * 0.01,
        intakeC = u(147) - 40.0,
        advanceDegrees = u(29) * 0.5 - 64,
    )
}

/**
 * Finds the pulls in one raw-reply log (`time_ms module request reply` lines), as if driven live: power is worked out
 * afresh from air flow, so older logs use today's figure. Returns the pulls kept, for [vin].
 */
fun rebuildPullsFromRawLog(lines: List<String>, vin: String, gearRatios: List<Double>): List<Pull> {
    val power = PowerEstimate()
    val tracker = PullTracker()
    val found = ArrayList<Pull>()
    for (line in lines) {
        val parts = line.trim().split(' ')
        if (parts.size != 4 || parts[1] != "7E0" || parts[2] != "2100" || !parts[3].startsWith("6100")) continue
        val time = parts[0].toLongOrNull() ?: continue
        val reply = runCatching { hexBytes(parts[3]) }.getOrNull()?.takeIf { it.size >= 152 } ?: continue
        val kw = power.observe(time, (((reply[40].toInt() and 0xFF) shl 8) or (reply[41].toInt() and 0xFF)) * 0.01, reply[138].toInt() and 1 == 1)
        tracker.observe(vin, pullSampleFromEngineReply(time, reply, kw, gearRatios))?.let(found::add)
    }
    tracker.finishNow()?.let(found::add)
    return found
}

private fun hexBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** One full-pedal reading inside a pull; [tMs] counts from the pull's start. */
@Serializable
data class PullPoint(
    val tMs: Long,
    val rpm: Double,
    val speedKmh: Double,
    val gear: Int? = null,
    val powerKw: Double? = null,
    val torqueNm: Double? = null,
    val boostBar: Double,
    val intakeC: Double,
    val advanceDegrees: Double,
)

/**
 * One run at full pedal, through gear changes, from the pedal going down until it is lifted for longer than a gear change.
 * A standing start also times 0-100 km/h; any pull that passes through 80-120 km/h times that too. Times are worked out
 * from whole-km/h speed about five times a second, so they are estimates (about ±0.2 s).
 */
@Serializable
data class Pull(
    val vin: String,
    val startMs: Long,
    val points: List<PullPoint>,
    /** Started with the car standing still. */
    val standingStart: Boolean = false,
    val zeroTo100Ms: Long? = null,
    /** Time from the start of the pull to the 100 km/h marker, for drawing it; the pull carries on past it. */
    val hundredAtMs: Long? = null,
    val eightyTo120Ms: Long? = null,
    /** For a run imported from another phone: the name it was shared under. */
    val label: String? = null,
) {
    val durationMs: Long get() = points.lastOrNull()?.tMs ?: 0L
    val peakPowerKw: Double? get() = points.mapNotNull { it.powerKw }.maxOrNull()
    val peakTorqueNm: Double? get() = points.mapNotNull { it.torqueNm }.maxOrNull()
    val gears: List<Int> get() = points.mapNotNull { it.gear }.distinct()
}

/** Each car's recent pulls plus its best by peak power and its best 0-100 km/h, kept between connections. */
@Serializable
data class PullLog(
    /** Newest first, up to [PullTracker.RECENT_PER_CAR] for each car. */
    val recent: List<Pull> = emptyList(),
    val best: List<Pull> = emptyList(),
    val bestZeroTo100: List<Pull> = emptyList(),
    /** Runs imported from other cars or phones to compare against, newest first. */
    val imported: List<Pull> = emptyList(),
) {
    fun recentFor(vin: String): List<Pull> = recent.filter { it.vin == vin }
    fun bestFor(vin: String): Pull? = best.firstOrNull { it.vin == vin }
    fun bestZeroTo100For(vin: String): Pull? = bestZeroTo100.firstOrNull { it.vin == vin }

    /** True when this run is already kept (a rebuilt log overlapping one recorded live). */
    fun has(pull: Pull): Boolean = (recent + best + bestZeroTo100 + imported).any {
        it.vin == pull.vin && kotlin.math.abs(it.startMs - pull.startMs) < 2_000
    }

    fun withPull(pull: Pull): PullLog {
        if (has(pull)) return this
        val mine = (listOf(pull) + recentFor(pull.vin)).sortedByDescending { it.startMs }.take(PullTracker.RECENT_PER_CAR)
        val oldBest = bestFor(pull.vin)
        val newBest = if (oldBest == null || (pull.peakPowerKw ?: 0.0) > (oldBest.peakPowerKw ?: 0.0)) pull else oldBest
        val oldLaunch = bestZeroTo100For(pull.vin)
        val newLaunch = if (pull.zeroTo100Ms != null && (oldLaunch?.zeroTo100Ms == null || pull.zeroTo100Ms < oldLaunch.zeroTo100Ms)) pull else oldLaunch
        return copy(
            recent = mine + recent.filterNot { it.vin == pull.vin },
            best = listOf(newBest) + best.filterNot { it.vin == pull.vin },
            bestZeroTo100 = listOfNotNull(newLaunch) + bestZeroTo100.filterNot { it.vin == pull.vin },
        )
    }

    /** Forgets one car's own pulls; imported runs stay. */
    fun reset(vin: String) = copy(recent = recent.filterNot { it.vin == vin }, best = best.filterNot { it.vin == vin },
        bestZeroTo100 = bestZeroTo100.filterNot { it.vin == vin })

    /** Adds an imported run; the same run imported twice is kept once. */
    fun withImported(pull: Pull): PullLog =
        copy(imported = (listOf(pull) + imported.filterNot { it.vin == pull.vin && kotlin.math.abs(it.startMs - pull.startMs) < 2_000 })
            .sortedByDescending { it.startMs }.take(MAX_IMPORTED))

    fun withoutImported(pull: Pull): PullLog = copy(imported = imported.filterNot { it.startMs == pull.startMs && it.vin == pull.vin })

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_IMPORTED = 20
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): PullLog = json.decodeFromString(serializer(), text)
    }
}

/**
 * A run shared between phones. The VIN is replaced by its last six characters (the car's folder name), so the file
 * says which car without giving away the full VIN.
 */
@Serializable
data class PullExport(
    val format: String = FORMAT,
    val car: String,
    val name: String? = null,
    val transmission: String? = null,
    val pull: Pull,
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    /** The run as stored after import, labelled with the car's name or tag. */
    fun toImported(): Pull = pull.copy(vin = car, label = name?.takeIf { it.isNotBlank() } ?: car)

    companion object {
        const val FORMAT = "suzukiscope-pull-v1"
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun of(pull: Pull, name: String?, transmission: String?): PullExport {
            val car = pull.vin.takeLast(6).uppercase()
            return PullExport(car = car, name = name, transmission = transmission, pull = pull.copy(vin = car))
        }

        /** Null when the text isn't a shared run. */
        fun fromJson(text: String): PullExport? =
            runCatching { json.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.format == FORMAT && it.pull.points.isNotEmpty() }
    }
}

/** Finds pulls in engine replies. Not thread-safe: the caller serialises access. */
class PullTracker(initial: PullLog = PullLog()) {
    var log: PullLog = initial
        private set

    private var vin: String? = null
    private var startMs = 0L
    private var standing = false
    private val points = ArrayList<PullPoint>()
    private var lastSampleMs: Long? = null
    private var lastFullMs = 0L
    private var previous: PullSample? = null
    private var zeroStartMs: Long? = null
    private var hundredMs: Long? = null
    private var eightyMs: Long? = null
    private var eightyTo120: Long? = null

    /** Adds one reply; returns the pull this one finished, if it was worth keeping. */
    fun observe(vin: String, sample: PullSample): Pull? {
        var finished: Pull? = null
        val gap = lastSampleMs?.let { sample.timeMs - it > MAX_GAP_MS } ?: false
        lastSampleMs = sample.timeMs
        if (this.vin != null && (gap || this.vin != vin)) finished = finish()
        val full = sample.pedalPercent >= FULL_PEDAL && !sample.fuelCut

        if (this.vin == null) {
            if (!full) { previous = sample; return finished }
            start(vin, sample)
        } else if (!full) {
            // A gear change lifts the pedal (or cuts fuel) briefly; only a longer lift ends the pull.
            if (sample.timeMs - lastFullMs > SHIFT_GRACE_MS) finished = finish() ?: finished
            // 100 km/h often falls during the 2-3 change, so the timers keep running through it.
            else markSpeeds(sample)
            previous = sample
            return finished
        }
        lastFullMs = sample.timeMs
        markSpeeds(sample)
        points += PullPoint(
            tMs = sample.timeMs - startMs,
            rpm = sample.rpm,
            speedKmh = sample.speedKmh,
            gear = sample.gear,
            powerKw = sample.powerKw,
            torqueNm = PowerEstimate.torqueNm(sample.powerKw, sample.rpm),
            boostBar = sample.boostBar,
            intakeC = sample.intakeC,
            advanceDegrees = sample.advanceDegrees,
        )
        previous = sample
        return finished
    }

    /** Ends a pull in progress, for example when the adapter disconnects. */
    fun finishNow(): Pull? = if (vin != null) finish() else null

    private fun start(vin: String, sample: PullSample) {
        this.vin = vin
        startMs = sample.timeMs
        standing = sample.speedKmh <= STANDING_KMH
        points.clear()
        zeroStartMs = null
        hundredMs = null
        eightyMs = null
        eightyTo120 = null
    }

    /** Crossing times, interpolated between replies. */
    private fun markSpeeds(sample: PullSample) {
        val before = previous?.takeIf { points.isNotEmpty() } ?: return
        fun crossed(kmh: Double): Long? =
            if (before.speedKmh < kmh && sample.speedKmh >= kmh) {
                val fraction = (kmh - before.speedKmh) / (sample.speedKmh - before.speedKmh)
                before.timeMs + ((sample.timeMs - before.timeMs) * fraction).toLong()
            } else null
        if (standing) {
            if (zeroStartMs == null) zeroStartMs = crossed(MOVING_KMH)
            if (hundredMs == null && zeroStartMs != null) hundredMs = crossed(100.0)
        }
        if (eightyMs == null) eightyMs = crossed(80.0)
        if (eightyTo120 == null) eightyMs?.let { from -> crossed(120.0)?.let { eightyTo120 = it - from } }
    }

    private fun finish(): Pull? {
        val vin = vin ?: return null
        this.vin = null
        val kept = points.toList()
        points.clear()
        if (kept.isEmpty()) return null
        val climb = kept.maxOf { it.rpm } - kept.minOf { it.rpm }
        val zeroTo100 = zeroStartMs?.let { from -> hundredMs?.let { it - from } }
        // A stab at the pedal or a kickdown blip isn't a pull.
        if (kept.last().tMs < MIN_DURATION_MS || (climb < MIN_RPM_CLIMB && zeroTo100 == null && eightyTo120 == null)) return null
        val pull = Pull(
            vin = vin,
            startMs = startMs,
            points = kept,
            standingStart = standing,
            zeroTo100Ms = zeroTo100,
            hundredAtMs = hundredMs?.let { it - startMs },
            eightyTo120Ms = eightyTo120,
        )
        log = log.withPull(pull)
        return pull
    }

    companion object {
        const val FULL_PEDAL = 90.0
        const val SHIFT_GRACE_MS = 1_500L
        const val MAX_GAP_MS = 1_500L
        const val MIN_DURATION_MS = 2_000L
        const val MIN_RPM_CLIMB = 1_000.0
        const val STANDING_KMH = 1.0
        /** The 0-100 clock starts as the car moves: halfway to the first whole km/h. */
        const val MOVING_KMH = 0.5
        const val RECENT_PER_CAR = 10
    }
}
