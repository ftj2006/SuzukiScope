package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

private const val ENGINE_ECU_ID = 0x7E0

/**
 * Report-only variants of the injector output: `30 0B 01` (report current state) and `30 0B 02` (report
 * IO conditions) per ISO 14230's control parameters. They ask the engine ECU about the output and operate
 * nothing (the operate variant is `30 0B 07 ...`). Raw replies go to ioreport.txt: a positive reply may carry
 * the output's state or the conditions it wants; a refusal tells us the ECU doesn't offer them.
 */
suspend fun ioReport(source: Elm327LiveDataSource, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    fun note(line: String) { log(line); out.appendLine(line) }
    try {
        source.client.configureCan(ENGINE_ECU_ID)
        for ((hex, label) in listOf("300B01" to "report current state", "300B02" to "report IO conditions")) {
            val reply = runCatching { source.client.sendCommand(hex, 3000) }.getOrElse { "error: ${it.message}" }
                .replace(" ", "").replace("\r", " ").trim()
            note("%-8s %-22s reply: %-24s %s".format(hex, label, reply.ifEmpty { "(none)" }, bareMeaning(reply)))
            delay(300)
        }
    } finally {
        source.resetBusState()
        File(runDir, "ioreport.txt").writeText(out.toString())
    }
}
