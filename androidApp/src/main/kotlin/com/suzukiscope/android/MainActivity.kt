package com.suzukiscope.android

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.net.Uri
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.suzukiscope.core.changelog.Changelog
import com.suzukiscope.core.changelog.ChangelogEntry
import com.suzukiscope.ui.ChangelogList
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.suzukiscope.android.transport.BluetoothSppTransport
import com.suzukiscope.android.transport.listBondedDevices
import com.suzukiscope.ui.AppScreen
import com.suzukiscope.ui.ConnectionBar
import com.suzukiscope.ui.SuzukiScopeTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private const val CRITICAL_FLASH_MS = 2500L
/** The banner stays after the flash, long enough to read. */
private const val CRITICAL_BANNER_MS = 5000L

/**
 * Uses the shared `ui` module's DashboardScreen/DashboardViewModel, backed by the
 * app-process-wide AppState so state (connection, live values, logging, DTCs) is identical
 * whether driven from this screen or the Android Auto session.
 */
class MainActivity : ComponentActivity() {
    /** [whatsNew]: every release after the installed one up to the available one, newest first. */
    private data class UpdatePrompt(val versionCode: Int, val versionName: String, val whatsNew: List<ChangelogEntry>, val immediate: Boolean, val offeredByPlay: Boolean = true)
    // Full changelog for Settings; null while closed, empty while loading.
    private var changelog by mutableStateOf<List<ChangelogEntry>?>(null)

    private lateinit var appUpdateManager: AppUpdateManager
    private var updatePrompt by mutableStateOf<UpdatePrompt?>(null)
    private var pendingUpdateInfo: AppUpdateInfo? = null
    private var updateCheckInProgress = false

