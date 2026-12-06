package com.suzukiscope.probe

import com.suzukiscope.core.field.DecodeSpec
import com.suzukiscope.core.field.FieldCodec
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

private const val ENGINE_ECU = 0x7E0

/** Injector-disable mask per cylinder (output id 0x0B, mask = state). */
val INJECTOR_MASKS = mapOf(1 to "80", 2 to "40", 3 to "20", 4 to "10")

/** Engine conditions read from `21 00` before each attempt. Offsets include the `61 00` header, as in the catalogue. */
private val CONDITIONS: List<Pair<String, DecodeSpec>> = listOf(
    "rpm" to DecodeSpec(skipBytes = 37, byteLength = 2, scale = 0.25),
    "target_idle_rpm" to DecodeSpec(skipBytes = 39, scale = 7.8431372549019605),
    "speed_kmh" to DecodeSpec(skipBytes = 42),
    "coolant_c" to DecodeSpec(skipBytes = 44, offset = -40.0),
    "oil_c" to DecodeSpec(skipBytes = 10, offset = -40.0),
    "load_pct" to DecodeSpec(skipBytes = 36, scale = 0.39215686274509803),
    "throttle_pct" to DecodeSpec(skipBytes = 66, scale = 0.39215686274509803),
    "battery_v" to DecodeSpec(skipBytes = 99, byteLength = 2, scale = 0.001),
    "fuel_status_raw" to DecodeSpec(skipBytes = 17),
    "brake" to DecodeSpec(skipBytes = 135, bit = 1),
    "clutch_a" to DecodeSpec(skipBytes = 135, bit = 5),
    "clutch_b" to DecodeSpec(skipBytes = 135, bit = 7),
    "idle_switch" to DecodeSpec(skipBytes = 138, bit = 1),
    "byte135_raw" to DecodeSpec(skipBytes = 135),
)

/** Decodes [CONDITIONS] from a `61 00 ...` reply; a field the reply is too short for is left out. */
fun decodeConditions(reply: ByteArray): Map<String, Double> =
    CONDITIONS.mapNotNull { (name, spec) -> runCatching { name to FieldCodec.decode(spec, reply) }.getOrNull() }.toMap()

/** Reply code of a `30 0B` request: "70" accepted, an NRC such as "22", or "?" for anything else. */
fun outputReplyCode(reply: String): String = when {
    reply.contains("700B") -> "70"
    else -> Regex("7F30([0-9A-F]{2})").find(reply)?.groupValues?.get(1) ?: "?"
}

private val NRC_MEANING = mapOf(
    "70" to "ACCEPTED: the ECM took the command",
    "22" to "conditions not correct", "31" to "request out of range", "33" to "security access denied",
    "12" to "sub-function not supported", "13" to "wrong length/format", "80" to "not supported in this session",
    "7E" to "not supported in this session", "7F" to "service not supported in this session", "78" to "pending",
)

/**
 * Sends SZ Viewer's "Disable Injector" output control to the engine ECU (7E0) to find the conditions the
 * ECM wants. Output id 0x0B, mask selects the cylinder (0x80=#1, 0x40=#2, 0x20=#3, 0x10=#4). Each accepted
 * disable is held about 1 s; the release (30 0B 07 00 00 00 00) is always sent, even on failure.
 *
 * Every attempt first reads `21 00` and logs RPM, coolant, speed, throttle, brake/clutch bits and so on to
 * injtest.csv, so each reply code comes with the engine state it was given in. No attempt is made while the
 * car is moving (speed above 0) or when the conditions can't be read.
 *
 * [session]: a session sub-function (e.g. "03", "92") to request before each attempt; null sends none.
 * [everyMs]: if set, keeps retrying every [everyMs] until a disable is accepted, [limitMs] passes or
 * [stop] is true, e.g. from a cold start to find the coolant temperature at which it starts to work.
 *
 * History: 2026-12-05 the ECM replied 7F 30 22 with the engine off, and again with it running (from the
 * phone app, no session request). The laptop runs meant to try 10 03 first never reached the adapter.
 */
