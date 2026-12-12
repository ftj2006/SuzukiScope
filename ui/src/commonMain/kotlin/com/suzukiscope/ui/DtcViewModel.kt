package com.suzukiscope.ui

import com.suzukiscope.core.dtc.DtcCode
import com.suzukiscope.core.dtc.DtcDescriptions
import com.suzukiscope.core.dtc.DtcReadResult
import com.suzukiscope.core.dtc.DtcRefusedException
import com.suzukiscope.core.dtc.DtcSession
import com.suzukiscope.core.dtc.DtcScanReport
import com.suzukiscope.core.session.BalanceCut
import com.suzukiscope.core.session.PowerBalance
import com.suzukiscope.core.dtc.ScanCode
import com.suzukiscope.core.dtc.ScanModule
import com.suzukiscope.core.dtc.toSaved
import com.suzukiscope.core.elm327.Elm327Client
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Drives the fault codes screen. Reuses whatever Elm327Client the dashboard connected. */
class DtcViewModel(
    /** Called whenever [probeModules] finds a new set of unresponsive modules, so callers can
     * persist it (platform-specific file I/O lives outside this commonMain class). */
    private val persistUnresponsiveModules: (Set<String>) -> Unit = {},
    /** Gives DTC requests the bus to themselves (live polling paused); the argument is a watchdog heartbeat. */
    private val busAccess: suspend (suspend (heartbeat: () -> Unit) -> Unit) -> Unit = { it {} },
    /** Saves an engine snapshot with the given file-name suffix (bus already paused); returns the file name. */
    private val snapshot: suspend (suffix: String) -> String = { error("snapshots are not available") },
    // Outlives the screen, so leaving the tab doesn't cancel a clear half-way through.
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    fun launch(block: suspend DtcViewModel.() -> Unit) {
        scope.launch { block() }
    }

    private var session: DtcSession? = null
    /** The raw adapter client the dashboard connected; reused for engine output-control commands. */
    private var outputClient: Elm327Client? = null
    private var ioLog: (String) -> Unit = {}
    private var heartbeat: () -> Unit = {}

    private val _outputBusy = MutableStateFlow(false)
    val outputBusy: StateFlow<Boolean> = _outputBusy.asStateFlow()

    /** Raw adapter reply to the last output-control operate command (e.g. "70 06 07" or "7F 30 22"); null until one runs. */
    private val _outputReply = MutableStateFlow<String?>(null)
    val outputReply: StateFlow<String?> = _outputReply.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Module keys (see [moduleKey]) confirmed not to respond on this vehicle, so the module
     * picker can hide them by default without losing them for other vehicle variants. */
    private val _unresponsiveModules = MutableStateFlow<Set<String>>(emptySet())
    val unresponsiveModules: StateFlow<Set<String>> = _unresponsiveModules.asStateFlow()

    /** Progress/result text for [probeModules]; null when no pass is running/just finished. */
    private val _probeStatus = MutableStateFlow<String?>(null)
    val probeStatus: StateFlow<String?> = _probeStatus.asStateFlow()

    /** A scan chosen from Earlier scans; null shows the car's own latest (see [shownScan]). */
    private val _picked = MutableStateFlow<DtcScanReport?>(null)
    val picked: StateFlow<DtcScanReport?> = _picked.asStateFlow()

    /** Progress or outcome text for [scanAll]. */
    /** Part and software numbers read from each module, kept per car (VIN) on this phone. */
    private val _moduleIds = MutableStateFlow<List<com.suzukiscope.core.dtc.SavedModuleIds>>(emptyList())
    val moduleIds: StateFlow<List<com.suzukiscope.core.dtc.SavedModuleIds>> = _moduleIds.asStateFlow()
    var moduleIdsSink: ((List<com.suzukiscope.core.dtc.SavedModuleIds>) -> Unit)? = null

    fun loadModuleIds(saved: List<com.suzukiscope.core.dtc.SavedModuleIds>) {
        _moduleIds.value = saved
    }

    /** The saved part numbers for one car. */
    fun moduleIdsFor(vin: String?): List<com.suzukiscope.core.dtc.SavedModuleIds> = _moduleIds.value.filter { it.vin == vin }

    /** Part numbers can be read from CAN modules addressed on their own, which includes the engine. */
    fun canReadIds(module: ModuleOption): Boolean = module.isCan && !module.isFunctionalAddress

    /** Reads `1A 80`-`9F` (part and software numbers) from one module and keeps them. Read-only. */
    suspend fun readModuleIds(module: ModuleOption, vin: String?, nowMs: Long) =
        withSession({ _clearOutcomes.value += (module.label to "Connect to the adapter first") }) { s ->
            _working.value = module.label
            try {
                readIdsOne(s, module, vin, nowMs)
            } finally {
                _working.value = null
            }
        }

    private suspend fun readIdsOne(s: DtcSession, module: ModuleOption, vin: String?, nowMs: Long) {
        if (!canReadIds(module)) return
        val identity = try {
            com.suzukiscope.core.dtc.ModuleIdentity(module.label, module.targetAddress, s.readIdentity(module.targetAddress, isCan = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.suzukiscope.core.dtc.ModuleIdentity(module.label, module.targetAddress, emptyList(), DtcSession.reason(e))
        }
        val saved = identity.toSaved(vin, nowMs)
        _moduleIds.value = _moduleIds.value.filterNot { it.vin == vin && it.name == module.label } + saved
        moduleIdsSink?.invoke(_moduleIds.value)
    }

    private val _scanStatus = MutableStateFlow<String?>(null)
    val scanStatus: StateFlow<String?> = _scanStatus.asStateFlow()

    /** Earlier scans on this phone, newest first, so a code can be seen as new or returning. */
    private val _scanHistory = MutableStateFlow<List<DtcScanReport>>(emptyList())
    val scanHistory: StateFlow<List<DtcScanReport>> = _scanHistory.asStateFlow()
    var scanHistorySink: ((List<DtcScanReport>) -> Unit)? = null

    fun loadScanHistory(reports: List<DtcScanReport>) {
        _scanHistory.value = reports.sortedByDescending { it.timeMs }.take(MAX_SCANS)
    }

    /** What happened when a module's codes were cleared, or why a read failed, by module name, shown under that module. */
    private val _clearOutcomes = MutableStateFlow<Map<String, String>>(emptyMap())
    val clearOutcomes: StateFlow<Map<String, String>> = _clearOutcomes.asStateFlow()

    /** The module being read or cleared on its own, by name, so its row can say so; null otherwise. */
    private val _working = MutableStateFlow<String?>(null)
    val working: StateFlow<String?> = _working.asStateFlow()

    /** Reads [module] on its own and puts the result in place of its entry in the latest scan. */
    suspend fun readModule(module: ModuleOption, vin: String?, odometerKm: Int?, nowMs: Long) =
        withSession({ _clearOutcomes.value += (module.label to "Connect to the adapter first") }) { s ->
            _working.value = module.label
            try {
                _clearOutcomes.value -= module.label
                record(readOne(s, module).copy(readAtMs = nowMs), vin, odometerKm, nowMs)
                persistUnresponsiveModules(_unresponsiveModules.value)
            } finally {
                _working.value = null
            }
        }

    /**
     * Clears one module's codes, then reads them back so the outcome shows whether they went. The engine uses its
     * own clear and can save a snapshot first; the others get Suzuki service 14 (`14 FF 00`, as SZ Viewer does).
     * The latest scan keeps the codes the module showed before the clear alongside what was read back.
     */
    suspend fun clearModule(module: ModuleOption, vin: String?, odometerKm: Int?, nowMs: Long, snapshotFirst: Boolean = true) =
        withSession({ _clearOutcomes.value += (module.label to "Connect to the adapter first") }) { s ->
            clearOne(s, module, vin, odometerKm, nowMs, snapshotFirst)
        }

    /** Clears every module in [modules] that showed codes in the latest scan, one after another. */
    suspend fun clearAll(modules: List<ModuleOption>, vin: String?, odometerKm: Int?, nowMs: Long, snapshotFirst: Boolean) =
        withSession({ _scanStatus.value = "Connect to the adapter first" }) { s ->
            val targets = modulesWithCodes(modules, vin)
            for ((index, module) in targets.withIndex()) {
                _scanStatus.value = "Clearing ${module.label} (${index + 1}/${targets.size})"
                clearOne(s, module, vin, odometerKm, nowMs, snapshotFirst)
            }
            _scanStatus.value = "Cleared ${targets.size} module(s); ${latestReport(vin)?.totalCodes ?: 0} code(s) left"
        }

    /** The modules among [modules] (the engine included) that showed codes in this car's latest scan, in scan order. */
    fun modulesWithCodes(modules: List<ModuleOption>, vin: String?): List<ModuleOption> {
        val byName = (listOf(ENGINE) + modules).associateBy { it.label }
        return latestReport(vin)?.modules.orEmpty().filter { it.codes.isNotEmpty() }.mapNotNull { byName[it.name] }
    }

    /**
     * Clears the connected car's engine codes from Android Auto, saving an engine snapshot first, and returns what
     * happened in words. Run it in a scope that outlives the car screen, or closing the screen stops it half-way.
     */
    suspend fun clearEngine(vin: String?, odometerKm: Int?): String {
        if (_busy.value) return "Not cleared: the app is already reading or clearing codes"
        _clearOutcomes.value -= ENGINE.label
        return try {
            clearModule(ENGINE, vin, odometerKm, System.currentTimeMillis(), snapshotFirst = true)
            _clearOutcomes.value[ENGINE.label] ?: "Not cleared"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Not cleared: ${DtcSession.reason(e)}"
        }
    }

    private suspend fun clearOne(s: DtcSession, module: ModuleOption, vin: String?, odometerKm: Int?, nowMs: Long, snapshotFirst: Boolean) {
        _working.value = module.label
        val before = latestReport(vin)?.modules?.firstOrNull { it.name == module.label }?.codes.orEmpty()
        fun say(text: String) { _clearOutcomes.value += (module.label to text) }
        try {
            var saved: String? = null
            if (module == ENGINE && snapshotFirst) {
                say("Saving a snapshot before clearing\u2026")
                saved = try {
                    snapshot("-before-clear")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say("Not cleared: the snapshot before clearing failed (${DtcSession.reason(e)})")
                    return
                }
            }
            say("Clearing\u2026")
            val outcome = try {
                if (module == ENGINE) s.clearEngine() else s.clearDtcs(module.targetAddress, module.isFunctionalAddress, module.isCan)
                delay(CLEAR_SETTLE_MS)
                val left = readOne(s, module)
                record(left.copy(readAtMs = nowMs, clearedAtMs = nowMs, clearedCodes = before), vin, odometerKm, nowMs)
                when {
                    left.error != null -> "Cleared, but reading back failed: ${left.error}"
                    left.codes.isEmpty() -> "Cleared: no codes left"
                    else -> "Cleared, but ${left.codes.size} code(s) came straight back (${left.codes.joinToString(" ") { it.code }}): the fault is still present"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DtcRefusedException) {
                "The module refused the clear (${e.message})"
            } catch (e: Exception) {
                "Clear failed: ${DtcSession.reason(e)}"
            }
            say(outcome + (saved?.let { ". Snapshot: $it" } ?: ""))
        } finally {
            _working.value = null
        }
    }

    /** Reads one module's codes as a scan entry; a silent module is remembered as unresponsive, as in a scan. */
    private suspend fun readOne(s: DtcSession, module: ModuleOption): ScanModule {
        fun scanCodes(codes: List<DtcCode>) = codes.map { ScanCode(it.code, it.statusByte, it.description ?: DtcDescriptions.describe(it.code)) }
        if (module == ENGINE) return try {
            val engine = s.readEngine()
            // The same code can come back from several read methods; keep one, preferring one with a status.
            val codes = engine.flatMap { it.codes }.groupBy { it.code }.map { (_, same) -> same.firstOrNull { it.statusByte != null } ?: same.first() }
            ScanModule(
                module.label,
                scanCodes(codes),
                answered = engine.any { it.error == null },
                error = if (engine.all { it.error != null }) engine.first().error else null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanModule(module.label, emptyList(), answered = false, error = DtcSession.reason(e))
        }
        val key = moduleKey(module)
        return try {
            val codes = s.readDtcs(module.targetAddress, module.isFunctionalAddress, module.isCan)
            _unresponsiveModules.value -= key
            ScanModule(module.label, scanCodes(codes), answered = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DtcRefusedException) {
            _unresponsiveModules.value -= key
            ScanModule(module.label, emptyList(), answered = true, error = "Doesn't support reading codes")
        } catch (e: Exception) {
            _unresponsiveModules.value += key
            ScanModule(module.label, emptyList(), answered = false, error = DtcSession.reason(e))
        }
    }

    private fun latestReport(vin: String?): DtcScanReport? = _scanHistory.value.firstOrNull { it.vin == vin }

    private var shownCar: String? = null
    private var carShown = false

    /** Call with the car on screen: another car's outcomes, progress text and picked scan are dropped. */
    fun onCar(vin: String?) {
        if (carShown && vin == shownCar) return
        if (_busy.value) return
        if (carShown) {
            _picked.value = null
            _scanStatus.value = null
            _clearOutcomes.value = emptyMap()
        }
        carShown = true
        shownCar = vin
    }

    /**
     * Puts a single module's result in place of its entry in the latest scan of the same car. With no such scan, it
     * starts a partial report holding just this module.
     */
    private fun record(module: ScanModule, vin: String?, odometerKm: Int?, nowMs: Long) {
        val history = _scanHistory.value
        val at = history.indexOfFirst { it.vin == vin }
        _scanHistory.value = if (at >= 0) {
            history.toMutableList().apply { set(at, history[at].withModule(module)) }
        } else {
            (listOf(DtcScanReport(nowMs, vin, odometerKm, listOf(module), partial = true)) + history).take(MAX_SCANS)
        }
        _picked.value = null
        scanHistorySink?.invoke(_scanHistory.value)
    }

    /** Shows an earlier scan in place of the car's latest one; null goes back to the latest. */
    fun showScan(report: DtcScanReport?) {
        _picked.value = report
        _scanStatus.value = null
    }

    fun deleteScan(report: DtcScanReport) {
        _scanHistory.value = _scanHistory.value - report
        if (_picked.value == report) _picked.value = null
        scanHistorySink?.invoke(_scanHistory.value)
    }

    /**
     * Reads the engine and then every other module in [modules] in one go (live data paused throughout),
     * with descriptions, and keeps the result in the scan history. A module that refuses the request still
     * counts as answering; one that stays silent is remembered as unresponsive, as [probeModules] does.
     */
    suspend fun scanAll(modules: List<ModuleOption>, vin: String?, odometerKm: Int?, nowMs: Long, withIds: Boolean = false) =
        withSession({ _scanStatus.value = "Connect to the adapter first" }) { s ->
            val results = ArrayList<ScanModule>()
            _clearOutcomes.value = emptyMap()
            val all = listOf(ENGINE) + modules
            for ((index, module) in all.withIndex()) {
                _scanStatus.value = "Reading ${module.label} (${index + 1}/${all.size})"
                val result = readOne(s, module)
                results += result
                if (withIds && result.answered) readIdsOne(s, module, vin, nowMs)
            }
            persistUnresponsiveModules(_unresponsiveModules.value)
            val report = DtcScanReport(nowMs, vin, odometerKm, results)
            _picked.value = null
            _scanHistory.value = (listOf(report) + _scanHistory.value).take(MAX_SCANS)
            scanHistorySink?.invoke(_scanHistory.value)
            val answered = results.count { it.answered }
            _scanStatus.value = "${report.totalCodes} code(s) from $answered of ${results.size} module(s)"
        }

    fun attachClient(client: Elm327Client, log: (String) -> Unit = {}) {
        ioLog = log
        outputClient = client
        session = DtcSession(client, DtcDescriptions::describe) { line -> ioLog(line); heartbeat() }
    }

    /**
     * Runs a single momentary engine-ECU output-control test on [ENGINE_ECU_ADDRESS].
     *
     * Configures the CAN target, sends [operate], holds the output asserted for [holdMs], then (for
     * the MI lamp) sends [off]. The [release] frame is ALWAYS sent afterwards — in a `finally` and
     * under [NonCancellable] — so the output is released even if an earlier step throws or the
     * coroutine is cancelled. The raw operate reply is published to [outputReply] for the screen.
     */
    suspend fun runOutput(operate: String, off: String?, release: String, holdMs: Long) {
        val client = outputClient ?: run { _outputReply.value = "Connect to the adapter first"; return }
        if (_outputBusy.value) return
        _outputBusy.value = true
        _outputReply.value = null
        // Send space-free hex, matching the format proven with the laptop probe (some clone adapters are fussy).
        fun hex(s: String) = s.replace(" ", "")
        try {
            busAccess { beat ->
                heartbeat = beat
                try {
                    client.configureCan(ENGINE_ECU_ADDRESS)
                    val reply = client.sendCommand(hex(operate))
                    _outputReply.value = reply
                    heartbeat()
                    delay(holdMs)
                    if (off != null) {
                        client.sendCommand(hex(off))
                        heartbeat()
                    }
                } finally {
                    // Safety-critical: the output must be released even on error or cancellation.
                    withContext(NonCancellable) {
                        try {
                            client.sendCommand(hex(release))
                        } catch (e: Exception) {
                            // Best-effort release; keep the operate reply/error visible to the user.
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _outputReply.value = "Failed: ${DtcSession.reason(e)}"
        } finally {
            heartbeat = {}
            _outputBusy.value = false
        }
    }

    /** Power-balance test progress and results; [cuts] fill in as each injector cut is measured. */
    data class BalanceState(val running: Boolean = false, val status: String? = null, val cuts: List<BalanceCut> = emptyList())

    private val _balance = MutableStateFlow(BalanceState())
    val balance: StateFlow<BalanceState> = _balance.asStateFlow()
    @Volatile private var balanceStop = false

    fun stopPowerBalance() {
        balanceStop = true
    }

    /**
     * Cylinder power balance: cuts each injector in turn for about 1.2 s (the same `30 0B 07` command as the
     * single injector tests, always released) while reading rpm from `21 00`, and records how far rpm fell.
     * A cylinder that adds less power drops rpm less when it's cut. The order rotates each round. It stops if
     * the car moves or the ECU refuses a cut; the caller only offers it with the engine warm and idling.
     */
    suspend fun runPowerBalance(rounds: Int = 2) {
        val client = outputClient ?: run { _balance.value = BalanceState(status = "Connect to the adapter first"); return }
        if (_outputBusy.value) return
        _outputBusy.value = true
        balanceStop = false
        _balance.value = BalanceState(running = true, status = "Starting\u2026")
        val defaults = com.suzukiscope.core.field.FieldRegistry.withExampleDefaults()
        val rpmSpec = defaults.get("engine.rpm")!!.decode
        val speedSpec = defaults.get("engine.speed")!!.decode
        suspend fun read(): Pair<Double, Double>? {
            val reply = runCatching { client.requestHex(byteArrayOf(0x21, 0x00), 1500, checkReply = true) }.getOrNull()
                ?.takeIf { it.size > 60 && it[0] == 0x61.toByte() && it[1] == 0x00.toByte() } ?: return null
            heartbeat()
            return com.suzukiscope.core.field.FieldCodec.decode(rpmSpec, reply) to com.suzukiscope.core.field.FieldCodec.decode(speedSpec, reply)
        }
        fun now() = kotlin.time.TimeSource.Monotonic.markNow()
        val cuts = ArrayList<BalanceCut>()
        try {
            busAccess { beat ->
                heartbeat = beat
                client.configureCan(ENGINE_ECU_ADDRESS)
                for (round in 1..rounds) {
                    for (cylinder in PowerBalance.roundOrder(listOf(1, 2, 3, 4), round)) {
                        if (balanceStop) { _balance.value = BalanceState(status = "Stopped", cuts = cuts.toList()); return@busAccess }
                        _balance.value = BalanceState(true, "Round $round of $rounds: settling before cylinder $cylinder", cuts.toList())
                        // Let rpm settle after the previous cut, then take a baseline from a few reads.
                        delay(2500)
                        heartbeat()
                        val before = (1..5).mapNotNull { read() }
                        if (before.isEmpty() || before.any { it.second > 0.0 }) {
                            _balance.value = BalanceState(status = "Stopped: no engine data, or the car is moving", cuts = cuts.toList())
                            return@busAccess
                        }
                        val baseline = before.map { it.first }.average()
                        _balance.value = BalanceState(true, "Round $round of $rounds: cutting cylinder $cylinder", cuts.toList())
                        val rpms = ArrayList<Double>()
                        var reply = ""
                        try {
                            reply = client.sendCommand(PowerBalance.cutCommand(cylinder), 3000).replace(" ", "").trim()
                            if (reply.startsWith("70")) {
                                val start = now()
                                while (start.elapsedNow().inWholeMilliseconds < 1200) read()?.let { rpms += it.first }
                            }
                        } finally {
                            // Safety-critical: always restore the injector, even on error or cancellation.
                            withContext(NonCancellable) { runCatching { client.sendCommand(PowerBalance.RELEASE, 3000) } }
                        }
                        // Reads just after the release catch the bottom of the dip, which lags the cut slightly.
                        val after = now()
                        while (after.elapsedNow().inWholeMilliseconds < 800) read()?.let { rpms += it.first }
                        if (!reply.startsWith("70") || rpms.isEmpty()) {
                            _balance.value = BalanceState(status = "Stopped: the ECU replied ${reply.ifBlank { "nothing" }} (${interpretOutputReply(reply)})", cuts = cuts.toList())
                            return@busAccess
                        }
                        cuts += BalanceCut(round, cylinder, baseline, rpms.min())
                    }
                }
                _balance.value = BalanceState(status = "Done: ${cuts.size} cuts", cuts = cuts.toList())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _balance.value = BalanceState(status = "Failed: ${DtcSession.reason(e)}", cuts = cuts.toList())
        } finally {
            heartbeat = {}
            _outputBusy.value = false
            if (_balance.value.running) _balance.value = _balance.value.copy(running = false)
        }
    }

    /** Loads previously-persisted unresponsive module keys, if any. */
    fun loadUnresponsiveModules(keys: Set<String>) {
        _unresponsiveModules.value = keys
    }

    private suspend fun withSession(onMissing: () -> Unit, block: suspend (DtcSession) -> Unit) {
        val s = session ?: run { onMissing(); return }
        if (_busy.value) return
        _busy.value = true
        try {
            busAccess { beat ->
                heartbeat = beat
                block(s)
            }
        } finally {
            heartbeat = {}
            _busy.value = false
        }
    }

    /**
     * Attempts a DTC read on every module in [modules] and records which ones answered (a refusal
     * still proves the module is there) so the picker can hide the silent ones by default.
     */
    suspend fun probeModules(modules: List<ModuleOption>) = withSession({ _probeStatus.value = "Connect to the adapter first" }) { s ->
        val updated = _unresponsiveModules.value.toMutableSet()
        for ((index, module) in modules.withIndex()) {
            _probeStatus.value = "Testing module ${index + 1}/${modules.size}: ${module.label}"
            val key = moduleKey(module)
            val responded = try {
                s.readDtcs(module.targetAddress, module.isFunctionalAddress, module.isCan)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: DtcRefusedException) {
                true
            } catch (e: Exception) {
                false
            }
            if (responded) updated.remove(key) else updated.add(key)
        }
        _unresponsiveModules.value = updated
        persistUnresponsiveModules(updated)
        _probeStatus.value = "Done: ${modules.size - updated.size} answered, ${updated.size} did not"
    }

    companion object {
        /** The scan to show: the [picked] one, otherwise the newest for the car [vin]. Never another car's by itself. */
        fun shownScan(history: List<DtcScanReport>, picked: DtcScanReport?, vin: String?): DtcScanReport? =
            picked?.takeIf { it in history } ?: history.firstOrNull { it.vin == vin }

        // Gives the ECU a moment to finish erasing before its tables are read back.
        private const val CLEAR_SETTLE_MS = 1000L
        /** Scans kept on the phone. */
        const val MAX_SCANS = 20
        /** Engine ECU CAN request address for output-control tests. */
        const val ENGINE_ECU_ADDRESS = 0x7E0
        /** The engine as a module, so it reads and clears from the same list as the others. */
        val ENGINE = ModuleOption("Engine", DtcSession.ENGINE_ECU, isFunctionalAddress = false, isCan = true)
        fun moduleKey(module: ModuleOption): String = "${module.targetAddress}:${module.isCan}"
    }
}
