package com.suzukiscope.probe

import com.suzukiscope.core.elm327.Elm327Client
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File

/**
 * Where does a read's time go, and which way of asking is quickest? Reads only `21 00` from the ABS (261) and engine
 * (7E0), as the dashboard does with the G-meter on, trying one change at a time. Ignition on is enough.
 */
private const val ABS = 0x261
private const val ENGINE = 0x7E0

/** Bytes a multi-frame reply declares and carries; null when it isn't a `61 00` answer. */
fun tableReplyLength(reply: String): Int? {
    val lines = reply.replace(">", "").split('\r', '\n').map { it.replace(" ", "").uppercase() }.filter { it.isNotEmpty() }
    val declared = lines.firstOrNull { it.length == 3 }?.toIntOrNull(16) ?: return null
    val data = lines.filter { ':' in it }.joinToString("") { it.substringAfter(':') }
    return declared.takeIf { data.startsWith("6100") && data.length / 2 >= declared }
}

/** CAN frames in an ISO-TP reply of [length] bytes: 6 in the first, 7 in each one after. */
fun isoTpFrames(length: Int): Int = if (length <= 7) 1 else 1 + (length - 6 + 6) / 7

data class SpeedVariant(
    val name: String,
    val modules: List<Int>,
    val flowHeader: Boolean = true,
    val countAbsFrames: Boolean = false,
    val timeout: String = "ATST10",
    val stpx: Boolean = false,
)

val SPEED_VARIANTS = listOf(
    SpeedVariant("as the app does it", listOf(ABS, ENGINE)),
    SpeedVariant("no flow-control header on switch", listOf(ABS, ENGINE), flowHeader = false),
    SpeedVariant("ABS told how many frames to expect", listOf(ABS, ENGINE), countAbsFrames = true),
    SpeedVariant("both of the above", listOf(ABS, ENGINE), flowHeader = false, countAbsFrames = true),
    SpeedVariant("STPX (one command, no switching)", listOf(ABS, ENGINE), stpx = true),
    SpeedVariant("ABS alone", listOf(ABS)),
    SpeedVariant("ABS alone, frame count", listOf(ABS), countAbsFrames = true),
    SpeedVariant("ABS alone, 32 ms timeout", listOf(ABS), timeout = "ATST08"),
    SpeedVariant("engine alone", listOf(ENGINE)),
)

private suspend fun measure(client: Elm327Client, variant: SpeedVariant, rounds: Int, absFrames: Int): String {
    client.configureCan(variant.modules.first())
    client.sendCommand(if (variant.flowHeader) "ATFCSM1" else "ATFCSM0")
    client.sendCommand(variant.timeout)
    val perRead = variant.modules.associateWith { mutableListOf<Long>() }
    val cycles = mutableListOf<Long>()
    var complete = 0
    var selected: Int? = null
    repeat(rounds) {
        val cycleStart = System.nanoTime()
        for (module in variant.modules) {
            val start = System.nanoTime()
            if (module != selected && !variant.stpx) {
                client.sendCommand("ATSH%03X".format(module))
                client.sendCommand("ATCRA%03X".format(Elm327Client.canResponseId(module)))
                if (variant.flowHeader) client.sendCommand("ATFCSH%03X".format(module))
                selected = module
            }
            val count = if (variant.countAbsFrames && module == ABS) "%X".format(absFrames) else ""
            val reply = runCatching {
                if (variant.stpx) {
                    client.sendCommand("ATCRA%03X".format(Elm327Client.canResponseId(module)))
                    client.sendCommand("ATFCSH%03X".format(module))
                    client.sendCommand("STPX H:%03X,D:2100".format(module), 1000)
                } else {
                    client.sendCommand("2100$count", 1000)
                }
            }.getOrDefault("")
            if (tableReplyLength(reply) != null) complete++
            perRead.getValue(module) += (System.nanoTime() - start) / 1_000_000
        }
        cycles += (System.nanoTime() - cycleStart) / 1_000_000
    }
    fun median(values: List<Long>) = values.sorted()[values.size / 2]
    val reads = variant.modules.joinToString("  ") { "%s %4d ms".format(if (it == ABS) "ABS" else "engine", median(perRead.getValue(it))) }
    return "%-36s round %4d ms  (%s)  complete %d/%d".format(variant.name, median(cycles), reads, complete, rounds * variant.modules.size)
}

suspend fun speedTest(source: Elm327LiveDataSource, runDir: File, rounds: Int = 30, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    fun record(line: String) { log(line); out.appendLine(line) }
    val client = source.client
    try {
        client.configureCan(ABS)
        val length = tableReplyLength(client.sendCommand("2100", 2000))
        if (length == null) {
            record("The ABS module did not answer 21 00; check the ignition is on and run 'probe check'.")
            return
        }
        val frames = isoTpFrames(length)
        record("ABS reply: $length bytes in $frames frames")
        val hasStpx = !client.sendCommand("STI").contains("?")
        for (variant in SPEED_VARIANTS) {
            if ((variant.stpx && !hasStpx) || (variant.countAbsFrames && frames > 0xF)) {
                record("%-36s skipped: not available".format(variant.name))
                continue
            }
            record(measure(client, variant, rounds, frames))
        }
    } finally {
        client.sendCommand("ATFCSM1")
        client.sendCommand("ATST10")
        source.resetBusState()
        File(runDir, "speed.txt").writeText(out.toString())
    }
}
