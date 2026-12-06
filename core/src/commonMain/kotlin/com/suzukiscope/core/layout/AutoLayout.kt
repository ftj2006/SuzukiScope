package com.suzukiscope.core.layout

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** TEXT is a narrow info-row tile (label+value, no dial) — see GaugeIcon.textTile on Android Auto. */
@Serializable
enum class TileSize { EXTRA_LARGE, LARGE, TEXT }

/** An Android Auto grid row: its tile size and how many tiles of that size fit across it. */
@Serializable
data class AutoRow(val size: TileSize, val width: Int)

/**
 * Dashboard rows (phone and Android Auto): only enabled fields assigned to a configured row (see
 * FieldDefinition.autoRow) are shown and polled; enabled fields without a row are "parked".
 * [remaining] is kept only so older saved layouts still load; nothing is drawn with it now.
 */
@Serializable
data class AutoLayoutConfig(
    // Default: a text row above two Large rows. Saved layouts keep their own rows.
    val rows: List<AutoRow> = listOf(AutoRow(TileSize.TEXT, 6), AutoRow(TileSize.LARGE, 5), AutoRow(TileSize.LARGE, 5)),
    val remaining: AutoRow = AutoRow(TileSize.EXTRA_LARGE, 4),
) {
    /** The configured row a field's assignment points to, or null for the remaining rows. */
    fun rowOf(autoRow: Int?): Int? = autoRow?.takeIf { it in rows.indices }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): AutoLayoutConfig = json.decodeFromString(serializer(), text)
    }
}

/** A filled row: each slot holds a gauge index, or null for an invisible spacer tile. */
data class ArrangedRow(val size: TileSize, val slots: List<Int?>)

/** Where a gauge goes: a configured row and slot within it, or null row for the remaining rows. */
data class Placement(val row: Int?, val slot: Int?)

/**
 * Slots of configured [row] for its [members] (gauge index to requested slot). Gauges without a
 * valid free slot take the free ones from the middle outwards; any that don't fit are returned
 * as overflow, for the remaining rows.
 */
fun AutoLayoutConfig.slotsForRow(row: Int, members: List<Pair<Int, Int?>>): Pair<List<Int?>, List<Int>> {
    val width = rows[row].width.coerceAtLeast(1)
    val slots = arrayOfNulls<Int>(width)
    val unplaced = ArrayList<Int>()
    for ((gauge, slot) in members) {
        if (slot != null && slot in 0 until width && slots[slot] == null) slots[slot] = gauge else unplaced.add(gauge)
    }
    val free = middleOutOrder(width).filter { slots[it] == null }
    unplaced.take(free.size).forEachIndexed { i, gauge -> slots[free[i]] = gauge }
    return slots.toList() to unplaced.drop(free.size)
}

/**
 * Lays out gauges with the given [placements] (in dashboard order). Configured rows use each
 * gauge's chosen slot; the remaining rows fill from the middle outwards, left before right, so
 * the bottom-right tile (under the on-screen buttons) fills last. Every row is padded to its full
 * width because the head unit drops rows after an incomplete one; empty configured rows are skipped.
 */
fun AutoLayoutConfig.arrange(placements: List<Placement>): List<ArrangedRow> {
    val result = ArrayList<ArrangedRow>()
    val remainingGauges = placements.indices.filter { rowOf(placements[it].row) == null }.toMutableList()
    rows.forEachIndexed { index, row ->
        val members = placements.indices.filter { rowOf(placements[it].row) == index }.map { it to placements[it].slot }
        if (members.isEmpty()) return@forEachIndexed
        val (slots, overflow) = slotsForRow(index, members)
        result.add(ArrangedRow(row.size, slots))
        remainingGauges.addAll(overflow)
    }
    val width = remaining.width.coerceAtLeast(1)
    for (chunk in remainingGauges.sorted().chunked(width)) {
        val used = middleOutOrder(width).take(chunk.size).sorted()
        result.add(ArrangedRow(remaining.size, (0 until width).map { slot -> used.indexOf(slot).takeIf { it >= 0 }?.let { chunk[it] } }))
    }
    return result
}

/**
 * The enabled [fields] that are on the dashboard, in their given order: those holding a slot in a
 * configured row. Enabled fields with no row (or that don't fit their row) are parked: not shown or polled.
 */
fun AutoLayoutConfig.shownFields(fields: List<com.suzukiscope.core.field.FieldDefinition>): List<com.suzukiscope.core.field.FieldDefinition> {
    val enabled = fields.filter { it.enabled }
    val shown = HashSet<Int>()
    rows.indices.forEach { row ->
        val members = enabled.indices.filter { rowOf(enabled[it].autoRow) == row }.map { it to enabled[it].autoSlot }
        shown.addAll(slotsForRow(row, members).first.filterNotNull())
    }
    return enabled.filterIndexed { index, _ -> index in shown }
}

/** Slot indices from the middle outwards, left before right (4 -> 1, 2, 0, 3). */
fun middleOutOrder(columns: Int): List<Int> =
    (0 until columns).sortedWith(compareBy({ abs(2 * it - (columns - 1)) }, { it }))

/** Where each of [count] rows ends up when the row at [from] is moved to [to]: element i is row i's new index. */
fun moveRowMapping(count: Int, from: Int, to: Int): List<Int> {
    val order = (0 until count).toMutableList().apply { add(to, removeAt(from)) }
    return (0 until count).map { order.indexOf(it) }
}
