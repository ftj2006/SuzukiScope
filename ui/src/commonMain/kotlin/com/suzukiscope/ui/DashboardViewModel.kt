package com.suzukiscope.ui

import com.suzukiscope.core.field.isCritical
import com.suzukiscope.core.fuel.toCsv
import com.suzukiscope.core.session.carFileName
import com.suzukiscope.core.field.FieldDefinition
import com.suzukiscope.core.field.FieldRegistry
import com.suzukiscope.core.field.learnedGaugeRange
import com.suzukiscope.core.field.niceScaleMax
import com.suzukiscope.core.field.niceScaleMin
import com.suzukiscope.core.ecu.VehicleProfileStore
import com.suzukiscope.core.gforce.GEnvelope
import com.suzukiscope.core.gforce.GForceFieldIds
import com.suzukiscope.core.gforce.GPoint
import com.suzukiscope.core.layout.shownFields
import com.suzukiscope.core.log.LiveDataRecorder
import com.suzukiscope.core.log.Reading
import com.suzukiscope.core.session.Elm327LiveDataSource
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.elm327.busProtocol
import com.suzukiscope.core.session.LiveDataSession
import com.suzukiscope.core.session.LiveDataSource
import com.suzukiscope.core.session.SimulatedLiveDataSource
import com.suzukiscope.core.session.currentTimeMillis
import com.suzukiscope.core.session.newSessionId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Drives the dashboard: owns the field registry (configurable, not hardcoded),
 * the live values, and the recorder (peaks + CSV log). Platform-agnostic —
 * androidApp just supplies a [LiveDataSource] and a [CoroutineScope].
 */
