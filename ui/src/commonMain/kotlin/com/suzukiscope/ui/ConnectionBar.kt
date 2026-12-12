package com.suzukiscope.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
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

    val isWaiting = indicator?.phase == ConnectionPhase.WAITING || status.startsWith("Waiting for Wi-Fi")
    val (shortStatus, note) = splitStatusNote(status)

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectButton(indicator, isBusy, isConnected, hasError, onToggleConnection)
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    androidx.compose.material3.Icon(Icons.Outlined.Settings, contentDescription = "Connection settings")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // The connection's details live here rather than in a row of their own on the dashboard.
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 280.dp)) {
                        if (indicator != null) {
                            val kindName = indicator.kind.displayName()
                            Text(
                                // Test data's label is its kind's name, so don't say it twice.
                                if (indicator.label.equals(kindName, ignoreCase = true)) kindName else "$kindName \u00B7 ${indicator.label}",
                                style = MaterialTheme.typography.labelLarge,
                                color = indicator.color(),
                            )
                        }
                        // "Simulated data" only repeats a "Test data" heading; its other states still show.
                        if (!(indicator?.kind == ConnectionKind.TEST_DATA && shortStatus == "Simulated data")) {
                            Text(shortStatus, style = MaterialTheme.typography.bodySmall)
                        }
                        note?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    DropdownMenuItem(text = { Text("View connection log") }, onClick = { menuOpen = false; onViewLogs() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Wi-Fi") }, onClick = { menuOpen = false; onSelectWifi() })
                    DropdownMenuItem(text = { Text("Bluetooth") }, onClick = { menuOpen = false; onSelectBluetooth() })
                    if (showTestData) {
                        DropdownMenuItem(text = { Text("Test data") }, onClick = { menuOpen = false; onUseSimulated() })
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
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            trailing()
        }
        // Only when something needs attention (an error, a lost link, waiting for the adapter's Wi-Fi): one line in
        // words, which opens the connection log. When all is well the button says it and there's no row.
        if (hasError || isWaiting) {
            val color = if (hasError) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color(0xFFF9A825)
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onViewLogs).padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(16.dp).padding(end = 4.dp),
                )
                Text(shortStatus, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (wifiConfigOpen && onSaveWifiConfig != null) {
        var host by remember(wifiConfigOpen) { mutableStateOf(wifiHost) }
        var port by remember(wifiConfigOpen) { mutableStateOf(wifiPort.toString()) }
        var lockedSsid by remember(wifiConfigOpen) { mutableStateOf(wifiLockedSsid.orEmpty()) }
        var wifiInfoOpen by remember { mutableStateOf(false) }
        if (wifiInfoOpen) {
            InfoPopup(
                "Wi-Fi adapter",
                "Wi-Fi connects only while the phone is on the adapter's network. If it drops, the app waits and reconnects " +
                    "when it's back.\n\nLeave the network blank to lock to the one used by the next successful connection.",
            ) { wifiInfoOpen = false }
        }
        AlertDialog(
            onDismissRequest = { wifiConfigOpen = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Wi-Fi adapter", modifier = Modifier.weight(1f))
                    InfoButton("About the Wi-Fi adapter") { wifiInfoOpen = true }
                }
            },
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

/**
 * Connect / disconnect. It shows the interface chosen or in use (Wi-Fi, Bluetooth, test data) inside a ring in the
 * state's colour: grey while idle (so you can see what Connect will use), amber and spinning while connecting (when it
 * cancels), green when connected, red after an error. The plain power button only when no interface is chosen yet.
 */
@Composable
private fun ConnectButton(
    indicator: ConnectionIndicator?,
    isBusy: Boolean,
    isConnected: Boolean,
    hasError: Boolean,
    onClick: () -> Unit,
) {
    val description = when {
        isBusy -> "Cancel connecting"
        isConnected -> "Disconnect"
        else -> "Connect" + (indicator?.kind?.let { " (" + it.displayName() + ")" } ?: "")
    }
    val kindIcon = when (indicator?.kind) {
        ConnectionKind.BLUETOOTH -> Icons.Filled.Bluetooth
        ConnectionKind.WIFI -> Icons.Filled.Wifi
        ConnectionKind.TEST_DATA -> Icons.Filled.Science
        null -> null
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
        if (kindIcon == null) {
            FilledIconButton(onClick = onClick) {
                androidx.compose.material3.Icon(
                    if (isBusy) Icons.Filled.Close else if (isConnected) Icons.Filled.Stop else Icons.Filled.Power,
                    contentDescription = description,
                )
            }
            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(44.dp), strokeWidth = 2.dp)
        } else {
            val color = indicator!!.color()
            IconButton(
                onClick = onClick,
                modifier = Modifier.size(40.dp)
                    .background(color.copy(alpha = 0.15f), androidx.compose.foundation.shape.CircleShape)
                    .then(if (isBusy) Modifier else Modifier.border(2.dp, color, androidx.compose.foundation.shape.CircleShape)),
            ) {
                // While connecting, the in-between state: a cross to cancel inside the spinning ring.
                val idle = !isBusy && !isConnected && !hasError
                androidx.compose.material3.Icon(
                    if (isBusy) Icons.Filled.Close else kindIcon,
                    contentDescription = description,
                    // Idle, only the ring is grey; the icon stays readable.
                    tint = if (idle) androidx.compose.material3.MaterialTheme.colorScheme.onSurface else color,
                )
            }
            if (isBusy) CircularProgressIndicator(modifier = Modifier.size(44.dp), color = color, strokeWidth = 2.dp)
        }
    }
}

private fun ConnectionKind?.displayName() = when (this) {
    ConnectionKind.BLUETOOTH -> "Bluetooth"
    ConnectionKind.WIFI -> "Wi-Fi"
    ConnectionKind.TEST_DATA -> "Test data"
    null -> "No adapter"
}
