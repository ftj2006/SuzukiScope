package com.suzukiscope.android

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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

private const val CRITICAL_FLASH_MS = 2500L

/**
 * Uses the shared `ui` module's DashboardScreen/DashboardViewModel, backed by the
 * app-process-wide AppState so state (connection, live values, logging, DTCs) is identical
 * whether driven from this screen or the Android Auto session.
 */
class MainActivity : ComponentActivity() {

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            val connectionStatus by AppState.connectionStatus.collectAsState()
            val wifiConfig by AppState.wifiConfig.collectAsState()
            val currentSsid by AppState.currentSsidFlow.collectAsState()
            val nearbySsids by AppState.nearbySsids.collectAsState()
            val testDataEnabled by viewModel.testDataEnabled.collectAsState()
            val reconnectPrompt by AppState.reconnectPrompt.collectAsState()
            var connectionLogsOpen by remember { mutableStateOf(false) }
            var criticalFlashUntil by remember { mutableStateOf(0L) }
            LaunchedEffect(Unit) {
                viewModel.criticalEvents.collect { criticalFlashUntil = System.currentTimeMillis() + CRITICAL_FLASH_MS }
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
                        onExportCsv = { files -> exportFiles(files) },
                        onShareLogs = { shareDebugLogs() },
                        fullScreenGraphFieldId = fullScreenGraphFieldId,
                        onOpenFullScreenGraph = { fullScreenGraphFieldId = it },
                        onCloseFullScreenGraph = { fullScreenGraphFieldId = null },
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
                        connectionBar = {
                            ConnectionBar(
                                status = connectionStatus,
                                onToggleConnection = { lifecycleScope.launch { AppState.toggleConnection() } },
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
                            )
                        },
                    )
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize().background(flashColor),
                )
                if (fullScreenGraphFieldId == null) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(end = 4.dp, bottom = 2.dp),
                        contentAlignment = androidx.compose.ui.Alignment.BottomEnd,
                    ) {
                        Text(
                            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                        )
                    }
                }
                if (reconnectPrompt != null) {
                    AlertDialog(
                        onDismissRequest = { AppState.dismissReconnectPrompt() },
                        title = { Text("Reconnect") },
                        text = { Text(reconnectPrompt.orEmpty()) },
                        confirmButton = {
                            TextButton(onClick = {
                                AppState.dismissReconnectPrompt()
                                lifecycleScope.launch { AppState.autoReconnectFromLastSession() }
                            }) { Text("Retry") }
                        },
                        dismissButton = {
                            androidx.compose.foundation.layout.Row {
                                TextButton(onClick = {
                                    AppState.dismissReconnectPrompt()
                                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                                }) { Text("Choose Wi-Fi") }
                                TextButton(onClick = {
                                    AppState.dismissReconnectPrompt()
                                    AppState.useSimulated()
                                }) { Text("Use test data") }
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
                if (bluetoothDeviceChoices.isNotEmpty()) {
                    AlertDialog(
                        onDismissRequest = { bluetoothDeviceChoices = emptyList() },
                        confirmButton = {
                            TextButton(onClick = { bluetoothDeviceChoices = emptyList() }) { Text("Cancel") }
                        },
                        title = { Text("Choose Bluetooth adapter") },
                        text = {
                            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                items(bluetoothDeviceChoices, key = { it.address }) { device ->
                                    ListItem(
                                        headlineContent = { Text(device.name ?: device.address) },
                                        supportingContent = { Text(device.address) },
                                        modifier = androidx.compose.ui.Modifier.clickable {
                                            bluetoothDeviceChoices = emptyList()
                                            lifecycleScope.launch { AppState.connectBluetooth(BluetoothSppTransport(device)) }
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private fun connectToBluetooth() {
        val doConnect: () -> Unit = {
            val devices = listBondedDevices(this)
            when {
                devices.isEmpty() -> AppState.setStatus(
                    "No paired Bluetooth devices found — pair your ELM327 adapter in Android Bluetooth settings first",
                )
                devices.size == 1 -> lifecycleScope.launch { AppState.connectBluetooth(BluetoothSppTransport(devices.first())) }
                else -> bluetoothDeviceChoices = devices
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

    private fun exportFiles(files: List<com.suzukiscope.ui.DashboardViewModel.ExportFile>) {
        try {
            startActivity(ExportStore.openFolderIntent(this))
        } catch (_: android.content.ActivityNotFoundException) {
            // Some phones (e.g. Honor) ship without a file picker that can open a folder.
            android.widget.Toast.makeText(this, "Saved in Documents/SuzukiScope \u2014 open it with a file manager", android.widget.Toast.LENGTH_LONG).show()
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
        val file = java.io.File(dir, "suzukiscope-debug-${System.currentTimeMillis()}.txt").apply { writeText(report) }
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
