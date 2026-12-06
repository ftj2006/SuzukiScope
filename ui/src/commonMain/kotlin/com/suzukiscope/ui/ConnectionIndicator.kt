package com.suzukiscope.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

enum class ConnectionKind { BLUETOOTH, WIFI, TEST_DATA }

enum class ConnectionPhase { IDLE, CONNECTING, WAITING, CONNECTED, ERROR }

/**
 * Which interface is in use (or, when idle, which one Connect will use) and its state, for the
 * connection chip. [label] is the adapter's name, e.g. the Bluetooth device name or Wi-Fi network.
 */
data class ConnectionIndicator(
    val kind: ConnectionKind?,
    val label: String,
    val phase: ConnectionPhase,
) {
    companion object {
        val NONE = ConnectionIndicator(null, "No adapter", ConnectionPhase.IDLE)
    }
}

/** Short glyph for the interface: Bluetooth rune, Wi-Fi, or T for test data. */
fun ConnectionKind?.glyph(): String = when (this) {
    ConnectionKind.BLUETOOTH -> "ᛒ"
    ConnectionKind.WIFI -> "Wi-Fi"
    ConnectionKind.TEST_DATA -> "T"
    null -> "–"
}

private val Green = Color(0xFF2E7D32)
private val Amber = Color(0xFFF9A825)
private val Red = Color(0xFFC62828)
private val Grey = Color(0xFF757575)
private val Blue = Color(0xFF1565C0)

fun ConnectionIndicator.color(): Color = when (phase) {
    ConnectionPhase.CONNECTED -> if (kind == ConnectionKind.TEST_DATA) Blue else Green
    ConnectionPhase.CONNECTING, ConnectionPhase.WAITING -> Amber
    ConnectionPhase.ERROR -> Red
    ConnectionPhase.IDLE -> Grey
}

/** Coloured chip: status dot (spinner while connecting), interface glyph and adapter name. */
@Composable
fun ConnectionChip(indicator: ConnectionIndicator, modifier: Modifier = Modifier) {
    val color = indicator.color()
    Row(
        modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
            if (indicator.phase == ConnectionPhase.CONNECTING) {
                CircularProgressIndicator(Modifier.size(10.dp), color = color, strokeWidth = 2.dp)
            } else {
                Box(Modifier.size(10.dp).background(color, CircleShape))
            }
        }
        val icon = when (indicator.kind) {
            ConnectionKind.BLUETOOTH -> Icons.Filled.Bluetooth
            ConnectionKind.WIFI -> Icons.Filled.Wifi
            ConnectionKind.TEST_DATA -> Icons.Filled.Science
            null -> null
        }
        if (icon != null) {
            androidx.compose.material3.Icon(icon, contentDescription = indicator.kind?.name, tint = color, modifier = Modifier.size(18.dp))
        } else {
            Text(indicator.kind.glyph(), style = MaterialTheme.typography.labelLarge, color = color)
        }
        Text(
            indicator.label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}
