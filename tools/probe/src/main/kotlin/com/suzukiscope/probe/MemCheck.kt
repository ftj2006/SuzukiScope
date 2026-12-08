package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File

/**
 * Does the engine ECU (7E0) allow ReadMemoryByAddress (23)? Reads only. A bare `23` is answered `7F 23 12`, not
 * "service not supported", so this tries the usual request layouts for one or four bytes at the start of the MED17
 * (TriCore) flash and RAM areas. No session change and no security access: a refusal is the answer.
 */
val MEMORY_PROBES = listOf(
    "2300000001" to "KWP layout, 3-byte address 000000, 1 byte",
    "2380000001" to "KWP layout, 3-byte address 800000, 1 byte",
    "23D0000001" to "KWP layout, 3-byte address D00000, 1 byte",
    "23148000000004" to "UDS layout, flash 80000000, 4 bytes",
    "2314A000000004" to "UDS layout, flash (uncached) A0000000, 4 bytes",
    "2314C000000004" to "UDS layout, RAM C0000000, 4 bytes",
    "2314D000000004" to "UDS layout, RAM D0000000, 4 bytes",
    "2313D0000004" to "UDS layout, 3-byte address D00000, 4 bytes",
)

enum class MemoryReply { DATA, LOCKED, BAD_ADDRESS, REFUSED, NONE }

/** What one reply to a `23` request means. The last negative code wins, so "pending" (78) is skipped over. */
fun memoryReply(reply: String): Pair<MemoryReply, String?> {
    val clean = reply.replace(Regex("[\\s>]"), "").uppercase()
    val nrc = Regex("7F23([0-9A-F]{2})").findAll(clean).lastOrNull()?.groupValues?.get(1)
    return when {
        nrc == "33" -> MemoryReply.LOCKED to nrc
        nrc == "31" -> MemoryReply.BAD_ADDRESS to nrc
        nrc != null -> MemoryReply.REFUSED to nrc
        clean.startsWith("63") -> MemoryReply.DATA to null
        else -> MemoryReply.NONE to null
    }
}

fun memoryVerdict(replies: List<MemoryReply>): String = when {
    MemoryReply.DATA in replies -> "OPEN: at least one memory read returned data."
    MemoryReply.LOCKED in replies -> "LOCKED: the ECU has memory reads but refuses them without security access."
    MemoryReply.BAD_ADDRESS in replies -> "UNCLEAR: a request layout was accepted but those addresses were refused."
    replies.all { it == MemoryReply.NONE } -> "NO ANSWER: check the connection with 'probe check' and run again."
    else -> "REFUSED: no request layout was accepted."
}

suspend fun memCheck(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    val replies = mutableListOf<MemoryReply>()
    fun record(line: String) { log(line); out.appendLine(line) }
    source.client.configureCan(0x7E0)
    try {
        for ((hex, label) in MEMORY_PROBES) {
            check(hex.startsWith("23")) { "memcheck only reads" }
            val reply = runCatching { source.client.sendCommand(hex, 2000) }.getOrElse { "error: ${it.message}" }
            val (kind, nrc) = memoryReply(reply)
            replies += kind
            record("%-16s %-48s %-12s %s".format(hex, label, kind, reply.replace("\r", " ").replace(">", "").trim() + nrc?.let { " (NRC $it)" }.orEmpty()))
            // Security refusals are not retried: nothing else here would get past one.
            if (kind == MemoryReply.LOCKED) break
        }
        record(memoryVerdict(replies))
    } finally {
        source.resetBusState()
        File(runDir, "memcheck.txt").writeText(out.toString())
    }
}
