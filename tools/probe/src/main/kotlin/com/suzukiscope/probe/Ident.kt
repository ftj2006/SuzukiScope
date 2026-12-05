package com.suzukiscope.probe

import com.suzukiscope.core.ecu.KnownModule
import com.suzukiscope.core.ecu.ReadOnlyServices
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.CancellationException

/** KWP2000 `1A 80`..`1A 9F`: part numbers, software versions, VIN and the like. Read-only. */
suspend fun identify(source: Elm327LiveDataSource, modules: List<KnownModule>, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    fun line(text: String) {
        log(text)
        out.appendLine(text)
    }
    for (module in modules) {
        line("%s (%03X)".format(module.short, module.canId))
        source.client.configureCan(module.canId)
        var answered = 0
        for (id in 0x80..0x9F) {
            val payload = byteArrayOf(0x1A, id.toByte())
            ReadOnlyServices.assertReadOnly(payload)
            val reply = try {
                source.client.requestHex(payload, 1500, checkReply = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                check(!source.client.transportBroken) { "Adapter connection lost" }
                if (source.client.takeStateUncertain()) source.client.configureCan(module.canId)
                continue
            }
            if (reply.size < 2 || reply[0] != 0x5A.toByte()) continue
            answered++
            val data = reply.drop(2)
            val text = data.map { (it.toInt() and 0xFF).let { c -> if (c in 0x20..0x7E) c.toChar() else '.' } }.joinToString("")
            line("  1A%02X %s  \"%s\"".format(id, data.joinToString("") { "%02X".format(it) }, text))
        }
        if (answered == 0) line("  no identification answered")
    }
    // The headers were changed behind the data source's back.
    source.resetBusState()
    File(runDir, "ident.txt").writeText(out.toString())
}
