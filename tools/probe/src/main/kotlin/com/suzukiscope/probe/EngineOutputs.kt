package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

private const val OUTPUT_ECU = 0x7E0

/** Reply code of a `30 <id>` request: "70" accepted, an NRC such as "22", or "?" for anything else. */
fun outputReplyCode(reply: String, id: Int): String = when {
    reply.contains("70%02X".format(id)) -> "70"
    else -> Regex("7F30([0-9A-F]{2})").find(reply)?.groupValues?.get(1) ?: "?"
}

/** SZ Viewer's VVT control byte for an angle in degrees CA (4-24): round(deg / 90 * 255). */
fun vvtByte(degrees: Int): Int {
    require(degrees in 4..24) { "VVT angle must be 4-24 deg CA" }
    return Math.round(degrees / 90.0 * 255).toInt()
}

/** Engine bytes read alongside the output tests. Indexes are into the `61 00` reply (header included). */
private fun extra(reply: ByteArray): Map<String, Double> = buildMap {
    fun at(i: Int) = reply.getOrNull(i)?.let { it.toInt() and 0xFF }?.toDouble()
    at(50)?.let { put("vvt_pos_raw", it) }       // catalogue "Unconfirmed: Intake cam/VVT position" (byte 48)
    at(51)?.let { put("vvt_diff_raw", it) }      // intake VVT target minus actual (byte 49)
    at(29)?.let { put("advance_deg", it * 0.5 - 64.0) }
}

private suspend fun read21(source: Elm327LiveDataSource): Map<String, Double>? {
    val reply = runCatching { source.client.requestHex(byteArrayOf(0x21, 0x00), 1500, checkReply = true) }.getOrNull()
        ?.takeIf { it.size > 2 && it[0] == 0x61.toByte() && it[1] == 0x00.toByte() } ?: return null
    return decodeConditions(reply) + extra(reply)
}

private suspend fun sendOutput(source: Elm327LiveDataSource, hex: String): String =
    runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }.replace(" ", "").replace("\r", " ").trim()

/**
 * Holds one injector cut while the car is revved, to see whether the ECU keeps it or drops it as throttle comes on.
 * Cut #[cylinder] is sent again about once a second (a refusal then shows the state that ended it); rpm, throttle
 * and coolant are logged each read to cutrev.csv. Always releases. Stops early on q + Enter, the time limit,
 * movement, or rpm above [rpmLimit].
 */
suspend fun cutRev(
    source: Elm327LiveDataSource,
    runDir: File,
    cylinder: Int,
    seconds: Int,
    rpmLimit: Double = 3500.0,
    stop: () -> Boolean = { false },
    log: (String) -> Unit = ::println,
) {
    val start = System.currentTimeMillis()
    val out = StringBuilder()
    val csv = File(runDir, "cutrev.csv").bufferedWriter()
    csv.appendLine("t_s,rpm,throttle_pct,load_pct,coolant_c,speed_kmh,cut_reply")
    fun note(line: String) { log(line); out.appendLine(line) }
    fun now() = (System.currentTimeMillis() - start) / 1000.0
    val mask = INJECTOR_MASKS.getValue(cylinder)
    val cut = "300B07$mask${mask}0000"
    source.client.configureCan(OUTPUT_ECU)
    var lastCode = "-"
    var refusedAt: String? = null
    var maxThrottleHeld = 0.0
    try {
        val first = read21(source)
        if (first == null || (first["speed_kmh"] ?: 0.0) > 0.0) { note("Not starting: 21 00 unreadable or the car is moving."); return }
        note("Start: rpm %.0f, coolant %.0f C, throttle %.1f%%. Cutting #$cylinder, then apply throttle. q + Enter to stop.".format(first["rpm"], first["coolant_c"], first["throttle_pct"]))
        var nextSend = 0L
        while (!stop() && now() < seconds) {
            if (System.currentTimeMillis() >= nextSend) {
                val reply = sendOutput(source, cut)
                lastCode = outputReplyCode(reply, 0x0B)
                nextSend = System.currentTimeMillis() + 1000
            }
            val c = read21(source) ?: continue
            if ((c["speed_kmh"] ?: 0.0) > 0.0) { note("Car moving, releasing."); break }
            val rpm = c["rpm"] ?: 0.0
            csv.appendLine("%.1f,%.0f,%.1f,%.1f,%.0f,%.0f,%s".format(now(), rpm, c["throttle_pct"] ?: 0.0, c["load_pct"] ?: 0.0, c["coolant_c"] ?: 0.0, c["speed_kmh"] ?: 0.0, lastCode))
            csv.flush()
            if (lastCode == "70") maxThrottleHeld = maxOf(maxThrottleHeld, c["throttle_pct"] ?: 0.0)
            else if (refusedAt == null) refusedAt = "t=%.1f s, rpm %.0f, throttle %.1f%%, ECU said %s".format(now(), rpm, c["throttle_pct"] ?: 0.0, lastCode)
            if (rpm > rpmLimit) { note("rpm above %.0f, releasing.".format(rpmLimit)); break }
        }
        note("Highest throttle with the cut accepted: %.1f%%.".format(maxThrottleHeld))
        note(refusedAt?.let { "First refusal: $it" } ?: "The ECU never refused a re-send.")
    } finally {
        val release = sendOutput(source, "300B0700000000")
        note("Released #$cylinder: $release")
        csv.close()
        source.resetBusState()
        File(runDir, "cutrev.txt").writeText(out.toString())
    }
}

