package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

private const val BALANCE_ECU = 0x7E0

/** One cut: idle rpm before, the lowest rpm seen during the cut and the settle after, and what the ECU replied. */
data class CutResult(val round: Int, val cylinder: Int, val baseline: Double, val minimum: Double, val reply: String) {
    val dip: Double get() = baseline - minimum
}

/** Mean dip per cylinder over all [results], lowest cylinder first. */
fun meanDipPerCylinder(results: List<CutResult>): Map<Int, Double> =
    results.groupBy { it.cylinder }.toSortedMap().mapValues { (_, cuts) -> cuts.map { it.dip }.average() }

/** Cylinder order for a round: the list rotated left by [round] - 1, so each cylinder takes every position once. */
fun roundOrder(cylinders: List<Int>, round: Int): List<Int> {
    val shift = (round - 1) % cylinders.size
    return cylinders.drop(shift) + cylinders.take(shift)
}

/**
 * Cylinder power balance: cuts each injector in turn (same `30 0B 07` command as injtest, about 1.2 s each, always
 * released) while reading rpm from `21 00` as fast as the adapter allows, and reports how far rpm fell. A cylinder
 * that adds less power drops rpm less when it's cut. The order rotates each round so position in the sequence
 * doesn't favour one cylinder. Nothing is sent while the car is moving or if the ECU doesn't take a command.
 */
suspend fun balanceTest(
    source: Elm327LiveDataSource,
    runDir: File,
    cylinders: List<Int>,
    rounds: Int,
    stop: () -> Boolean = { false },
    log: (String) -> Unit = ::println,
): List<CutResult> {
    val start = System.currentTimeMillis()
    val out = StringBuilder()
    val csv = File(runDir, "balance.csv").bufferedWriter()
    csv.appendLine("t_s,round,cylinder,baseline_rpm,min_rpm,dip_rpm,samples,coolant_c,reply")
    fun note(line: String) { log(line); out.appendLine(line) }
    fun now() = (System.currentTimeMillis() - start) / 1000.0
    suspend fun read(): Map<String, Double>? {
        val reply = runCatching { source.client.requestHex(byteArrayOf(0x21, 0x00), 1500, checkReply = true) }.getOrNull()
            ?.takeIf { it.size > 2 && it[0] == 0x61.toByte() && it[1] == 0x00.toByte() } ?: return null
        return decodeConditions(reply)
    }
    suspend fun send(hex: String): String =
        runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }.replace(" ", "").replace("\r", " ").trim()

    val results = ArrayList<CutResult>()
    source.client.configureCan(BALANCE_ECU)
    try {
        for (round in 1..rounds) {
            for (cylinder in roundOrder(cylinders, round)) {
                if (stop()) { note("Stopped."); return results }
                // Let rpm settle after the previous cut, then take a baseline from a few reads.
                delay(2500)
                val before = (1..5).mapNotNull { read() }
                val baseline = before.mapNotNull { it["rpm"] }.average().takeUnless { it.isNaN() }
                if (baseline == null || before.any { (it["speed_kmh"] ?: 0.0) > 0.0 }) {
                    note("Round $round #$cylinder: skipped (no baseline, or the car is moving).")
                    continue
                }
                val coolant = before.last()["coolant_c"]
                val mask = INJECTOR_MASKS.getValue(cylinder)
                val rpms = ArrayList<Double>()
                var reply = ""
                try {
                    reply = send("300B07$mask${mask}0000")
                    if (outputReplyCode(reply) == "70") {
                        val cutStart = System.currentTimeMillis()
                        while (System.currentTimeMillis() - cutStart < 1200) read()?.get("rpm")?.let { rpms += it }
                    }
                } finally {
                    send("300B0700000000")
                }
                // Reads just after the release catch the bottom of the dip, which lags the cut slightly.
                val afterEnd = System.currentTimeMillis() + 800
                while (System.currentTimeMillis() < afterEnd) read()?.get("rpm")?.let { rpms += it }
                if (outputReplyCode(reply) != "70" || rpms.isEmpty()) {
                    note("Round $round #$cylinder: ECU replied '$reply', no dip measured. Stopping.")
                    return results
                }
                val result = CutResult(round, cylinder, baseline, rpms.min(), reply)
                results += result
                note("Round %d #%d: baseline %.0f rpm, lowest %.0f rpm, dip %.0f rpm (%d reads)".format(round, cylinder, baseline, result.minimum, result.dip, rpms.size))
                csv.appendLine("%.1f,%d,%d,%.0f,%.0f,%.0f,%d,%s,%s".format(now(), round, cylinder, baseline, result.minimum, result.dip, rpms.size, coolant?.toLong() ?: "", reply))
                csv.flush()
            }
        }
        note("Mean dip per cylinder over $rounds round(s):")
        for ((cylinder, dip) in meanDipPerCylinder(results)) note("  #%d: %.0f rpm".format(cylinder, dip))
        return results
    } finally {
        csv.close()
        source.resetBusState()
        File(runDir, "balance.txt").writeText(out.toString())
    }
}
