package com.suzukiscope.probe

import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import kotlinx.coroutines.delay

/** Indexes (into the `61 00 ...` reply, header included) of bytes that differ between two reads, minus [ignore]. */
fun changedBytes(previous: ByteArray, current: ByteArray, ignore: Set<Int> = emptySet()): List<Int> =
    (0 until minOf(previous.size, current.size)).filter { it !in ignore && previous[it] != current[it] }

/** "bit 5 set" / "bit 1 cleared" lines for the bits that differ between two byte values. */
fun describeBits(from: Int, to: Int): String =
    (0..7).filter { ((from xor to) shr it) and 1 == 1 }
        .joinToString(", ") { "bit $it ${if ((to shr it) and 1 == 1) "set" else "cleared"}" }

/**
 * Read-only: reads table `21 <table>` from the module at [canId] (default the engine ECU's table 00) as fast as the
 * adapter allows and prints every byte that changes, to find the clutch and brake switches by pressing the pedals
 * (the handbrake switch is in the BCM, `--modules BCM --tables 08`). Bytes that already change by themselves in
 * the first [settleSeconds] (counters, sensors) are left out afterwards. Nothing but that one read is ever sent.
 */
suspend fun pedals(
    source: Elm327LiveDataSource,
    runDir: File,
    seconds: Int,
    canId: Int = 0x7E0,
    table: Int = 0x00,
    settleSeconds: Int = 6,
    stop: () -> Boolean = { false },
    log: (String) -> Unit = ::println,
) {
    val out = StringBuilder()
    fun note(line: String) { log(line); out.appendLine(line) }
    val raw = File(runDir, "pedals.csv").bufferedWriter()
    raw.appendLine("t_s,reply_hex")
    suspend fun read(): ByteArray? =
        runCatching { source.client.requestHex(byteArrayOf(0x21, table.toByte()), 1500, checkReply = true) }.getOrNull()
            ?.takeIf { it.size > 2 && it[0] == 0x61.toByte() && it[1] == table.toByte() }
    val start = System.currentTimeMillis()
    fun t() = (System.currentTimeMillis() - start) / 1000.0
    source.client.configureCan(canId)
    try {
        note("Settling for $settleSeconds s: keep your feet off the pedals.")
        val noisy = HashSet<Int>()
        var previous: ByteArray? = null
        while (t() < settleSeconds && !stop()) {
            val reply = read() ?: continue
            previous?.let { noisy += changedBytes(it, reply) }
            previous = reply
        }
        note("Ready. %d byte(s) change by themselves and are ignored. Press and release the pedals now.".format(noisy.size))
        previous = previous ?: read()
        while (t() < seconds && !stop()) {
            val reply = read() ?: continue
            raw.appendLine("%.1f,%s".format(t(), reply.joinToString("") { "%02X".format(it) }))
            previous?.let { prev ->
                for (index in changedBytes(prev, reply, noisy)) {
                    val from = prev[index].toInt() and 0xFF
                    val to = reply[index].toInt() and 0xFF
                    note("%6.1f s  byte %3d: %02X -> %02X  (%s)".format(t(), index, from, to, describeBits(from, to)))
                }
            }
            previous = reply
            delay(20)
        }
        note("Done.")
    } finally {
        raw.close()
        source.resetBusState()
        File(runDir, "pedals.txt").writeText(out.toString())
    }
}