class DashboardViewModel(
    private val scope: CoroutineScope,
    private var source: LiveDataSource,
    val registry: FieldRegistry = FieldRegistry.withExampleDefaults(),
    val recorder: LiveDataRecorder = LiveDataRecorder(),
    /** Called after any field config change (enabled/order/thresholds/max) so callers can persist it. */
    private val persist: () -> Unit = {},
    private var exportSink: (List<ExportFile>) -> Unit = {},
    /** Fires once per threshold crossing (e.g. vibration/tone); null = silent (default, desktop). */
    var alertSink: CriticalAlertSink? = null,
) {
    data class LoggingRun(val id: String, val readings: List<Reading>, val vin: String? = null)
    data class ExportFile(val name: String, val contents: String)
    data class ConnectionLog(val id: String, val contents: String, val vin: String? = null)

    private val busFields = MutableStateFlow(registry.fields.filter { it.busProtocol == Elm327Protocol.CAN_11BIT_500K })
    /** Fields of the current vehicle bus only; the other bus's fields keep their own selection for switching back. */
    val fields: StateFlow<List<FieldDefinition>> = busFields.asStateFlow()

    // Every field, on both buses; setting it republishes the current bus's share as [fields].
    private val _fields = object {
        var value: List<FieldDefinition> = registry.fields
            set(all) {
                field = all
                busFields.value = all.filter { it.busProtocol == _vehicleProtocol.value }
            }
    }

    private val _values = MutableStateFlow<Map<String, Double>>(emptyMap())
    val values: StateFlow<Map<String, Double>> = _values.asStateFlow()

    private val _peaks = MutableStateFlow<Map<String, Double>>(emptyMap())
    val peaks: StateFlow<Map<String, Double>> = _peaks.asStateFlow()

    /** Rolling recent-value buffer per field (regardless of logging state) for the History tab. */
    private val _history = MutableStateFlow<Map<String, List<Double>>>(emptyMap())
    val history: StateFlow<Map<String, List<Double>>> = _history.asStateFlow()
    private val _timestampedHistory = MutableStateFlow<Map<String, List<Reading>>>(emptyMap())
    val timestampedHistory: StateFlow<Map<String, List<Reading>>> = _timestampedHistory.asStateFlow()
    private val historySize = 120

    private val _isLogging = MutableStateFlow(false)
    val isLogging: StateFlow<Boolean> = _isLogging.asStateFlow()

    /** Identifies the current/last logging session (e.g. "20260825-101532"), used to name export files. */
    private val _sessionId = MutableStateFlow<String?>(null)
    val sessionId: StateFlow<String?> = _sessionId.asStateFlow()
    private val _completedRuns = MutableStateFlow<List<LoggingRun>>(emptyList())
    val completedRuns: StateFlow<List<LoggingRun>> = _completedRuns.asStateFlow()
    private val _debugLogsEnabled = MutableStateFlow(false)
    val debugLogsEnabled: StateFlow<Boolean> = _debugLogsEnabled.asStateFlow()
    var debugLogsSettingSink: ((Boolean) -> Unit)? = null
    private val _testDataEnabled = MutableStateFlow(false)
    val testDataEnabled: StateFlow<Boolean> = _testDataEnabled.asStateFlow()
    var testDataSettingSink: ((Boolean) -> Unit)? = null

    /** Folded sections on the Configure fields screen, as their list keys; on first use only the hidden-fields list is folded. */
    private val _configFolds = MutableStateFlow(setOf("divider"))
    val configFolds: StateFlow<Set<String>> = _configFolds.asStateFlow()
    var configFoldsSink: ((Set<String>) -> Unit)? = null
    fun setConfigFolds(folds: Set<String>) {
        if (folds == _configFolds.value) return
        _configFolds.value = folds
        configFoldsSink?.invoke(folds)
    }
    private val _rawRepliesEnabled = MutableStateFlow(false)
    val rawRepliesEnabled: StateFlow<Boolean> = _rawRepliesEnabled.asStateFlow()
    var rawRepliesSettingSink: ((Boolean) -> Unit)? = null
    private val rawReplies = ArrayList<String>()

    /** The car's diagnostic bus; only fields for this bus can be enabled, and connecting uses it. */
    private val _vehicleProtocol = MutableStateFlow(Elm327Protocol.CAN_11BIT_500K)
    val vehicleProtocol: StateFlow<Elm327Protocol> = _vehicleProtocol.asStateFlow()

    private val _autoLayout = MutableStateFlow(com.suzukiscope.core.layout.AutoLayoutConfig())
    val autoLayout: StateFlow<com.suzukiscope.core.layout.AutoLayoutConfig> = _autoLayout.asStateFlow()
    var autoLayoutSink: ((com.suzukiscope.core.layout.AutoLayoutConfig) -> Unit)? = null

    /** The named dashboards; the active one is what [fields] and [autoLayout] hold now. */
    private val _savedLayouts = MutableStateFlow(com.suzukiscope.core.layout.SavedLayouts.initial())
    val savedLayouts: StateFlow<com.suzukiscope.core.layout.SavedLayouts> = _savedLayouts.asStateFlow()
    var savedLayoutsSink: ((com.suzukiscope.core.layout.SavedLayouts) -> Unit)? = null
    private val connectionLogs = ArrayList<ConnectionLog>()

    /** Progress/result text for [probeAllFieldsForData]; null when no pass is running/just finished. */
    private val _fieldProbeStatus = MutableStateFlow<String?>(null)
    val fieldProbeStatus: StateFlow<String?> = _fieldProbeStatus.asStateFlow()

    private var pollJob: Job? = null
    private var session = newSession()

    // Back-to-back requests with no gap overwhelmed the adapter's Wi-Fi until it dropped the link;
    // 20 ms (was 50) is under trial for lower latency.
    private fun newSession() = LiveDataSession(
        source,
        fieldsProvider = ::polledFields,
        intervalMs = if (source is Elm327LiveDataSource) 20 else 40,
    )

    /** The fields on the dashboard: enabled and holding a slot in a row. Parked fields aren't shown or polled. */
    fun dashboardFields(): List<FieldDefinition> = _autoLayout.value.shownFields(fields.value)

    /** Output tests depend on live rpm and coolant, so both are read while that screen is open, on the dashboard or not. */
    @Volatile var outputTestsOpen = false

    /** True while a real adapter is installed as the source (not idle and not test data). */
    private val _hardwareConnected = MutableStateFlow(source is Elm327LiveDataSource)
    val hardwareConnected: StateFlow<Boolean> = _hardwareConnected.asStateFlow()

    private fun polledFields(): List<FieldDefinition> {
        val shownIds = dashboardFields().mapTo(HashSet()) { it.id }
        val gMeterShown = GForceFieldIds.METER in shownIds
        val polled = fields.value.filterNot { it.isGForceMeter || it.isAppItem }.filter {
            it.id in shownIds || (_isLogging.value && it.recordEnabled) || (gMeterShown && it.id == GForceFieldIds.LONGITUDINAL)
                || (gMeterShown && it.id == GForceFieldIds.LATERAL) || (outputTestsOpen && it.id in OUTPUT_TEST_FIELDS)
        }
        val recordGearbox = _isLogging.value && _rawRepliesEnabled.value &&
            _transmission.value == com.suzukiscope.core.field.Transmission.AUTOMATIC
        // The gearbox is only asked for the lever position while the engine reports park-or-neutral.
        val needLever = _transmission.value == com.suzukiscope.core.field.Transmission.AUTOMATIC &&
            polled.any { it.id == GEAR_FIELD_ID } && parkNeutralGear.needsLever
        // Once the odometer has been read at connect, it's read again about once a minute (one engine request).
        // The engine's figure moves with the cluster's while driving (logged on the automatic, 10 Dec), so the cluster
        // isn't asked as well.
        val withOdometer = if (odometer.km != null && source is Elm327LiveDataSource) polled + ODOMETER_FIELD else polled
        return withLeverPosition(withGearboxTable(withOdometer, fields.value, recordGearbox), needLever)
    }

    private val parkNeutralGear = com.suzukiscope.core.field.ParkNeutralGear()
    private var currentIoLog = (source as? Elm327LiveDataSource)?.ioLog
    private var currentIoLogId: String? = null
    private var currentConnectionEstablished = false
    private val failedConnectionLogs = mutableListOf<ConnectionLog>()

    // Warning-alert edge detection (fire once on entering warning state, not every poll) and a
    // simple "is the hardware connection still alive" watchdog used by AppState's auto-reconnect.
    private val fieldsInCritical = HashSet<String>()
    private var lastReadingAtMs = currentTimeMillis()
    @Volatile private var lastHardwareReadingAtMs = 0L
    @Volatile private var diagnosticsInProgress = false

    /** Short-term peaks and recent limit hits, drawn the same on the phone and in Android Auto. */
    val markers = GaugeMarkers()

    // Emits once per field newly crossing into critical, for the UI to flash the screen on.
    private val _criticalEvents = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** Each reading as it turns critical, worded for a banner ("Speed: 150 km/h"). */
    val criticalEvents: SharedFlow<String> = _criticalEvents.asSharedFlow()
    private val coldPushWarning = com.suzukiscope.core.field.ColdPushWarning()
    private val _coldEngineWarnings = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** Emits when a cold engine is being pushed, for an on-screen message to go with the spoken one. */
    val coldEngineWarnings: SharedFlow<Unit> = _coldEngineWarnings.asSharedFlow()

    /** Enabled fields whose value hasn't updated recently, so a frozen feed isn't mistaken for a steady value. */
    private val _staleFields = MutableStateFlow<Set<String>>(emptySet())
    val staleFields: StateFlow<Set<String>> = _staleFields.asStateFlow()
    private val fieldReadingAtMs = HashMap<String, Long>()
    private var pollStartedAtMs = 0L

    private suspend fun trackStaleFields() {
        while (true) {
            val now = currentTimeMillis()
            val shown = dashboardFields().let { onDash ->
                if (!outputTestsOpen) onDash
                else onDash + fields.value.filter { field -> field.id in OUTPUT_TEST_FIELDS && onDash.none { it.id == field.id } }
            }
            // The G-meter greys out on its lateral sensor, which needn't be a gauge of its own.
            val lateral = registry.get(com.suzukiscope.core.gforce.GForceFieldIds.LATERAL)
                ?.takeIf { shown.any { field -> field.isGForceMeter } }
            val stale = (shown + listOfNotNull(lateral)).filter { !it.isGForceMeter && !it.isAppItem }.filter { field ->
                // A field set to update slowly isn't stale just because its next read isn't due yet.
                now - (fieldReadingAtMs[field.id] ?: pollStartedAtMs) > maxOf(STALE_MS, field.updateEveryMs * 5 / 2)
            }.map { it.id }.toSet()
            if (stale != _staleFields.value) _staleFields.value = stale
            val powerId = "engine.power_reduction"
            val powerAt = fieldReadingAtMs[powerId]
            if (powerAt != null && powerId in _values.value && powerId in stale) {
                val age = now - powerAt
                if (age > com.suzukiscope.core.session.PowerLimitDetector.HOLD_MS) {
                    _values.value = _values.value - powerId
                    _powerReductionHeldAge.value = null
                } else {
                    _powerReductionHeldAge.value = (age / 1000).coerceAtLeast(0)
                }
            }
            kotlinx.coroutines.delay(250)
        }
    }

    fun start() {
        if (pollJob != null) return
        pollStartedAtMs = currentTimeMillis()
        pollJob = scope.launch {
            launch { trackStaleFields() }
            session.readings().collect { reading ->
                val derivedMetric = registry.get(reading.fieldId)?.derivedMetric
                val simulated = source as? SimulatedLiveDataSource
                when {
                    // Derived fields only share the engine request; their values come from processEngineReply.
                    derivedMetric == null -> handleReading(reading)
                    // Test data has no engine reply to derive from, so it shows its own made-up values instead.
                    simulated != null -> {
                        handleReading(reading)
                        if (derivedMetric == com.suzukiscope.core.field.DerivedMetric.POWER_AND_TORQUE) {
                            registry.get(com.suzukiscope.core.session.PowerTorqueGauge.TORQUE_ID)?.let { torque ->
                                handleReading(Reading(torque.id, reading.timestampMs, simulated.poll(torque)))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun handleReading(incoming: Reading) {
        if (incoming.fieldId == ODOMETER_FIELD_ID) {
            odometer.onRead(incoming.value.toInt())
            publishOdometer()
            return
        }
        if (incoming.fieldId == GEAR_LEVER_FIELD_ID) {
            // Update the gear on screen straight away, without waiting for the next engine reply.
            parkNeutralGear.onLever(incoming.value.toInt(), currentTimeMillis())?.let {
                _values.value = _values.value + (GEAR_FIELD_ID to it)
            }
            return
        }
        val reading = if (incoming.fieldId == GEAR_FIELD_ID) {
            incoming.copy(value = parkNeutralGear.onGear(incoming.value, currentTimeMillis()))
        } else {
            incoming
        }
        lastReadingAtMs = currentTimeMillis()
        fieldReadingAtMs[reading.fieldId] = lastReadingAtMs
        _values.value = _values.value + (reading.fieldId to reading.value)
        _history.value = _history.value + (reading.fieldId to ((_history.value[reading.fieldId].orEmpty() + reading.value).takeLast(historySize)))
        _timestampedHistory.value = _timestampedHistory.value + (reading.fieldId to
            com.suzukiscope.core.log.appendRecentHistory(_timestampedHistory.value[reading.fieldId].orEmpty(), reading))
        // Only real vehicle data teaches the scale; test data would teach a fake range.
        if (isUsingHardwareSource()) {
            lastHardwareReadingAtMs = lastReadingAtMs
            learnRange(reading.fieldId, reading.value)
            clearNoDataMark(reading.fieldId)
        }
        checkCritical(reading.fieldId, reading.value)
        registry.get(reading.fieldId)?.let { field ->
            markers.record(field.id, reading.value, field.gaugeMax - field.gaugeMin, field.warningThreshold, field.criticalThreshold)
        }
        // Peak = highest value since connecting (or since recording started), shown on every gauge.
        val peak = _peaks.value[reading.fieldId]
        // A highest lever position means nothing, so coded values have no peak.
        if (registry.get(reading.fieldId)?.decode?.valueLabels == null && (peak == null || reading.value > peak)) {
            _peaks.value = _peaks.value + (reading.fieldId to reading.value)
        }
        if (reading.fieldId == GForceFieldIds.LATERAL || reading.fieldId == GForceFieldIds.LONGITUDINAL) {
            _values.value[GForceFieldIds.LATERAL]?.let { lateral ->
                synchronized(gEnvelope) {
                    gEnvelope.add(GPoint(lateral, _values.value[GForceFieldIds.LONGITUDINAL] ?: 0.0))
                    _gEnvelope.value = gEnvelope.snapshot()
                }
            }
        }
        if (_isLogging.value && registry.get(reading.fieldId)?.recordEnabled == true) {
            recorder.record(reading)
        }
    }

    /** Each vehicle's learned power reference, kept on this phone and keyed by VIN. */
    val powerReferences = com.suzukiscope.core.session.PowerReferenceStore()
    var powerReferenceSink: ((String) -> Unit)? = null
    private val vehicleProfiles = VehicleProfileStore()
    private val _vehicleVin = MutableStateFlow<String?>(null)
    val vehicleVin: StateFlow<String?> = _vehicleVin.asStateFlow()
    private val _vehicleUnconfirmed = MutableStateFlow(false)
    /**
     * Connected, but the VIN hasn't been read yet: the car shown is only the last one this phone knew, so nothing may
     * be saved against it ([connectedVin] stays null until the VIN is read).
     */
    val vehicleUnconfirmed: StateFlow<Boolean> = _vehicleUnconfirmed.asStateFlow()
    private val _vehicleFriendlyName = MutableStateFlow<String?>(null)
    val vehicleFriendlyName: StateFlow<String?> = _vehicleFriendlyName.asStateFlow()
    var vehicleProfilesSink: ((String) -> Unit)? = null
    private val _powerReferenceStatus = MutableStateFlow("Power reference: not connected")
    val powerReferenceStatus: StateFlow<String> = _powerReferenceStatus.asStateFlow()
    private val _usingBoosterReference = MutableStateFlow<Boolean?>(null)
    val usingBoosterReference: StateFlow<Boolean?> = _usingBoosterReference.asStateFlow()
    @Volatile private var currentVin: String? = null
    /** The connected car's VIN; null on test data or when disconnected. */
    val connectedVin: String? get() = currentVin
    // The car a recording and a connection log belong to, kept after disconnecting so their files are still named for it.
    private var runVin: String? = null
    private var ioLogVin: String? = null

    private val _transmission = MutableStateFlow<com.suzukiscope.core.field.Transmission?>(null)
    /** Detected at connect; null while not connected to a CAN vehicle. */
    val transmission: StateFlow<com.suzukiscope.core.field.Transmission?> = _transmission.asStateFlow()

    private val _powerReductionHeldAge = MutableStateFlow<Long?>(null)
    val powerReductionHeldAge: StateFlow<Long?> = _powerReductionHeldAge.asStateFlow()

    private val gEnvelope = GEnvelope()
    private val _gEnvelope = MutableStateFlow<List<Double>>(emptyList())
    /** Highest G reached per direction since connecting or starting a recording; see [GEnvelope.snapshot]. */
    val gMeterEnvelope: StateFlow<List<Double>> = _gEnvelope.asStateFlow()

    private fun clearGMeter() {
        synchronized(gEnvelope) {
            gEnvelope.reset()
            _gEnvelope.value = emptyList()
        }
    }

    /** Gauge label, with the detected MT/AT tag on the gear gauge. */
    fun gaugeLabel(field: com.suzukiscope.core.field.FieldDefinition, heldAgeSeconds: Long? = _powerReductionHeldAge.value, compact: Boolean = false): String =
        when {
            // Boost gauge keeps its title in vacuum; the dial itself shows vacuum (blue, left of the 0 mark).
            field.id == "engine.power_reduction" && heldAgeSeconds != null -> if (compact) "Held ${heldAgeSeconds}s" else "${field.label} (held ${heldAgeSeconds}s)"
            field.decode.gearRatios != null -> {
                val name = compactLabel(field)
                _transmission.value?.let { "$name ${it.tag}" } ?: name
            }
            // The user's short name replaces the full label everywhere it's set; otherwise the default short name.
            else -> compactLabel(field)
        }
    // Without a VIN nothing is learned or compared, so another car's reference is never applied.
    private val unidentifiedDetector = com.suzukiscope.core.session.PowerLimitDetector()
    private var powerPersistJob: Job? = null

    fun loadPowerReferences(text: String) {
        runCatching { powerReferences.loadJson(text) }
        updatePowerReferenceStatus()
    }

    /** Clears the connected vehicle's reference, e.g. after a tune or hardware change. */
    fun resetPowerReference() {
        val vin = currentVin ?: run { _fieldProbeStatus.value = "Connect to the car first: its VIN selects the reference"; return }
        powerReferences.reset(vin)
        powerReferenceSink?.invoke(powerReferences.toJson())
        updatePowerReferenceStatus()
        _fieldProbeStatus.value = "Learned reference cleared for ${vin.take(11)}…; the fixed historical reference, if present, is unchanged"
    }

    fun setBoosterReference(enabled: Boolean) {
        val vin = currentVin ?: return
        if (!powerReferences.hasBoosterReference(vin)) return
        powerReferences.setBoosterReference(vin, enabled)
        val derivedIds = fields.value.filter { it.derivedMetric != null }.map { it.id }.toSet()
        _values.value = _values.value - derivedIds
        _powerReductionHeldAge.value = null
        powerReferenceSink?.invoke(powerReferences.toJson())
        updatePowerReferenceStatus()
    }

    fun exportPowerReferences() {
        if (powerReferences.vehicleCount() == 0) {
            _fieldProbeStatus.value = "No power reference learned yet"
            return
        }
        val id = newSessionId()
        val files = powerReferences.exportJsonByVin(currentTimeMillis()).map { (vin, contents) ->
            ExportFile(carFileName("suzukiscope-power-reference", vin, id, ".json"), contents)
        }
        exportSink(files)
        _fieldProbeStatus.value = "Saved ${files.joinToString { it.name }} in Documents/SuzukiScope"
    }

    private fun updatePowerReferenceStatus() {
        val vin = currentVin
        _usingBoosterReference.value = vin?.takeIf { isUsingHardwareSource() && powerReferences.hasBoosterReference(it) }
            ?.let { powerReferences.detectorFor(it).referenceName != null }
        _powerReferenceStatus.value = when {
            !isUsingHardwareSource() -> "Power reference: not connected (${powerReferences.vehicleCount()} vehicle(s) stored)"
            vin == null -> "Power reference: VIN not read, so nothing is learned or compared"
            else -> powerReferences.detectorFor(vin).let { detector ->
                val coverage = detector.coverage()
                val name = detector.referenceName ?: "learned"
                "Power reference ${vin.take(11)}…: $name; ${coverage.airflowCells} airflow and ${coverage.timingCells} timing cells ready"
            }
        }
    }

    private val powerEstimate = com.suzukiscope.core.session.PowerEstimate()
    private var knockEvents = 0
    private var knockVin: String? = null
    private var knockLastReplyMs = 0L

    private val driveTracker get() = driveTrackerState
    private var driveTrackerState = com.suzukiscope.core.drive.DriveTracker()
    private val drivePower = com.suzukiscope.core.session.PowerEstimate()
    private var driveSavedAtMs = 0L
    private val _driveLog = MutableStateFlow(com.suzukiscope.core.drive.DriveLog())
    /** Past drives and each car's last-read values. */
    val driveLog: StateFlow<com.suzukiscope.core.drive.DriveLog> = _driveLog.asStateFlow()
    var driveLogSink: ((String) -> Unit)? = null
    var driveFinishedSink: ((com.suzukiscope.core.drive.Drive) -> Unit)? = null

    @kotlin.jvm.Synchronized
    fun loadDriveLog(text: String) {
        runCatching { com.suzukiscope.core.drive.DriveLog.fromJson(text) }.onSuccess {
            driveTrackerState = com.suzukiscope.core.drive.DriveTracker(it)
            _driveLog.value = it
        }
    }

    /** Called now and then, so a drive also ends when the adapter has gone silent. */
    @kotlin.jvm.Synchronized
    fun finishIdleDrive() {
        val hadDrive = driveTracker.log.current != null
        val finished = driveTracker.finishIfIdle(currentTimeMillis())
        if (hadDrive && driveTracker.log.current == null) publishDrives(finished, save = true)
    }

    private var pullTracker = com.suzukiscope.core.drive.PullTracker()
    private val _pullLog = MutableStateFlow(com.suzukiscope.core.drive.PullLog())
    /** Each car's recent and best full-pedal pulls, with 0-100 and 80-120 km/h times. */
    val pullLog: StateFlow<com.suzukiscope.core.drive.PullLog> = _pullLog.asStateFlow()
    var pullLogSink: ((String) -> Unit)? = null

    fun loadPullLog(text: String) {
        runCatching { com.suzukiscope.core.drive.PullLog.fromJson(text) }.onSuccess {
            pullTracker = com.suzukiscope.core.drive.PullTracker(it)
            _pullLog.value = it
        }
    }

    /** Forgets this car's pulls and best times. */
    @kotlin.jvm.Synchronized
    /** Forgets one car's runs (by VIN or tag). */
    fun resetPulls(vin: String) {
        pullTracker = com.suzukiscope.core.drive.PullTracker(pullTracker.log.reset(vin))
        _pullLog.value = pullTracker.log
        pullLogSink?.invoke(pullTracker.log.toJson())
    }

    /** A run as a shareable file: (file name, contents). The full VIN is left out. */
    fun pullFile(pull: com.suzukiscope.core.drive.Pull): Pair<String, String> {
        val export = com.suzukiscope.core.drive.PullExport.of(
            pull, vehicleFriendlyName.value.takeIf { pull.vin == currentVin }, _transmission.value?.name,
        )
        return carFileName("suzukiscope-pull", pull.vin, newSessionId(), ".json") to export.toJson()
    }

    /**
     * Imports shared run files (the JSON a phone's Share saves), as (name, text). Each run goes under the car its file
     * names by tag, alongside that car's own runs; the same run imported twice is kept once. Returns what to tell the user.
     */
    @kotlin.jvm.Synchronized
    fun importRunFiles(files: List<Pair<String, String>>): String {
        var log = pullTracker.log
        var added = 0
        var already = 0
        val cars = LinkedHashSet<String>()
        var notRuns = 0
        for ((_, text) in files) {
            val export = com.suzukiscope.core.drive.PullExport.fromJson(text) ?: run { notRuns++; null } ?: continue
            val tag = com.suzukiscope.core.session.carTag(export.car)
            val next = log.withPull(export.pull.copy(vin = tag, label = null))
            if (next == log) already++ else { added++; cars += friendlyNameForTag(tag) ?: tag }
            log = next
        }
        if (added > 0) {
            pullTracker = com.suzukiscope.core.drive.PullTracker(log)
            _pullLog.value = log
            pullLogSink?.invoke(log.toJson())
        }
        return listOfNotNull(
            "Imported $added run(s) for ${cars.joinToString()}".takeIf { added > 0 },
            "$already were already here".takeIf { already > 0 },
            "$notRuns file(s) weren't SuzukiScope runs".takeIf { notRuns > 0 },
        ).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Nothing to import" }
    }

    @kotlin.jvm.Synchronized
    fun removeImportedPull(pull: com.suzukiscope.core.drive.Pull) {
        pullTracker = com.suzukiscope.core.drive.PullTracker(pullTracker.log.withoutImported(pull))
        _pullLog.value = pullTracker.log
        pullLogSink?.invoke(pullTracker.log.toJson())
    }

    private fun gearRatios(transmission: com.suzukiscope.core.field.Transmission?) = registry.get("engine.gear")?.decode?.let {
        com.suzukiscope.core.field.FieldCodec.gearRatios(it, transmission ?: com.suzukiscope.core.field.Transmission.MANUAL)
    }.orEmpty()

    private fun trackPull(vin: String, timeMs: Long, reply: ByteArray, powerKw: Double?) {
        val sample = com.suzukiscope.core.drive.pullSampleFromEngineReply(timeMs, reply, powerKw, gearRatios(_transmission.value))
        if (pullTracker.observe(vin, sample) != null) {
            _pullLog.value = pullTracker.log
            pullLogSink?.invoke(pullTracker.log.toJson())
        }
    }

    /**
     * The car this phone is mostly used with: the most drives, else the most recently seen. Older files without a car
     * tag are taken to be from it (raw logs only ever come from a real car).
     */
    fun mainVehicleVin(): String? {
        val log = driveTracker.log
        return log.drives.groupingBy { it.vin }.eachCount().maxByOrNull { it.value }?.key
            ?: log.lastSeen.maxByOrNull { it.timeMs }?.vin
            ?: currentVin
            ?: vehicleProfiles.activeVin
    }

    /** Every car with runs or drives here, by tag, the given car first. */
    fun carTagsWithHistory(first: String?): List<String> =
        (listOfNotNull(first?.let { com.suzukiscope.core.session.carTag(it) }) + driveTracker.log.carTags + pullTracker.log.carTags).distinct()

    /** A car's friendly name, by tag, when this phone has one. */
    fun friendlyNameForTag(tag: String): String? =
        vehicleProfiles.knownVins.firstOrNull { com.suzukiscope.core.session.carTag(it) == tag }?.let { vehicleProfiles.profileFor(it)?.friendlyName }

    private fun publishDrives(finished: com.suzukiscope.core.drive.Drive?, save: Boolean) {
        _driveLog.value = driveTracker.log
        if (save) driveLogSink?.invoke(driveTracker.log.toJson())
        finished?.let { driveFinishedSink?.invoke(it) }
    }

    @kotlin.jvm.Synchronized
    private fun trackDrive(timeMs: Long, reply: ByteArray, fuelLitres: Double?) {
        val vin = currentVin ?: return
        fun u(at: Int) = reply[at].toInt() and 0xFF
        val powerKw = drivePower.observe(timeMs, ((u(40) shl 8) or u(41)) * 0.01, u(138) and 1 == 1)
        val sample = com.suzukiscope.core.drive.DriveSample(
            timeMs = timeMs,
            rpm = ((u(37) shl 8) or u(38)) * 0.25,
            speedKmh = u(42).toDouble(),
            boostBar = (u(43) - u(46)) * 0.01,
            powerKw = powerKw,
            waterC = u(44) - 40.0,
            oilC = u(10) - 40.0,
            batteryVolts = ((u(99) shl 8) or u(100)) * 0.001,
            longTrimPercent = u(20) * 0.78125 - 100,
            fuelLitres = fuelLitres,
            airFlowGs = ((u(40) shl 8) or u(41)) * 0.01,
            fuelCut = u(138) and 1 == 1,
            odometerKm = currentOdometerKm(),
        )
        trackPull(vin, timeMs, reply, powerKw)
        val finished = driveTracker.observe(vin, sample)
        // Saving rewrites the whole file, so a drive in progress is only saved now and then.
        val save = finished != null || timeMs - driveSavedAtMs >= DRIVE_SAVE_EVERY_MS
        if (save) driveSavedAtMs = timeMs
        publishDrives(finished, save)
    }

    private fun processEngineReply(timeMs: Long, reply: ByteArray) {
        if (reply.size < 152 || reply[0] != 0x61.toByte() || reply[1] != 0.toByte()) return
        val fuelLitres = trackFuel(timeMs, reply[101].toInt() and 0xFF, reply[42].toInt() and 0xFF)
        checkColdEngine(timeMs, reply)
        trackDrive(timeMs, reply, fuelLitres)
        val polled = polledFields()
        val derived = polled.filter { it.derivedMetric != null }
        if (derived.isEmpty()) return
        fun u(at: Int) = reply[at].toInt() and 0xFF
        val rpm = ((u(37) shl 8) or u(38)) * 0.25
        val kmh = u(42).toDouble()
        val ratios = registry.get("engine.gear")?.decode?.let {
            com.suzukiscope.core.field.FieldCodec.gearRatios(it, _transmission.value ?: com.suzukiscope.core.field.Transmission.MANUAL)
        }.orEmpty()
        val sample = com.suzukiscope.core.session.PowerLimitSample(
            timestampMs = timeMs,
            rpm = rpm,
            speedKmh = kmh,
            // An automatic's own gear (byte 108) when it reports one; otherwise estimated from RPM/speed.
            gear = u(108).takeIf { it in 1..6 } ?: com.suzukiscope.core.field.FieldCodec.gear(rpm, kmh, ratios),
            pedalPercent = u(65) / 2.55,
            targetThrottlePercent = u(67) / 2.55,
            manifoldKpa = u(43).toDouble(),
            airflowGps = ((u(40) shl 8) or u(41)) * 0.01,
            advanceDegrees = u(29) * 0.5 - 64,
            fuelCut = u(138) and 1 == 1,
            chargeAirTempC = u(147) - 40.0,
            baroKpa = u(46).toDouble(),
            actualThrottlePercent = u(66) / 2.55,
        )
        val powerKw = powerEstimate.observe(timeMs, sample.airflowGps, sample.fuelCut)
        val vin = currentVin
        val detector = vin?.let { powerReferences.detectorFor(it) } ?: unidentifiedDetector
        val result = detector.observe(sample, learn = vin != null)
        // The count is for one drive: it survives a dropped adapter but not a long stop or another car.
        if (vin != knockVin || timeMs - knockLastReplyMs > KNOCK_NEW_DRIVE_MS) knockEvents = 0
        knockVin = vin
        knockLastReplyMs = timeMs
        if (result?.knockEvent == true) {
            knockEvents++
            logConnectionEvent("Knock-like timing pull %d at %.0f rpm, gear %d".format(knockEvents, sample.rpm, sample.gear))
        }
        if (result?.referenceChanged == true) schedulePowerPersist()
        synchronized(this) {
            driveTracker.observeDetector(
                result?.reductionPercent?.takeIf { result.reductionHeldAgeSeconds == null },
                registry.get("engine.power_reduction")?.warningThreshold,
                result?.knockEvent == true,
            )
        }
        _powerReductionHeldAge.value = result?.reductionHeldAgeSeconds
        for (field in derived) {
            val value = when (field.derivedMetric) {
                com.suzukiscope.core.field.DerivedMetric.POWER_REDUCTION -> result?.reductionPercent
                com.suzukiscope.core.field.DerivedMetric.POWER_REDUCTION_LONG -> result?.longTermReductionPercent
                com.suzukiscope.core.field.DerivedMetric.AIRFLOW_AVAILABLE -> result?.airflowAvailablePercent
                com.suzukiscope.core.field.DerivedMetric.THROTTLE_REDUCTION -> result?.throttleReductionPercent
                com.suzukiscope.core.field.DerivedMetric.TIMING_DEFICIT_SHORT -> result?.timingDeficitDegrees
                com.suzukiscope.core.field.DerivedMetric.TIMING_DEFICIT_LONG -> result?.longTermTimingDeficitDegrees
                com.suzukiscope.core.field.DerivedMetric.BOOST_DEFICIT -> result?.boostDeficitKpa
                com.suzukiscope.core.field.DerivedMetric.FUEL_LITRES -> fuelLitres
                com.suzukiscope.core.field.DerivedMetric.KNOCK_EVENTS -> knockEvents.toDouble()
                com.suzukiscope.core.field.DerivedMetric.POWER_ESTIMATE -> powerKw
                com.suzukiscope.core.field.DerivedMetric.TORQUE_ESTIMATE -> com.suzukiscope.core.session.PowerEstimate.torqueNm(powerKw, sample.rpm)
                com.suzukiscope.core.field.DerivedMetric.POWER_AND_TORQUE -> powerKw?.also { kw ->
                    // The torque half, unless the plain torque field is on and already read this reply.
                    if (derived.none { it.derivedMetric == com.suzukiscope.core.field.DerivedMetric.TORQUE_ESTIMATE }) {
                        com.suzukiscope.core.session.PowerEstimate.torqueNm(kw, sample.rpm)?.let {
                            handleReading(Reading(com.suzukiscope.core.session.PowerTorqueGauge.TORQUE_ID, timeMs, it))
                        }
                    }
                }
                com.suzukiscope.core.field.DerivedMetric.LONGITUDINAL_G, null -> null
            }
            if (value == null) {
                if (field.derivedMetric == com.suzukiscope.core.field.DerivedMetric.POWER_REDUCTION) _values.value = _values.value - field.id
                continue
            }
            if (field.derivedMetric == com.suzukiscope.core.field.DerivedMetric.POWER_REDUCTION && result?.reductionHeldAgeSeconds != null) continue
            handleReading(Reading(field.id, timeMs, value))
        }
    }

    // Fuel records follow the connected VIN; without one there is nowhere to keep them.
    private var fuelTracker: com.suzukiscope.core.fuel.FuelTracker? = null
    // Smooths the litres gauge, which works whether or not refills are being tracked.
    private val fuelGauge = com.suzukiscope.core.fuel.FuelTracker()
    private val _fuelTrackingEnabled = MutableStateFlow(false)
    val fuelTrackingEnabled: StateFlow<Boolean> = _fuelTrackingEnabled.asStateFlow()
    private val _fuelRefills = MutableStateFlow<List<com.suzukiscope.core.fuel.FuelRefill>>(emptyList())
    /** The shown vehicle's refills, oldest first. */
    val fuelRefills: StateFlow<List<com.suzukiscope.core.fuel.FuelRefill>> = _fuelRefills.asStateFlow()
    private var fuelTrackerVin: String? = null
    private var fuelSavedAtMs = 0L
    private val _refillNotice = MutableStateFlow<com.suzukiscope.core.fuel.FuelRefill?>(null)
    /** A refill just detected, until the driver dismisses it. */
    val refillNotice: StateFlow<com.suzukiscope.core.fuel.FuelRefill?> = _refillNotice.asStateFlow()

    fun dismissRefillNotice() { _refillNotice.value = null }

    @kotlin.jvm.Synchronized
    fun setFuelTrackingEnabled(enabled: Boolean) {
        vehicleProfiles.setFuelTracking(enabled)
        // Rebuilt from the profile on the next reading, with whatever level it now holds.
        fuelTracker = null
        if (!enabled) _refillNotice.value = null
        _fuelTrackingEnabled.value = enabled
        vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
    }

    /** Sets, or with null clears, the pump litres of one of the shown vehicle's refills. */
    fun setRefillPumpLitres(timeMs: Long, litres: Double?) {
        val vin = vehicleProfiles.activeVin ?: return
        val live = fuelTracker?.takeIf { fuelTrackerVin == vin }
        val tracker = live
            ?: com.suzukiscope.core.fuel.FuelTracker(vehicleProfiles.profileFor(vin)?.fuel ?: return)
        tracker.setPumpLitres(timeMs, litres)
        vehicleProfiles.setFuel(vin, tracker.state)
        vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
        _fuelRefills.value = tracker.state.refills
        if (_refillNotice.value?.timeMs == timeMs) {
            _refillNotice.value = tracker.state.refills.firstOrNull { it.timeMs == timeMs }
        }
    }

    /** The odometer now: the ECU's figure plus the distance driven since (see [com.suzukiscope.core.session.OdometerEstimate]). */
    private val odometer = com.suzukiscope.core.session.OdometerEstimate()
    private val _odometerKm = MutableStateFlow<Int?>(null)
    /** The live odometer while connected; null until read, and the saved table's figure is shown instead. */
    val odometerKm: StateFlow<Int?> = _odometerKm.asStateFlow()

    // If the connect-time read failed, the saved figure is better than none for refills (if out of date).
    private fun currentOdometerKm(): Int? = odometer.km ?: com.suzukiscope.core.ecu.EcuTables.summarise(_ecuTables.value).odometerKm

    private fun publishOdometer() {
        val km = odometer.km
        if (km != _odometerKm.value) _odometerKm.value = km
    }

    private fun trackFuel(timeMs: Long, rawLevel: Int, speedKmh: Int): Double? {
        // 0xFF is "no value" rather than a full tank.
        if (rawLevel == 0xFF) return null
        val shown = fuelGauge.observe(timeMs, rawLevel, speedKmh, null).litres
        val vin = currentVin
        if (vin == null || !_fuelTrackingEnabled.value) return shown
        val tracker = fuelTracker?.takeIf { fuelTrackerVin == vin }
            ?: com.suzukiscope.core.fuel.FuelTracker(vehicleProfiles.profileFor(vin)?.fuel ?: com.suzukiscope.core.fuel.FuelState())
                .also { fuelTracker = it; fuelTrackerVin = vin }
        val odometer = currentOdometerKm()
        val before = tracker.state
        val seen = tracker.observe(timeMs, rawLevel, speedKmh, odometer)
        val refill = seen.refill
        // Saving rewrites the whole profile file, so the slowly changing level is only saved now and then.
        if (refill != null || (tracker.state != before && timeMs - fuelSavedAtMs >= FUEL_SAVE_EVERY_MS)) {
            fuelSavedAtMs = timeMs
            vehicleProfiles.setFuel(vin, tracker.state)
            vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
        }
        if (refill != null) {
            _fuelRefills.value = tracker.state.refills
            exportFuelList(vin, tracker.state.refills)
            _refillNotice.value = refill
            logConnectionEvent("Refill detected: about %.0f L".format(refill.litresAdded))
        }
        return shown
    }

    // A new file each time, holding the whole history, so a copy corrected on a PC is never overwritten.
    // It lands with the other recordings, so the existing share button picks it up.
    private fun exportFuelList(vin: String, refills: List<com.suzukiscope.core.fuel.FuelRefill>) {
        val name = carFileName("suzukiscope-fuel", vin, newSessionId(), ".csv")
        runCatching {
            exportSink(listOf(ExportFile(name, refills.toCsv { com.suzukiscope.core.session.formatDateTime(it) })))
        }.onFailure { logConnectionEvent("Fuel list export failed: ${it.message}") }
    }

    private fun schedulePowerPersist() {
        if (powerPersistJob?.isActive == true) return
        powerPersistJob = scope.launch {
            kotlinx.coroutines.delay(10_000)
            powerReferenceSink?.invoke(powerReferences.toJson())
            updatePowerReferenceStatus()
        }
    }

    // Read straight from the engine reply, so it works whichever of these gauges are on the dashboard.
    private fun checkColdEngine(timeMs: Long, reply: ByteArray) {
        val oil = registry.get("engine.oil_temp") ?: return
        val coldBelow = oil.coldThreshold ?: return
        fun read(field: com.suzukiscope.core.field.FieldDefinition) =
            runCatching { com.suzukiscope.core.field.FieldCodec.decode(field.decode, reply) }.getOrNull()
        val cold = read(oil)?.let { it < coldBelow } == true
        val pushing = cold && registry.fields.any { field ->
            val limit = field.coldEngineLimit
            limit != null && field.request == oil.request && read(field)?.let { it >= limit } == true
        }
        if (coldPushWarning.observe(timeMs, pushing)) {
            alertSink?.alert(chime = false, speech = "Engine cold")
            _coldEngineWarnings.tryEmit(Unit)
        }
    }

    private fun checkCritical(id: String, value: Double) {
        val field = registry.get(id) ?: return
        if (field.criticalThreshold == null) return
        val inCritical = field.isCritical(value, wasCritical = id in fieldsInCritical)
        if (inCritical) {
            if (fieldsInCritical.add(id)) {
                // Test data still flashes the screen but stays silent.
                if (isUsingHardwareSource()) alertSink?.alert(
                    field.chimeOnCritical,
                    "${field.label.substringBefore(" (")} critical".takeIf { field.speakOnCritical },
                )
                _criticalEvents.tryEmit(chipText(field, value, available = true))
                if (field.flashMiOnCritical && canUseMiLamp()) holdMiLampFor(id)
            }
        } else {
            if (fieldsInCritical.remove(id) && field.flashMiOnCritical && id in miLampHolders) releaseMiLampFor(id)
        }
    }

    // Fields currently holding the MI lamp on; the lamp is physically asserted while this is non-empty
    // and released once the last holder clears, so two fields hitting critical at once don't fight over it.
    private val miLampHolders = HashSet<String>()
    private var miLampJob: Job? = null

    /** Starts the flash-then-hold sequence for [id]'s critical alert, unless the lamp is already held. */
    private fun holdMiLampFor(id: String) {
        val wasEmpty = miLampHolders.isEmpty()
        miLampHolders.add(id)
        if (!wasEmpty) return
        miLampJob?.cancel()
        miLampJob = scope.launch {
            try {
                withBusPaused { heartbeat ->
                    val client = (source as? Elm327LiveDataSource)?.client ?: return@withBusPaused
                    client.configureCan(com.suzukiscope.core.dtc.DtcSession.ENGINE_ECU)
                    repeat(MI_LAMP_FLASH_COUNT) {
                        client.sendCommand(hex(MiLampCommands.ON)); heartbeat()
                        delay(MI_LAMP_FLASH_ON_MS)
                        client.sendCommand(hex(MiLampCommands.OFF)); heartbeat()
                        delay(MI_LAMP_FLASH_OFF_MS)
                    }
                    client.sendCommand(hex(MiLampCommands.ON))
                    heartbeat()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logConnectionEvent("MI lamp flash failed: ${e.message}")
            }
        }
    }

    /** Releases the MI lamp override once no field is still critical. */
    private fun releaseMiLampFor(id: String) {
        miLampHolders.remove(id)
        if (miLampHolders.isNotEmpty()) return
        miLampJob?.cancel()
        miLampJob = scope.launch {
            try {
                withBusPaused { heartbeat ->
                    val client = (source as? Elm327LiveDataSource)?.client ?: return@withBusPaused
                    client.configureCan(com.suzukiscope.core.dtc.DtcSession.ENGINE_ECU)
                    client.sendCommand(hex(MiLampCommands.OFF)); heartbeat()
                    client.sendCommand(hex(MiLampCommands.RELEASE)); heartbeat()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logConnectionEvent("MI lamp release failed: ${e.message}")
            }
        }
    }

    // Space-free hex, matching the format proven with the laptop probe (some clone adapters are fussy).
    private fun hex(s: String) = s.replace(" ", "")

    // The MI lamp output control is only proven on the CAN engine ECU (see OutputControlsScreen).
    private fun canUseMiLamp(): Boolean =
        isUsingHardwareSource() && (source as? Elm327LiveDataSource)?.protocol == Elm327Protocol.CAN_11BIT_500K

    /** True while backed by real hardware (vs. simulated) — used by the auto-reconnect watchdog. */
    fun isUsingHardwareSource(): Boolean = source is Elm327LiveDataSource

    fun isTestDataActive(): Boolean = source is SimulatedLiveDataSource && pollJob != null
    fun currentTransportName(): String = source.let { (it as? Elm327LiveDataSource)?.transportName.orEmpty() }

    /** Milliseconds since the last successful reading — a long gap while on hardware means the
     * connection has likely dropped even though no exception ever reached this layer. */
    fun millisSinceLastReading(): Long = currentTimeMillis() - lastReadingAtMs

    fun lastHardwareReadingTimeMs(): Long = lastHardwareReadingAtMs
    fun isDiagnosticsInProgress(): Boolean = diagnosticsInProgress
    fun hasPollableFields(): Boolean {
        val shownIds = dashboardFields().mapTo(HashSet()) { it.id }
        return fields.value.any { !it.isAppItem && (it.id in shownIds || (_isLogging.value && it.recordEnabled)) && source.canPoll(it) }
    }

    /** True once the adapter link itself has failed, so reconnecting needn't wait for the stall timeout. */
    fun isTransportBroken(): Boolean = (source as? Elm327LiveDataSource)?.transportBroken == true

    /** Notes a phone-side event (e.g. Wi-Fi change) in the adapter log so it lines up with the traffic. */
    fun logConnectionEvent(message: String) {
        (source as? Elm327LiveDataSource)?.ioLog?.append(com.suzukiscope.core.log.IoDirection.RECEIVED, message)
    }

    /**
     * Learns each field's real operating range from the vehicle across drives (persisted), and
     * scales its gauge to that range. The first drives are jumpy; it settles as extremes are seen.
     */
    private fun learnRange(id: String, value: Double) {
        val field = registry.get(id) ?: return
        // Reverse, Park and Neutral are coded below zero; they aren't part of the gear gauge's range.
        if (field.decode.automaticGearSkipBytes != null && value < 0) return
        // Coded values (lever position) have a fixed scale.
        if (field.decode.valueLabels != null) return
        val lo = field.learnedMin
        val hi = field.learnedMax
        val newLow = sustainedOutOfRange("$id:min", lo == null || value < lo)
        val newHigh = sustainedOutOfRange("$id:max", hi == null || value > hi)
        if (!newLow && !newHigh) return
        val learnedMin = if (newLow || lo == null) value else lo
        val learnedMax = if (newHigh || hi == null) value else hi
        registry.setLearnedRange(id, learnedMin, learnedMax)
        val (gaugeMin, gaugeMax) = learnedScale(field, learnedMin, learnedMax)
        // Only republish fields when the rounded scale actually changes; this runs inside the polling loop.
        if (gaugeMin != field.gaugeMin || gaugeMax != field.gaugeMax) {
            registry.setGaugeMin(id, gaugeMin)
            registry.setGaugeMax(id, gaugeMax)
            _fields.value = registry.fields
        }
        schedulePersist()
    }

    private var persistJob: Job? = null

    // Saving the whole field config is slow; batch learned-range saves instead of writing per reading.
    private fun schedulePersist() {
        if (persistJob?.isActive == true) return
        persistJob = scope.launch {
            kotlinx.coroutines.delay(10_000)
            persist()
        }
    }

    // A field that was marked "no data" by an earlier test (e.g. one run on the wrong protocol)
    // but now returns real readings is clearly fine; unmark it so it isn't hidden in Config.
    private fun clearNoDataMark(id: String) {
        if (registry.get(id)?.verifiedNoData != true) return
        registry.setVerifiedNoData(id, false)
        _fields.value = registry.fields
        schedulePersist()
    }

    /**
     * Scale for a learned range: it only ever widens the field's built-in scale, and spans at least
     * [MIN_SPAN_FRACTION] of its magnitude, so readings taken while parked can't shrink it to a sliver.
     */
    private fun learnedScale(field: FieldDefinition, learnedMin: Double, learnedMax: Double): Pair<Double, Double> {
        var lo = learnedMin
        var hi = learnedMax
        registry.defaultRange(field.id)?.let { (defaultMin, defaultMax) ->
            lo = minOf(lo, defaultMin)
            hi = maxOf(hi, defaultMax)
        }
        val minSpan = maxOf(kotlin.math.abs(lo), kotlin.math.abs(hi)) * MIN_SPAN_FRACTION
        if (hi - lo < minSpan) {
            val mid = (lo + hi) / 2
            lo = mid - minSpan / 2
            hi = mid + minSpan / 2
        }
        return learnedGaugeRange(
            lo,
            hi,
            listOfNotNull(field.warningThreshold, field.criticalThreshold),
            stepSize = if (field.id == "engine.boost_relative") 0.1 else null,
        )
    }

    /** Widens any gauge whose saved scale is narrower than [learnedScale] allows (fixes scales learned before that rule). */
    fun widenLearnedScales() {
        var changed = false
        for (field in registry.fields) {
            val lo = field.learnedMin ?: continue
            val hi = field.learnedMax ?: continue
            val (scaleMin, scaleMax) = learnedScale(field, lo, hi)
            val newMin = minOf(field.gaugeMin, scaleMin)
            val newMax = maxOf(field.gaugeMax, scaleMax)
            if (newMin != field.gaugeMin || newMax != field.gaugeMax) {
                registry.setGaugeMin(field.id, newMin)
                registry.setGaugeMax(field.id, newMax)
                changed = true
            }
        }
        if (changed) {
            _fields.value = registry.fields
            persist()
        }
    }

    /** Forgets a field's learned range so it is re-learned from the next drive. */
    fun resetLearnedRange(id: String) {
        registry.setLearnedRange(id, null, null)
        outOfRangeStreak.remove("$id:min")
        outOfRangeStreak.remove("$id:max")
        _fields.value = registry.fields
        persist()
    }

    // A single garbled frame (e.g. 0xFF decoding to 215 °C) must not become a learned extreme,
    // so a new min/max only counts once several readings in a row agree.
    private val outOfRangeStreak = HashMap<String, Int>()
    private fun sustainedOutOfRange(key: String, outOfRange: Boolean): Boolean {
        if (!outOfRange) {
            outOfRangeStreak.remove(key)
            return false
        }
        val streak = (outOfRangeStreak[key] ?: 0) + 1
        outOfRangeStreak[key] = streak
        return streak >= WIDEN_AFTER_READINGS
    }

    private companion object {
        const val WIDEN_AFTER_READINGS = 3
        const val MIN_SPAN_FRACTION = 0.2
        const val STALE_MS = 2000L
        val OUTPUT_TEST_FIELDS = setOf("engine.rpm", "engine.water_temp")
        const val VIN_RETRY_MS = 30_000L
        const val VIN_KEEP_MS = 5 * 60_000L
        const val VIN_QUICK_RETRIES = 10
        const val VIN_SLOW_RETRY_MS = 120_000L
        const val VIN_BUSY_WAIT_MS = 2000L
        const val MI_LAMP_FLASH_COUNT = 3
        const val MI_LAMP_FLASH_ON_MS = 400L
        const val MI_LAMP_FLASH_OFF_MS = 400L
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        _staleFields.value = emptySet()
    }

    suspend fun disconnectHardware() {
        if (_isLogging.value) stopLogging()
        persistCurrentConnectionLog()
        powerReferenceSink?.invoke(powerReferences.toJson())
        (source as? Elm327LiveDataSource)?.disconnect()
        // Idle until the user connects again or picks Test Data; test data never starts by itself.
        useSource(SimulatedLiveDataSource(), startPolling = false)
    }

    /** Closes the current adapter socket without switching to simulated data (used before reconnecting). */
    suspend fun closeHardwareTransport() {
        (source as? Elm327LiveDataSource)?.let { runCatching { it.disconnect() } }
    }

    fun stopTestData() {
        if (!isUsingHardwareSource()) {
            finishCurrentRun()
            stop()
            recorder.clear()
            _completedRuns.value = emptyList()
            _sessionId.value = null
            _values.value = emptyMap()
            _history.value = emptyMap()
            _peaks.value = emptyMap()
            clearGMeter()
            markers.clear()
            _isLogging.value = false
        }
    }

    /** Swaps the live-data backend (e.g. simulated -> real ELM327 hardware); [startPolling] null = keep polling if it was. */
    fun useSource(newSource: LiveDataSource, startPolling: Boolean? = null) {
        // Remembered so a quick reconnect to the same adapter keeps the car even if its VIN read gets no answer.
        (source as? Elm327LiveDataSource)?.let { old ->
            currentVin?.let { lastConnectionVin = Triple(it, old.transportName, lastHardwareReadingAtMs) }
        }
        val wasRunning = pollJob != null
        stop()
        (source as? Elm327LiveDataSource)?.stopKeepAlive()
        (source as? Elm327LiveDataSource)?.onRawReply = null
        source = newSource
        _hardwareConnected.value = newSource is Elm327LiveDataSource
        (newSource as? Elm327LiveDataSource)?.startKeepAlive(scope)
        (newSource as? Elm327LiveDataSource)?.onRawReply = ::recordRawReply
        session = newSession()
        (newSource as? Elm327LiveDataSource)?.ioLog?.let { currentIoLog = it }
        currentVin = (newSource as? Elm327LiveDataSource)?.let { it.vin ?: vinFromRecentConnection(it) }
        engineHeard.value = false
        anyModuleHeard = false
        odometer.reset()
        publishOdometer()
        if (newSource is Elm327LiveDataSource) {
            ioLogVin = currentVin
            if (_isLogging.value) runVin = runVin ?: currentVin
            currentVin?.let(::selectVehicleProfile) ?: showLastVehicleUnconfirmed(newSource)
        } else {
            _vehicleUnconfirmed.value = false
            showVehicleProfile(vehicleProfiles.activeVin)
        }
        _transmission.value = (newSource as? Elm327LiveDataSource)?.transmission
        _powerReductionHeldAge.value = null
        updatePowerReferenceStatus()
        _values.value = emptyMap()
        _peaks.value = emptyMap()
        _timestampedHistory.value = emptyMap()
        clearGMeter()
        markers.clear()
        fieldsInCritical.clear()
        miLampJob?.cancel()
        miLampHolders.clear()
        fieldReadingAtMs.clear()
        parkNeutralGear.reset()
        fuelTracker?.newSession()
        fuelGauge.newSession()
        lastReadingAtMs = currentTimeMillis()
        if (startPolling ?: (wasRunning || newSource is Elm327LiveDataSource)) start()
    }

    /** Buffers failed attempts for the next combined connection-log export. */
    fun attachIoLog(ioLog: com.suzukiscope.core.log.Elm327IoLog?) {
        currentIoLog?.let { log ->
            val contents = log.toText()
            if (contents != "No adapter traffic logged yet.") {
                if (currentConnectionEstablished) {
                    persistCurrentConnectionLog()
                } else {
                    failedConnectionLogs += ConnectionLog(currentIoLogId ?: newSessionId(), contents)
                    currentIoLog = null
                    currentIoLogId = null
                }
            }
        }
        currentIoLog = ioLog
        currentIoLogId = if (ioLog != null) newSessionId() else null
        ioLogVin = null
        currentConnectionEstablished = false
    }

    fun markConnectionEstablished() { currentConnectionEstablished = true }

    fun setExportSink(sink: (List<ExportFile>) -> Unit) { exportSink = sink }

    fun persistCurrentConnectionLog() {
        if (!_debugLogsEnabled.value) return
        val combined = combinedCurrentConnectionLog() ?: return
        connectionLogs += combined
        exportSink(listOf(ExportFile(carFileName("suzukiscope-connection-log", combined.vin, combined.id, ".txt"), combined.contents)))
        failedConnectionLogs.clear()
        currentIoLog = null
        currentIoLogId = null
        currentConnectionEstablished = false
    }

    private fun combinedCurrentConnectionLog(): ConnectionLog? {
        val current = currentIoLog?.toText()?.takeUnless { it == "No adapter traffic logged yet." }
        if (failedConnectionLogs.isEmpty()) return current?.let { ConnectionLog(currentIoLogId ?: newSessionId(), it, ioLogVin) }
        val output = StringBuilder()
        val repeatedErrors = LinkedHashMap<String, Pair<String, Int>>()
        failedConnectionLogs.forEachIndexed { index, failed ->
            output.append("--- failed connection attempt ${index + 1} ---\n")
            failed.contents.lineSequence().forEach { line ->
                if ("[ERR]" in line) {
                    val key = line.substringAfter(' ').trim()
                    val prior = repeatedErrors[key]
                    repeatedErrors[key] = (prior?.first ?: line) to ((prior?.second ?: 0) + 1)
                    if (prior == null) output.appendLine(line)
                } else if (line.isNotEmpty()) {
                    output.appendLine(line)
                }
            }
        }
        if (current != null) output.append("--- active connection ---\n").appendLine(current)
        val repeats = repeatedErrors.values.filter { it.second > 1 }
        if (repeats.isNotEmpty()) {
            output.appendLine("--- repeated errors across failed attempts ---")
            repeats.forEach { (line, count) -> output.appendLine("${count}x ${line.substringAfter(' ').trim()}") }
        }
        val id = failedConnectionLogs.firstOrNull()?.id ?: currentIoLogId ?: newSessionId()
        return ConnectionLog(id, output.toString(), ioLogVin)
    }

    fun setFieldEnabled(id: String, enabled: Boolean) {
        registry.setEnabled(id, enabled)
        // Newly picked fields start parked; fields sent back to All fields lose their row.
        registry.setAutoPlacement(id, null, null)
        _fields.value = registry.fields
        persist()
    }

    /** The Configure-fields "×": a gauge in a row goes to Parked; a parked one goes back to All fields. */
    fun stepFieldOff(id: String) {
        if (dashboardFields().any { it.id == id }) {
            registry.setAutoPlacement(id, null, null)
            _fields.value = registry.fields
            persist()
        } else {
            setFieldEnabled(id, false)
        }
    }

    fun loadSavedLayouts(saved: com.suzukiscope.core.layout.SavedLayouts) { _savedLayouts.value = saved }

    private fun capturedLayouts() = _savedLayouts.value.capture(_autoLayout.value, registry.fields)

    private fun storeLayouts(layouts: com.suzukiscope.core.layout.SavedLayouts) {
        _savedLayouts.value = layouts
        savedLayoutsSink?.invoke(layouts)
    }

    /** Puts [layouts]' active layout on the dashboard (phone and Android Auto). */
    private fun showActiveLayout(layouts: com.suzukiscope.core.layout.SavedLayouts) {
        val layout = layouts.get(layouts.active) ?: return
        storeLayouts(layouts)
        registry.applyLayout(layout.fields)
        setAutoLayout(layout.config)
        _fields.value = registry.fields
        persist()
    }

    /** Switches to the layout called [name], keeping the current one as it stands. */
    fun selectLayout(name: String) {
        if (name == _savedLayouts.value.active || _savedLayouts.value.get(name) == null) return
        showActiveLayout(capturedLayouts().copy(active = name))
    }

    /** Starts a new layout as a copy of the current one; nothing on the dashboard changes yet. */
    fun addLayout(name: String) { capturedLayouts().addCopy(name)?.let(::storeLayouts) }

    fun renameLayout(name: String) { capturedLayouts().renameActive(name)?.let(::storeLayouts) }

    /** Deletes the current layout and shows its neighbour; the last one can't go. */
    fun deleteLayout() { capturedLayouts().deleteActive()?.let(::showActiveLayout) }

    fun setAutoLayout(config: com.suzukiscope.core.layout.AutoLayoutConfig) {
        _autoLayout.value = config
        autoLayoutSink?.invoke(config)
    }

    /**
     * Applies a drag in the dashboard field list: [order] is the enabled fields in their new
     * order, [placements] each one's Android Auto row and slot (null row = remaining rows).
     */
    /** Moves an Android Auto row (with the gauges placed in it) from position [from] to [to]. */
    fun moveAutoRow(from: Int, to: Int) {
        val layout = _autoLayout.value
        if (from !in layout.rows.indices || to !in layout.rows.indices || from == to) return
        val mapping = com.suzukiscope.core.layout.moveRowMapping(layout.rows.size, from, to)
        for (field in registry.fields) {
            val row = field.autoRow ?: continue
            if (row in layout.rows.indices) registry.setAutoPlacement(field.id, mapping[row], field.autoSlot)
        }
        _fields.value = registry.fields
        persist()
        setAutoLayout(layout.copy(rows = layout.rows.toMutableList().apply { add(to, removeAt(from)) }))
    }

    /** Removes the row at [index]; gauges in later rows move up with their row (any left in it are parked). */
    fun removeAutoRow(index: Int) {
        val layout = _autoLayout.value
        if (index !in layout.rows.indices) return
        for (field in registry.fields) {
            val row = field.autoRow ?: continue
            when {
                row == index -> registry.setAutoPlacement(field.id, null, null)
                row > index && row in layout.rows.indices -> registry.setAutoPlacement(field.id, row - 1, field.autoSlot)
            }
        }
        _fields.value = registry.fields
        persist()
        setAutoLayout(layout.copy(rows = layout.rows.filterIndexed { i, _ -> i != index }))
    }

    fun arrangeDashboard(order: List<String>, placements: Map<String, com.suzukiscope.core.layout.Placement>) {
        for (id in order) placements[id]?.let { registry.setAutoPlacement(id, it.row, it.slot) }
        registry.reorder(order)
        _fields.value = registry.fields
        persist()
    }

    fun setDebugLogsEnabled(enabled: Boolean) {
        _debugLogsEnabled.value = enabled
        debugLogsSettingSink?.invoke(enabled)
        if (!enabled) {
            persistCurrentConnectionLog()
            currentIoLog = null
            currentIoLogId = null
            currentConnectionEstablished = false
            failedConnectionLogs.clear()
            connectionLogs.clear()
        }
    }
    fun setTestDataEnabled(enabled: Boolean) {
        _testDataEnabled.value = enabled
        testDataSettingSink?.invoke(enabled)
    }

    fun setRawRepliesEnabled(enabled: Boolean) {
        _rawRepliesEnabled.value = enabled
        rawRepliesSettingSink?.invoke(enabled)
    }

    @kotlin.jvm.Synchronized
    private fun recordRawReply(timeMs: Long, module: String, request: String, reply: ByteArray) {
        anyModuleHeard = true
        if (module == "7E0") engineHeard.value = true
        if (module == "7E0" && request == "2100") processEngineReply(timeMs, reply)
        if (module == "7E0" && request == "2134") saveLiveOdometerTable(reply)
        if (!_isLogging.value || !_rawRepliesEnabled.value) return
        rawReplies += "$timeMs $module $request " + reply.joinToString("") { "%02X".format(it) }
    }

    @kotlin.jvm.Synchronized
    private fun takeRawReplies(): List<String> = rawReplies.toList().also { rawReplies.clear() }

    /** Switches the vehicle bus; each bus remembers which of its fields were enabled. */
    fun setVehicleProtocol(protocol: Elm327Protocol) {
        _vehicleProtocol.value = protocol
        _fields.value = registry.fields
        persist()
    }

    fun setRecordEnabled(id: String, recordEnabled: Boolean) {
        registry.setRecordEnabled(id, recordEnabled)
        _fields.value = registry.fields
        persist()
    }

    fun setPriority(id: String, priority: com.suzukiscope.core.field.PollPriority?) {
        registry.setPriority(id, priority)
        _fields.value = registry.fields
        persist()
    }

    fun setUpdateEveryMs(id: String, updateEveryMs: Long) {
        registry.setUpdateEveryMs(id, updateEveryMs)
        _fields.value = registry.fields
        persist()
    }

    fun setHideTitle(id: String, hideTitle: Boolean) {
        registry.setHideTitle(id, hideTitle)
        _fields.value = registry.fields
        persist()
    }

    fun setShortName(id: String, shortName: String?) {
        registry.setShortName(id, shortName)
        _fields.value = registry.fields
        persist()
    }

    fun setThresholds(id: String, warningThreshold: Double?, criticalThreshold: Double?) {
        registry.setThresholds(id, warningThreshold, criticalThreshold)
        // Setting a warning/critical above the current gauge max would clip the threshold's tick
        // mark off the visible arc, so the max must always cover at least the highest one set.
        listOfNotNull(warningThreshold, criticalThreshold).maxOrNull()?.let { highest ->
            val field = registry.get(id)
            val niceMax = niceScaleMax(highest)
            if (field != null && niceMax > field.gaugeMax) registry.setGaugeMax(id, niceMax)
        }
        _fields.value = registry.fields
        persist()
    }

    fun setClockSpaceBefore(space: Int) {
        registry.setClockSpaceBefore(space)
        _fields.value = registry.fields
        persist()
    }

    fun setColdThreshold(id: String, coldThreshold: Double?) {
        registry.setColdThreshold(id, coldThreshold)
        _fields.value = registry.fields
        persist()
    }

    fun setAlertSounds(id: String, chime: Boolean, speak: Boolean) {
        registry.setAlertSounds(id, chime, speak)
        _fields.value = registry.fields
        persist()
    }

    fun setColdEngineLimit(id: String, limit: Double?) {
        registry.setColdEngineLimit(id, limit)
        _fields.value = registry.fields
        persist()
    }

    /** Lets the user check where alert sounds come out. */
    fun testAlertSound() {
        alertSink?.alert(chime = true, speech = "Test alert")
    }

    fun setFlashMiOnCritical(id: String, flashMiOnCritical: Boolean) {
        registry.setFlashMiOnCritical(id, flashMiOnCritical)
        _fields.value = registry.fields
        persist()
    }

    fun setGaugeMax(id: String, gaugeMax: Double) {
        registry.setGaugeMax(id, gaugeMax)
        _fields.value = registry.fields
        persist()
    }

    fun setGaugeMin(id: String, gaugeMin: Double) {
        registry.setGaugeMin(id, gaugeMin)
        _fields.value = registry.fields
        persist()
    }

    fun addField(field: FieldDefinition) {
        registry.add(field)
        _fields.value = registry.fields
        persist()
    }

    /** Reorders a field earlier/later in the dashboard (delta = -1 up, +1 down). */
    fun moveField(id: String, delta: Int) {
        registry.move(id, delta)
        _fields.value = registry.fields
        persist()
    }

    /** Merges in every field the extraction catalog found (all modules, disabled by default). */
    /** The default dashboard and Parked gauges; [catalog] supplies the gauges that aren't built in. */
    fun resetToDefaultLayout(catalog: List<FieldDefinition>) {
        registry.mergeCatalog(catalog, keep = _savedLayouts.value.fieldIds)
        registry.applyDefaultLayout(_transmission.value == com.suzukiscope.core.field.Transmission.AUTOMATIC)
        setAutoLayout(com.suzukiscope.core.layout.AutoLayoutConfig())
        _fields.value = registry.fields
        persist()
        widenLearnedScales()
    }

    fun usePowerTorqueGauge() {
        registry.usePowerTorqueGauge()
        _fields.value = registry.fields
        persist()
    }

    fun useGearboxGauge() {
        registry.useGearboxGauge()
        _fields.value = registry.fields
        persist()
    }

    fun loadFullCatalog(catalog: List<FieldDefinition>) {
        registry.mergeCatalog(catalog, keep = _savedLayouts.value.fieldIds)
        _fields.value = registry.fields
        persist()
        widenLearnedScales()
    }

    /**
     * One-off diagnostic pass: polls every field in the registry once (not just enabled ones) on
     * this vehicle over the current hardware connection, and records which ones actually
     * returned data vs failed/timed out — see [FieldDefinition.verifiedNoData]. Fields whose
     * request needs the other protocol (CAN vs KWP) than the one currently connected can't be
     * tested right now, so they're left untouched rather than wrongly marked "no data".
     */
    suspend fun probeAllFieldsForData() = withPollingPaused("Field test", requireCan = false) { liveSource, progress ->
        val candidates = registry.fields.filter { !it.isAppItem && (it.request.responsePrefixBytes == 0) == (liveSource.protocol == Elm327Protocol.CAN_11BIT_500K) }
        liveSource.resetBusState()
        liveSource.beginCycle(emptyList())
        var withData = 0
        var noData = 0
        for ((index, field) in candidates.withIndex()) {
            progress("Testing field ${index + 1}/${candidates.size}: ${field.label}")
            val hasData = try {
                liveSource.poll(field)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            registry.setVerifiedNoData(field.id, !hasData)
            if (hasData) withData++ else noData++
        }
        _fields.value = registry.fields
        persist()
        val skipped = registry.fields.size - candidates.size
        "Done: $withData with data, $noData with none" +
            (if (skipped > 0) " ($skipped skipped \u2014 need the other protocol connected)" else "")
    }

    /** Pauses polling, reads every known engine table and saves them to a dated file. */
    suspend fun saveEcuSnapshot() = withPollingPaused("ECU snapshot") { liveSource, progress ->
        val snapshot = liveSource.readEcuSnapshot(progress)
        val file = saveSnapshotFile(snapshot)
        rememberSnapshot(snapshot)
        "ECU snapshot saved as $file in Documents/SuzukiScope"
    }

    /** Pauses polling, tries every gearbox (TCM) table read-only and saves the ones that answer to a dated file. */
    suspend fun saveGearboxSnapshot() = withPollingPaused("Gearbox snapshot") { liveSource, progress ->
        check(liveSource.transmission == com.suzukiscope.core.field.Transmission.AUTOMATIC) { "no automatic gearbox detected" }
        val snapshot = liveSource.readGearboxSnapshot(progress)
        val file = saveSnapshotFile(snapshot, kind = "gearbox")
        "Gearbox snapshot saved as $file in Documents/SuzukiScope (${snapshot.tables.size} tables answered)"
    }

    // Whether the engine ECU, or any module, has answered since the last VIN read (or since connecting).
    private val engineHeard = MutableStateFlow(false)
    @Volatile private var anyModuleHeard = false

    /**
     * When the VIN read at connect got no answer, keeps asking until it does or this connection ends, so a missed
     * reply doesn't leave the whole drive without its car (no drives, fuel, odometer or file tag). Asks as soon as a
     * silent engine ECU answers anything; otherwise every [VIN_RETRY_MS], slowing to [VIN_SLOW_RETRY_MS] after
     * [VIN_QUICK_RETRIES] tries because each one pauses polling for up to 1.5 s.
     */
    fun retryVinWhileMissing() {
        val liveSource = source as? Elm327LiveDataSource ?: return
        // K-Line has no VIN read.
        if (liveSource.vin != null || liveSource.protocol != Elm327Protocol.CAN_11BIT_500K) return
        scope.launch {
            var attempt = 0
            var engineWasSilent = true
            // Also when the VIN was kept from the previous connection: this confirms it.
            while (source === liveSource && liveSource.vin == null) {
                val gapMs = if (attempt < VIN_QUICK_RETRIES) VIN_RETRY_MS else VIN_SLOW_RETRY_MS
                if (engineWasSilent) {
                    kotlinx.coroutines.withTimeoutOrNull(gapMs) { engineHeard.first { it } }
                } else {
                    kotlinx.coroutines.delay(gapMs)
                }
                if (source !== liveSource || liveSource.vin != null) return@launch
                if (diagnosticsInProgress || liveSource.transportBroken) {
                    kotlinx.coroutines.delay(VIN_BUSY_WAIT_MS)
                    continue
                }
                // With nothing at all answering, leave it to the reconnect and five-minute checks: pausing polling resets them.
                if (attempt >= VIN_QUICK_RETRIES && !anyModuleHeard && hasPollableFields()) continue
                attempt++
                engineWasSilent = !engineHeard.value
                engineHeard.value = false
                anyModuleHeard = false
                var vin: String? = null
                runCatching {
                    withBusPaused { heartbeat ->
                        heartbeat()
                        vin = liveSource.retryVin()
                    }
                }
                val found = vin ?: continue
                if (source !== liveSource) return@launch
                logConnectionEvent("VIN read on retry $attempt")
                if (found == currentVin) return@launch
                currentVin = found
                ioLogVin = found
                if (_isLogging.value && runVin == null) runVin = found
                selectVehicleProfile(found)
                updatePowerReferenceStatus()
                refreshVehicleOdometerOnConnect()
            }
        }
    }

    // The last connection's car: (VIN, adapter, when it last gave a reading).
    private var lastConnectionVin: Triple<String, String, Long>? = null

    /** The previous connection's VIN, when [newSource] is the same adapter back within [VIN_KEEP_MS]: the car can't have changed. */
    private fun vinFromRecentConnection(newSource: Elm327LiveDataSource): String? {
        val (vin, adapter, seenAtMs) = lastConnectionVin ?: return null
        if (adapter != newSource.transportName || currentTimeMillis() - seenAtMs > VIN_KEEP_MS) return null
        logConnectionEvent("VIN not read on reconnect; keeping ${vin.take(11)}****** from the connection lost ${(currentTimeMillis() - seenAtMs) / 1000} s ago")
        return vin
    }

    suspend fun refreshVehicleOdometerOnConnect() {
        val liveSource = source as? Elm327LiveDataSource ?: return
        val vin = currentVin ?: return
        withBusPaused { heartbeat ->
            heartbeat()
            val table = try {
                liveSource.readOdometerTable()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                logConnectionEvent("Connect-time odometer read failed: ${error.message}")
                null
            }
            if (source !== liveSource || currentVin != vin) return@withBusPaused
            if (table == null || table.size < 19) {
                logConnectionEvent("Connect-time odometer read unavailable")
                return@withBusPaused
            }
            heartbeat()
            rememberSnapshot(com.suzukiscope.core.session.EcuSnapshot(mapOf(0x34 to table), ""))
            odometer.reset()
            com.suzukiscope.core.ecu.EcuTables.summarise(mapOf(0x34 to table)).odometerKm?.let(odometer::onRead)
            publishOdometer()
            logConnectionEvent("Odometer refreshed on connect for VIN ${vin.take(11)}")
        }
    }

    // Engine ECU tables for the currently displayed VIN-selected vehicle profile.
    private val _ecuTables = MutableStateFlow<Map<Int, ByteArray>>(emptyMap())
    val ecuTables: StateFlow<Map<Int, ByteArray>> = _ecuTables.asStateFlow()

    fun loadVehicleProfiles(text: String) {
        runCatching { vehicleProfiles.loadJson(text) }
        _fuelTrackingEnabled.value = vehicleProfiles.fuelTracking
        showVehicleProfile(vehicleProfiles.activeVin)
    }

    fun setVehicleFriendlyName(name: String) {
        val vin = _vehicleVin.value ?: return
        vehicleProfiles.setFriendlyName(vin, name)
        _vehicleFriendlyName.value = vehicleProfiles.profileFor(vin)?.friendlyName
        vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
    }

    private fun selectVehicleProfile(vin: String) {
        vehicleProfiles.select(vin)
        _vehicleUnconfirmed.value = false
        showVehicleProfile(vehicleProfiles.activeVin)
        vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
    }

    private fun showVehicleProfile(vin: String?) {
        _vehicleVin.value = vin
        val profile = vehicleProfiles.profileFor(vin)
        _vehicleFriendlyName.value = profile?.friendlyName
        _ecuTables.value = com.suzukiscope.core.ecu.EcuTables.fromText(profile?.ecuTables.orEmpty())
        _fuelRefills.value = profile?.fuel?.refills.orEmpty()
    }

    /** Connected without a VIN: the last car stays on screen, marked as not confirmed. K-Line never gives one, so shows none. */
    private fun showLastVehicleUnconfirmed(connected: Elm327LiveDataSource) {
        val last = vehicleProfiles.activeVin.takeIf { connected.protocol == Elm327Protocol.CAN_11BIT_500K }
        showVehicleProfile(last)
        _vehicleUnconfirmed.value = last != null
    }

    private fun saveSnapshotFile(snapshot: com.suzukiscope.core.session.EcuSnapshot, suffix: String = "", kind: String = "ecu"): String {
        val id = newSessionId()
        val name = carFileName("suzukiscope-$kind-snapshot", currentVin, "$id$suffix", ".txt")
        exportSink(listOf(ExportFile(name, "Snapshot $id$suffix\n" + snapshot.text)))
        return name
    }

    /**
     * Reads, saves (with [suffix] in the file name) and remembers an engine snapshot, refreshing the
     * odometer, learned trims and fault history. Call only inside [withBusPaused].
     */
    suspend fun snapshotWhilePaused(suffix: String): String {
        val liveSource = source as? Elm327LiveDataSource ?: error("not connected to the adapter")
        // Another feature may have re-addressed the adapter since polling stopped.
        liveSource.resetBusState()
        val snapshot = liveSource.readEcuSnapshot { lastReadingAtMs = currentTimeMillis() }
        check(snapshot.tables.isNotEmpty()) { "the ECU returned no tables" }
        val file = saveSnapshotFile(snapshot, suffix)
        rememberSnapshot(snapshot)
        logConnectionEvent("ECU snapshot saved as $file")
        return file
    }

    /**
     * The minute-by-minute engine odometer read (21 34) also updates the car's saved record, so the Vehicle row shows
     * the latest mileage after disconnecting instead of the one read at connect. Saved only when the km changed.
     */
    private fun saveLiveOdometerTable(reply: ByteArray) {
        if (currentVin == null || reply.size < 19 || reply[0] != 0x61.toByte() || reply[1] != 0x34.toByte()) return
        // Stored like the connect-time read: the whole reply, 61 34 included.
        val tables = mapOf(0x34 to reply.copyOf())
        val km = com.suzukiscope.core.ecu.EcuTables.summarise(tables).odometerKm ?: return
        if (km <= 0 || km == com.suzukiscope.core.ecu.EcuTables.summarise(_ecuTables.value).odometerKm) return
        rememberSnapshot(com.suzukiscope.core.session.EcuSnapshot(tables, ""))
    }

    private fun rememberSnapshot(snapshot: com.suzukiscope.core.session.EcuSnapshot) {
        // The tables on screen are the last car's, and this may be another one.
        if (_vehicleUnconfirmed.value) return
        // Keep earlier tables that failed this time, so one timeout doesn't blank a value.
        val merged = _ecuTables.value + snapshot.tables
        _ecuTables.value = merged
        val vin = currentVin ?: return
        vehicleProfiles.setEcuTables(vin, com.suzukiscope.core.ecu.EcuTables.toText(merged))
        vehicleProfilesSink?.invoke(vehicleProfiles.toJson())
    }

    /**
     * Runs [block] with live polling stopped, then has polling re-address the ECU before resuming.
     * [block] calls its heartbeat after each request so the reconnect watchdog doesn't see a stall.
     */
    suspend fun withBusPaused(block: suspend (heartbeat: () -> Unit) -> Unit) {
        check(!diagnosticsInProgress) { "Another diagnostic task is already running" }
        val wasRunning = pollJob != null
        val current = source
        diagnosticsInProgress = true
        stop()
        try {
            block { lastReadingAtMs = currentTimeMillis() }
        } finally {
            diagnosticsInProgress = false
            (current as? Elm327LiveDataSource)?.resetBusState()
            lastReadingAtMs = currentTimeMillis()
            if (wasRunning && source === current) start()
        }
    }

    private suspend fun withPollingPaused(
        task: String,
        requireCan: Boolean = true,
        block: suspend (Elm327LiveDataSource, (String) -> Unit) -> String,
    ) {
        if (diagnosticsInProgress) {
            _fieldProbeStatus.value = "Another diagnostic task is already running"
            return
        }
        val liveSource = source as? Elm327LiveDataSource
        if (liveSource == null || (requireCan && liveSource.protocol != Elm327Protocol.CAN_11BIT_500K)) {
            _fieldProbeStatus.value = if (requireCan) "Connect to the real adapter on CAN first" else "Connect to the real adapter first"
            return
        }
        val wasRunning = pollJob != null
        diagnosticsInProgress = true
        stop()
        try {
            _fieldProbeStatus.value = block(liveSource) { message ->
                // Keeps the auto-reconnect watchdog from treating the paused polling as a stall.
                lastReadingAtMs = currentTimeMillis()
                _fieldProbeStatus.value = message
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _fieldProbeStatus.value = "$task failed: ${e.message}"
        } finally {
            diagnosticsInProgress = false
            lastReadingAtMs = currentTimeMillis()
            if (wasRunning && source === liveSource) start()
        }
    }

    /** Runs a diagnostic task in the app-wide scope, so leaving the screen doesn't cancel it mid-command. */
    fun launch(block: suspend DashboardViewModel.() -> Unit) {
        scope.launch { block() }
    }

    /** Re-syncs [fields] after external registry changes (e.g. loading persisted config from disk). */
    fun refreshFields() {
        _fields.value = registry.fields
    }

    fun startLogging() {
        finishCurrentRun()
        recorder.clear()
        takeRawReplies()
        _peaks.value = emptyMap()
        clearGMeter()
        _sessionId.value = newSessionId()
        runVin = currentVin
        _isLogging.value = true
        if (pollJob == null) _recordingNotices.tryEmit("Not connected: recording starts once readings come in")
    }

    private val _recordingNotices = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    /** Short messages about a recording that isn't saving anything, for the phone and the car's screen. */
    val recordingNotices: SharedFlow<String> = _recordingNotices.asSharedFlow()

    fun stopLogging() {
        _isLogging.value = false
        if (recorder.readings().isEmpty()) _recordingNotices.tryEmit("Nothing was recorded")
        finishCurrentRun()
        recorder.clear()
    }

    private fun finishCurrentRun() {
        val readings = recorder.readings()
        val id = _sessionId.value
        val raw = takeRawReplies()
        if (id != null && raw.isNotEmpty()) {
            exportSink(listOf(ExportFile(carFileName("suzukiscope-raw", runVin, id, ".txt"), "# time_ms module request reply\n" + raw.joinToString("\n"))))
        }
        if (id != null && readings.isNotEmpty() && _completedRuns.value.none { it.id == id }) {
            _completedRuns.value = _completedRuns.value + LoggingRun(id, readings, runVin)
            exportSink(listOf(ExportFile(carFileName("suzukiscope-run", runVin, id, ".csv"), recorder.toCsv(
                labelFor = { fieldId -> registry.get(fieldId)?.label ?: fieldId },
                unitFor = { fieldId -> registry.get(fieldId)?.unit?.let(::displayUnit) ?: "" },
                readings = readings,
            ))))
        }
    }

    fun runsForExport(): List<LoggingRun> {
        val current = recorder.readings()
        val id = _sessionId.value
        return if (id != null && current.isNotEmpty() && _completedRuns.value.none { it.id == id }) {
            _completedRuns.value + LoggingRun(id, current, runVin)
        } else {
            _completedRuns.value
        }
    }

    fun exportCsv(): String = recorder.toCsv(
        labelFor = { id -> registry.get(id)?.label ?: id },
        unitFor = { id -> registry.get(id)?.unit?.let(::displayUnit) ?: "" },
    )

    fun exportRunFiles(runIds: Set<String>): List<ExportFile> = runsForExport()
        .filter { it.id in runIds }
        .map { run ->
            ExportFile(
                carFileName("suzukiscope-run", run.vin, run.id, ".csv"),
                recorder.toCsv(
                    labelFor = { id -> registry.get(id)?.label ?: id },
                    unitFor = { id -> registry.get(id)?.unit?.let(::displayUnit) ?: "" },
                    readings = run.readings,
                ),
            )
        }

    fun connectionLogsForExport(): List<ConnectionLog> {
        return connectionLogs + listOfNotNull(combinedCurrentConnectionLog())
    }

    /** Raw ELM327 AT-command/response trace for the active hardware connection (if any) —
     * useful for diagnosing the first few real vehicle connections, safe to ignore otherwise. */
    fun exportIoLog(): String = combinedCurrentConnectionLog()?.contents ?: "No hardware connection active — nothing logged yet."
}

/** Catalogue field whose request is the automatic gearbox's `7E1 21 05` table (selector, solenoids, shaft speeds). */
internal const val GEARBOX_TABLE_FIELD_ID = "at.can.05.input_shaft_p0"
internal const val GEARBOX_TABLE_EVERY_MS = 500L

/**
 * While an automatic is being recorded with raw replies on, also reads the gearbox's `21 05` table at
 * 2 Hz so the raw file holds the whole table for working out its bytes. Read-only; unchanged otherwise.
 */
internal fun withGearboxTable(polled: List<FieldDefinition>, all: List<FieldDefinition>, record: Boolean): List<FieldDefinition> {
    if (!record || polled.any { it.request.isGearboxTable() }) return polled
    // The full catalogue is only merged once Configure fields has been opened, so fall back to its definition.
    val table = all.firstOrNull { it.id == GEARBOX_TABLE_FIELD_ID } ?: GEARBOX_TABLE_FIELD
    return polled + table.copy(updateEveryMs = GEARBOX_TABLE_EVERY_MS)
}

private val GEARBOX_TABLE_FIELD = FieldDefinition(
    id = GEARBOX_TABLE_FIELD_ID,
    label = "Input shaft",
    unit = "rpm",
    request = com.suzukiscope.core.field.RequestSpec(targetAddress = 0x7E1, mode = 0x21, params = listOf(0x05), responsePrefixBytes = 0, responseSuffixBytes = 0),
    decode = com.suzukiscope.core.field.DecodeSpec(skipBytes = 2, byteLength = 2, scale = 0.25),
    enabled = false,
)

private const val GEAR_FIELD_ID = "engine.gear"
internal const val GEAR_LEVER_FIELD_ID = "gearbox.lever"
private const val FUEL_SAVE_EVERY_MS = 15_000L
private const val KNOCK_NEW_DRIVE_MS = 5 * 60_000L
private const val DRIVE_SAVE_EVERY_MS = 15_000L

internal const val ODOMETER_FIELD_ID = "engine.odometer_live"

/** The engine's odometer table (`7E0 21 34`, bytes 16-18), read about once a minute to keep the odometer current. Never a gauge. */
private val ODOMETER_FIELD = FieldDefinition(
    id = ODOMETER_FIELD_ID,
    label = "Odometer",
    unit = "km",
    request = com.suzukiscope.core.field.RequestSpec(targetAddress = 0x7E0, mode = 0x21, params = listOf(0x34), responsePrefixBytes = 0, responseSuffixBytes = 0),
    decode = com.suzukiscope.core.field.DecodeSpec(skipBytes = 16, byteLength = 3),
    updateEveryMs = 60_000L,
    enabled = false,
)

/** Adds the hidden lever-position read (`7E1 21 05` byte 83), which tells park from neutral. Never a gauge. */
internal fun withLeverPosition(polled: List<FieldDefinition>, need: Boolean): List<FieldDefinition> =
    if (need) polled + LEVER_FIELD else polled

private val LEVER_FIELD = GEARBOX_TABLE_FIELD.copy(
    id = GEAR_LEVER_FIELD_ID,
    label = "Gear lever",
    unit = "",
    decode = com.suzukiscope.core.field.DecodeSpec(skipBytes = 83, byteLength = 1),
    updateEveryMs = GEARBOX_TABLE_EVERY_MS,
)

private fun com.suzukiscope.core.field.RequestSpec.isGearboxTable() =
    targetAddress == 0x7E1 && !isFunctionalAddress && mode == 0x21 && params == listOf(0x05)
