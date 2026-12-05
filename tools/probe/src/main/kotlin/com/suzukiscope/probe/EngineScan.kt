package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File

/**
 * Discovers which output-control identifiers the engine ECU (7E0) has, driving nothing: for each id
 * 00..FF it sends the control option (07) with a ZERO mask (30 <id> 07 00 00 00 00). A zero mask selects
 * no actuator, so nothing is operated, but the ECM still validates the id, so the reply discriminates:
 *   70 <id> ...           -> id exists (acknowledged)
 *   7F 30 31 (range)      -> no such id
 *   7F 30 13/22/24/7x     -> id exists but wants a different length / conditions / sequence
 *   7F 30 12              -> option 07 not accepted here
 * (A plain release 30 <id> 00 can't be used to enumerate: it only answers positively for an id already
 * seized, so it returns 7F 30 12 for everything.) SZ Viewer's K14C UI exposes ids 00..0E.
 */
suspend fun engineScan(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    val found = mutableListOf<String>()
    source.client.configureCan(0x7E0)
    try {
        for (id in 0..0xFF) {
            val hex = "30%02X0700000000".format(id)
            val reply = runCatching { source.client.sendCommand(hex, 1500) }.getOrElse { "error: ${it.message}" }
                .replace(" ", "").replace("\r", " ").trim()
            val nrc = Regex("7F30([0-9A-F]{2})").find(reply)?.groupValues?.get(1)
            val verdict = when {
                reply.startsWith("70%02X".format(id)) -> "EXISTS (acknowledged)"
                nrc == "31" -> null // out of range: no such id
                nrc == "11" -> "service not supported"
                nrc != null -> "EXISTS (NRC $nrc)"
                reply.isEmpty() || reply.contains("NODATA") -> null
                else -> "? $reply"
            }
            if (reply.startsWith("70%02X".format(id))) {
                // A positive reply may have started (empty) control; hand it straight back.
                runCatching { source.client.sendCommand("30%02X00".format(id), 1500) }
            }
            if (verdict != null) {
                val line = "%02X  %-24s %s".format(id, reply.take(24), verdict)
                log(line); out.appendLine(line); found.add("%02X".format(id))
            }
        }
        val summary = "Output ids present on 7E0: ${found.joinToString(" ")}"
        log(summary); out.appendLine(summary)
    } finally {
        source.resetBusState()
        File(runDir, "enginescan.txt").writeText(out.toString())
    }
}
