package com.suzukiscope.probe

import com.suzukiscope.core.ecu.KnownModule
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/** Session sub-functions never requested: programming / bootloader sessions. */
val SKIPPED_SESSIONS = setOf(0x02, 0x85)

/** What is tried inside an accepted session. Bare service bytes carry no id or data, so nothing can be written. */
private val IN_SESSION = listOf(
    "3B" to "write local id (bare)", "30" to "IO control by local id (bare)", "2E" to "write DID (bare)",
    "31" to "routine (bare)", "2701" to "seed level 01 (no key sent)",
)

/** Meaning of a reply to a bare service byte. */
fun bareMeaning(reply: String): String {
    if (reply.isEmpty() || reply.contains("NODATA")) return "no reply"
    val nrc = Regex("7F[0-9A-F]{2}([0-9A-F]{2})").find(reply)?.groupValues?.get(1) ?: return "POSITIVE"
    return "NRC $nrc " + when (nrc) {
        "11" -> "service not supported"
        "12", "13" -> "service usable here (wrong format only)"
        "22" -> "conditions not correct"
        "33" -> "needs security access"
        "80", "7E", "7F" -> "not in this session"
        else -> ""
    }
}

/**
 * Finds which diagnostic sessions (10 xx) a module accepts, for every sub-function except [SKIPPED_SESSIONS],
 * and what the write-type services say inside each accepted one. Goal: the instrument cluster's `3B` replies
 * 7F 3B 80 (exists, not in this session) in the default session; find a session where it answers 12/13
 * (usable) or 33 (behind security). Nothing is written: only bare service bytes and seed requests.
 *
 * After every accepted session the module is sent back to default (10 81, 10 01) and must still answer
 * tester present (3E) and a `21` read; if it doesn't, the sweep stops (cycle the ignition).
 */
suspend fun sessions(source: Elm327LiveDataSource, modules: List<KnownModule>, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    fun note(line: String) { log(line); out.appendLine(line) }
    suspend fun send(hex: String): String =
        runCatching { source.client.sendCommand(hex, 2000) }.getOrElse { "error: ${it.message}" }.replace(" ", "").replace("\r", " ").trim()
    try {
        for (module in modules) {
            note("== ${module.short} (%03X)".format(module.canId))
            source.client.configureCan(module.canId)
            val baseline = IN_SESSION.map { (hex, _) -> hex to send(hex) }.toMap()
            note("Default session: " + IN_SESSION.joinToString("; ") { (hex, _) -> "$hex ${bareMeaning(baseline.getValue(hex))}" })
            val counts = LinkedHashMap<String, Int>()
            for (sub in 0x01..0xFF) {
                if (sub in SKIPPED_SESSIONS) continue
                val hex = "10%02X".format(sub)
                val reply = send(hex)
                val meaning = bareMeaning(reply)
                if (meaning != "POSITIVE") {
                    counts[meaning] = (counts[meaning] ?: 0) + 1
                    if (!meaning.startsWith("NRC 12")) note("$hex -> ${reply.ifEmpty { "(none)" }}  $meaning")
                    delay(30)
                    continue
                }
                note("$hex -> $reply  ACCEPTED")
                for ((probe, label) in IN_SESSION) {
                    val r = send(probe)
                    val changed = if (r != baseline[probe]) "  (default session: ${bareMeaning(baseline[probe].orEmpty())})" else ""
                    note("    %-6s %-30s %-16s %s%s".format(probe, label, r, bareMeaning(r), changed))
                }
                note("    back to default: 1081 -> ${send("1081")}, 1001 -> ${send("1001")}")
                val alive = send("3E")
                val read = send("2101")
                if (!alive.startsWith("7E") && !read.startsWith("6101")) {
                    note("    Module no longer answers (3E -> $alive, 2101 -> $read). Stopping: cycle the ignition.")
                    return
                }
                delay(100)
            }
            note("Refusals: " + counts.entries.joinToString("; ") { "${it.value}x ${it.key}" })
        }
    } finally {
        source.resetBusState()
        File(runDir, "sessions.txt").writeText(out.toString())
    }
}
