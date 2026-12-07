package com.suzukiscope.probe

import com.suzukiscope.core.ecu.ReadOnlyServices
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.CancellationException

/** Every CAN request id the field catalogue knows a module at (any Suzuki model), so a sweep can skip absent ones. */
val CATALOGUE_CAN_IDS = listOf(
    0x261, 0x262, 0x263, 0x271, 0x272, 0x274, 0x276, 0x715, 0x777, 0x778,
    0x784, 0x798, 0x799, 0x79A, 0x79B, 0x7E0, 0x7E1, 0x7E4,
)

/**
 * Read-only presence check: sends `1A 87` (part number) and, if that gets no reply, `21 00` to each id.
 * Any reply, positive or a refusal (7F), means a module is there. A silent id costs about 2 s,
 * against about 3.5 min if it were swept. Prints the --modules list for sweep and ident.
 */
suspend fun discover(source: Elm327LiveDataSource, ids: List<Int>, runDir: File, log: (String) -> Unit = ::println): List<Int> {
    val out = StringBuilder()
    fun line(text: String) {
        log(text)
        out.appendLine(text)
    }
    val present = ArrayList<Int>()
    for (id in ids) {
        source.client.configureCan(id)
        val answer = listOf(byteArrayOf(0x1A, 0x87.toByte()), byteArrayOf(0x21, 0x00)).firstNotNullOfOrNull { payload ->
            ReadOnlyServices.assertReadOnly(payload)
            try {
                source.client.requestHex(payload, 1000, checkReply = true).takeIf { it.isNotEmpty() }?.let { payload to it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                check(!source.client.transportBroken) { "Adapter connection lost" }
                if (source.client.takeStateUncertain()) source.client.configureCan(id)
                null
            }
        }
        if (answer == null) {
            line("%03X  no reply".format(id))
        } else {
            present += id
            val (payload, reply) = answer
            line("%03X  answers  %s -> %s".format(id, payload.hex(), reply.hex()))
        }
    }
    val modules = present.joinToString(",") { "%03X".format(it) }
    line("")
    line(if (present.isEmpty()) "No module answered." else "${present.size} module(s) answered. Next: probe.sh sweep --modules $modules")
    // The headers were changed behind the data source's back.
    source.resetBusState()
    File(runDir, "discover.txt").writeText(out.toString())
    return present
}

private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }
