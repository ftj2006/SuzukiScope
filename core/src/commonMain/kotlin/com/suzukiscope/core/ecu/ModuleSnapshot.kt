package com.suzukiscope.core.ecu

data class KnownModule(val name: String, val canId: Int)

object KnownModules {
    val ALL = listOf(
        KnownModule("Body control module (BCM)", 0x271),
        KnownModule("Instrument cluster (IPC)", 0x274),
        KnownModule("ABS/ESP module", 0x261),
        KnownModule("Power steering (PS)", 0x263),
        KnownModule("Combination switch (CSW)", 0x79A),
    )
}

object ReadOnlyServices {
    private val allowed = setOf(0x21, 0x22, 0x1A)

    fun assertReadOnly(payload: ByteArray) {
        val service = payload.firstOrNull()?.toInt()?.and(0xFF)
        require(service != null && service in allowed) {
            "Refusing to send service %s: module tools are read-only".format(service?.let { "%02X".format(it) } ?: "(empty)")
        }
    }
}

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

class ModuleSnapshotSequence {
    private val snapshots = LinkedHashMap<String, ModuleSnapshot>()
    val stages: Set<String> get() = snapshots.keys.toSet()

    fun clear() = snapshots.clear()

    fun add(snapshot: ModuleSnapshot): ChangeReport? {
        require(snapshot.label in setOf("A", "B", "C")) { "Invalid snapshot stage" }
        require(snapshot.tables.isNotEmpty()) { "The module returned no tables" }
        if (snapshot.label == "A") {
            snapshots.clear()
        } else {
            val first = requireNotNull(snapshots["A"]) { "Take baseline A first" }
            require(first.target == snapshot.target) { "Snapshots are from different modules" }
            if (snapshot.label == "C") requireNotNull(snapshots["B"]) { "Take baseline B first" }
            if (snapshot.label == "B") snapshots.remove("C")
        }
        snapshots[snapshot.label] = snapshot
        return if (snapshot.label == "C") ChangeFinder.find(snapshots.getValue("A"), snapshots.getValue("B"), snapshot) else null
    }
}

data class ByteChange(val table: Int, val offset: Int, val before: Int, val after: Int) {
    val changedBits: Int get() = before xor after
    val dataIndex: Int get() = offset - 2
}

data class ChangeReport(
    val module: Int,
    val changes: List<ByteChange>,
    val volatileBytes: Int,
    val comparedBytes: Int,
    val skippedTables: List<Int>,
)

object ChangeFinder {
    const val NOISY_THRESHOLD = 24

    fun find(baselineA: ModuleSnapshot, baselineB: ModuleSnapshot, changed: ModuleSnapshot): ChangeReport {
        require(baselineA.target == baselineB.target && baselineB.target == changed.target) { "Snapshots are from different modules" }
        val changes = ArrayList<ByteChange>()
        val skipped = ArrayList<Int>()
        var volatile = 0
        var compared = 0
        val ids = (baselineA.tables.keys + baselineB.tables.keys + changed.tables.keys).distinct().sorted()
        for (id in ids) {
            val first = baselineA.tables[id]
            val second = baselineB.tables[id]
            val third = changed.tables[id]
            if (first == null || second == null || third == null || first.size != second.size || second.size != third.size) {
                skipped += id
                continue
            }
            for (offset in 2 until first.size) {
                compared++
                val firstByte = first[offset].toInt() and 0xFF
                val secondByte = second[offset].toInt() and 0xFF
                val thirdByte = third[offset].toInt() and 0xFF
                when {
                    firstByte != secondByte -> volatile++
                    thirdByte != firstByte -> changes += ByteChange(id, offset, firstByte, thirdByte)
                }
            }
        }
        return ChangeReport(baselineA.target, changes, volatile, compared, skipped)
    }

    fun toText(report: ChangeReport): String = buildString {
        appendLine("Module %03X change report".format(report.module))
        appendLine("Compared ${report.comparedBytes} bytes; ${report.volatileBytes} ignored as unstable between the two baselines.")
        if (report.skippedTables.isNotEmpty()) {
            appendLine("Skipped tables (missing or different length): " + report.skippedTables.joinToString(" ") { "21%02X".format(it) })
        }
        if (report.comparedBytes == 0) {
            appendLine("No comparable table data; a change cannot be assessed.")
        } else if (report.volatileBytes == report.comparedBytes) {
            appendLine("No stable bytes to compare; a change cannot be assessed.")
        } else if (report.changes.isEmpty()) {
            appendLine("No stable byte changed. The setting may live in a table that was not read, or the change did not take effect.")
        } else {
            appendLine("${report.changes.size} stable byte(s) changed:")
            for (change in report.changes) {
                val bits = (0..7).filter { change.changedBits shr it and 1 == 1 }.joinToString(",")
                appendLine("  21%02X  offset %3d (INDEX %3d)  0x%02X -> 0x%02X  bits changed: %s".format(
                    change.table, change.offset, change.dataIndex, change.before, change.after, bits,
                ))
            }
            if (report.changes.size > NOISY_THRESHOLD) {
                appendLine("Many bytes changed: this may be a driving-state or ignition change. Retake all three with the car in the same state.")
            }
        }
    }
}