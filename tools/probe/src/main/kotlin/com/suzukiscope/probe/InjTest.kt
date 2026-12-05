package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/**
 * Sends SZ Viewer's "Disable Injector #1-4" output controls to the engine ECU (7E0), one at a time,
 * to see whether each is accepted and (with the engine running) feel/hear the resulting miss. Output
 * id 0x0B, mask selects the cylinder: 0x80=#1, 0x40=#2, 0x20=#3, 0x10=#4. Each is held about 1 s then
 * released (30 0B 07 00 00 00 00) before the next is tried — release always runs, even on failure,
 * so no injector is left disabled if a request/parse throws.
 *
 * 2026-12-05: with the engine running (not just parked), the ECM still refused with NRC 22
 * (conditions not correct), so "engine running" alone isn't the precondition it wants. Before each
 * injector this now also tries requesting an extended diagnostic session (10 03) on the engine ECU —
 * untried here before (it was tried, and rejected with 7F 10 12, on the BCM, not the engine ECU) — to
 * see whether the disable command is gated behind a session change rather than (or in addition to)
 * engine state.
 */
suspend fun injTest(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    suspend fun send(hex: String, note: String): String {
        val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
            .replace(" ", "").replace("\r", " ").trim()
        val line = "$note: sent $hex  reply: ${reply.ifEmpty { "(none)" }}"
        log(line); out.appendLine(line)
        return reply
    }
    source.client.configureCan(0x7E0)
    send("1003", "Request extended diagnostic session")
    val injectors = listOf(1 to "80", 2 to "40", 3 to "20", 4 to "10")
    try {
        for ((number, mask) in injectors) {
            try {
                val r = send("300B07$mask${mask}0000", "Disable injector #$number")
                val nrc = Regex("7F30([0-9A-F]{2})").find(r)?.groupValues?.get(1)
                log(when {
                    r.startsWith("700B") -> "Accepted (70 0B): the ECM took the command."
                    nrc == "22" -> "NRC 22 conditions not correct (likely: engine must be running)."
                    nrc == "31" -> "NRC 31 request out of range."
                    nrc == "33" -> "NRC 33 security access denied."
                    nrc == "12" || nrc == "13" -> "NRC $nrc sub-function/format rejected."
                    nrc != null -> "NRC $nrc."
                    else -> "Unexpected reply."
                })
                if (r.startsWith("700B")) delay(1000)
            } finally {
                send("300B0700000000", "release #$number")
            }
            delay(500)
        }
    } finally {
        source.resetBusState()
        File(runDir, "injtest.txt").writeText(out.toString())
    }
}
