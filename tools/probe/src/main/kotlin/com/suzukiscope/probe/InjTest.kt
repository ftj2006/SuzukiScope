package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/**
 * Sends SZ Viewer's "Disable Injector #1" output control to the engine ECU (7E0) once, to capture the
 * reply code and learn why the command fails. Output id 0x0B, mask 0x80 selects injector #1:
 * operate 30 0B 07 80 80 00 00, release 30 0B 07 00 00 00 00. With the engine OFF this is inert
 * (no fuel is being injected), so it only shows the ECM's accept/reject code. Fixed bytes on purpose.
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
    try {
        try {
            val r = send("300B0780800000", "Disable injector #1")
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
            send("300B0700000000", "release")
        }
    } finally {
        source.resetBusState()
        File(runDir, "injtest.txt").writeText(out.toString())
    }
}