    /** Hands the picked files, as (name, text), to whoever asked. */
    private var onFilesPicked: ((List<Pair<String, String>>) -> Unit)? = null
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val handler = onFilesPicked
        onFilesPicked = null
        if (uris.isEmpty() || handler == null) return@registerForActivityResult
        // Raw logs are about a megabyte each, so they are read off the main thread.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val files = uris.mapNotNull { uri ->
                val name = runCatching {
                    contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()?.let { name to it }
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (files.isEmpty()) android.widget.Toast.makeText(this@MainActivity, "Couldn't read those files", android.widget.Toast.LENGTH_LONG).show()
                else handler(files)
            }
        }
    }

    private val appUpdateFlow = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            android.widget.Toast.makeText(this, "The update was not completed.", android.widget.Toast.LENGTH_LONG).show()
        }
    }


    override fun onStart() {
        super.onStart()
        AppState.setPhoneVisible(true)
    }

    override fun onStop() {
        AppState.setPhoneVisible(false)
        super.onStop()
    }

    private val requestBluetoothPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            pendingBluetoothConnect?.invoke()
        } else {
            AppState.setStatus("Bluetooth needs the Nearby devices permission \u2014 allow it in Android settings > Apps > SuzukiScope > Permissions")
        }
        pendingBluetoothConnect = null
    }
    private var pendingBluetoothConnect: (() -> Unit)? = null

    private val requestWifiSsidPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { /* best-effort: SSID just won't show if refused, connecting still works */ }

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // Devices offered in the "choose Bluetooth device" dialog; empty means the dialog is hidden.
    private var bluetoothDeviceChoices by mutableStateOf<List<BluetoothDevice>>(emptyList())
    private var selectedBluetoothAddress by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appUpdateManager = AppUpdateManagerFactory.create(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val viewModel = AppState.dashboardViewModel
            val dtcViewModel = AppState.dtcViewModel
            var fullScreenGraphFieldId by rememberSaveable { mutableStateOf<String?>(null) }
            var orientationBeforeGraph by rememberSaveable { mutableStateOf(requestedOrientation) }
            var landscapeGraphActive by rememberSaveable { mutableStateOf(false) }
            BackHandler(enabled = fullScreenGraphFieldId != null) { fullScreenGraphFieldId = null }
            var gaugesFullScreen by rememberSaveable { mutableStateOf(false) }
            BackHandler(enabled = gaugesFullScreen && fullScreenGraphFieldId == null) { gaugesFullScreen = false }
            // Full-screen gauges also hide the status and navigation bars; a swipe from the edge shows them briefly.
            LaunchedEffect(gaugesFullScreen) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                if (gaugesFullScreen) {
                    controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                }
            }
            val connectionStatus by AppState.connectionStatus.collectAsState()
            val connectionIndicator by AppState.indicator.collectAsState()
            val wifiConfig by AppState.wifiConfig.collectAsState()
            val currentSsid by AppState.currentSsidFlow.collectAsState()
            val nearbySsids by AppState.nearbySsids.collectAsState()
            val testDataEnabled by viewModel.testDataEnabled.collectAsState()
            val reconnectPrompt by AppState.reconnectPrompt.collectAsState()
            var connectionLogsOpen by remember { mutableStateOf(false) }
            var criticalFlashUntil by remember { mutableStateOf(0L) }
            var criticalReadings by remember { mutableStateOf(emptyList<String>()) }
            LaunchedEffect(Unit) {
                viewModel.criticalEvents.collect { reading ->
                    // Keeps any others still showing, newest reading of each.
                    criticalReadings = criticalReadings.filterNot { it.substringBefore(':') == reading.substringBefore(':') } + reading
                    criticalFlashUntil = System.currentTimeMillis() + CRITICAL_FLASH_MS
                }
            }
            LaunchedEffect(criticalReadings) {
                if (criticalReadings.isEmpty()) return@LaunchedEffect
                kotlinx.coroutines.delay(CRITICAL_BANNER_MS)
                criticalReadings = emptyList()
            }
            var flashing by remember { mutableStateOf(false) }
            LaunchedEffect(criticalFlashUntil) {
                if (criticalFlashUntil == 0L) return@LaunchedEffect
                flashing = true
                kotlinx.coroutines.delay(CRITICAL_FLASH_MS)
                flashing = false
            }
            val flashColor by animateColorAsState(
                if (flashing) androidx.compose.ui.graphics.Color.Red.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent,
                animationSpec = tween(300),
                label = "criticalFlash",
            )

            SuzukiScopeTheme {
                Surface(modifier = androidx.compose.ui.Modifier.safeDrawingPadding()) {
                    AppScreen(
                        dashboardViewModel = viewModel,
                        dtcViewModel = dtcViewModel,
                        recordings = RecordingsStoreImpl(this),
                        onShareLogs = { shareDebugLogs() },
                        onCheckForUpdates = { checkForUpdates() },
                        onShowChangelog = { showChangelog() },
                        appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        fullScreenGraphFieldId = fullScreenGraphFieldId,
                        onOpenFullScreenGraph = { fullScreenGraphFieldId = it },
                        onCloseFullScreenGraph = { fullScreenGraphFieldId = null },
                        gaugesFullScreen = gaugesFullScreen,
                        onGaugesFullScreenChange = { gaugesFullScreen = it },
                        backHandler = { enabled, onBack -> BackHandler(enabled = enabled, onBack = onBack) },
                        formatTime = { ms ->
                            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))
                        },
                        nowMs = { System.currentTimeMillis() },
                        onShareCsv = { name, contents ->
                            val file = java.io.File(java.io.File(cacheDir, "shared").apply { mkdirs() }, name)
                            file.writeText(contents)
                            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(send, "Share fuel list"))
                        },
                        onShareJson = { name, contents ->
                            val file = java.io.File(java.io.File(cacheDir, "shared").apply { mkdirs() }, name)
                            file.writeText(contents)
                            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(send, "Share run"))
                        },
                        onPickFiles = { handler ->
                            onFilesPicked = handler
                            // Messaging apps often label JSON as text or a generic file, so any file can be picked.
                            pickFiles.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                        },
                        onToast = { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() },
                        onShareText = { text ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "SuzukiScope fault scan")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            startActivity(Intent.createChooser(send, "Share fault scan"))
                        },
                        onLandscapeGraphChange = { landscape ->
                            if (landscape) {
                                if (!landscapeGraphActive) orientationBeforeGraph = requestedOrientation
                                landscapeGraphActive = true
                                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            } else if (landscapeGraphActive) {
                                landscapeGraphActive = false
                                requestedOrientation = orientationBeforeGraph
                            }
                        },
                        connectionBar = { trailing ->
                            ConnectionBar(
                                trailing = trailing,
                                status = connectionStatus,
                                onToggleConnection = { AppState.launchAction { AppState.toggleConnection(fallbackToHardware = false) } },
                                onViewLogs = { connectionLogsOpen = true },
                                onSelectWifi = {
                                    AppState.selectWifi()
                                    if (!AppState.hasWifiSsidPermission()) {
                                        requestWifiSsidPermission.launch(AppState.wifiSsidPermissions())
                                    }
                                },
                                onSelectBluetooth = { connectToBluetooth() },
                                onUseSimulated = { AppState.useSimulated() },
                                onExit = { lifecycleScope.launch { AppState.disconnectAndStop(); finishAndRemoveTask() } },
                                showTestData = testDataEnabled,
                                onOpenWifiSettings = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                                onOpenBluetoothSettings = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                                wifiHost = wifiConfig.host,
                                wifiPort = wifiConfig.port,
                                wifiLockedSsid = wifiConfig.lockedSsid,
                                onSaveWifiConfig = { host, port, lockedSsid -> AppState.setWifiConfig(host, port, lockedSsid) },
                                currentSsid = currentSsid,
                                nearbySsids = nearbySsids,
                                onWifiConfigOpened = {
                                    if (!AppState.hasWifiSsidPermission()) {
                                        requestWifiSsidPermission.launch(AppState.wifiSsidPermissions())
                                    }
                                },
                                indicator = connectionIndicator,
                            )
                        },
                    )
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize().background(flashColor),
                )
                if (criticalReadings.isNotEmpty()) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
                        contentAlignment = androidx.compose.ui.Alignment.TopCenter,
                    ) {
                        androidx.compose.material3.Surface(
                            color = androidx.compose.ui.graphics.Color(0xFFC62828),
                            contentColor = androidx.compose.ui.graphics.Color.White,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                criticalReadings.joinToString("\n"),
                                style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = androidx.compose.ui.Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
                if (fullScreenGraphFieldId == null) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(end = 4.dp, bottom = 2.dp),
                        contentAlignment = androidx.compose.ui.Alignment.BottomEnd,
                    ) {
                        // Tap the version to see what changed in each release.
                        Text(
                            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            modifier = androidx.compose.ui.Modifier
                                .clickable(onClickLabel = "Show the changelog") { showChangelog() }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
                if (reconnectPrompt != null) {
                    AlertDialog(
                        onDismissRequest = { AppState.launchAction { AppState.stayDisconnected() } },
                        title = { Text("Reconnect") },
                        text = { Text(reconnectPrompt.orEmpty()) },
                        confirmButton = {
                            TextButton(onClick = {
                                AppState.dismissReconnectPrompt()
                                AppState.launchAction { AppState.autoReconnectFromLastSession() }
                            }) { Text("Retry") }
                        },
                        dismissButton = {
                            TextButton(onClick = { AppState.launchAction { AppState.stayDisconnected() } }) {
                                Text("Stay disconnected")
                            }
                        },
                    )
                }
                if (connectionLogsOpen) {
                    AlertDialog(
                        onDismissRequest = { connectionLogsOpen = false },
                        title = { Text("Connection logs") },
                        text = {
                            Text(
                                viewModel.connectionLogsForExport().joinToString("\n\n") { log ->
                                    "Connection ${log.id}\n${log.contents}"
                                }.ifEmpty { "No connection logs recorded." },
                                modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState()),
                            )
                        },
                        confirmButton = { TextButton(onClick = { connectionLogsOpen = false }) { Text("Close") } },
                    )
                }
                updatePrompt?.let { prompt ->
                    AlertDialog(
                        onDismissRequest = { updatePrompt = null },
                        title = { Text("SuzukiScope ${prompt.versionName} is ${if (prompt.offeredByPlay) "available" else "published"}") },
                        text = {
                            androidx.compose.foundation.layout.Column {
                                if (!prompt.offeredByPlay) {
                                    Text(
                                        "Google Play hasn't offered it to this phone yet. It may appear after checking for updates in the Play Store.",
                                        modifier = androidx.compose.ui.Modifier.padding(bottom = 12.dp),
                                    )
                                }
                                Text(
                                    "What's new since ${BuildConfig.VERSION_NAME}",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                                    modifier = androidx.compose.ui.Modifier.padding(bottom = 8.dp),
                                )
                                if (prompt.whatsNew.isEmpty()) {
                                    Text("A new version is available from Google Play.")
                                } else {
                                    ChangelogList(prompt.whatsNew)
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                updatePrompt = null
                                val info = pendingUpdateInfo
                                pendingUpdateInfo = null
                                if (info == null) openPlayStore()
                                else if (prompt.immediate) startImmediateUpdate(info) else openPlayStore()
                            }) { Text(if (prompt.immediate) "Update" else "Open Play Store") }
                        },
                        dismissButton = {
                            TextButton(onClick = { updatePrompt = null; pendingUpdateInfo = null }) { Text("Later") }
                        },
                    )
                }
                changelog?.let { entries ->
                    AlertDialog(
                        onDismissRequest = { changelog = null },
                        title = { Text("Changelog") },
                        text = {
                            if (entries.isEmpty()) Text("Loading\u2026")
                            else ChangelogList(entries, installedCode = BuildConfig.VERSION_CODE)
                        },
                        confirmButton = { TextButton(onClick = { changelog = null }) { Text("Close") } },
                    )
                }
                if (bluetoothDeviceChoices.isNotEmpty()) {
                    val preferredAddress = AppState.preferredBluetoothAddress()
                    AlertDialog(
                        onDismissRequest = {
                            bluetoothDeviceChoices = emptyList()
                            selectedBluetoothAddress = null
                        },
                        confirmButton = {
                            TextButton(
                                enabled = selectedBluetoothAddress != null,
                                onClick = {
                                    val selected = bluetoothDeviceChoices.firstOrNull { it.address == selectedBluetoothAddress }
                                    bluetoothDeviceChoices = emptyList()
                                    selectedBluetoothAddress = null
                                    selected?.let { device ->
                                        AppState.launchAction { AppState.connectBluetooth(BluetoothSppTransport(device)) }
                                    }
                                },
                            ) { Text("Connect") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                bluetoothDeviceChoices = emptyList()
                                selectedBluetoothAddress = null
                            }) { Text("Cancel") }
                        },
                        title = { Text("Bluetooth adapter") },
                        text = {
                            androidx.compose.foundation.layout.Column {
                                Text(
                                    if (preferredAddress in bluetoothDeviceChoices.map { it.address }) "Last-used adapter selected" else "Select a paired adapter",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                )
                                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                    items(bluetoothDeviceChoices, key = { it.address }) { device ->
                                        ListItem(
                                            headlineContent = { Text(device.name ?: "Bluetooth adapter") },
                                            supportingContent = {
                                                androidx.compose.foundation.layout.Column {
                                                    Text(device.address)
                                                    if (device.address == preferredAddress) {
                                                        Text("Last used", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                            },
                                            leadingContent = {
                                                androidx.compose.material3.RadioButton(
                                                    selected = device.address == selectedBluetoothAddress,
                                                    onClick = { selectedBluetoothAddress = device.address },
                                                )
                                            },
                                            modifier = Modifier.clickable { selectedBluetoothAddress = device.address },
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
        checkForUpdates(showUpToDate = false)
    }

    override fun onResume() {
        super.onResume()
        if (!::appUpdateManager.isInitialized) return
        appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
            ) startImmediateUpdate(info)
        }
    }

    private fun checkForUpdates(showUpToDate: Boolean = true) {
        if (updateCheckInProgress || isFinishing || isDestroyed) return
        updateCheckInProgress = true
        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                updateCheckInProgress = false
                when {
                    info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> {
                        pendingUpdateInfo = info
                        lifecycleScope.launch {
                            val available = info.availableVersionCode()
                            val entries = withContext(Dispatchers.IO) { loadChangelog(preferOnline = true) }
                            val whatsNew = Changelog.since(entries, BuildConfig.VERSION_CODE, available)
                            if (!isFinishing && !isDestroyed) {
                                updatePrompt = UpdatePrompt(
                                    versionCode = available,
                                    versionName = entries.firstOrNull { it.versionCode == available }?.versionName ?: "version $available",
                                    whatsNew = whatsNew,
                                    immediate = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
                                )
                            }
                        }
                    }
                    showUpToDate -> reportNothingOffered()
                }
            }
            .addOnFailureListener {
                updateCheckInProgress = false
                if (showUpToDate && !isFinishing && !isDestroyed) {
                    android.widget.Toast.makeText(
                        this,
                        "Could not check Google Play for updates. Install SuzukiScope from Play and try again.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
    }

    /** Play offers no update: say so only if the published changelog has nothing newer either. */
    private fun reportNothingOffered() {
        lifecycleScope.launch {
            val newer = Changelog.newerThan(withContext(Dispatchers.IO) { loadChangelog(preferOnline = true) }, BuildConfig.VERSION_CODE)
            if (isFinishing || isDestroyed) return@launch
            val latest = newer.firstOrNull()
            if (latest == null) {
                android.widget.Toast.makeText(this@MainActivity, "SuzukiScope is up to date (${BuildConfig.VERSION_NAME}).", android.widget.Toast.LENGTH_LONG).show()
            } else {
                pendingUpdateInfo = null
                updatePrompt = UpdatePrompt(latest.versionCode, latest.versionName, newer, immediate = false, offeredByPlay = false)
            }
        }
    }

    /**
     * The changelog, newest first: the published CHANGELOG.md (which includes releases newer than this
     * install), or the copy bundled in the app when offline.
     */
    private fun loadChangelog(preferOnline: Boolean): List<ChangelogEntry> {
        if (preferOnline) {
            runCatching {
                val connection = URL(RELEASE_NOTES_URL).openConnection() as HttpURLConnection
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.setRequestProperty("User-Agent", "SuzukiScope/${BuildConfig.VERSION_NAME}")
                try {
                    Changelog.parse(connection.inputStream.bufferedReader().use { it.readText() })
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return runCatching { Changelog.parse(assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
    }

    private fun showChangelog() {
        changelog = emptyList()
        lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) { loadChangelog(preferOnline = true) }
            if (changelog != null) changelog = entries.ifEmpty { listOf(ChangelogEntry(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, listOf("Changelog unavailable."))) }
        }
    }

    private fun startImmediateUpdate(info: com.google.android.play.core.appupdate.AppUpdateInfo) {
        val started = appUpdateManager.startUpdateFlowForResult(
            info,
            appUpdateFlow,
            AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(),
        )
        if (!started) {
            android.widget.Toast.makeText(this, "Unable to start the Google Play update.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun openPlayStore() {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
        runCatching { startActivity(market) }.onFailure { runCatching { startActivity(web) } }
    }

    private companion object {
        const val RELEASE_NOTES_URL = "https://raw.githubusercontent.com/ftj2006/SuzukiScope/main/CHANGELOG.md"
    }

    private fun connectToBluetooth() {
        val doConnect: () -> Unit = {
            val preferredAddress = AppState.preferredBluetoothAddress()
            val devices = listBondedDevices(this).sortedBy { it.address != preferredAddress }
            when {
                devices.isEmpty() -> AppState.setStatus(
                    "No paired Bluetooth devices found — pair your ELM327 adapter in Android Bluetooth settings first",
                )
                devices.size == 1 -> AppState.launchAction { AppState.connectBluetooth(BluetoothSppTransport(devices.first())) }
                else -> {
                    bluetoothDeviceChoices = devices
                    selectedBluetoothAddress = preferredAddress?.takeIf { address -> devices.any { it.address == address } }
                        ?: devices.first().address
                }
            }
        }

        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingBluetoothConnect = doConnect
            requestBluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            doConnect()
        }
    }

    /** One text file with device details, every connection log and the crash log, for users to send in. */
    private fun shareDebugLogs() {
        val viewModel = AppState.dashboardViewModel
        val report = buildString {
            appendLine("SuzukiScope v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Protocol: ${viewModel.vehicleProtocol.value}")
            appendLine("Status: ${AppState.connectionStatus.value}")
            appendLine()
            appendLine("===== Connection logs =====")
            appendLine(
                viewModel.connectionLogsForExport().joinToString("\n\n") { "Connection ${it.id}\n${it.contents}" }
                    .ifEmpty { "No connection logs recorded." },
            )
            appendLine()
            appendLine("===== Crash and Android Auto log =====")
            appendLine(AutoCrashLog.contents().ifEmpty { "Empty." })
        }
        val dir = java.io.File(cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = java.io.File(
            dir,
            com.suzukiscope.core.session.carFileName("suzukiscope-debug", viewModel.connectedVin, System.currentTimeMillis().toString(), ".txt"),
        ).apply { writeText(report) }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "SuzukiScope debug logs v${BuildConfig.VERSION_NAME}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Share debug logs"))
    }
}
