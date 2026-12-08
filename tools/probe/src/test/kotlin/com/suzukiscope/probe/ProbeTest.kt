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

    @Test
    fun injtestOptionsAndSafetyLimits() {
        val options = Options.parse(listOf("injtest", "--cyl", "1,3", "--session", "03", "--every", "30", "--seconds", "1800"))
        assertEquals(listOf(1, 3), options.cylinders)
        assertEquals("03", options.session)
        assertEquals(30, options.everySeconds)
        assertEquals(null, Options.parse(listOf("injtest", "--session", "none")).session)
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("injtest", "--cyl", "5")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("injtest", "--session", "02")) }
        assertFailsWith<IllegalArgumentException> { Options.parse(listOf("injtest", "--session", "85")) }
        assertEquals(listOf(0x274), Options.parse(listOf("sessions")).modules.map { it.canId })
    }

    @Test
    fun decodesEngineConditionsFromTable00() {
        val reply = ByteArray(140).apply {
            this[0] = 0x61; this[1] = 0x00
            this[37] = 0x0C; this[38] = 0x80.toByte() // 0x0C80 * 0.25 = 800 rpm
            this[42] = 0
            this[44] = (85 + 40).toByte()
            this[135] = 0x22 // brake (bit 1) and clutch A (bit 5)
        }
        val c = decodeConditions(reply)
        assertEquals(800.0, c["rpm"])
        assertEquals(85.0, c["coolant_c"])
        assertEquals(0.0, c["speed_kmh"])
        assertEquals(1.0, c["brake"])
        assertEquals(1.0, c["clutch_a"])
        assertEquals(0.0, c["clutch_b"])
        assertEquals(null, decodeConditions(byteArrayOf(0x61, 0x00))["rpm"])
    }

    @Test
    fun classifiesReplies() {
        assertEquals("70", outputReplyCode("700B07"))
        assertEquals("22", outputReplyCode("7F3022"))
        assertEquals("?", outputReplyCode("NODATA"))
        assertEquals("NRC 80 not in this session", bareMeaning("7F3B80"))
        assertEquals("NRC 33 needs security access", bareMeaning("7F3B33"))
        assertTrue(bareMeaning("7F3B13").contains("usable"))
        assertEquals("POSITIVE", bareMeaning("5003"))
        assertEquals("no reply", bareMeaning(""))
    }

    @Test
    fun discoverFindsAnsweringIdsWithReadsOnly() = runTest {
        val sent = mutableListOf<String>()
        var header = ""
        val transport = LoopbackTransport { raw ->
            val command = raw.decodeToString().trim()
            sent += command
            if (command.startsWith("ATSH")) header = command.drop(4)
            val reply = when {
                command.startsWith("AT") -> "OK"
                header == "271" && command == "1A87" -> "5A8731323334"
                header == "274" && command == "1A87" -> "7F1A12"
                header == "263" && command == "2100" -> "6100AA"
                else -> "NO DATA"
            }
            "$reply\r\r>".encodeToByteArray()
        }
        val source = Elm327LiveDataSource(transport, Elm327Protocol.CAN_11BIT_500K)
        source.connect()
        sent.clear()
        val runDir = Files.createTempDirectory("probe").toFile()
        val present = discover(source, listOf(0x271, 0x274, 0x263, 0x7E4), runDir, log = {})
        assertEquals(listOf(0x271, 0x274, 0x263), present)
        assertTrue(sent.filterNot { it.isEmpty() || it.startsWith("AT") }.all { it == "1A87" || it == "2100" })
        assertTrue("sweep --modules 271,274,263" in File(runDir, "discover.txt").readText())
        assertEquals(CATALOGUE_CAN_IDS, Options.parse(listOf("discover")).modules.map { it.canId })
    }

    private suspend fun injtestRun(speed: Int, disableReply: String, session: String? = null): Pair<List<String>, File> {
        val sent = mutableListOf<String>()
        val table = ByteArray(140).also { it[0] = 0x61; it[42] = speed.toByte(); it[44] = 120 }
            .joinToString("") { "%02X".format(it) }
        val transport = LoopbackTransport { raw ->
            val command = raw.decodeToString().trim()
            sent += command
            val reply = when {
                command.isEmpty() -> ""
                command.startsWith("AT") -> "OK"
                command == "2100" -> table
                command.startsWith("10") -> "50" + command.drop(2)
                command == "300B0700000000" -> "700B07"
                command.startsWith("300B07") -> disableReply
                else -> "NO DATA"
            }
            "$reply\r\r>".encodeToByteArray()
        }
        val source = Elm327LiveDataSource(transport, Elm327Protocol.CAN_11BIT_500K)
        source.connect()
        sent.clear()
        val runDir = Files.createTempDirectory("probe").toFile()
        injTest(source, runDir, listOf(1), session, log = {})
        return sent.filter { it.isNotEmpty() && !it.startsWith("AT") } to runDir
    }

    @Test
    fun injtestAlwaysReleasesAndLogsConditions() = runTest {
        val (sent, runDir) = injtestRun(speed = 0, disableReply = "7F3022", session = "03")
        assertEquals(listOf("2100", "1003", "300B0780800000", "300B0700000000", "1081", "1001"), sent)
        val csv = File(runDir, "injtest.csv").readLines()
        assertEquals(2, csv.size)
        assertTrue(csv[1].endsWith(",7F3022,22"), csv[1])
        assertTrue(",80," in csv[1], "coolant 80 C logged: ${csv[1]}")
    }

    @Test
    fun injtestSendsNothingWhileMoving() = runTest {
        val (sent, _) = injtestRun(speed = 12, disableReply = "700B07")
        assertEquals(listOf("2100"), sent)
    }

    @Test
    fun responsePendingIsSkippedForTheRealAnswer() {
        kotlin.test.assertEquals("POSITIVE", bareMeaning("7F1078 50F1"))
        kotlin.test.assertEquals("POSITIVE", bareMeaning("7F107850F1"))
        kotlin.test.assertEquals("NRC 12 service usable here (wrong format only)", bareMeaning("7F3B78 7F3B12"))
        kotlin.test.assertEquals("no reply", bareMeaning("7F1078"))
    }

    @Test
    fun balanceOrderRotatesAndDipsAreAveragedPerCylinder() {
        kotlin.test.assertEquals(listOf(1, 2, 3, 4), roundOrder(listOf(1, 2, 3, 4), 1))
        kotlin.test.assertEquals(listOf(2, 3, 4, 1), roundOrder(listOf(1, 2, 3, 4), 2))
        kotlin.test.assertEquals(listOf(1, 2, 3, 4), roundOrder(listOf(1, 2, 3, 4), 5))
        val dips = meanDipPerCylinder(
            listOf(CutResult(1, 2, 850.0, 700.0, "700B07"), CutResult(2, 2, 850.0, 650.0, "700B07"), CutResult(1, 1, 850.0, 760.0, "700B07")),
        )
        kotlin.test.assertEquals(listOf(1, 2), dips.keys.toList())
        kotlin.test.assertEquals(175.0, dips.getValue(2), 0.001)
        kotlin.test.assertEquals(90.0, dips.getValue(1), 0.001)
    }

    @Test
    fun pedalWatcherListsChangedBytesAndBits() {
        val before = byteArrayOf(0x61, 0x00, 0x10, 0x00)
        val after = byteArrayOf(0x61, 0x00, 0x30, 0x05)
        kotlin.test.assertEquals(listOf(2, 3), changedBytes(before, after))
        kotlin.test.assertEquals(listOf(3), changedBytes(before, after, ignore = setOf(2)))
        kotlin.test.assertEquals("bit 5 set", describeBits(0x10, 0x30))
        kotlin.test.assertEquals("bit 0 set, bit 2 set", describeBits(0x00, 0x05))
    }
}

