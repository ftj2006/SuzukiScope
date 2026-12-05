package com.suzukiscope.probe

data class Sample(val timeMs: Long, val module: Int, val table: Int, val bytes: ByteArray)
data class Marker(val timeMs: Long, val text: String)

/** One byte of a `21 xx` reply; offsets include the `61 xx` header, INDEX is the catalogue's data index. */
data class ByteKey(val module: Int, val table: Int, val offset: Int) {
    val index: Int get() = offset - 2
    override fun toString() = "%03X 21%02X offset %3d (INDEX %3d)".format(module, table, offset, index)
}

data class ActivityRow(val key: ByteKey, val changes: Int, val samples: Int, val distinct: List<Int>, val changedBits: Int) {
    /** Changes in more than a quarter of reads: a counter, a live sensor or a flashing lamp. */
    val busy: Boolean get() = samples > 1 && changes > (samples - 1) * BUSY_SHARE

    companion object { const val BUSY_SHARE = 0.25 }
}

data class MarkerHit(val key: ByteKey, val before: Int, val after: Int, val busy: Boolean)

data class ActivityReport(val rows: List<ActivityRow>, val markers: List<Pair<Marker, List<MarkerHit>>>, val samplesPerTable: Map<Pair<Int, Int>, Int>)

/** Finds which bytes moved during a watch, and which moved shortly after each marker the user typed. */
object ByteActivity {
    const val MARKER_WINDOW_MS = 3000L

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF

    fun analyse(samples: List<Sample>, markers: List<Marker>): ActivityReport {
        val groups = samples.groupBy { it.module to it.table }.mapValues { (_, list) -> list.sortedBy { it.timeMs } }
        val rows = ArrayList<ActivityRow>()
        for ((key, list) in groups.toSortedMap(compareBy({ it.first }, { it.second }))) {
            val length = list.minOf { it.bytes.size }
            for (offset in 2 until length) {
                val values = list.map { it.bytes.u8(offset) }
                var changes = 0
                var bits = 0
                for (i in 1 until values.size) {
                    if (values[i] != values[i - 1]) {
                        changes++
                        bits = bits or (values[i] xor values[i - 1])
                    }
                }
                if (changes > 0) rows += ActivityRow(ByteKey(key.first, key.second, offset), changes, values.size, values.distinct().sorted(), bits)
            }
        }
        val busy = rows.filter { it.busy }.map { it.key }.toSet()
        val markerHits = markers.sortedBy { it.timeMs }.map { marker ->
            val hits = ArrayList<MarkerHit>()
            for ((key, list) in groups) {
                val before = list.lastOrNull { it.timeMs <= marker.timeMs } ?: continue
                val after = list.filter { it.timeMs > marker.timeMs && it.timeMs <= marker.timeMs + MARKER_WINDOW_MS }
                val length = (after.map { it.bytes.size } + before.bytes.size).min()
                for (offset in 2 until length) {
                    val was = before.bytes.u8(offset)
                    val now = after.firstOrNull { it.bytes.u8(offset) != was }?.bytes?.u8(offset) ?: continue
                    val byteKey = ByteKey(key.first, key.second, offset)
                    hits += MarkerHit(byteKey, was, now, byteKey in busy)
                }
            }
            marker to hits.sortedWith(compareBy({ it.busy }, { it.key.module }, { it.key.table }, { it.key.offset }))
        }
        return ActivityReport(rows, markerHits, groups.mapValues { it.value.size })
    }

    private fun bits(mask: Int) = (0..7).filter { mask shr it and 1 == 1 }.joinToString(",")

    fun toText(report: ActivityReport, startMs: Long): String = buildString {
        appendLine("Reads per table: " + report.samplesPerTable.entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))
            .joinToString("  ") { (k, n) -> "%03X 21%02X x%d".format(k.first, k.second, n) })
        appendLine()
        if (report.rows.isEmpty()) {
            appendLine("No byte changed during the watch.")
        } else {
            appendLine("Bytes that changed (busy = changed in more than a quarter of reads: counters, live sensors, flashing lamps):")
            for (row in report.rows) {
                val values = row.distinct.take(8).joinToString(" ") { "%02X".format(it) } + if (row.distinct.size > 8) " ..." else ""
                appendLine("  %s  %4d changes  %3d values [%s]  bits %s%s".format(row.key, row.changes, row.distinct.size, values, bits(row.changedBits), if (row.busy) "  busy" else ""))
            }
        }
        if (report.markers.isNotEmpty()) {
            appendLine()
            appendLine("Changes within ${MARKER_WINDOW_MS / 1000} s after each marker (steady bytes first):")
            for ((marker, hits) in report.markers) {
                appendLine("  %.1f s  \"%s\"".format((marker.timeMs - startMs) / 1000.0, marker.text))
                if (hits.isEmpty()) appendLine("    no change")
                for (hit in hits) {
                    appendLine("    %s  0x%02X -> 0x%02X  bits %s%s".format(hit.key, hit.before, hit.after, bits(hit.before xor hit.after), if (hit.busy) "  busy" else ""))
                }
            }
        }
    }
}
