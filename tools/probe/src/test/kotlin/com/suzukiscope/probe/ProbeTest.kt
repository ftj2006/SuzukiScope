package com.suzukiscope.probe

import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.session.Elm327LiveDataSource
import com.suzukiscope.core.transport.LoopbackTransport
import java.io.File
import java.io.StringWriter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ProbeTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun parsesModulesAndTables() {
        val options = Options.parse(listOf("watch", "--modules", "bcm,274,7E0", "--tables", "00,08,D1-D3", "--seconds", "30"))
        assertEquals(listOf(0x271, 0x274, 0x7E0), options.modules.map { it.canId })
        assertEquals("IPC", options.modules[1].short)
        assertEquals(listOf(0x00, 0x08, 0xD1, 0xD2, 0xD3), options.tables)
        assertEquals(30, options.seconds)
        assertEquals(5, Options.parse(listOf("sweep")).modules.size)
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("watch")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("sweep", "--modules", "XYZ")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("watch", "--modules", "BCM", "--tables", "100")) }
    }

    @Test
    fun requestedTablesAreLimitedToWhatEachModuleAnswered() {
        val out = Files.createTempDirectory("probe").toFile()
        TableLists.save(out, 0x271, listOf(0x00, 0x08))
        val options = Options.parse(listOf("watch", "--modules", "BCM,IPC", "--tables", "00,01", "--out", out.path))
        assertEquals(listOf(0x00), TableLists.resolve(options, options.modules[0]))
        assertEquals(listOf(0x00, 0x01), TableLists.resolve(options, options.modules[1]))
    }

    @Test
    fun activitySeparatesBusyBytesAndMarkerHits() {
        // offset 2: counter (busy); offset 3: steady until the marker at t=250, then 0x00 -> 0x04; offset 4: never changes.
        val samples = (0 until 6).map { i ->
            Sample(timeMs = i * 100L, module = 0x271, table = 0x08, bytes = bytes(0x61, 0x08, i, if (i >= 3) 0x04 else 0x00, 0x55))
        }
        val report = ByteActivity.analyse(samples, listOf(Marker(250, "lights on")))
        val counter = report.rows.single { it.key.offset == 2 }
        val lights = report.rows.single { it.key.offset == 3 }
        assertTrue(counter.busy)
        assertEquals(false, lights.busy)
        assertEquals(1, lights.changes)
        assertEquals(0x04, lights.changedBits)
        assertTrue(report.rows.none { it.key.offset == 4 })
        val hits = report.markers.single().second
        assertEquals(ByteKey(0x271, 0x08, 3), hits.first().key)
        assertEquals(0x00 to 0x04, hits.first().before to hits.first().after)
        assertTrue(hits.last().busy)
        val text = ByteActivity.toText(report, 0)
        assertTrue("271 2108 offset   3 (INDEX   1)  0x00 -> 0x04  bits 2" in text, text)
    }

    @Test
    fun watchLogsCsvAndMarkers() = runTest {
        var clock = 0L
        val reader = object : ModuleReader {
            override suspend fun probe(target: Int, onProgress: (Int, Int) -> Unit) = emptyList<Int>()
            override suspend fun read(target: Int, label: String, tables: List<Int>): com.suzukiscope.core.ecu.ModuleSnapshot {
                clock += 100
                return com.suzukiscope.core.ecu.ModuleSnapshot(target, label, mapOf(0x00 to bytes(0x61, 0x00, if (clock > 300) 1 else 0)))
            }
        }
        val csv = StringWriter()
        val watch = Watch(reader, csv) { clock }
        watch.mark("door open")
        val result = watch.run(listOf(0x271 to listOf(0x00)), durationMs = 500)
        assertEquals(5, result.passes)
        assertEquals(listOf("door open"), result.markers.map { it.text })
        assertTrue(csv.toString().startsWith("time_ms,elapsed_ms,module,table,hex\n0,0,,MARK,\"door open\"\n100,100,271,00,610000\n"), csv.toString())
    }

    /** Runs a sweep through the app's real read path against a fake adapter, and checks only read services reach modules. */
    @Test
    fun sweepUsesOnlyReadServicesAndSavesTableList() = runTest {
        val sent = ArrayList<String>()
        var header = ""
        val transport = LoopbackTransport { raw ->
            val command = raw.decodeToString().trim()
            sent += command
            val reply = when {
                command.isEmpty() -> ""
                command.startsWith("ATSH") -> { header = command.removePrefix("ATSH"); "OK" }
                command.startsWith("AT") -> "OK"
                header == "271" && command == "2100" -> "610011223344"
                header == "271" && command == "2108" -> "6108AABB"
                header == "271" && command.startsWith("21") -> "7F2112"
                else -> "NO DATA"
            }
            "$reply\r\r>".encodeToByteArray()
        }
        val source = Elm327LiveDataSource(transport, Elm327Protocol.CAN_11BIT_500K)
        source.connect()
        val out = Files.createTempDirectory("probe").toFile()
        val runDir = File(out, "run").apply { mkdirs() }
        Sweep(LiveModuleReader(source), out, runDir, log = {}).run(Options.parseModules("BCM"))

        assertEquals(listOf(0x00, 0x08), TableLists.load(out, 0x271))
        val dump = File(runDir, "271-sweep.txt").readText()
        assertTrue("00=610011223344" in dump && "08=6108AABB" in dump, dump)
        val services = sent.filter { it.isNotEmpty() && !it.startsWith("AT") }.map { it.take(2) }.toSet()
        assertTrue(services.all { it in setOf("01", "1A", "21", "22") }, "non-read service sent: $services")
    }
}
