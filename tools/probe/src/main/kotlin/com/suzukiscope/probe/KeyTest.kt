package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/** Wrong keys sent per run, at most. */
const val MAX_WRONG_KEYS = 5

/**
 * Learns the BCM's security lock-out rules: asks for a seed, sends up to [MAX_WRONG_KEYS] wrong keys
 * (27 02 00 00), asking for a fresh seed before each; if a seed is refused it only asks for seeds every
 * 2 s (no keys) for up to 120 s, to time any lock-out. Fixed bytes on purpose.
 * Result on the BCM (2026-12-05): from the second failure on, NRC 36 and about 10 s of NRC 37.
 */
suspend fun keyTest(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    val start = System.currentTimeMillis()
    suspend fun send(hex: String): String {
        val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
            .replace(" ", "").replace("\r", " ").trim()
        val line = "%6.1f s  sent %-8s reply: %s".format((System.currentTimeMillis() - start) / 1000.0, hex, reply.ifEmpty { "(none)" })
        log(line)
        out.appendLine(line)
        return reply
    }
    source.client.configureCan(0x271)
    try {
        var seedReply = send("2701")
        for (attempt in 1..MAX_WRONG_KEYS) {
            if (!seedReply.contains("6701")) {
                log("No seed offered before attempt $attempt; waiting (seed requests only).")
                var refused = true
                while (refused && System.currentTimeMillis() - start < 120_000) {
                    delay(2000)
                    seedReply = send("2701")
                    refused = !seedReply.contains("6701")
                }
                if (refused) { log("Still refused after 120 s; stopping."); return }
            }
            val keyReply = send("27020000")
            if (keyReply.contains("6702")) { log("Key 0000 accepted for that seed (lucky)."); return }
            if (keyReply.contains("7F2736") || keyReply.contains("7F2737")) log("Lock-out after $attempt wrong keys.")
            seedReply = send("2701")
        }
    } finally {
        source.resetBusState()
        File(runDir, "keytest.txt").writeText(out.toString())
    }
}