class EngineOutputsTest {
    @kotlin.test.Test
    fun vvtBytesFollowSzViewerScaling() {
        kotlin.test.assertEquals(11, vvtByte(4))
        kotlin.test.assertEquals(68, vvtByte(24))
        kotlin.test.assertEquals("70", outputReplyCode("700907", 0x09))
        kotlin.test.assertEquals("22", outputReplyCode("7F3022", 0x09))
    }

    @Test
    fun memoryReadRepliesAreSortedIntoAVerdict() {
        assertEquals(MemoryReply.DATA, memoryReply("63 01 02 03 04\r>").first)
        assertEquals(MemoryReply.LOCKED to "33", memoryReply("7F 23 78\r7F 23 33\r>"))
        assertEquals(MemoryReply.BAD_ADDRESS, memoryReply("7F2331").first)
        assertEquals(MemoryReply.REFUSED to "12", memoryReply("7F2312"))
        assertEquals(MemoryReply.NONE, memoryReply("NO DATA").first)
        assertTrue(memoryVerdict(listOf(MemoryReply.REFUSED, MemoryReply.LOCKED)).startsWith("LOCKED"))
        assertTrue(memoryVerdict(listOf(MemoryReply.REFUSED, MemoryReply.NONE)).startsWith("REFUSED"))
        assertTrue(MEMORY_PROBES.all { (hex, _) -> hex.startsWith("23") && hex.length <= 14 })
        assertEquals("memcheck", Options.parse(listOf("memcheck")).command)
        assertEquals("speed", Options.parse(listOf("speed")).command)
        assertEquals(14, tableReplyLength("00E\r0:6100FFFFFFFF\r1:00000000000000\r2:00FFFFFFFFFFFF\r\r>"))
        assertEquals(null, tableReplyLength("00E\r0:6100FFFFFFFF\r\r>"))
        assertEquals(8, isoTpFrames(52))
        assertEquals(31, isoTpFrames(210))
    }
}
