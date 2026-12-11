package com.suzukiscope.core.session

import com.suzukiscope.core.ecu.EcuTables
import com.suzukiscope.core.ecu.ModuleSnapshot
import com.suzukiscope.core.ecu.ReadOnlyServices
import com.suzukiscope.core.elm327.Elm327Client
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.elm327.busProtocol
import com.suzukiscope.core.field.FieldCodec
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.Transmission
import com.suzukiscope.core.log.Elm327IoLog
import com.suzukiscope.core.log.IoDirection
import com.suzukiscope.core.log.describeError
import com.suzukiscope.core.transport.Transport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Engine ECU tables read in one pass: [tables] holds the successful replies, [text] the annotated file contents. */
class EcuSnapshot(val tables: Map<Int, ByteArray>, val text: String)

/**
 * Real hardware [LiveDataSource]: talks to an ELM327 adapter over any [Transport]
 * (Bluetooth SPP, Wi-Fi, serial) using the diagnostic session parameters in each
 * field's [com.suzukiscope.core.field.RequestSpec]/[com.suzukiscope.core.field.DecodeSpec].
 *
 * Maintains the K-Line (KWP2000) diagnostic session with a periodic TesterPresent (mode 0x3E)
 * keep-alive (see [startKeepAlive]) — CAN-UDS doesn't need this since each read is stateless.
 */
