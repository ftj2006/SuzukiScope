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
    // 7F xx 78 is "response pending": the real answer follows it, so it's skipped.
    val final = finalReply(reply)
    if (final.isEmpty() || final.contains("NODATA")) return "no reply"
    val nrc = Regex("7F[0-9A-F]{2}([0-9A-F]{2})").find(final)?.groupValues?.get(1) ?: return "POSITIVE"
    return "NRC $nrc " + when (nrc) {
        "11" -> "service not supported"
        "12", "13" -> "service usable here (wrong format only)"
        "22" -> "conditions not correct"
        "33" -> "needs security access"
        "80", "7E", "7F" -> "not in this session"
        else -> ""
    }
}

/** The reply with any "response pending" (7F xx 78) frames removed. */
fun finalReply(reply: String): String {
    // The adapter client may join the frames ("7F107850F1"), so leading pending frames are cut off the front.
    var rest = reply.replace(" ", "")
    while (Regex("^7F[0-9A-F]{2}78").containsMatchIn(rest)) rest = rest.substring(6)
    return rest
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
suspend fun sessions(
    source: Elm327LiveDataSource,
    modules: List<KnownModule>,
    runDir: File,
    from: Int = 0x01,
    log: (String) -> Unit = ::println,
) {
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
            for (sub in from..0xFF) {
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
                val back81 = send("1081")
                val back01 = send("1001")
                note("    back to default: 1081 -> $back81, 1001 -> $back01")
                if (bareMeaning(back81) != "POSITIVE" && bareMeaning(back01) != "POSITIVE") {
                    // No tester present for a while normally drops a module back to default. Bare 30 tells the two
                    // apart here: refused as "not in this session" inside, answered as in [baseline] once back.
                    delay(8000)
                    val check = send("30")
                    if (bareMeaning(check) == bareMeaning(baseline.getValue("30"))) {
                        note("    back to default after 8 s without requests (30 -> $check)")
                    } else {
                        // Every later 10 xx would just be refused from inside this session, so the rest says nothing.
                        note("    The module won't leave session %02X (30 -> $check after 8 s). Stopping: cycle the ignition, then resume with --from %02X.".format(sub, sub + 1))
                        return
                    }
                }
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
