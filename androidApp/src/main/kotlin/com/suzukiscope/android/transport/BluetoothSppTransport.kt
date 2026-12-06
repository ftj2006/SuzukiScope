package com.suzukiscope.android.transport

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import com.suzukiscope.core.transport.Transport
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Classic Bluetooth RFCOMM (SPP) transport, ported from the Android APK's
 * android.service.device.bt.BTDevice: same well-known SPP UUID, same
 * createRfcommSocketToServiceRecord() call. No BLE — the original app never used it.
 */
class BluetoothSppTransport(
    private val device: BluetoothDevice,
) : Transport {
    override val name: String = "bt://${device.address}"
    override val label: String = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: device.address
    @Volatile private var socket: BluetoothSocket? = null

    // Every blocking socket call runs on the IO dispatcher: BluetoothSocket.connect() alone can block
    // for ~12 s, which froze the UI when the Connect button's coroutine ran it on the main thread.
    override suspend fun connect() = withContext(Dispatchers.IO) {
        // Only an optimisation; Android 12+ needs BLUETOOTH_SCAN for it, which the app doesn't need otherwise.
        try {
            BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery()
        } catch (_: SecurityException) {
        }
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        // Stored before connect() so disconnect() can close it, which aborts a connect in progress (cancel).
        socket = s
        s.connect()
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        runCatching { socket?.close() }
        socket = null
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val s = socket ?: throw IOException("Not connected")
        s.outputStream.write(bytes)
        s.outputStream.flush()
    }

    override suspend fun readUntil(terminator: Byte, timeoutMs: Long): ByteArray = withContext(Dispatchers.IO) {
        val s = socket ?: throw IOException("Not connected")
        val input = s.inputStream
        val buffer = ArrayList<Byte>()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (input.available() > 0) {
                val b = input.read()
                if (b == -1) break
                buffer.add(b.toByte())
                if (b.toByte() == terminator) break
            } else {
                delay(5)
            }
        }
        buffer.toByteArray()
    }

    override val isConnected: Boolean get() = socket?.isConnected == true
    override val minReplyMs: Long = 10

    companion object {
        /** Standard Serial Port Profile UUID, same constant used by the original app. */
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
