package com.suzukiscope.core.drive

import com.suzukiscope.core.session.PowerEstimate

/**
 * Rebuilding runs and drives from raw-reply logs saved before they were recorded (or copied from another phone). They
 * hold every engine reply, so they replay exactly as if driven live. CSV logs aren't used: they only hold the gauges
 * that were on, usually without pedal or speed.
 */
object LegacyLogs {
    data class Rebuilt(val pulls: List<Pull> = emptyList(), val drives: List<Drive> = emptyList())

    const val SOURCE_RAW = "raw log"

    /** A raw-reply log's name; versions before 1.6.54 started names with "pj-" and left out the car tag. */
    fun isRawLog(fileName: String) = fileName.removePrefix("pj-").startsWith("suzukiscope-raw-")

    /** Runs and drives from one raw-reply log (`time_ms module request reply` lines), with power worked out afresh. */
    fun fromRawLog(lines: List<String>, vin: String, gearRatios: List<Double>): Rebuilt {
        val power = PowerEstimate()
        val pulls = PullTracker()
        val drives = DriveTracker()
        val foundPulls = ArrayList<Pull>()
        for (line in lines) {
            val parts = line.trim().split(' ')
            if (parts.size != 4 || parts[1] != "7E0" || parts[2] != "2100" || !parts[3].startsWith("6100")) continue
            val time = parts[0].toLongOrNull() ?: continue
            val reply = runCatching { hexBytes(parts[3]) }.getOrNull()?.takeIf { it.size >= 152 } ?: continue
            fun u(at: Int) = reply[at].toInt() and 0xFF
            val kw = power.observe(time, ((u(40) shl 8) or u(41)) * 0.01, u(138) and 1 == 1)
            pulls.observe(vin, pullSampleFromEngineReply(time, reply, kw, gearRatios))?.let(foundPulls::add)
            drives.observe(
                vin,
                DriveSample(
                    timeMs = time,
                    rpm = ((u(37) shl 8) or u(38)) * 0.25,
                    speedKmh = u(42).toDouble(),
                    boostBar = (u(43) - u(46)) * 0.01,
                    powerKw = kw,
                    waterC = u(44) - 40.0,
                    oilC = u(10) - 40.0,
                    batteryVolts = null,
                    longTrimPercent = null,
                    // The tank level needs smoothing over a whole drive to mean anything; left out here.
                    fuelLitres = null,
                    airFlowGs = ((u(40) shl 8) or u(41)) * 0.01,
                    fuelCut = u(138) and 1 == 1,
                ),
            )
        }
        pulls.finishNow()?.let(foundPulls::add)
        drives.finishNow()
        return Rebuilt(foundPulls, drives.log.drives.map { it.copy(source = SOURCE_RAW) })
    }

    private fun hexBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
