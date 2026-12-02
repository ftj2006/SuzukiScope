package com.suzukiscope.core.ecu

/** A control module whose `21 xx` tables can be snapshotted over CAN. */
data class KnownModule(val name: String, val canId: Int)

object KnownModules {
    val ALL = listOf(
        KnownModule("Body control module (BCM)", 0x271),
        KnownModule("Instrument cluster (IPC)", 0x274),
        KnownModule("Power steering (PS)", 0x263),
        KnownModule("Combination switch (CSW)", 0x79A),
    )
}

/**
 * The module snapshot tools only ever read. Every request they build goes through [assertReadOnly],
 * so a coding or bug mistake cannot turn a probe into a write (KWP/UDS write, IO-control, routine, reset
 * and security-access services are all refused).
 */
object ReadOnlyServices {
    /** 0x21 ReadDataByLocalIdentifier, 0x22 ReadDataByIdentifier, 0x1A ReadEcuIdentification. */
    private val ALLOWED = setOf(0x21, 0x22, 0x1A)

    fun assertReadOnly(payload: ByteArray) {
        val service = payload.firstOrNull()?.toInt()?.and(0xFF)
        require(service != null && service in ALLOWED) {
            "Refusing to send service %s: module tools are read-only".format(service?.let { "%02X".format(it) } ?: "(empty)")
        }
    }
}

/** Raw `21 xx` replies from one module at one moment. Offsets are into the reply, i.e. they include the `61 xx` header. */
class ModuleSnapshot(val target: Int, val label: String, val tables: Map<Int, ByteArray>) {

    fun toText(): String = buildString {
        appendLine("module=%03X".format(target))
        appendLine("label=$label")
        for ((id, bytes) in tables.entries.sortedBy { it.key }) {
            appendLine("%02X=%s".format(id, bytes.joinToString("") { "%02X".format(it) }))
        }
    }

    companion object {
        fun fromText(text: String): ModuleSnapshot? {
            var target: Int? = null
            var label = ""
            val tables = LinkedHashMap<Int, ByteArray>()
            for (line in text.lines()) {
                val parts = line.split('=', limit = 2)
                if (parts.size != 2) continue
                val (key, value) = parts
                when (key) {
                    "module" -> target = value.trim().toIntOrNull(16)
                    "label" -> label = value.trim()
                    else -> {
                        val id = key.trim().toIntOrNull(16) ?: continue
                        val hex = value.trim()
                        if (hex.length % 2 != 0) continue
                        val bytes = runCatching { ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull() ?: continue
                        tables[id] = bytes
                    }
                }
            }
            return target?.let { ModuleSnapshot(it, label, tables) }
        }
    }
}

data class ByteChange(val table: Int, val offset: Int, val before: Int, val after: Int) {
    val changedBits: Int get() = before xor after

    /** Position in the catalogue's `INDEX` convention (offset minus the 2-byte `61 xx` header). */
    val dataIndex: Int get() = offset - 2
}

data class ChangeReport(
    val module: Int,
    val changes: List<ByteChange>,
    /** Bytes that differed between the two unchanged baselines (counters, voltages, timers) and were therefore ignored. */
    val volatileBytes: Int,
    val comparedBytes: Int,
    /** Tables missing from, or sized differently in, one of the snapshots. */
    val skippedTables: List<Int>,
)

/**
 * Finds which module bytes a setting lives in. Take two snapshots A and B with nothing changed, change one
 * setting through the car's own menu, then take C. A byte counts only if A == B (so it is stable) and C differs,
 * which removes counters and sensor noise.
 */
object ChangeFinder {
    /** Above this many hits the result is more likely noise or a driving-state change than one setting. */
    const val NOISY_THRESHOLD = 24

    fun find(a: ModuleSnapshot, b: ModuleSnapshot, c: ModuleSnapshot): ChangeReport {
        require(a.target == b.target && b.target == c.target) { "Snapshots are from different modules" }
        val changes = ArrayList<ByteChange>()
        val skipped = ArrayList<Int>()
        var volatile = 0
        var compared = 0
        val ids = (a.tables.keys + b.tables.keys + c.tables.keys).distinct().sorted()
        for (id in ids) {
            val ta = a.tables[id]
            val tb = b.tables[id]
            val tc = c.tables[id]
            if (ta == null || tb == null || tc == null || ta.size != tb.size || tb.size != tc.size) {
                skipped += id
                continue
            }
            // Offsets 0 and 1 are the `61 xx` reply header, not data.
            for (offset in 2 until ta.size) {
                compared++
                val va = ta[offset].toInt() and 0xFF
                val vb = tb[offset].toInt() and 0xFF
                val vc = tc[offset].toInt() and 0xFF
                when {
                    va != vb -> volatile++
                    vc != va -> changes += ByteChange(id, offset, va, vc)
                }
            }
        }
        return ChangeReport(a.target, changes, volatile, compared, skipped)
    }

    private fun bitList(mask: Int) = (0..7).filter { mask shr it and 1 == 1 }.joinToString(",")

    fun toText(report: ChangeReport): String = buildString {
        appendLine("Module %03X change report".format(report.module))
        appendLine("Compared ${report.comparedBytes} bytes; ${report.volatileBytes} ignored as unstable between the two baselines.")
        if (report.skippedTables.isNotEmpty()) {
            appendLine("Skipped tables (missing or different length): " + report.skippedTables.joinToString(" ") { "21%02X".format(it) })
        }
        if (report.changes.isEmpty()) {
            appendLine("No stable byte changed. The setting may live in a table that was not read, or the change did not take effect.")
        } else {
            appendLine("${report.changes.size} stable byte(s) changed:")
            for (change in report.changes) {
                appendLine(
                    "  21%02X  offset %3d (INDEX %3d)  0x%02X -> 0x%02X  bits changed: %s".format(
                        change.table, change.offset, change.dataIndex, change.before, change.after, bitList(change.changedBits),
                    ),
                )
            }
            if (report.changes.size > NOISY_THRESHOLD) {
                appendLine("Many bytes changed: this is probably a driving-state or ignition change, not one setting. Retake all three with the car in the same state.")
            }
        }
    }
}
