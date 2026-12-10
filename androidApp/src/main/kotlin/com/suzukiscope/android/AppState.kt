package com.suzukiscope.android

import com.suzukiscope.core.field.FieldRegistryStore
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.log.describeError
import com.suzukiscope.core.session.Elm327LiveDataSource
import com.suzukiscope.core.session.NoReadingTimeout
import com.suzukiscope.core.session.SimulatedLiveDataSource
import com.suzukiscope.ui.ConnectionIndicator
import com.suzukiscope.ui.ConnectionKind
import com.suzukiscope.ui.ConnectionPhase
import com.suzukiscope.core.transport.Transport
import com.suzukiscope.core.transport.WifiConfig
import com.suzukiscope.core.transport.WifiTransport
import com.suzukiscope.ui.DashboardViewModel
import com.suzukiscope.ui.DtcViewModel
import com.suzukiscope.android.transport.BluetoothSppTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build

/**
 * App-process-wide connection/dashboard state, shared between the phone Activity and the
 * Android Auto CarAppService/Session (both run in the same app process for phone-projected
 * Auto) — so "Connect", live values, logging, and DTCs are the same whether driven from the
 * phone screen or the head unit.
 */
object AppState {
    // K-Line fast init plus the first shared request can take several seconds; a shorter window
    // declared fresh connections dead before their first reading and looped reconnecting.
    private const val STALL_MS = 12_000L
    private const val DISCONNECT_AFTER_NO_DATA_MS = 300_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** No saved settings at start-up: nothing from older versions to tidy. */
    private var isNewInstall = false
    private val connectionSelectionLock = Any()
    private var connectionSelectionVersion = 0L
    private var simulatedDataSelected = false
    private var appContext: android.content.Context? = null
    private var lastWifiSsid: String? = null
    private var lastWarnedWrongSsid: String? = null
    private var persistFile: File? = null
    private var wifiConfigFile: File? = null
    private var lastConnectionFile: File? = null
    private var lastBluetoothDeviceFile: File? = null
    @Volatile private var lastBluetoothDeviceAddress: String? = null
    private var lastHardwareConnectionFile: File? = null
    @Volatile private var lastHardwareConnection: String? = null
    private var dtcModulesFile: File? = null
    private var autoProbeFile: File? = null

    private val _reconnectPrompt = MutableStateFlow<String?>(null)
    /** Set when auto-reconnecting to the last-used connection on startup fails, so the UI can
     * offer to retry or pick a different network instead of silently sitting on test data. */
    val reconnectPrompt: StateFlow<String?> = _reconnectPrompt.asStateFlow()
    fun dismissReconnectPrompt() { _reconnectPrompt.value = null }

    suspend fun stayDisconnected() {
        dismissReconnectPrompt()
        disconnectAndStop()
        rememberLastConnection("disconnected")
    }

    private val _wifiConfig = MutableStateFlow(WifiConfig())
    val wifiConfig: StateFlow<WifiConfig> = _wifiConfig.asStateFlow()

    private val _currentSsid = MutableStateFlow<String?>(null)
    val currentSsidFlow: StateFlow<String?> = _currentSsid.asStateFlow()

    private val _recordingSaved = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Location of each recording as it's saved, so the car screen can show a toast too. */
    val recordingSaved: kotlinx.coroutines.flow.SharedFlow<String> = _recordingSaved
    private val _nearbySsids = MutableStateFlow<List<String>>(emptyList())
    val nearbySsids: StateFlow<List<String>> = _nearbySsids.asStateFlow()
    private val phoneVisible = MutableStateFlow(false)
    private val monitoringEnabled = MutableStateFlow(true)

    fun setPhoneVisible(visible: Boolean) {
        phoneVisible.value = visible
        if (visible) monitoringEnabled.value = true
    }

    // Kept up to date by [WifiCallback]; null when the phone isn't on any Wi-Fi network.
    @Volatile private var wifiNetwork: Network? = null
    @Volatile private var callbackSsid: String? = null
    // Set when a Wi-Fi connect is blocked because the locked SSID isn't the current network;
    // the watchdog connects as soon as it is.
    @Volatile private var waitingForSsid = false

    val dashboardViewModel: DashboardViewModel = DashboardViewModel(
        scope,
        SimulatedLiveDataSource(),
        persist = { persistFile?.let { FieldRegistryStore.save(dashboardViewModel.registry, it) } },
    )
    val dtcViewModel = DtcViewModel(
        persistUnresponsiveModules = { keys -> dtcModulesFile?.let { runCatching { it.parentFile?.mkdirs(); it.writeText(keys.joinToString(",")) } } },
        busAccess = { block -> dashboardViewModel.withBusPaused(block) },
        snapshot = { suffix -> dashboardViewModel.snapshotWhilePaused(suffix) },
        scope = scope,
    )

    private val _connectionStatus = MutableStateFlow("Disconnected")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    fun setStatus(status: String) {
        _connectionStatus.value = status
    }

    private val _indicator = MutableStateFlow(ConnectionIndicator.NONE)
    /** Interface in use (or the one Connect will use) and its state, for the connection chip. */
    val indicator: StateFlow<ConnectionIndicator> = _indicator.asStateFlow()

