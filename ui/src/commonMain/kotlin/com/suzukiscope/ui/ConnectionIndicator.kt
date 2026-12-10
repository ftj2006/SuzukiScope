package com.suzukiscope.ui

import androidx.compose.ui.graphics.Color

enum class ConnectionKind { BLUETOOTH, WIFI, TEST_DATA }

enum class ConnectionPhase { IDLE, CONNECTING, WAITING, CONNECTED, ERROR }

/**
 * Which interface is in use (or, when idle, which one Connect will use) and its state, for the
 * connect button and the settings menu. [label] is the adapter's name, e.g. the Bluetooth device name or Wi-Fi network.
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