class Elm327LiveDataSource(
    private val transport: Transport,
    val protocol: Elm327Protocol = Elm327Protocol.KWP_FAST,
    /** Raw AT-command/response trace — useful while validating the first real vehicle connections. */
    val ioLog: Elm327IoLog = Elm327IoLog(),
) : LiveDataSource {
    val transportName: String get() = transport.name
    /** Exposed so other features (e.g. DTC read/clear) can share this connection's client. */
    val client = Elm327Client(transport, ioLog)
    val transportBroken: Boolean get() = client.transportBroken
    private var initialised = false
    private var lastHeader: List<Int>? = null
    private var canConfiguration: Int? = null
    private var kwpInitialisedTarget: Int? = null
    private val kwpInitFailedAtMs = HashMap<Int, Long>()
    private var lastRequestAtMs = 0L
    private var keepAliveJob: Job? = null

    // Several fields share an identical RequestSpec and only differ in where they decode their
    // value from, so one round trip per request per cycle is reused (failures too, so a timeout
    // fails fast for every field sharing it). Cleared once per polling cycle via [beginCycle].
    private val requestCache = HashMap<String, Result<ByteArray>>()

    // Live-poll reply timeouts, learnt per request on this connection.
    private val adaptiveTimeout = AdaptiveTimeout()


    // Performance counters, summarised into the I/O log every PERF_WINDOW_MS.
    private class RequestStats(var count: Int = 0, var totalMs: Long = 0, var maxMs: Long = 0, var failures: Int = 0)
    private val requestStats = LinkedHashMap<String, RequestStats>()
    private var cyclesInWindow = 0
    private var windowStartMs = 0L
    private var lastPlan: String? = null

    override fun beginCycle(fields: List<FieldDefinition>) {
        requestCache.clear()
        logPlanIfChanged(fields)
        val now = currentTimeMillis()
        if (windowStartMs == 0L) windowStartMs = now
        cyclesInWindow++
        if (now - windowStartMs >= PERF_WINDOW_MS) logPerformance(now)
    }

    // The adapter is initialised for one bus only.
    override fun canPoll(field: FieldDefinition): Boolean = field.busProtocol == protocol

    // On CAN, 21 xx is the only source of live data: waiting longer after a failure only adds to the gap.
    override fun retryDelayMs(field: FieldDefinition, failures: Int): Long =
        if (protocol == Elm327Protocol.CAN_11BIT_500K && field.request.mode == 0x21) CAN_TABLE_RETRY_MS
        else super.retryDelayMs(field, failures)

    /** [onStep] is told each stage as it starts (for a live status while connecting). */
    suspend fun connect(onStep: (String) -> Unit = {}) {
        onStep("Opening ${transport.label}")
        ioLog.append(IoDirection.SENT, "opening transport ${transport.name}")
        try {
            client.connect()
        } catch (e: Exception) {
            ioLog.append(IoDirection.ERROR, "transport connect failed: ${describeError(e)}")
            throw e
        }
        ioLog.append(IoDirection.RECEIVED, "transport connected, sending ELM327 reset")
        try {
            onStep("Resetting adapter")
            client.reset()
            onStep("Setting bus protocol")
            client.initProtocol(protocol)
        } catch (e: Exception) {
            ioLog.append(IoDirection.ERROR, "ELM327 init failed: ${describeError(e)}")
            throw e
        }
        ioLog.append(IoDirection.RECEIVED, "ELM327 initialised for $protocol")
        initialised = true
        // No ATAT1: on Suzuki CAN adaptive timing cuts off the tail of slow multi-frame replies.
        if (protocol == Elm327Protocol.CAN_11BIT_500K) {
            onStep("Reading VIN")
            vin = readVin()
            onStep("Checking gearbox")
            transmission = detectTransmission()
        }
    }

    /** MANUAL unless the TCM answered at connect; null until detected (e.g. K-Line, which has no TCM probe). */
    var transmission: Transmission? = null
        private set

    // Only automatic cars have a TCM; its 21 05 table (selector sensors) is the one it answered on the AT car.
    private suspend fun detectTransmission(): Transmission {
        val automatic = runCatching {
            ensureCanHeader(TCM)
            val reply = client.requestHex(byteArrayOf(0x21, 0x05), 1000, checkReply = true)
            reply.size >= 2 && reply[0] == 0x61.toByte() && reply[1] == 0x05.toByte()
        }.getOrDefault(false)
        val detected = if (automatic) Transmission.AUTOMATIC else Transmission.MANUAL
        ioLog.append(IoDirection.RECEIVED, "transmission: ${detected.tag} (TCM ${if (automatic) "answered" else "did not answer"} 21 05)")
        return detected
    }

    /** Engine ECU VIN read at connect (KWP2000 1A 90); null if the ECU didn't answer. */
    var vin: String? = null
        private set

    /** Tries the VIN read again when it failed at connect (a missed reply); only with polling paused. */
    suspend fun retryVin(): String? {
        if (vin == null && protocol == Elm327Protocol.CAN_11BIT_500K) vin = readVin()
        return vin
    }

    private suspend fun readVin(): String? {
        val vin = runCatching {
            ensureCanHeader(ENGINE_ECU)
            val reply = client.requestHex(byteArrayOf(0x1A, 0x90.toByte()), 1500, checkReply = true)
            reply.drop(2).filter { it in 0x30..0x5A }.map { it.toInt().toChar() }.joinToString("")
        }.getOrNull()?.takeIf { it.length == 17 }
        ioLog.append(IoDirection.RECEIVED, if (vin != null) "VIN read: ${vin.take(11)}******" else "VIN not available")
        return vin
    }

    suspend fun disconnect() {
        stopKeepAlive()
        client.disconnect()
        initialised = false
    }

    /**
     * Starts sending TesterPresent (mode 0x3E) every [intervalMs] to keep the K-Line diagnostic
     * session alive between polls. No-op for CAN-UDS, which is stateless per-read. Safe to call
     * repeatedly (restarts); safe to run alongside [poll] since [Elm327Client.sendCommand] is
     * mutex-guarded.
     */
    fun startKeepAlive(scope: CoroutineScope, intervalMs: Long = 2000) {
        if (protocol != Elm327Protocol.KWP_FAST) return
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                // Only needed when polling has gone quiet, and only with a live session (else it just retries bus init).
                if (!initialised || kwpInitialisedTarget == null || currentTimeMillis() - lastRequestAtMs < intervalMs) continue
                try {
                    client.sendCommand("3E")
                } catch (e: Exception) {
                    ioLog.append(IoDirection.ERROR, "keep-alive failed: ${describeError(e)}")
                }
            }
        }
    }

    fun stopKeepAlive() {
        keepAliveJob?.cancel()
        keepAliveJob = null
    }

    override suspend fun poll(field: FieldDefinition): Double {
        check(initialised) { "Elm327LiveDataSource.connect() must be called before polling" }
        try {
            val value = pollRaw(field)
            kwpFailuresInARow = 0
            kwpSessionWasUp = true
            return value
        } catch (e: Exception) {
            ioLog.append(IoDirection.ERROR, "poll '${field.id}' failed: ${describeError(e)}")
            if (protocol == Elm327Protocol.KWP_FAST && e !is kotlinx.coroutines.CancellationException) recoverKwpIfStuck()
            throw e
        }
    }

    private var kwpFailuresInARow = 0
    private var lastKwpRecoveryMs = 0L
    // Recovery is for a session that worked and then dropped; it can't help modules that never answered.
    private var kwpSessionWasUp = false

    // A dropped K-Line session leaves every request failing until the bus is initialised again.
    private suspend fun recoverKwpIfStuck() {
        if (!kwpSessionWasUp || ++kwpFailuresInARow < KWP_RECOVERY_FAILURES || client.transportBroken) return
        val now = currentTimeMillis()
        if (now - lastKwpRecoveryMs < KWP_RECOVERY_GAP_MS) return
        lastKwpRecoveryMs = now
        ioLog.append(IoDirection.ERROR, "K-LINE RECOVERY: $kwpFailuresInARow failed requests in a row; re-initialising the adapter and K-Line session")
        kwpFailuresInARow = 0
        kwpSessionWasUp = false
        lastHeader = null
        kwpInitialisedTarget = null
        kwpInitFailedAtMs.clear()
        runCatching {
            client.reset()
            client.initProtocol(protocol)
        }.onFailure { ioLog.append(IoDirection.ERROR, "K-LINE RECOVERY failed: ${describeError(it)}") }
    }

    private suspend fun pollRaw(field: FieldDefinition): Double {
        val requestPayload = FieldCodec.buildRequestPayload(field.request)
        val cacheKey = "${field.request.targetAddress}:${field.request.isFunctionalAddress}:" +
            requestPayload.joinToString("") { "%02X".format(it) }
        val rawAnswer = (requestCache[cacheKey] ?: run {
            ensureHeader(field)
            // Under load the 210-byte 21 00 reply can take 500-900 ms; a dropped reply loses the peak it carried. On CAN
            // the wait is learnt from this request's own replies (see AdaptiveTimeout), so a lost reply costs less.
            val result = runCatching {
                if (protocol == Elm327Protocol.CAN_11BIT_500K) {
                    val key = "%03X ".format(field.request.targetAddress and 0x7FF) + requestPayload.toHex()
                    timedRequest(requestPayload, adaptiveTimeout.timeoutMs(key), onReply = { adaptiveTimeout.onReply(key, it) })
                } else {
                    timedRequest(requestPayload, 1000)
                }
            }
            requestCache[cacheKey] = result
            result
        }).getOrThrow()

        val prefix = field.request.responsePrefixBytes
        val suffix = field.request.responseSuffixBytes
        require(rawAnswer.size > prefix + suffix) {
            "Response too short to strip ${prefix + suffix} framing bytes: ${rawAnswer.size} bytes for field ${field.id}"
        }
        val dataPayload = rawAnswer.copyOfRange(prefix, rawAnswer.size - suffix)
        return FieldCodec.decode(field.decode, dataPayload, transmission ?: Transmission.MANUAL)
    }

    /**
     * One-off probe of every engine ECU local data table (`21 00`-`21 FF`), logging each one's
     * reply size and time, to look for a table smaller than `21 00` that could be polled faster.
     * Returns a one-line summary. Only meaningful on CAN.
     */
    suspend fun probeLocalTables(onProgress: (index: Int, total: Int) -> Unit): String {
        check(protocol == Elm327Protocol.CAN_11BIT_500K) { "Table probe needs a CAN connection" }
        ensureCanHeader(ENGINE_ECU)
        ioLog.append(IoDirection.RECEIVED, "TABLE PROBE start: ECU %03X, 21 00-21 FF".format(ENGINE_ECU))
        val found = ArrayList<String>()
        var refused = 0
        var silent = 0
        for (id in 0x00..0xFF) {
            onProgress(id + 1, 256)
            if (client.transportBroken) break
            val start = currentTimeMillis()
            val result = runCatching { client.requestHex(byteArrayOf(0x21, id.toByte()), 1500, checkReply = true) }
            val ms = currentTimeMillis() - start
            val answer = result.getOrNull()
            val line = when {
                answer == null -> { silent++; "no reply (${result.exceptionOrNull()?.let(::describeError)})" }
                answer.size >= 3 && answer[0] == 0x7F.toByte() -> { refused++; "refused, NRC %02X".format(answer[2].toInt() and 0xFF) }
                answer.size >= 2 && answer[0] == 0x61.toByte() -> {
                    val dataBytes = answer.size - 2
                    found += "21%02X=%dB/%dms".format(id, dataBytes, ms)
                    "OK $dataBytes data bytes: " + answer.joinToString("") { "%02X".format(it) }
                }
                else -> "unexpected: " + answer.joinToString("") { "%02X".format(it) }
            }
            ioLog.append(IoDirection.RECEIVED, "TABLE PROBE 21%02X %d ms: %s".format(id, ms, line))
            delay(50)
        }
        val summary = "${found.size} table(s) answered, $refused refused, $silent no reply" +
            if (found.isEmpty()) "" else ": " + found.joinToString(" ")
        ioLog.append(IoDirection.RECEIVED, "TABLE PROBE done: $summary")
        return summary
    }

    /** Forgets the adapter's header/filter setup after another feature (e.g. DTC reads) changed it. */
    fun resetBusState() {
        lastHeader = null
        canConfiguration = null
        kwpInitialisedTarget = null
    }

    private suspend fun ensureHeader(field: FieldDefinition) {
        if (client.takeStateUncertain()) resetBusState()
        if (protocol == Elm327Protocol.CAN_11BIT_500K) {
            ensureCanHeader(if (field.request.isFunctionalAddress) 0x7DF else field.request.targetAddress)
        } else {
            val header = listOf(if (field.request.isFunctionalAddress) 0xC0 else 0x80, field.request.targetAddress, 0xF1)
            if (header != lastHeader) {
                val target = field.request.targetAddress
                val failedAt = kwpInitFailedAtMs[target]
                // Each failed init costs ~1 s; retrying a silent module every cycle stalls the others.
                if (failedAt != null && currentTimeMillis() - failedAt < KWP_INIT_RETRY_MS) {
                    error("K-Line module %02X did not answer bus init; retrying shortly".format(target))
                }
                client.setHeader(header)
                lastHeader = header
                if (kwpInitialisedTarget != target) {
                    kwpInitialisedTarget = null
                    client.sendCommand("ATST19")
                    val init = client.sendCommand("ATFI", timeoutMs = 2000)
                    if (Elm327Client.isAdapterError(init)) {
                        kwpInitFailedAtMs[target] = currentTimeMillis()
                        lastHeader = null
                        ioLog.append(IoDirection.ERROR, "K-Line module %02X did not answer bus init ($init); skipping it for %d s".format(target, KWP_INIT_RETRY_MS / 1000))
                        error("K-Line module %02X did not answer bus init: $init".format(target))
                    }
                    kwpInitFailedAtMs.remove(target)
                    kwpInitialisedTarget = target
                }
            }
        }
    }

    private suspend fun ensureCanHeader(target: Int) {
        if (client.takeStateUncertain()) resetBusState()
        val header = listOf(target)
        if (header == lastHeader) return
        if (canConfiguration != target) {
            client.configureCan(target)
            canConfiguration = target
        } else {
            client.setCanHeader(target)
        }
        lastHeader = header
    }

    /** Called with (time ms, module, request hex, reply bytes) for every live-data reply. */
    var onRawReply: ((Long, String, String, ByteArray) -> Unit)? = null

    private suspend fun timedRequest(payload: ByteArray, timeoutMs: Long, onReply: (Long) -> Unit = {}): ByteArray {
        val key = payload.joinToString("") { "%02X".format(it) }
        val stats = requestStats.getOrPut(key) { RequestStats() }
        val start = currentTimeMillis()
        lastRequestAtMs = start
        try {
            val reply = client.requestHex(payload, timeoutMs, checkReply = protocol == Elm327Protocol.CAN_11BIT_500K)
            onReply(currentTimeMillis() - start)
            onRawReply?.let { sink ->
                val header = lastHeader.orEmpty()
                val module = if (header.size == 1) "%03X".format(header[0]) else header.getOrNull(1)?.let { "%02X".format(it) } ?: "?"
                sink(currentTimeMillis(), module, key, reply)
            }
            return reply
        } catch (e: Exception) {
            stats.failures++
            throw e
        } finally {
            val elapsed = currentTimeMillis() - start
            stats.count++
            stats.totalMs += elapsed
            if (elapsed > stats.maxMs) stats.maxMs = elapsed
        }
    }

    /** Reads every engine table the ECU answered in the probe, as a dated text record for later comparison. */
    suspend fun readEcuSnapshot(onProgress: (String) -> Unit): EcuSnapshot {
        check(protocol == Elm327Protocol.CAN_11BIT_500K) { "ECU snapshot needs a CAN connection" }
        ensureCanHeader(ENGINE_ECU)
        val results = LinkedHashMap<Int, Result<ByteArray>>()
        for ((index, id) in EcuTables.SNAPSHOT_TABLES.withIndex()) {
            onProgress("Reading ECU table ${index + 1}/${EcuTables.SNAPSHOT_TABLES.size}")
            results[id] = runCatching { client.requestHex(byteArrayOf(0x21, id.toByte()), 1500, checkReply = true) }
            delay(50)
        }
        onProgress("Reading ECU identification")
        val ident = readIdentification()
        ioLog.append(IoDirection.RECEIVED, "ECU IDENT\n" + ident.joinToString("\n"))
        val snapshot = buildSnapshot(results)
        return EcuSnapshot(snapshot.tables, snapshot.text + "\n\nECU %03X identification (KWP2000 service 1A)\n".format(ENGINE_ECU) + ident.joinToString("\n"))
    }

    /**
     * Automatic gearbox snapshot: tries every `21 xx` table on the TCM (read-only), keeps the ones that
     * answer and adds the TCM's 1A identification, as a text record for working out its tables offline.
     */
    suspend fun readGearboxSnapshot(onProgress: (String) -> Unit): EcuSnapshot {
        check(protocol == Elm327Protocol.CAN_11BIT_500K) { "Gearbox snapshot needs a CAN connection" }
        ioLog.append(IoDirection.RECEIVED, "GEARBOX SNAPSHOT start: %03X, 21 00-21 FF (read-only)".format(TCM))
        val tables = LinkedHashMap<Int, ByteArray>()
        for (id in 0x00..0xFF) {
            onProgress("Reading gearbox table ${id + 1}/256 (${tables.size} answered)")
            readModuleTable(TCM, id, 800)?.let { tables[id] = it }
            delay(30)
        }
        onProgress("Reading gearbox identification")
        ensureCanHeader(TCM)
        val ident = readIdentification()
        ioLog.append(IoDirection.RECEIVED, "GEARBOX SNAPSHOT %03X done: %d table(s)".format(TCM, tables.size))
        val lines = tables.map { (id, bytes) -> "21%02X %3d bytes: %s".format(id, bytes.size - 2, bytes.toHex()) }
        val text = "Gearbox %03X tables (KWP2000 service 21, 21 00-21 FF sweep)\n".format(TCM) +
            lines.joinToString("\n") +
            "\n${256 - tables.size} table(s) did not answer" +
            "\n\nGearbox %03X identification (KWP2000 service 1A)\n".format(TCM) + ident.joinToString("\n")
        return EcuSnapshot(tables, text)
    }

    /** Reads the 1A identifiers from the module the adapter is currently addressing. */
    private suspend fun readIdentification(): List<String> =
        IDENTIFIERS.map { (id, name) ->
            val result = runCatching { client.requestHex(byteArrayOf(0x1A, id.toByte()), 1500, checkReply = true) }
            delay(50)
            result.fold(
                onSuccess = { bytes ->
                    val data = bytes.drop(2).toByteArray()
                    val text = data.filter { it in 0x20..0x7E }.map { it.toInt().toChar() }.joinToString("").trim()
                    "1A%02X %-20s %s%s".format(id, name, bytes.toHex(), if (text.isNotEmpty()) "  \"$text\"" else "")
                },
                onFailure = { "1A%02X %-20s failed: %s".format(id, name, describeError(it)) },
            )
        }

    /** Reads only the odometer-bearing table, once VIN has been identified on CAN connect. */
    suspend fun readOdometerTable(): ByteArray? {
        if (protocol != Elm327Protocol.CAN_11BIT_500K || vin == null) return null
        return readModuleTable(ENGINE_ECU, 0x34, 1500)
    }

    suspend fun probeModuleTables(target: Int, onProgress: (index: Int, total: Int) -> Unit): List<Int> {
        check(protocol == Elm327Protocol.CAN_11BIT_500K) { "Module probe needs a CAN connection" }
        require(target in 0..0x7FF) { "Invalid CAN address" }
        ioLog.append(IoDirection.RECEIVED, "MODULE PROBE start: %03X, 21 00-21 FF (read-only)".format(target))
        val found = ArrayList<Int>()
        for (id in 0x00..0xFF) {
            onProgress(id + 1, 256)
            if (readModuleTable(target, id, 800) != null) found += id
            delay(30)
        }
        ioLog.append(IoDirection.RECEIVED, "MODULE PROBE %03X done: %d table(s)".format(target, found.size))
        return found
    }

    suspend fun readModuleSnapshot(target: Int, label: String, tables: List<Int>, onProgress: (String) -> Unit): ModuleSnapshot {
        check(protocol == Elm327Protocol.CAN_11BIT_500K) { "Module snapshot needs a CAN connection" }
        require(target in 0..0x7FF && tables.all { it in 0..0xFF }) { "Invalid CAN address or table ID" }
        val results = LinkedHashMap<Int, ByteArray>()
        for ((index, id) in tables.withIndex()) {
            onProgress("Reading %03X table %d/%d".format(target, index + 1, tables.size))
            readModuleTable(target, id, 1500)?.let { results[id] = it }
            delay(50)
        }
        ioLog.append(IoDirection.RECEIVED, "MODULE SNAPSHOT %03X '%s': %d/%d tables".format(target, label, results.size, tables.size))
        return ModuleSnapshot(target, label, results)
    }

    private suspend fun readModuleTable(target: Int, id: Int, timeoutMs: Long): ByteArray? {
        check(!client.transportBroken) { "Adapter connection lost during module read" }
        ensureCanHeader(target)
        val payload = byteArrayOf(0x21, id.toByte())
        ReadOnlyServices.assertReadOnly(payload)
        val answer = try {
            client.requestHex(payload, timeoutMs, checkReply = true)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            check(!client.transportBroken) { "Adapter connection lost during module read" }
            return null
        }
        return answer.takeIf { it.size >= 2 && it[0] == 0x61.toByte() && it[1] == id.toByte() }
    }


    private fun buildSnapshot(results: Map<Int, Result<ByteArray>>): EcuSnapshot {
        val lines = results.map { (id, result) ->
            result.fold(
                onSuccess = { bytes -> "21%02X %3d bytes: %s%s".format(id, bytes.size - 2, bytes.toHex(), EcuTables.annotate(id, bytes)) },
                onFailure = { "21%02X failed: %s".format(id, describeError(it)) },
            )
        }
        val tables = results.mapNotNull { (id, result) -> result.getOrNull()?.let { id to it } }.toMap()
        ioLog.append(IoDirection.RECEIVED, "ECU SNAPSHOT read ${tables.size}/${results.size} tables")
        return EcuSnapshot(tables, "ECU %03X tables (KWP2000 service 21)\n".format(ENGINE_ECU) + lines.joinToString("\n"))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

    private fun logPerformance(now: Long) {
        val windowMs = now - windowStartMs
        val perCycle = if (cyclesInWindow > 0) windowMs / cyclesInWindow else 0
        val requests = requestStats.entries.joinToString("; ") { (key, s) ->
            "$key ${s.count}x avg ${if (s.count > 0) s.totalMs / s.count else 0} ms max ${s.maxMs} ms" +
                (if (s.failures > 0) " fail ${s.failures}" else "")
        }
        ioLog.append(
            IoDirection.RECEIVED,
            "PERF ${windowMs / 1000.0}s: $cyclesInWindow cycles (avg $perCycle ms/cycle); requests: ${requests.ifEmpty { "none" }}" +
                adaptiveTimeout.summary().takeIf { it.isNotEmpty() }?.let { "; reply timeouts: $it" }.orEmpty(),
        )
        requestStats.clear()
        cyclesInWindow = 0
        windowStartMs = now
    }

    private fun logPlanIfChanged(fields: List<FieldDefinition>) {
        if (lastPlan != null) return
        val plan = fields.joinToString(", ") { f ->
            val via = "%02X %s".format(f.request.mode, f.request.params.joinToString(" ") { "%02X".format(it) })
            "${f.id} [$via]"
        }
        if (plan == lastPlan) return
        lastPlan = plan
        ioLog.append(IoDirection.RECEIVED, "poll plan (full cycle): $plan")
    }

    internal companion object {
        const val ENGINE_ECU = 0x7E0
        const val TCM = 0x7E1
        // KWP2000 service 1A identifiers SZ Viewer reads; 87 (part number) selects its part-specific tables.
        val IDENTIFIERS = listOf(
            0x87 to "Part number", 0x90 to "VIN", 0x8A to "Supplier", 0x91 to "Hardware number",
            0x94 to "Software number", 0x97 to "System name", 0x98 to "Tester serial", 0x99 to "Programming date",
            0x9A to "Identifier 9A",
        )
        const val PERF_WINDOW_MS = 10_000L
        const val CAN_TABLE_RETRY_MS = 50L
        const val KWP_RECOVERY_FAILURES = 6
        const val KWP_RECOVERY_GAP_MS = 5000L
        const val KWP_INIT_RETRY_MS = 10_000L
    }
}