suspend fun injTest(
    source: Elm327LiveDataSource,
    runDir: File,
    cylinders: List<Int> = listOf(1),
    session: String? = null,
    everyMs: Long? = null,
    limitMs: Long = 120_000,
    stop: () -> Boolean = { false },
    log: (String) -> Unit = ::println,
) {
    val start = System.currentTimeMillis()
    val out = StringBuilder()
    val csv = File(runDir, "injtest.csv").bufferedWriter()
    csv.appendLine((listOf("t_s", "attempt", "cylinder", "session_reply") + CONDITIONS.map { it.first } + listOf("reply", "code")).joinToString(","))
    fun note(line: String) { log(line); out.appendLine(line) }
    suspend fun send(hex: String, what: String): String {
        val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
            .replace(" ", "").replace("\r", " ").trim()
        note("%7.1f s  %-28s sent %-16s reply: %s".format((System.currentTimeMillis() - start) / 1000.0, what, hex, reply.ifEmpty { "(none)" }))
        return reply
    }
    suspend fun readConditions(): Map<String, Double>? {
        val reply = runCatching { source.client.requestHex(byteArrayOf(0x21, 0x00), 1500, checkReply = true) }.getOrNull()
            ?.takeIf { it.size > 2 && it[0] == 0x61.toByte() && it[1] == 0x00.toByte() } ?: return null
        return decodeConditions(reply)
    }
    fun fmt(v: Double?) = when {
        v == null -> ""
        v == Math.rint(v) -> v.toLong().toString()
        else -> "%.2f".format(v)
    }

    source.client.configureCan(ENGINE_ECU)
    var sessionAccepted = false
    var accepted = false
    var attempt = 0
    try {
        do {
            attempt++
            for (cylinder in cylinders) {
                val mask = INJECTOR_MASKS.getValue(cylinder)
                val conditions = readConditions()
                if (conditions == null) {
                    note("Attempt $attempt #$cylinder: skipped, 21 00 could not be read.")
                    continue
                }
                note("Attempt $attempt #$cylinder conditions: " + CONDITIONS.joinToString("  ") { (k, _) -> "$k=${fmt(conditions[k])}" })
                if ((conditions["speed_kmh"] ?: 0.0) > 0.0) {
                    note("Attempt $attempt #$cylinder: skipped, the car is moving.")
                    continue
                }
                var sessionReply = ""
                if (session != null) {
                    sessionReply = send("10$session", "Session $session")
                    if (sessionReply.startsWith("50")) sessionAccepted = true
                }
                var reply = ""
                try {
                    reply = send("300B07$mask${mask}0000", "Disable injector #$cylinder")
                    if (outputReplyCode(reply) == "70") {
                        accepted = true
                        delay(1000)
                    }
                } finally {
                    send("300B0700000000", "Release #$cylinder")
                }
                val code = outputReplyCode(reply)
                note("  -> $code ${NRC_MEANING[code] ?: ""}")
                csv.appendLine((listOf("%.1f".format((System.currentTimeMillis() - start) / 1000.0), "$attempt", "$cylinder", sessionReply) +
                    CONDITIONS.map { fmt(conditions[it.first]) } + listOf(reply, code)).joinToString(","))
                csv.flush()
                delay(500)
            }
            if (everyMs == null || accepted) break
            val next = System.currentTimeMillis() + everyMs
            while (System.currentTimeMillis() < next && !stop() && System.currentTimeMillis() - start < limitMs) delay(200)
        } while (!stop() && System.currentTimeMillis() - start < limitMs)
        note(if (accepted) "Done: a disable was accepted (see above)." else "Done: no disable was accepted in $attempt attempt(s).")
    } finally {
        if (sessionAccepted) {
            send("1081", "Back to default session")
            send("1001", "Back to default session")
        }
        csv.close()
        source.resetBusState()
        File(runDir, "injtest.txt").writeText(out.toString())
    }
}
