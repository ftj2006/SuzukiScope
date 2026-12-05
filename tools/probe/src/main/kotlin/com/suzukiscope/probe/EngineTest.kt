package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/**
 * Checks our output-control framing against a known-good target: SZ Viewer's engine "MI lamp" output
 * (K14C list), sent to the engine ECU (7E0) in the default session. Lamp on for 3 s, off for 3 s, then
 * control is handed back to the ECU. Fixed bytes on purpose; there is no way to pass others in.
 */
suspend fun engineTest(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    suspend fun send(hex: String, note: String): String {
        val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
        val line = "$note: sent $hex  reply: ${reply.ifEmpty { "(none)" }}"
        log(line)
        out.appendLine(line)
        return reply
    }
    source.client.configureCan(0x7E0)
    try {
        try {
            val on = send("30060780800000", "MI lamp ON")
            if (on.replace(" ", "").startsWith("7F")) {
                log("Refused; nothing else sent apart from the release.")
            } else {
                delay(3000)
                send("30060780000000", "MI lamp OFF")
                delay(3000)
            }
        } finally {
            send("300600", "release")
        }
    } finally {
        source.resetBusState()
        File(runDir, "enginetest.txt").writeText(out.toString())
    }
}
