package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File

/**
 * The one command here that writes: SZ Viewer's "all door lock" output control, sent once to the BCM in
 * an extended session (10 03), then released. The bytes are fixed on purpose; there is no way to pass others in.
 */
suspend fun lockTest(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    suspend fun send(hex: String): String {
        val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
        val line = "sent $hex  reply: ${reply.ifEmpty { "(none)" }}"
        log(line)
        out.appendLine(line)
        return reply
    }
    source.client.configureCan(0x271)
    try {
        // Extended session first; the lock is only sent if the module accepts it.
        if (send("1003").replace(" ", "").contains("5003")) {
            try {
                send("30020708010000")
                kotlinx.coroutines.delay(1500)
            } finally {
                send("300200")
                send("1001")
            }
        } else {
            log("Session not accepted: lock command not sent.")
        }
    } finally {
        source.resetBusState()
        File(runDir, "locktest.txt").writeText(out.toString())
    }
}
