package com.suzukiscope.core.session

import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.log.Reading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Source of decoded field values — implemented by a real adapter session or a simulator. */
interface LiveDataSource {
    suspend fun poll(field: FieldDefinition): Double

    /**
     * Called once at the start of each pass with the fields due in it, so implementations can
     * discard per-cycle caches and batch requests for those fields. No-op by default.
     */
    fun beginCycle(fields: List<FieldDefinition>) {}

    /** Called after each pass, before the gap to the next one; lets a source do low-priority work. No-op by default. */
    suspend fun endCycle() {}

    /** False for fields this source can't read right now (e.g. they need the other bus protocol); those are skipped. */
    fun canPoll(field: FieldDefinition): Boolean = true

    /** How long a failed field waits before its next try; doubles per failure by default (capped at 8 s). */
    fun retryDelayMs(field: FieldDefinition, failures: Int): Long = 250L * (1L shl failures.coerceAtMost(5))
}

/**
 * Polls the enabled fields every cycle and emits [Reading]s. Field set is supplied dynamically so the UI
 * can add/remove/toggle fields while polling is running.
 */
class LiveDataSession(
    private val source: LiveDataSource,
    private val fieldsProvider: () -> List<FieldDefinition>,
    private val intervalMs: Long = 40,
) {
    fun readings(): Flow<Reading> = flow {
        val failures = HashMap<String, Int>()
        val retryAt = HashMap<String, Long>()
        val lastPolled = HashMap<String, Long>()
        val turns = ModuleTurns()
        while (true) {
            val now = currentTimeMillis()
            val due = turns.pick(now, fieldsProvider().filter {
                source.canPoll(it) && now >= (retryAt[it.id] ?: 0L) &&
                    (it.updateEveryMs <= 0L || now - (lastPolled[it.id] ?: Long.MIN_VALUE / 2) >= it.updateEveryMs)
            })
            source.beginCycle(due)
            for (field in due) {
                // A single field glitching on real hardware (timeout, malformed frame) shouldn't
                // kill the whole polling loop - the source itself already logs the failure.
                try {
                    val value = source.poll(field)
                    failures.remove(field.id)
                    retryAt.remove(field.id)
                    lastPolled[field.id] = now
                    emit(Reading(field.id, currentTimeMillis(), value))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Back off only this field; waiting here would stall every other field too.
                    val failureCount = (failures[field.id] ?: 0).coerceAtMost(5)
                    failures[field.id] = failureCount + 1
                    retryAt[field.id] = currentTimeMillis() + source.retryDelayMs(field, failureCount)
                }
            }
            if (due.isNotEmpty()) {
                try {
                    source.endCycle()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            // With nothing to poll, a zero interval would spin.
            delay(if (due.isEmpty()) 100 else intervalMs)
        }
    }
}

/**
 * Shares the adapter between modules by priority (see [com.suzukiscope.core.field.PollPriority]). Each request costs
 * ~200-300 ms and changing module adds ~50-80 ms of setup commands, so asking every module every cycle left the engine
 * table updating under once a second with four modules. A module runs at its fastest due field's priority:
 * - fast modules are read every cycle;
 * - normal ones take turns while any module is fast, one every [CYCLES_PER_NORMAL_TURN]th cycle (with nothing fast,
 *   they're all read every cycle, as before);
 * - slow ones at most every [SLOW_EVERY_MS].
 * Fields left out stay due for their module's next turn.
 */
internal class ModuleTurns {
    private var cycle = 0
    private var lastNormal: Int? = null
    private val slowReadAt = HashMap<Int, Long>()
    private var lastModule: Int? = null

    fun pick(now: Long, due: List<FieldDefinition>): List<FieldDefinition> = inModuleOrder(choose(now, due))

    /**
     * Each module's fields together, starting with the module the last cycle ended on, so the adapter changes module
     * as few times as possible: engine, ABS | ABS, engine | engine, ABS ... switches once a cycle instead of twice.
     */
    private fun inModuleOrder(fields: List<FieldDefinition>): List<FieldDefinition> {
        val byModule = fields.groupBy { it.request.targetAddress }
        val order = byModule.keys.sortedBy { if (it == lastModule) 0 else 1 }
        lastModule = order.lastOrNull() ?: lastModule
        return order.flatMap { byModule.getValue(it) }
    }

    private fun choose(now: Long, due: List<FieldDefinition>): List<FieldDefinition> {
        val priority = due.groupBy { it.request.targetAddress }
            .mapValues { (_, fields) -> fields.minOf { it.pollPriority.ordinal } }
        if (priority.size <= 1 && priority.values.none { it == com.suzukiscope.core.field.PollPriority.SLOW.ordinal }) return due
        val fast = priority.filterValues { it == com.suzukiscope.core.field.PollPriority.FAST.ordinal }.keys
        val normal = priority.filterValues { it == com.suzukiscope.core.field.PollPriority.NORMAL.ordinal }.keys.sorted()
        val slow = priority.filterValues { it == com.suzukiscope.core.field.PollPriority.SLOW.ordinal }.keys
            .filter { now - (slowReadAt[it] ?: Long.MIN_VALUE / 2) >= SLOW_EVERY_MS }
        val normalNow = when {
            normal.isEmpty() -> emptyList()
            fast.isEmpty() -> normal
            ++cycle % CYCLES_PER_NORMAL_TURN != 0 -> emptyList()
            else -> listOf((normal.firstOrNull { module -> lastNormal.let { it == null || module > it } } ?: normal.first()).also { lastNormal = it })
        }
        slow.forEach { slowReadAt[it] = now }
        val modules = fast + normalNow + slow
        return due.filter { it.request.targetAddress in modules }
    }

    companion object {
        const val CYCLES_PER_NORMAL_TURN = 2
        const val SLOW_EVERY_MS = 5_000L
    }
}

expect fun currentTimeMillis(): Long