    /** Runs a UI action (connect, disconnect, ...) in the app scope, off the main thread and independent of
     * any Activity or car screen lifecycle, so rotating the phone doesn't cancel a connect half-way. */
    fun launchAction(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    // Set while a connect attempt runs (startup, Connect button, picker or watchdog); the transport is
    // kept so a cancel can close its socket, which aborts a blocking Bluetooth/TCP connect.
    @Volatile private var connectingTransport: Transport? = null
    @Volatile private var connectCancelled = false

    fun isConnecting(): Boolean = connectingTransport != null || reconnecting

    /** Stops a connect in progress (and any automatic retries) without waiting for it to time out. */
    fun cancelConnect() {
        synchronized(connectionSelectionLock) {
            simulatedDataSelected = false
            connectionSelectionVersion++
        }
        connectCancelled = true
        reconnectFactory = null
        waitingForSsid = false
        monitoringEnabled.value = false
        connectingTransport?.let { transport -> scope.launch { runCatching { transport.disconnect() } } }
        _connectionStatus.value = "Connection cancelled"
        // A dropped connection being retried still has its old source installed: close it once the aborted
        // attempt has let go of the connect lock.
        scope.launch {
            connectMutex.withLock {
                if (dashboardViewModel.isUsingHardwareSource()) dashboardViewModel.disconnectHardware()
            }
            refreshIndicator()
        }
    }

    private fun kindOf(transport: Transport): ConnectionKind =
        if (transport.name.startsWith("wifi://")) ConnectionKind.WIFI else ConnectionKind.BLUETOOTH

    private fun labelOf(transport: Transport): String =
        if (transport.name.startsWith("wifi://")) {
            currentSsid()?.takeIf { dashboardViewModel.isUsingHardwareSource() } ?: _wifiConfig.value.lockedSsid ?: _wifiConfig.value.host
        } else {
            transport.label
        }

    /** Recomputes [indicator]; called on every status change, which every connection transition makes. */
    private fun refreshIndicator() {
        val status = _connectionStatus.value
        val connecting = connectingTransport
        val testData = dashboardViewModel.isTestDataActive()
        val hardware = dashboardViewModel.isUsingHardwareSource()
        val transport = connecting ?: currentHardwareTransport.takeIf { hardware || waitingForSsid || reconnecting }
        val testIdle = !hardware && connecting == null && (simulatedDataSelected || status.startsWith("Test data"))
        val phase = when {
            connecting != null || reconnecting -> ConnectionPhase.CONNECTING
            waitingForSsid -> ConnectionPhase.WAITING
            hardware || testData -> ConnectionPhase.CONNECTED
            listOf("error", "failed", "lost", "unreachable", "timed out", "unavailable").any { status.contains(it, ignoreCase = true) } -> ConnectionPhase.ERROR
            else -> ConnectionPhase.IDLE
        }
        _indicator.value = when {
            transport != null -> ConnectionIndicator(kindOf(transport), labelOf(transport), phase)
            testData || testIdle -> ConnectionIndicator(ConnectionKind.TEST_DATA, "Test data", phase)
            else -> (selectedTransport ?: preferredHardwareTransport())
                ?.let { ConnectionIndicator(kindOf(it), labelOf(it), phase) }
                ?: ConnectionIndicator.NONE.copy(phase = phase)
        }
    }

    /** Call once after the init* functions, from wherever first starts the process (Application,
     * not just MainActivity, since Android Auto can launch this process on its own). */
    fun startup() {
        scope.launch { autoReconnectFromLastSession() }
    }

    /** Wires up vibration/tone alerts on warning-threshold crossings; call once with an Application context. */
    fun initAlerts(context: android.content.Context) {
        appContext = context.applicationContext
        dashboardViewModel.alertSink = AndroidCriticalAlertSink(context)
        AutoCrashLog.init(context)
        AutoCrashLog.connectedVin = { dashboardViewModel.connectedVin }
        val appCtx = context.applicationContext
        scope.launch {
            combine(dashboardViewModel.isLogging, phoneVisible) { recording, visible -> recording && !visible }
                .collect { ExportStore.showRecordingInProgress(appCtx, it) }
        }
        // Set here rather than in MainActivity so recordings started from Android Auto are saved too.
        dashboardViewModel.setExportSink { files ->
            val saved = ExportStore.save(appCtx, files)
            // The fuel list has its own notice in the app; it isn't a recording.
            saved.filter { it.endsWith(".csv") && "suzukiscope-fuel-" !in it }.forEach {
                ExportStore.notifyRecordingSaved(appCtx, it)
                _recordingSaved.tryEmit(it)
            }
        }
        dashboardViewModel.driveFinishedSink = { ExportStore.notifyDriveFinished(appCtx, it) }
        registerWifiCallback(appCtx)
    }

    private class WifiCallback : ConnectivityManager.NetworkCallback {
        constructor() : super()
        @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
        constructor(flags: Int) : super(flags)

        override fun onAvailable(network: Network) {
            wifiNetwork = network
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            wifiNetwork = network
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cleanSsid((caps.transportInfo as? WifiInfo)?.ssid)?.let { callbackSsid = it }
            }
        }

        override fun onLost(network: Network) {
            if (network == wifiNetwork) {
                wifiNetwork = null
                callbackSsid = null
            }
        }
    }