private data class OutputStep(val name: String, val operate: String, val release: String, val id: Int)

private fun outputSteps(): List<OutputStep> =
    listOf(4, 10, 16, 24).map { deg ->
        OutputStep("vvt_%02d_deg".format(deg), "30090780 00${"%02X".format(vvtByte(deg))}00".replace(" ", ""), "300900", 0x09)
    } + listOf(
        OutputStep("ocv_on", "30090700800099", "300900", 0x09),
        OutputStep("ocv_off", "30090700800000", "300900", 0x09),
        OutputStep("fix_advance", "30010780800000", "300100", 0x01),
    )

/**
 * Engine output exploration at idle: for each step reads a baseline, sends the output, holds it [holdSeconds] while
 * logging `21 00`, releases and logs the recovery. Each step logs rpm, coolant, intake cam position (byte 48, raw),
 * its target-actual difference (byte 49) and ignition advance, so the scale of the cam byte can be fixed from the
 * commanded angles. [only] limits the run to steps whose name contains one of the given words (vvt, ocv, advance).
 */
suspend fun outputsTest(
    source: Elm327LiveDataSource,
    runDir: File,
    only: List<String>? = null,
    holdSeconds: Int = 5,
    stop: () -> Boolean = { false },
    log: (String) -> Unit = ::println,
) {
    val start = System.currentTimeMillis()
    val out = StringBuilder()
    val csv = File(runDir, "outputs.csv").bufferedWriter()
    csv.appendLine("t_s,step,phase,rpm,coolant_c,load_pct,vvt_pos_raw,vvt_diff_raw,advance_deg,reply")
    fun note(line: String) { log(line); out.appendLine(line) }
    fun now() = (System.currentTimeMillis() - start) / 1000.0
    val steps = outputSteps().filter { s -> only == null || only.any { it in s.name } }
    source.client.configureCan(OUTPUT_ECU)
    try {
        val first = read21(source)
        if (first == null || (first["speed_kmh"] ?: 0.0) > 0.0 || (first["rpm"] ?: 0.0) < 300.0) {
            note("Not starting: needs the engine idling and the car stopped (21 00 readable).")
            return
        }
        note("Start: rpm %.0f, coolant %.0f C. Steps: ${steps.joinToString { it.name }}".format(first["rpm"], first["coolant_c"]))
        suspend fun sample(step: String, phase: String, ms: Long, reply: String): List<Map<String, Double>> {
            val rows = ArrayList<Map<String, Double>>()
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                val c = read21(source) ?: continue
                rows += c
                csv.appendLine("%.1f,%s,%s,%.0f,%.0f,%.1f,%.0f,%.0f,%.1f,%s".format(now(), step, phase, c["rpm"] ?: 0.0, c["coolant_c"] ?: 0.0, c["load_pct"] ?: 0.0, c["vvt_pos_raw"] ?: -1.0, c["vvt_diff_raw"] ?: -1.0, c["advance_deg"] ?: 0.0, reply))
            }
            csv.flush()
            return rows
        }
        fun mean(rows: List<Map<String, Double>>, key: String) = rows.mapNotNull { it[key] }.average()
        for (step in steps) {
            if (stop()) { note("Stopped."); break }
            val before = sample(step.name, "before", 1500, "")
            var reply = ""
            var during = emptyList<Map<String, Double>>()
            try {
                reply = sendOutput(source, step.operate)
                val code = outputReplyCode(reply, step.id)
                if (code == "70") during = sample(step.name, "during", holdSeconds * 1000L, code)
                else note("%-12s refused: %s".format(step.name, code))
            } finally {
                sendOutput(source, step.release)
            }
            val after = sample(step.name, "after", 2500, "")
            if (during.isNotEmpty()) {
                note("%-12s accepted | rpm %.0f -> %.0f -> %.0f | cam byte %.1f -> %.1f -> %.1f | diff byte %.1f -> %.1f | advance %.1f -> %.1f -> %.1f".format(
                    step.name,
                    mean(before, "rpm"), mean(during, "rpm"), mean(after, "rpm"),
                    mean(before, "vvt_pos_raw"), mean(during, "vvt_pos_raw"), mean(after, "vvt_pos_raw"),
                    mean(before, "vvt_diff_raw"), mean(during, "vvt_diff_raw"),
                    mean(before, "advance_deg"), mean(during, "advance_deg"), mean(after, "advance_deg")))
            }
        }
    } finally {
        csv.close()
        source.resetBusState()
        File(runDir, "outputs.txt").writeText(out.toString())
    }
}
