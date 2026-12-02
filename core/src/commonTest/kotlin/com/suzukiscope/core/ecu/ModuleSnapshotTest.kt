package com.suzukiscope.core.ecu

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModuleSnapshotTest {
    private fun snap(label: String, vararg tables: Pair<Int, String>) = ModuleSnapshot(
        0x271, label,
        tables.associate { (id, hex) -> id to ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } },
    )

    @Test
    fun findsOnlyTheStableByteThatChanged() {
        // 61 08 header, then offsets 2..5: 00 (fixed), counter (differs A vs B), the setting, AA (fixed).
        val a = snap("A", 0x08 to "610800" + "10" + "01" + "AA")
        val b = snap("B", 0x08 to "610800" + "11" + "01" + "AA")
        val c = snap("C", 0x08 to "610800" + "12" + "03" + "AA")

        val report = ChangeFinder.find(a, b, c)

        assertEquals(listOf(ByteChange(0x08, 4, 0x01, 0x03)), report.changes)
        assertEquals(1, report.volatileBytes)
        assertEquals(2, report.changes.single().dataIndex)
        assertEquals(0x02, report.changes.single().changedBits)
    }

    @Test
    fun headerBytesAreNeverReportedAndMismatchedTablesAreSkipped() {
        val a = snap("A", 0x08 to "61080000", 0x09 to "610900")
        val b = snap("B", 0x08 to "61080000", 0x09 to "610900")
        val c = snap("C", 0x08 to "62080000", 0x09 to "61090000")   // header differs; table 09 is longer

        val report = ChangeFinder.find(a, b, c)

        assertTrue(report.changes.isEmpty())
        assertEquals(listOf(0x09), report.skippedTables)
    }

    @Test
    fun refusesToCompareDifferentModules() {
        val a = snap("A", 0x08 to "610800")
        val other = ModuleSnapshot(0x274, "C", a.tables)
        assertFailsWith<IllegalArgumentException> { ChangeFinder.find(a, a, other) }
    }

    @Test
    fun reportNamesTableOffsetAndBits() {
        val a = snap("A", 0x08 to "6108" + "00")
        val c = snap("C", 0x08 to "6108" + "05")
        val text = ChangeFinder.toText(ChangeFinder.find(a, a, c))
        assertContains(text, "Module 271 change report")
        assertContains(text, "2108  offset   2 (INDEX   0)  0x00 -> 0x05  bits changed: 0,2")
    }

    @Test
    fun warnsWhenTooManyBytesChange() {
        val n = ChangeFinder.NOISY_THRESHOLD + 2
        val base = "6108" + "00".repeat(n)
        val moved = "6108" + "01".repeat(n)
        val text = ChangeFinder.toText(ChangeFinder.find(snap("A", 8 to base), snap("B", 8 to base), snap("C", 8 to moved)))
        assertContains(text, "Many bytes changed")
    }

    @Test
    fun snapshotRoundTripsThroughText() {
        val original = snap("baseline A", 0x08 to "610801FF", 0x20 to "6120")
        val restored = assertNotNull(ModuleSnapshot.fromText(original.toText()))
        assertEquals(0x271, restored.target)
        assertEquals("baseline A", restored.label)
        assertEquals(original.tables.keys, restored.tables.keys)
        assertEquals(original.tables.getValue(0x08).toList(), restored.tables.getValue(0x08).toList())
    }

    @Test
    fun readOnlyGuardAllowsReadsAndRefusesEverythingElse() {
        ReadOnlyServices.assertReadOnly(byteArrayOf(0x21, 0x08))
        ReadOnlyServices.assertReadOnly(byteArrayOf(0x22, 0xF1.toByte(), 0x90.toByte()))
        ReadOnlyServices.assertReadOnly(byteArrayOf(0x1A, 0x87.toByte()))
        // 2E/3B write by identifier, 27 security access, 2F/30 IO control, 31 routine, 10 session, 11 reset, 14 clear DTCs.
        for (service in listOf(0x2E, 0x3B, 0x27, 0x2F, 0x30, 0x31, 0x10, 0x11, 0x14, 0x34, 0x36)) {
            assertFailsWith<IllegalArgumentException>("service %02X".format(service)) {
                ReadOnlyServices.assertReadOnly(byteArrayOf(service.toByte(), 0x00))
            }
        }
        assertFailsWith<IllegalArgumentException> { ReadOnlyServices.assertReadOnly(byteArrayOf()) }
    }
}