    private fun registerWifiCallback(context: android.content.Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        // Android 12+ redacts the SSID from callbacks unless explicitly asked for (still needs location permission).
        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            WifiCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO)
        } else {
            WifiCallback()
        }
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    private fun cleanSsid(raw: String?): String? =
        raw?.trim('"')?.takeUnless { it.isBlank() || it == WifiManager.UNKNOWN_SSID }

    /** Loads previously-saved field config (order/enabled/gauge max/thresholds) from disk, if any. */
    fun initPersistence(file: File) {
        if (persistFile != null) return
        persistFile = file
        val newInstall = !file.exists()
        isNewInstall = newInstall
        FieldRegistryStore.load(dashboardViewModel.registry, file)
        dashboardViewModel.refreshFields()
        resetDefaultScalesOnce(File(file.parentFile, "gauge-defaults-v2.txt"))
        resetDefaultScalesOnce(File(file.parentFile, "gauge-defaults-v3.txt"), setOf("engine.boost_pressure", "engine.boost_relative"))
        resetDefaultScalesOnce(File(file.parentFile, "gauge-defaults-v4.txt"), setOf("engine.boost_relative"))
        dashboardViewModel.widenLearnedScales()
        // 1.6.61: the power and torque gauge takes the plain power gauge's default slot, once.
        File(file.parentFile, "power-torque-gauge-v1.txt").takeIf { !it.exists() }?.let { marker ->
            dashboardViewModel.usePowerTorqueGauge()
            runCatching { marker.writeText("done") }
        }
        if (newInstall) dashboardViewModel.resetToDefaultLayout(com.suzukiscope.core.field.FieldCatalogLoader.loadFullCatalog())
        scope.launch {
            dashboardViewModel.transmission.collect {
                if (it == com.suzukiscope.core.field.Transmission.AUTOMATIC) dashboardViewModel.useGearboxGauge()
            }
        }
    }

    // Applies the current default ranges/thresholds to the default gauges ([only] those ids, if given)
    // once, replacing older defaults and glitch-stretched scales; learning then starts fresh from these.
    private fun resetDefaultScalesOnce(marker: File, only: Set<String>? = null) {
        if (marker.exists()) return
        com.suzukiscope.core.field.FieldRegistry.withExampleDefaults().fields.filter { only == null || it.id in only }.forEach { default ->
            dashboardViewModel.setGaugeMin(default.id, default.gaugeMin)
            dashboardViewModel.setGaugeMax(default.id, default.gaugeMax)
            dashboardViewModel.setThresholds(default.id, default.warningThreshold, default.criticalThreshold)
            dashboardViewModel.resetLearnedRange(default.id)
        }
        runCatching { marker.parentFile?.mkdirs(); marker.writeText("done") }
    }

    /** Loads the debug-logs and test-data settings (off unless the user turned them on) and saves every change. */
    /** Restores which Configure-fields sections are folded (one key per line) and saves every change. */
    fun initConfigFolds(file: File) {
        if (file.exists()) {
            runCatching { file.readLines().map(String::trim).filter(String::isNotEmpty).toSet() }
                .onSuccess { dashboardViewModel.setConfigFolds(it) }
        }
        dashboardViewModel.configFoldsSink = { folds ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(folds.joinToString("\n")) }
        }
    }

    fun initDebugLogs(file: File, testDataFile: File, rawRepliesFile: File) {
        dashboardViewModel.debugLogsSettingSink = { enabled ->
            AutoCrashLog.setEnabled(enabled)
            runCatching { file.parentFile?.mkdirs(); file.writeText(enabled.toString()) }
        }
        dashboardViewModel.setDebugLogsEnabled(runCatching { file.readText().trim().toBoolean() }.getOrDefault(false))
        dashboardViewModel.setTestDataEnabled(runCatching { testDataFile.readText().trim().toBoolean() }.getOrDefault(false))
        dashboardViewModel.testDataSettingSink = { enabled ->
            runCatching { testDataFile.parentFile?.mkdirs(); testDataFile.writeText(enabled.toString()) }
            if (!enabled) leaveTestData()
        }
        dashboardViewModel.setRawRepliesEnabled(runCatching { rawRepliesFile.readText().trim().toBoolean() }.getOrDefault(false))
        dashboardViewModel.rawRepliesSettingSink = { enabled ->
            runCatching { rawRepliesFile.parentFile?.mkdirs(); rawRepliesFile.writeText(enabled.toString()) }
        }
    }

    /** Restores phone-local vehicle names and ECU tables, each keyed by VIN. */
    fun initVehicleProfiles(file: File) {
        runCatching { file.readText() }.getOrNull()?.let { dashboardViewModel.loadVehicleProfiles(it) }
        dashboardViewModel.vehicleProfilesSink = { text ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(text) }
        }
    }

    /** Restores each vehicle's learned power reference (app-private storage) and saves every update. */
    fun initPowerReferences(file: File) {
        runCatching { file.readText() }.getOrNull()?.let { dashboardViewModel.loadPowerReferences(it) }
        dashboardViewModel.powerReferenceSink = { text ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(text) }
        }
    }

    /** The supported car (Swift Sport ZC33S) diagnoses over CAN only; K-Line is hidden so it can't slow polling. */
    fun initVehicleProtocol() {
        dashboardViewModel.setVehicleProtocol(Elm327Protocol.CAN_11BIT_500K)
    }

    /** Loads the saved Android Auto row layout, if any, and saves every change to it. */
    fun initAutoLayout(file: File) {
        runCatching { com.suzukiscope.core.layout.AutoLayoutConfig.fromJson(file.readText()) }.getOrNull()
            ?.let { dashboardViewModel.setAutoLayout(it) }
        dashboardViewModel.autoLayoutSink = { config ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(config.toJson()) }
        }
    }

    /** Loads the previously-saved Wi-Fi adapter IP/port, if any (defaults to the standard ELM327 adapter). */
    fun initWifiConfig(file: File) {
        if (wifiConfigFile != null) return
        wifiConfigFile = file
        _wifiConfig.value = WifiConfig.load(file)
    }

    /** Restores earlier whole-car fault scans and saves the list after each new scan. */
    fun initScanHistory(file: File) {
        if (file.exists()) {
            runCatching { com.suzukiscope.core.dtc.DtcScanReport.listFromJson(file.readText()) }
                .onSuccess { dtcViewModel.loadScanHistory(it) }
        }
        dtcViewModel.scanHistorySink = { reports ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(com.suzukiscope.core.dtc.DtcScanReport.listToJson(reports)) }
        }
    }

    /** Each car's module part and software numbers, so they show without reading them again. */
    fun initModuleIds(file: File) {
        if (file.exists()) {
            runCatching { com.suzukiscope.core.dtc.SavedModuleIds.listFromJson(file.readText()) }
                .onSuccess { dtcViewModel.loadModuleIds(it) }
        }
        dtcViewModel.moduleIdsSink = { saved ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(com.suzukiscope.core.dtc.SavedModuleIds.listToJson(saved)) }
        }
    }

    /** Each car's recent and best pulls. */
    fun initPullLog(file: File, context: android.content.Context) {
        val appCtx = context.applicationContext
        if (file.exists()) runCatching { file.readText() }.onSuccess { dashboardViewModel.loadPullLog(it) }
        dashboardViewModel.pullLogSink = { text -> runCatching { file.parentFile?.mkdirs(); file.writeText(text) } }
        // Once after updating: files from older versions into today's car folders, then runs found in old raw logs.
        // v2: also renames older "pj-" files to today's names with the main car's tag (v1 only moved them).
        val sorted = File(file.parentFile, "log-sort-v2.txt")
        // v3: also older "pj-suzukiscope-raw-" names, which v1 and v2 missed (anything already added is skipped).
        val rebuilt = File(file.parentFile, "log-rebuild-v3.txt")
        // Only phones that ran a version before 1.6.62 have older files to tidy; a new install just marks it done.
        if (isNewInstall) listOf(sorted, rebuilt).forEach { runCatching { it.writeText("done") } }
        if (sorted.exists() && rebuilt.exists()) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // Older files without a car tag in the name are taken to be this phone's main car.
            val mainVin = dashboardViewModel.mainVehicleVin()
            if (!sorted.exists()) {
                val moved = runCatching { LogTidy.sortIntoCarFolders(appCtx, mainVin?.let { com.suzukiscope.core.session.carTag(it) }) }.getOrDefault(0)
                dashboardViewModel.logConnectionEvent("Renamed or sorted $moved older file(s) into car folders")
                runCatching { sorted.writeText("done") }
            }
            if (!rebuilt.exists()) {
                val logs = LogTidy.rawLogs(appCtx)
                // One file at a time: raw logs run to a few megabytes each.
                val found = logs.fold(com.suzukiscope.ui.DashboardViewModel.LogRebuild()) { sum, log ->
                    sum + runCatching { dashboardViewModel.rebuildFromLogs(listOf(log.name to LogTidy.readLines(appCtx, log)), mainVin) }
                        .getOrDefault(com.suzukiscope.ui.DashboardViewModel.LogRebuild())
                }
                dashboardViewModel.logConnectionEvent(
                    "Rebuilt ${found.runs} run(s) and ${found.drives} drive(s) from ${found.logs} older raw log(s)" +
                        if (found.untagged > 0) "; ${found.untagged} untagged log(s) skipped (no car known)" else "",
                )
                runCatching { rebuilt.writeText("done") }
            }
        }
    }

    /** Past drives and last-seen values; also ends a drive when the adapter has gone quiet. */
    fun initDriveLog(file: File) {
        if (file.exists()) runCatching { file.readText() }.onSuccess { dashboardViewModel.loadDriveLog(it) }
        dashboardViewModel.driveLogSink = { text -> runCatching { file.parentFile?.mkdirs(); file.writeText(text) } }
        scope.launch {
            while (true) {
                dashboardViewModel.finishIdleDrive()
                kotlinx.coroutines.delay(15_000)
            }
        }
    }

    /** Loads previously-persisted unresponsive DTC module keys, if any. */
    fun initDtcModulesPersistence(file: File) {
        if (dtcModulesFile != null) return
        dtcModulesFile = file
        if (file.exists()) {
            val keys = file.readText().split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
            dtcViewModel.loadUnresponsiveModules(keys)
        }
    }

    /** Enables the one-time "which fields/modules actually respond on this vehicle" scan; see
     * [maybeRunFirstConnectionProbe]. */
    fun initAutoProbe(file: File) {
        if (autoProbeFile != null) return
        autoProbeFile = file
    }

    /** Enables remembering/restoring the last-used connection method; see [autoReconnectFromLastSession]. */
    fun initLastConnection(file: File) {
        if (lastConnectionFile != null) return
        lastConnectionFile = file
    }

    fun initLastBluetoothDevice(file: File) {
        if (lastBluetoothDeviceFile != null) return
        lastBluetoothDeviceFile = file
        val saved = runCatching { file.readText().trim() }.getOrNull()?.takeIf(String::isNotBlank)
        val lastConnection = lastConnectionFile?.takeIf { it.exists() }?.let { runCatching { it.readText().trim() }.getOrNull() }
        val legacy = lastConnection?.takeIf { it.startsWith("bluetooth:") }?.removePrefix("bluetooth:")
        lastBluetoothDeviceAddress = saved ?: legacy
        if (saved == null && legacy != null) rememberLastBluetoothDevice(legacy)
    }

    fun preferredBluetoothAddress(): String? = lastBluetoothDeviceAddress

    fun initLastHardwareConnection(file: File) {
        if (lastHardwareConnectionFile != null) return
        lastHardwareConnectionFile = file
        val saved = runCatching { file.readText().trim() }.getOrNull()?.takeIf(String::isNotBlank)
        val lastConnection = lastConnectionFile?.takeIf { it.exists() }?.let { runCatching { it.readText().trim() }.getOrNull() }
        val legacy = lastConnection?.takeIf { it == "wifi" || it.startsWith("bluetooth:") }
        lastHardwareConnection = saved ?: legacy ?: lastBluetoothDeviceAddress?.let { "bluetooth:$it" }
        if (saved == null) lastHardwareConnection?.let(::rememberLastHardwareConnection)
    }

    private fun rememberLastHardwareConnection(kind: String) {
        lastHardwareConnection = kind
        lastHardwareConnectionFile?.let { file ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(kind) }
        }
    }

    private fun rememberLastBluetoothDevice(address: String) {
        if (address.isBlank()) return
        lastBluetoothDeviceAddress = address
        lastBluetoothDeviceFile?.let { file ->
            runCatching { file.parentFile?.mkdirs(); file.writeText(address) }
        }
    }

    private fun rememberLastConnection(kind: String) {
        val file = lastConnectionFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(kind)
        }
        if (kind.startsWith("bluetooth:")) rememberLastBluetoothDevice(kind.removePrefix("bluetooth:"))
        if (kind == "wifi" || kind.startsWith("bluetooth:")) rememberLastHardwareConnection(kind)
    }

    /**
     * Runs once, ever, per install: the first time a real hardware connection succeeds, silently
     * scans every field and DTC module (not just the enabled/default ones) in the background to
     * find out which ones this specific vehicle actually responds to, then hides the rest by
     * default in the Config/DTC screens — since other vehicles/modules the app is theoretically
     * compatible with will differ from any one owner's. Re-run manually any time via the refresh
     * button next to Config > Settings > "Show N field(s) with no data", or "Test modules", after changing car.
     */
    private fun maybeRunFirstConnectionProbe() {
        val file = autoProbeFile ?: return
        if (file.exists()) return
        scope.launch {
            dashboardViewModel.probeAllFieldsForData()
            dtcViewModel.probeModules(com.suzukiscope.ui.moduleOptionsFrom(dashboardViewModel.fields.value))
            runCatching { file.parentFile?.mkdirs(); file.writeText("done") }
        }
    }

    /**
    * Called once at app startup: reconnects to the last hardware connection. Saved test-data mode
    * stays idle until the user explicitly starts it. If hardware can't be re-established, sets
    * [reconnectPrompt] instead of silently falling back.
     */
    suspend fun autoReconnectFromLastSession() {
        val startingVersion = currentSelectionVersion()
        var kind = lastConnectionFile?.takeIf { it.exists() }?.readText()?.trim() ?: return
        // Test data saved as the last connection doesn't count once the option is switched off.
        if (kind == "simulated" && !dashboardViewModel.testDataEnabled.value) {
            kind = lastHardwareConnection ?: "disconnected"
            rememberLastConnection(kind)
        }
        if (kind == "disconnected") {
            _connectionStatus.value = "Disconnected"
            return
        }
        if (kind == "simulated") {
            val selected = synchronized(connectionSelectionLock) {
                if (simulatedDataSelected || connectionSelectionVersion != startingVersion) {
                    false
                } else {
                    simulatedDataSelected = true
                    connectionSelectionVersion++
                    true
                }
            }
            if (selected) {
                reconnectFactory = null
                waitingForSsid = false
                // Idle only: test data starts when the user picks Test Data, never at launch.
                _connectionStatus.value = "Test data idle"
            }
            return
        }
        if (!isSelectionCurrent(startingVersion)) return
        when {
            kind == "wifi" -> {
                if (!connectWifiForSelection(startingVersion) && isSelectionCurrent(startingVersion) && !waitingForSsid) {
                    _reconnectPrompt.value = "Could not reconnect to Wi-Fi automatically."
                }
            }
            kind.startsWith("bluetooth:") -> {
                val address = kind.removePrefix("bluetooth:")
                val context = appContext
                val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    context != null && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val device = if (hasPermission) {
                    runCatching {
                        (context?.getSystemService(android.bluetooth.BluetoothManager::class.java))
                            ?.adapter?.bondedDevices?.firstOrNull { it.address == address }
                    }.getOrNull()
                } else {
                    null
                }
                if (device != null) {
                    val transport = BluetoothSppTransport(device)
                    if (!connectBluetoothForSelection(transport, startingVersion) && isSelectionCurrent(startingVersion)) {
                        _reconnectPrompt.value = "Could not reconnect to Bluetooth adapter '$address' automatically."
                    }
                } else if (isSelectionCurrent(startingVersion)) {
                    _reconnectPrompt.value = "Bluetooth adapter '$address' unavailable \u2014 reconnect manually."
                }
            }
        }
    }

    fun setWifiConfig(host: String, port: Int, lockedSsid: String? = null) {
        val config = WifiConfig(host, port, lockedSsid?.trim()?.takeUnless { it.isBlank() })
        _wifiConfig.value = config
        wifiConfigFile?.let { config.save(it) }
    }

    /** True once the OS lets us read the actually-connected Wi-Fi SSID (see [currentSsid]). */
    fun hasWifiSsidPermission(): Boolean {
        val context = appContext ?: return false
        return androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** Permissions to request (via an Activity) so [currentSsid] can start working. Reading the
     * connected SSID needs fine location on every Android version; 12+ requires coarse alongside it. */
    fun wifiSsidPermissions(): Array<String> = arrayOf(
        android.Manifest.permission.ACCESS_FINE_LOCATION,
        android.Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    private fun isLocationEnabled(): Boolean {
        val lm = appContext?.getSystemService(android.location.LocationManager::class.java) ?: return false
        return androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)
    }

    private fun currentSsid(): String? {
        if (!hasWifiSsidPermission()) return null
        callbackSsid?.let { return it }
        return runCatching {
            @Suppress("DEPRECATION")
            cleanSsid((appContext?.getSystemService(android.content.Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo?.ssid)
        }.getOrNull()
    }

    /** Why the Wi-Fi name can't be shown, or null if it can (or the phone isn't on Wi-Fi). */
    private fun ssidUnavailableReason(): String? = when {
        wifiNetwork == null -> null
        !hasWifiSsidPermission() -> "allow Location to see the network name"
        !isLocationEnabled() -> "turn on Location to see the network name"
        currentSsid() == null -> "network name unavailable"
        else -> null
    }

    /** Non-null (a status message) while a Wi-Fi connect must wait for the locked network. */
    private fun wifiBlockReason(): String? {
        val locked = _wifiConfig.value.lockedSsid ?: return null
        if (wifiNetwork == null) return "Waiting for Wi-Fi '$locked' (phone not on Wi-Fi)"
        // If the name can't be read we can't tell, so let the attempt go ahead rather than block forever.
        val ssid = currentSsid() ?: return null
        return if (ssid != locked) "Waiting for Wi-Fi '$locked' (phone on '$ssid')" else null
    }

    private fun newWifiTransport(): WifiTransport {
        val config = _wifiConfig.value
        return WifiTransport(config.host, config.port, socketFactory = wifiNetwork?.socketFactory)
    }

    private fun refreshNearbySsids() {
        if (!hasWifiSsidPermission()) return
        val wm = appContext?.getSystemService(android.content.Context.WIFI_SERVICE) as? WifiManager ?: return
        _nearbySsids.value = runCatching {
            @Suppress("DEPRECATION")
            wm.scanResults.mapNotNull { cleanSsid(it.SSID) }.distinct().sorted()
        }.getOrDefault(emptyList())
    }

    init {
        // Test data never starts by itself (see disconnectHardware()) — autoReconnectFromLastSession
        // starts it only when the last-used connection really was "simulated"; every other case
        // (disconnected, or a wifi/bluetooth reconnect that fails) must leave the dashboard idle,
        // not silently polling simulated data under a "Disconnected"/failed status.
        startReconnectWatchdog()
        startWifiMonitor()
        scope.launch { _connectionStatus.collect { runCatching { refreshIndicator() } } }
    }

    suspend fun connectWifi(): Boolean = connectWifiForSelection(beginHardwareSelection())

    private suspend fun connectWifiForSelection(selectionVersion: Long): Boolean {
        if (!isSelectionCurrent(selectionVersion)) return false
        monitoringEnabled.value = true
        val config = _wifiConfig.value
        lastWifiSsid = null
        reconnectFactory = ::newWifiTransport
        _connectionStatus.value = "Connecting to ELM327 Wi-Fi adapter (${config.host}:${config.port})..."
        return connect(newWifiTransport(), selectionVersion)
    }

    suspend fun connectBluetooth(transport: Transport): Boolean {
        return connectBluetoothForSelection(transport, beginHardwareSelection())
    }

    private suspend fun connectBluetoothForSelection(transport: Transport, selectionVersion: Long): Boolean {
        if (!isSelectionCurrent(selectionVersion)) return false
        monitoringEnabled.value = true
        dashboardViewModel.stopTestData()
        selectedTransport = transport
        lastWifiSsid = null
        waitingForSsid = false
        reconnectFactory = { transport }
        _connectionStatus.value = "Connecting to Bluetooth adapter..."
        return connect(transport, selectionVersion)
    }

    // Serialises connects (startup, watchdog and the Connect button can race) — ELM327 Wi-Fi
    // adapters usually accept a single client, so overlapping attempts starve each other.
    private val connectMutex = kotlinx.coroutines.sync.Mutex()

    private suspend fun connect(transport: Transport, selectionVersion: Long): Boolean =
        connectMutex.withLock { connectLocked(transport, selectionVersion) }

    private suspend fun connectLocked(transport: Transport, selectionVersion: Long): Boolean {
        if (!isSelectionCurrent(selectionVersion)) return false
        connectCancelled = false
        connectingTransport = transport
        currentHardwareTransport = transport
        try {
            return connectSteps(transport, selectionVersion)
        } finally {
            connectingTransport = null
            refreshIndicator()
        }
    }

    /**
     * Keeps the phone's Wi-Fi out of power saving while connected to a Wi-Fi adapter. Without it, the automatic's Vgate iCar
     * Wi-Fi recordings show a reply taking 1.2-2 s about every 8-9 s (power-save wake-ups and background scans), on top
     * of ~300 ms per request. Low-latency mode (Android 10+) applies while the app is in front with the screen on;
     * high-performance mode covers the rest where the phone still honours it. Released when disconnected.
     */
    private var wifiLocks: List<WifiManager.WifiLock> = emptyList()

    @Synchronized
    private fun holdWifiLock(hold: Boolean) {
        if (!hold) {
            wifiLocks.forEach { runCatching { if (it.isHeld) it.release() } }
            return
        }
        if (wifiLocks.isEmpty()) {
            val wm = appContext?.getSystemService(android.content.Context.WIFI_SERVICE) as? WifiManager ?: return
            @Suppress("DEPRECATION")
            val modes = listOfNotNull(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY.takeIf { android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q },
            )
            wifiLocks = modes.mapNotNull { mode ->
                runCatching { wm.createWifiLock(mode, "SuzukiScope:adapter").apply { setReferenceCounted(false) } }.getOrNull()
            }
        }
        wifiLocks.forEach { runCatching { if (!it.isHeld) it.acquire() } }
    }

    private suspend fun connectSteps(transport: Transport, selectionVersion: Long): Boolean {
        holdWifiLock(transport is WifiTransport)
        if (transport is WifiTransport) {
            wifiBlockReason()?.let { reason ->
                waitingForSsid = true
                _connectionStatus.value = "$reason \u2014 will connect automatically"
                return false
            }
        }
        waitingForSsid = false
        // Close any previous adapter socket first, otherwise it can hold the adapter's only client slot.
        dashboardViewModel.closeHardwareTransport()
        var source: Elm327LiveDataSource? = null
        // Live status: the current step plus seconds elapsed, refreshed every second.
        val startedAt = System.currentTimeMillis()
        var step = "Connecting to ${transport.label}"
        fun showStep() {
            if (connectCancelled) return
            _connectionStatus.value = "$step\u2026 (${(System.currentTimeMillis() - startedAt) / 1000} s)"
        }
        val ticker = scope.launch {
            while (true) {
                showStep()
                kotlinx.coroutines.delay(1000)
            }
        }
        try {
            // ELM327 must be initialised for one bus at a time — the vehicle bus chosen in Config.
            val protocol = dashboardViewModel.vehicleProtocol.value
            source = Elm327LiveDataSource(transport, protocol)
            // Attached before connect() so a failed attempt's trace is still exportable via the
            // connection-log button, instead of only ever seeing the last successful session's.
            dashboardViewModel.attachIoLog(source.ioLog)
            source.ioLog.append(com.suzukiscope.core.log.IoDirection.RECEIVED, "Starting ELM327 initialisation using $protocol")
            source.connect { name -> step = name; showStep() }
            if (!installHardwareSourceIfSelected(source, selectionVersion)) {
                runCatching { source.disconnect() }
                if (connectCancelled) _connectionStatus.value = "Connection cancelled"
                return false
            }
            ticker.cancel()
            _connectionStatus.value = "ELM327 ready; starting live data..."
            dashboardViewModel.markConnectionEstablished()
            val ioLog = source.ioLog
            dtcViewModel.attachClient(source.client) { line -> ioLog.append(com.suzukiscope.core.log.IoDirection.RECEIVED, line) }
            _connectionStatus.value = connectionStatusFor(transport)
            rememberLastConnection(if (transport is WifiTransport) "wifi" else "bluetooth:${transport.name.removePrefix("bt://")}")
            if (transport is WifiTransport) lockToCurrentSsidIfUnset()
            if (source.vin != null) dashboardViewModel.refreshVehicleOdometerOnConnect()
            maybeRunFirstConnectionProbe()
            return true
        } catch (e: Exception) {
            ticker.cancel()
            if (connectCancelled || !isSelectionCurrent(selectionVersion)) {
                source?.ioLog?.append(com.suzukiscope.core.log.IoDirection.ERROR, "Connection cancelled by the user")
                runCatching { source?.disconnect() }
                _connectionStatus.value = "Connection cancelled"
                return false
            }
            source?.ioLog?.append(
                com.suzukiscope.core.log.IoDirection.ERROR,
                "Connection failed (${e::class.simpleName}): ${describeError(e)}",
            )
            _connectionStatus.value = "Connection failed at \"$step\": ${describeError(e)}"
            return false
        } finally {
            ticker.cancel()
        }
    }

    fun useSimulated() {
        synchronized(connectionSelectionLock) {
            simulatedDataSelected = true
            connectionSelectionVersion++
        }
        reconnectFactory = null
        waitingForSsid = false
        _reconnectPrompt.value = null
        dashboardViewModel.useSource(SimulatedLiveDataSource(), startPolling = true)
        _connectionStatus.value = "Simulated data"
        rememberLastConnection("simulated")
    }

    /** Switching the test data option off also stops test data and drops it as the chosen connection. */
    private fun leaveTestData() {
        val wasChosen = synchronized(connectionSelectionLock) {
            val chosen = simulatedDataSelected || dashboardViewModel.isTestDataActive()
            if (chosen) {
                simulatedDataSelected = false
                connectionSelectionVersion++
            }
            chosen
        }
        if (!wasChosen) return
        dashboardViewModel.stopTestData()
        rememberLastConnection(lastHardwareConnection ?: "disconnected")
        _connectionStatus.value = "Disconnected"
        // The status may already read "Disconnected", which wouldn't refresh the chip by itself.
        refreshIndicator()
    }

    /** First successful adapter connection remembers the network it was on, so later connects wait for it. */
    private fun lockToCurrentSsidIfUnset() {
        val config = _wifiConfig.value
        if (config.lockedSsid != null) return
        val ssid = currentSsid() ?: return
        setWifiConfig(config.host, config.port, ssid)
        notify("Locked to Wi-Fi '$ssid' \u2014 change under Wi-Fi settings")
    }

    // --- Auto-reconnect ---
    // Remembers how to re-open the last-used transport (Wi-Fi host/port, or the same Bluetooth
    // device/socket) so a dropped connection can be retried automatically instead of requiring
    // the driver to reach for the phone and tap Connect again mid-drive.
    @Volatile private var reconnectFactory: (() -> Transport)? = null
    @Volatile private var reconnecting = false
    @Volatile private var selectedTransport: Transport? = null
    // The adapter of the current (or last attempted) hardware connection, for the chip.
    @Volatile private var currentHardwareTransport: Transport? = null

    fun usesBluetooth(): Boolean = selectedTransport is BluetoothSppTransport ||
        dashboardViewModel.currentTransportName().startsWith("bt://")

    fun usesTestData(): Boolean = dashboardViewModel.isTestDataActive()

    private fun preferredHardwareTransport(): Transport? = when (val kind = lastHardwareConnection) {
        "wifi" -> newWifiTransport()
        null -> lastBluetoothDeviceAddress?.let { bluetoothTransportForAddress(it) } ?: newWifiTransport()
        else -> if (kind.startsWith("bluetooth:")) bluetoothTransportForAddress(kind.removePrefix("bluetooth:")) else newWifiTransport()
    }

    private fun bluetoothTransportForAddress(address: String): Transport? {
        val context = appContext ?: return null
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return null
        val device = runCatching {
            context.getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter?.bondedDevices?.firstOrNull { it.address == address }
        }.getOrNull() ?: return null
        return BluetoothSppTransport(device)
    }

    fun selectWifi() {
        beginHardwareSelection()
        monitoringEnabled.value = true
        dashboardViewModel.stopTestData()
        lastWifiSsid = null
        selectedTransport = newWifiTransport()
        val config = _wifiConfig.value
        _connectionStatus.value = "Wi-Fi selected: ${config.host}:${config.port}" +
            (config.lockedSsid?.let { " on '$it'" } ?: "")
    }

    /**
     * The connect button. With test data chosen, the phone ([fallbackToHardware] false) just stops and
     * starts the test data; Android Auto has no device picker, so its button falls back to the last real
     * adapter instead.
     */
    suspend fun toggleConnection(fallbackToHardware: Boolean = true) {
        if (!fallbackToHardware && simulatedDataSelected && !dashboardViewModel.isUsingHardwareSource() && !isConnecting()) {
            if (dashboardViewModel.isTestDataActive()) {
                dashboardViewModel.stopTestData()
                _connectionStatus.value = "Test data stopped"
            } else {
                useSimulated()
            }
            return
        }
        if (isConnecting()) {
            cancelConnect()
            return
        }
        if (waitingForSsid) {
            disconnectAndStop()
            return
        }
        if (dashboardViewModel.isUsingHardwareSource()) {
            disconnectAndStop()
            return
        }
        val showingTestData = dashboardViewModel.isTestDataActive()
        if (showingTestData) dashboardViewModel.stopTestData()
        val usePreferredHardware = showingTestData || selectedTransport == null
        val preferred = if (usePreferredHardware) preferredHardwareTransport() else null
        if (usePreferredHardware && lastHardwareConnection?.startsWith("bluetooth:") == true && preferred == null) {
            _connectionStatus.value = "Last Bluetooth adapter unavailable — choose a paired adapter on the phone"
            return
        }
        val transport = preferred ?: selectedTransport ?: run {
            selectWifi()
            selectedTransport!!
        }
        // Wi-Fi gets a fresh transport per attempt so it binds to whichever Wi-Fi network is current.
        val factory: () -> Transport = if (transport is WifiTransport) ::newWifiTransport else { { transport } }
        val selectionVersion = beginHardwareSelection()
        monitoringEnabled.value = true
        reconnectFactory = factory
        _connectionStatus.value = "Connecting to ${transport.name}..."
        connect(factory(), selectionVersion)
    }

    suspend fun disconnectAndStop() {
        synchronized(connectionSelectionLock) {
            simulatedDataSelected = false
            connectionSelectionVersion++
        }
        reconnectFactory = null
        waitingForSsid = false
        monitoringEnabled.value = false
        holdWifiLock(false)
        connectMutex.withLock {
            if (dashboardViewModel.isUsingHardwareSource()) {
                dashboardViewModel.disconnectHardware()
            } else {
                if (dashboardViewModel.isLogging.value) dashboardViewModel.stopLogging()
                dashboardViewModel.stop()
                dashboardViewModel.persistCurrentConnectionLog()
            }
            _connectionStatus.value = "Disconnected"
        }
    }

    private fun startReconnectWatchdog() {
        scope.launch {
            var attempt = 0
            val noReadingTimeout = NoReadingTimeout(DISCONNECT_AFTER_NO_DATA_MS)
            while (true) {
                monitoringEnabled.first { it }
                delay(2000)
                if (!monitoringEnabled.value) continue
                val factory = reconnectFactory
                if (factory == null) {
                    noReadingTimeout.reset()
                    continue
                }
                if (reconnecting) continue
                val diagnosticsInProgress = dashboardViewModel.isDiagnosticsInProgress()
                val stalled = dashboardViewModel.isUsingHardwareSource() &&
                    (dashboardViewModel.isTransportBroken() ||
                        (dashboardViewModel.hasPollableFields() && dashboardViewModel.millisSinceLastReading() > STALL_MS))
                if (noReadingTimeout.observe(
                        System.currentTimeMillis(), dashboardViewModel.lastHardwareReadingTimeMs(),
                        if (stalled) dashboardViewModel.millisSinceLastReading() else null, diagnosticsInProgress,
                    )) {
                    dashboardViewModel.logConnectionEvent("Disconnected after five minutes without ECU readings")
                    disconnectAndStop()
                    _connectionStatus.value = "Disconnected: no ECU readings for 5 minutes"
                    noReadingTimeout.reset()
                    continue
                }
                if (diagnosticsInProgress) continue
                if (waitingForSsid) {
                    val reason = wifiBlockReason()
                    if (reason != null) {
                        _connectionStatus.value = "$reason \u2014 will connect automatically"
                        continue
                    }
                    reconnecting = true
                    attempt = 0
                    val selectionVersion = currentSelectionVersion()
                    _connectionStatus.value = "Wi-Fi '${_wifiConfig.value.lockedSsid}' available \u2014 connecting..."
                    connectMutex.withLock {
                        if (reconnectFactory === factory && isSelectionCurrent(selectionVersion)) connectLocked(factory(), selectionVersion)
                    }
                    reconnecting = false
                refreshIndicator()
                    continue
                }
                if (!stalled) continue
                val onWifi = dashboardViewModel.currentTransportName().startsWith("wifi://")
                val blocked = if (onWifi) wifiBlockReason() else null
                if (blocked != null) {
                    // The adapter's network has gone; stop hammering it until the phone is back on it.
                    waitingForSsid = true
                    attempt = 0
                    _connectionStatus.value = "$blocked \u2014 will connect automatically"
                    dashboardViewModel.logConnectionEvent("connection lost; waiting for Wi-Fi: $blocked")
                    continue
                }
                reconnecting = true
                attempt++
                val selectionVersion = currentSelectionVersion()
                dashboardViewModel.logConnectionEvent("connection lost; reconnecting (attempt $attempt), phone Wi-Fi: ${currentSsid() ?: "unknown"}")
                _connectionStatus.value = "Connection lost \u2014 reconnecting (attempt $attempt)..."
                val backoffMs = minOf(2000L * (1 shl (attempt - 1).coerceAtMost(4)), 30_000L)
                delay(backoffMs)
                val ok = connectMutex.withLock {
                    if (reconnectFactory === factory && isSelectionCurrent(selectionVersion)) connectLocked(factory(), selectionVersion) else false
                }
                if (ok) attempt = 0
                reconnecting = false
                refreshIndicator()
            }
        }
    }

    private fun beginHardwareSelection(): Long = synchronized(connectionSelectionLock) {
        simulatedDataSelected = false
        ++connectionSelectionVersion
    }

    private fun currentSelectionVersion(): Long = synchronized(connectionSelectionLock) { connectionSelectionVersion }

    private fun isSelectionCurrent(version: Long): Boolean = synchronized(connectionSelectionLock) {
        !simulatedDataSelected && connectionSelectionVersion == version
    }

    private fun installHardwareSourceIfSelected(source: Elm327LiveDataSource, version: Long): Boolean =
        synchronized(connectionSelectionLock) {
            if (simulatedDataSelected || connectionSelectionVersion != version) false
            else {
                dashboardViewModel.useSource(source)
                true
            }
        }

    private fun startWifiMonitor() {
        scope.launch {
            var tick = 0
            while (true) {
                monitoringEnabled.first { it }
                delay(2000)
                if (!monitoringEnabled.value) continue
                val ssid = currentSsid()
                _currentSsid.value = ssid
                if (tick++ % 5 == 0) refreshNearbySsids()
                val locked = _wifiConfig.value.lockedSsid
                val usingWifi = dashboardViewModel.isUsingHardwareSource() && dashboardViewModel.currentTransportName().startsWith("wifi://")

                if (usingWifi) {
                    if (ssid != null && ssid != lastWifiSsid) {
                        val previous = lastWifiSsid
                        lastWifiSsid = ssid
                        _connectionStatus.value = if (previous == null) {
                            "Connected: Wi-Fi $ssid"
                        } else {
                            "Wi-Fi network changed: $previous -> $ssid"
                        }
                        if (previous != null) {
                            notify("Wi-Fi network changed: $previous \u2192 $ssid")
                            dashboardViewModel.logConnectionEvent("phone Wi-Fi changed: $previous -> $ssid")
                        }
                    }
                    val unavailable = ssidUnavailableReason()
                    if (ssid == null && unavailable != null && _connectionStatus.value.startsWith("Connected: Wi-Fi")) {
                        _connectionStatus.value = "Connected: Wi-Fi ($unavailable)"
                    }
                } else if (selectedTransport is WifiTransport && !locked.isNullOrBlank() && ssid != null && ssid != lastWarnedWrongSsid) {
                    // Not connected yet — let the driver know up front they're on the wrong
                    // network, since connect() will otherwise silently refuse to even try.
                    lastWarnedWrongSsid = ssid
                    if (ssid != locked) notify("On Wi-Fi '$ssid' \u2014 connect to '$locked' to use the adapter")
                }
            }
        }
    }

    /** Surfaces Wi-Fi network-change notices even if the driver isn't looking at the status line. */
    private fun notify(message: String) {
        val context = appContext ?: return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun connectionStatusFor(transport: Transport): String {
        if (!transport.name.startsWith("wifi://")) return "Connected: ${transport.name}"
        val ssid = currentSsid()
        return if (ssid != null) "Connected: Wi-Fi $ssid" else "Connected: Wi-Fi" + (ssidUnavailableReason()?.let { " ($it)" } ?: "")
    }
}
