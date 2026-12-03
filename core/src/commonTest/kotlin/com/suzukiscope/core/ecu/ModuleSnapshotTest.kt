package com.suzukiscope.core.ecu

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModuleSnapshotTest {
    private fun snapshot(label: String, vararg tables: Pair<Int, String>) = ModuleSnapshot(
        0x271, label,
        tables.associate { (id, hex) -> id to ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } },
    )

    @Test
    fun knownModulesIncludesTheAbsEspModule() {
        assertTrue(KnownModules.ALL.any { it.name == "ABS/ESP module" && it.canId == 0x261 })
    }

    @Test
    fun findsOnlyStableChangedBytes() {
        val first = snapshot("A", 0x08 to "6108001001AA")
        val second = snapshot("B", 0x08 to "6108001101AA")
        val changed = snapshot("C", 0x08 to "6108001203AA")
        val report = ChangeFinder.find(first, second, changed)
        assertEquals(listOf(ByteChange(0x08, 4, 1, 3)), report.changes)
        assertEquals(1, report.volatileBytes)
        assertEquals(2, report.changes.single().dataIndex)
        assertEquals(2, report.changes.single().changedBits)
        assertContains(ChangeFinder.toText(report), "bits changed: 1")
    }

    @Test
    fun missingOrDifferentLengthTablesAreNotCompared() {
        val first = snapshot("A", 8 to "610800", 9 to "610900")
        val second = snapshot("B", 8 to "610800", 9 to "610900")
        val changed = snapshot("C", 8 to "610800", 9 to "61090000")
        val report = ChangeFinder.find(first, second, changed)
        assertTrue(report.changes.isEmpty())
        assertEquals(listOf(9), report.skippedTables)
        assertContains(ChangeFinder.toText(ChangeFinder.find(first, snapshot("B"), changed)), "No comparable table data")
        val volatileA = snapshot("A", 8 to "610801")
        val volatileB = snapshot("B", 8 to "610802")
        assertContains(ChangeFinder.toText(ChangeFinder.find(volatileA, volatileB, changed)), "No stable bytes to compare")
    }

    @Test
    fun refusesDifferentModulesAndWarnsForNoisyReports() {
        val first = snapshot("A", 8 to ("6108" + "00".repeat(26)))
        val changed = snapshot("C", 8 to ("6108" + "01".repeat(26)))
        assertFailsWith<IllegalArgumentException> { ChangeFinder.find(first, first, ModuleSnapshot(0x274, "C", changed.tables)) }
        assertContains(ChangeFinder.toText(ChangeFinder.find(first, first, changed)), "Many bytes changed")
    }

    @Test
    fun snapshotRoundTripsThroughText() {
        val original = snapshot("A", 8 to "610801FF", 0x20 to "6120")
        val restored = assertNotNull(ModuleSnapshot.fromText(original.toText()))
        assertEquals(original.target, restored.target)
        assertEquals(original.label, restored.label)
        assertEquals(original.tables.keys, restored.tables.keys)
        assertEquals(original.tables.getValue(8).toList(), restored.tables.getValue(8).toList())
    }

    @Test
    fun guardAllowsOnlyReadServices() {
        for (service in listOf(0x21, 0x22, 0x1A)) ReadOnlyServices.assertReadOnly(byteArrayOf(service.toByte(), 0))
        for (service in listOf(0x2E, 0x3B, 0x27, 0x2F, 0x30, 0x31, 0x10, 0x11, 0x14, 0x34, 0x36)) {
            assertFailsWith<IllegalArgumentException> { ReadOnlyServices.assertReadOnly(byteArrayOf(service.toByte(), 0)) }
        }
        assertFailsWith<IllegalArgumentException> { ReadOnlyServices.assertReadOnly(byteArrayOf()) }
    }

    @Test
    fun sequenceRequiresOrderedSnapshotsAndClearsSupersededStages() {
        val sequence = ModuleSnapshotSequence()
        val first = snapshot("A", 8 to "610801")
        val second = snapshot("B", 8 to "610801")
        val changed = snapshot("C", 8 to "610803")
        assertFailsWith<IllegalArgumentException> { sequence.add(changed) }
        sequence.add(first)
        assertFailsWith<IllegalArgumentException> { sequence.add(changed) }
        assertFailsWith<IllegalArgumentException> { sequence.add(ModuleSnapshot(0x274, "B", first.tables)) }
        sequence.add(second)
        assertEquals(1, assertNotNull(sequence.add(changed)).changes.size)
        sequence.add(second)
        assertEquals(setOf("A", "B"), sequence.stages)
        sequence.add(first)
        assertEquals(setOf("A"), sequence.stages)
        sequence.clear()
        assertTrue(sequence.stages.isEmpty())
    }
}