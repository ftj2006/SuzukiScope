package com.suzukiscope.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.suzukiscope.core.transport.WifiTransport

/**
 * Connection control used by androidApp: a single icon opens a dropdown to pick
 * Wi-Fi/Bluetooth/Simulated instead of one button per option, to keep the header compact.
 * Wi-Fi is a plain TCP socket everywhere; Bluetooth needs platform-specific device APIs, each
 * platform supplies its own callback. Also offers shortcuts into the OS Wi-Fi/Bluetooth
 * settings so the user can pick/pair a specific network or device, and an in-app dialog to
 * edit the ELM327 adapter's IP/port (defaults match the standard ELM327 Wi-Fi adapter).
 */
@Composable
fun ConnectionBar(
    status: String,
    onToggleConnection: () -> Unit,
    onViewLogs: () -> Unit = {},
    onSelectWifi: () -> Unit,
    onSelectBluetooth: () -> Unit,
    onUseSimulated: () -> Unit = {},
    onExit: (() -> Unit)? = null,
    showTestData: Boolean = true,
    onOpenWifiSettings: (() -> Unit)? = null,
    onOpenBluetoothSettings: (() -> Unit)? = null,
    wifiHost: String = WifiTransport.DEFAULT_HOST,
    wifiPort: Int = WifiTransport.DEFAULT_PORT,
    wifiLockedSsid: String? = null,
    onSaveWifiConfig: ((host: String, port: Int, lockedSsid: String?) -> Unit)? = null,
    currentSsid: String? = null,
    nearbySsids: List<String> = emptyList(),
    /** Called when the Wi-Fi settings dialog opens, e.g. to ask for the permission needed to read network names. */
    onWifiConfigOpened: () -> Unit = {},
    /** Interface in use and its state; when set it drives the chip, button and spinner instead of [status] text. */
    indicator: ConnectionIndicator? = null,
    /** Other buttons for the same row, placed at its end (the dashboard's record button and menu). */
    trailing: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var wifiConfigOpen by remember { mutableStateOf(false) }
    val isBusy = indicator?.let { it.phase == ConnectionPhase.CONNECTING }
        ?: (status.contains("Connecting", ignoreCase = true) || status.contains("initialising", ignoreCase = true))
    val isConnected = indicator?.let { it.kind != ConnectionKind.TEST_DATA && (it.phase == ConnectionPhase.CONNECTED || it.phase == ConnectionPhase.WAITING) }
        ?: (status.startsWith("Connected:") || status.contains("live data", ignoreCase = true) || status.startsWith("Waiting for Wi-Fi"))
    val hasError = indicator?.let { it.phase == ConnectionPhase.ERROR }
        ?: listOf("error", "failed", "lost", "unreachable", "timed out").any { status.contains(it, ignoreCase = true) }

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                FilledIconButton(onClick = onToggleConnection) {
                    // While connecting, the button cancels.
                    androidx.compose.material3.Icon(
                        when {
                            isBusy && indicator != null -> androidx.compose.material.icons.Icons.Filled.Close
                            isConnected -> androidx.compose.material.icons.Icons.Filled.Stop
                            else -> androidx.compose.material.icons.Icons.Filled.Power
                        },
                        contentDescription = when {
                            isBusy && indicator != null -> "Cancel connecting"
                            isConnected -> "Disconnect"
                            else -> "Connect"
                        },
                    )
                }
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(40.dp), strokeWidth = 2.dp)
                }
            }
            IconButton(onClick = { menuOpen = true }) {
                androidx.compose.material3.Icon(Icons.Outlined.Settings, contentDescription = "Connection settings")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Wi-Fi") }, onClick = { menuOpen = false; onSelectWifi() })
                DropdownMenuItem(text = { Text("Bluetooth") }, onClick = { menuOpen = false; onSelectBluetooth() })
                if (showTestData) {
                    DropdownMenuItem(text = { Text("Test Data") }, onClick = { menuOpen = false; onUseSimulated() })
                }
                if (onSaveWifiConfig != null || onOpenWifiSettings != null || onOpenBluetoothSettings != null) {
                    HorizontalDivider()
                }
                if (onSaveWifiConfig != null) {
                    DropdownMenuItem(
                        text = { Text("Wi-Fi settings") },
                        onClick = { menuOpen = false; wifiConfigOpen = true; onWifiConfigOpened() },
                    )
                }
                if (onOpenWifiSettings != null && onSaveWifiConfig == null) {
                    DropdownMenuItem(text = { Text("Wi-Fi settings") }, onClick = { menuOpen = false; onOpenWifiSettings() })
                }
                if (onOpenBluetoothSettings != null) {
                    DropdownMenuItem(text = { Text("Bluetooth settings") }, onClick = { menuOpen = false; onOpenBluetoothSettings() })
                }
                if (onExit != null) {
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Exit") }, onClick = { menuOpen = false; onExit() })
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            trailing()
        }
        // Second line, full width: which interface and its state, then the latest status text.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            if (indicator != null) {
                ConnectionChip(indicator, Modifier.padding(end = 8.dp).clickable { menuOpen = true })
            }
            // One line: a bracketed note ("Connected: Wi-Fi (turn on Location to see the network name)") moves into
            // an info pop-up instead of running the line off the screen.
            val (shortStatus, note) = splitStatusNote(status)
            Text(
                shortStatus,
                style = MaterialTheme.typography.bodySmall,
                // Secondary to the chip beside it; errors stay in the normal colour (and open the logs).
                color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = if (indicator == null) 8.dp else 0.dp)
                    .then(if (hasError) Modifier.clickable(onClick = onViewLogs) else Modifier),
            )
            if (note != null) {
                var noteOpen by remember { mutableStateOf(false) }
                InfoButton("About this status") { noteOpen = true }
                if (noteOpen) InfoPopup("Connection", note, onDismiss = { noteOpen = false })
            }
        }
    }

    if (wifiConfigOpen && onSaveWifiConfig != null) {
        var host by remember(wifiConfigOpen) { mutableStateOf(wifiHost) }
        var port by remember(wifiConfigOpen) { mutableStateOf(wifiPort.toString()) }
        var lockedSsid by remember(wifiConfigOpen) { mutableStateOf(wifiLockedSsid.orEmpty()) }
        AlertDialog(
            onDismissRequest = { wifiConfigOpen = false },
            title = { Text("Wi-Fi adapter address") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("IP address") }, singleLine = true)
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    OutlinedTextField(
                        value = lockedSsid,
                        onValueChange = { lockedSsid = it },
                        label = { Text("Adapter Wi-Fi network") },
                        singleLine = true,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    val choices = (listOfNotNull(currentSsid) + nearbySsids).distinct().take(6)
                    if (choices.isNotEmpty()) {
                        Text("Tap to choose:", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        choices.forEach { ssid ->
                            TextButton(onClick = { lockedSsid = ssid }) {
                                Text(if (ssid == currentSsid) "$ssid (current)" else ssid)
                            }
                        }
                    } else {
                        Text(
                            "Allow Location (and turn it on) to list nearby networks.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Text(
                        "Wi-Fi connects only while the phone is on this network. If it drops, the app waits and reconnects when it's back. Leave blank to lock to the network of the next successful connection.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (onOpenWifiSettings != null) {
                        TextButton(onClick = onOpenWifiSettings) { Text("Choose Wi-Fi network") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveWifiConfig(host, port.toIntOrNull() ?: WifiTransport.DEFAULT_PORT, lockedSsid.trim().ifBlank { null })
                    wifiConfigOpen = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { wifiConfigOpen = false }) { Text("Cancel") } },
        )
    }
}

/** "Connected: Wi-Fi (turn on Location to see the network name)" -> the status and, capitalised, its bracketed note. */
internal fun splitStatusNote(status: String): Pair<String, String?> {
    val match = Regex("^(.*\\S)\\s+\\(([^()]{20,})\\)$").find(status) ?: return status to null
    val note = match.groupValues[2].replaceFirstChar { it.uppercase() }
    return match.groupValues[1] to (if (note.endsWith(".")) note else "$note.")
}
