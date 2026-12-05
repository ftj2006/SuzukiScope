package com.suzukiscope.probe

import com.suzukiscope.core.ecu.ChangeFinder
import com.suzukiscope.core.ecu.ChangeReport
import com.suzukiscope.core.ecu.KnownModule
import com.suzukiscope.core.ecu.ModuleSnapshot
import com.suzukiscope.core.ecu.ModuleSnapshotSequence
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File
import java.io.Writer
import java.util.concurrent.ConcurrentLinkedQueue

/** Module reads used by the commands. Everything goes through `21 xx`, checked by core's ReadOnlyServices. */
interface ModuleReader {
    suspend fun probe(target: Int, onProgress: (index: Int, total: Int) -> Unit): List<Int>
    suspend fun read(target: Int, label: String, tables: List<Int>): ModuleSnapshot
}

/** The app's own module probe and snapshot reads (Elm327LiveDataSource), so laptop and phone read alike. */
class LiveModuleReader(private val source: Elm327LiveDataSource) : ModuleReader {
    override suspend fun probe(target: Int, onProgress: (Int, Int) -> Unit) = source.probeModuleTables(target, onProgress)
    override suspend fun read(target: Int, label: String, tables: List<Int>) = source.readModuleSnapshot(target, label, tables) {}
}

private fun ByteArray.hex() = joinToString("") { "%02X".format(it) }

/** Finds which `21 xx` tables each module answers, saves the list for watch/abc, and dumps every table once. */
class Sweep(private val reader: ModuleReader, private val outRoot: File, private val runDir: File, private val log: (String) -> Unit = ::println) {
    suspend fun run(modules: List<KnownModule>) {
        val summary = StringBuilder()
        for (module in modules) {
            log("%s (%03X): trying 21 00 to 21 FF".format(module.short, module.canId))
            val found = reader.probe(module.canId) { index, total -> if (index % 64 == 0) log("  $index/$total") }
            if (found.isEmpty()) {
                log("  no table answered")
                summary.appendLine("%03X %s: no table answered".format(module.canId, module.name))
                continue
            }
            TableLists.save(outRoot, module.canId, found)
            val snapshot = reader.read(module.canId, "sweep", found)
            File(runDir, "%03X-sweep.txt".format(module.canId)).writeText(snapshot.toText())
            val sizes = found.joinToString(" ") { id -> snapshot.tables[id]?.let { "21%02X(%d)".format(id, it.size - 2) } ?: "21%02X(-)".format(id) }
            log("  ${found.size} tables (data bytes): $sizes")
            summary.appendLine("%03X %s: %d tables: %s".format(module.canId, module.name, found.size, sizes))
        }
        File(runDir, "summary.txt").writeText(summary.toString())
    }
}

/** Reads the tables over and over, logging every reply to CSV, with markers typed by the user. */
class Watch(private val reader: ModuleReader, private val csv: Writer, private val now: () -> Long = System::currentTimeMillis) {
    private val pending = ConcurrentLinkedQueue<Marker>()

    /** Safe to call from the stdin thread while [run] is reading. */
    fun mark(text: String) {
        pending += Marker(now(), text)
    }

    class Result(val samples: List<Sample>, val markers: List<Marker>, val startMs: Long, val passes: Int)

    suspend fun run(plan: List<Pair<Int, List<Int>>>, durationMs: Long, shouldStop: () -> Boolean = { false }): Result {
        val start = now()
        val samples = ArrayList<Sample>()
        val markers = ArrayList<Marker>()
        csv.write("time_ms,elapsed_ms,module,table,hex\n")
        fun drainMarkers() {
            while (true) {
                val marker = pending.poll() ?: break
                markers += marker
                csv.write("%d,%d,,MARK,\"%s\"\n".format(marker.timeMs, marker.timeMs - start, marker.text.replace("\"", "\"\"")))
            }
        }
        var passes = 0
        while (now() - start < durationMs && !shouldStop()) {
            drainMarkers()
            for ((module, tables) in plan) {
                val snapshot = reader.read(module, "watch", tables)
                // Reads of one pass share its end time; a pass takes roughly 100-200 ms per table.
                val time = now()
                for ((table, bytes) in snapshot.tables) {
                    samples += Sample(time, module, table, bytes)
                    csv.write("%d,%d,%03X,%02X,%s\n".format(time, time - start, module, table, bytes.hex()))
                }
            }
            passes++
            csv.flush()
        }
        drainMarkers()
        csv.flush()
        return Result(samples, markers, start, passes)
    }
}

/** A/B/C snapshots around one change made by the user, compared with the app's ChangeFinder. */
class Abc(
    private val reader: ModuleReader,
    private val runDir: File,
    /** Shows the instruction and waits for Enter; returns what the user typed. */
    private val prompt: suspend (String) -> String,
    private val log: (String) -> Unit = ::println,
) {
    suspend fun run(plan: List<Pair<Int, List<Int>>>): List<ChangeReport> {
        val sequences = plan.associate { it.first to ModuleSnapshotSequence() }
        val reports = ArrayList<ChangeReport>()
        var note = ""
        val stages = listOf(
            "A" to "Baseline A: leave everything as it is. Press Enter to read A.",
            "B" to "Baseline B: still change nothing (shows which bytes move on their own). Press Enter to read B.",
            "C" to "Now make ONE change (a setting, switch, door...). Type what you changed, then press Enter to read C.",
        )
        for ((stage, instruction) in stages) {
            val typed = prompt(instruction).trim()
            if (stage == "C") note = typed
            for ((module, tables) in plan) {
                val snapshot = reader.read(module, stage, tables)
                File(runDir, "%03X-%s.txt".format(module, stage)).writeText(snapshot.toText())
                log("  %03X %s: read %d/%d tables".format(module, stage, snapshot.tables.size, tables.size))
                check(snapshot.tables.isNotEmpty()) { "%03X returned no tables; is the ignition on?".format(module) }
                sequences.getValue(module).add(snapshot)?.let { reports += it }
            }
        }
        val text = buildString {
            appendLine("Change made before C: ${note.ifEmpty { "(not described)" }}")
            appendLine()
            reports.forEach { appendLine(ChangeFinder.toText(it)) }
        }
        File(runDir, "report.txt").writeText(text)
        log(text)
        return reports
    }
}
