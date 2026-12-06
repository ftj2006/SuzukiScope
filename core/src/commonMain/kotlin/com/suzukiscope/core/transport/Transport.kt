package com.suzukiscope.core.transport

/**
 * Abstraction over the physical link to an OBD adapter (ELM327 over Bluetooth SPP/BLE/USB/Wi-Fi,
 * or a direct FTDI/PassThru adapter). Platform modules provide `actual`-style implementations.
 */
interface Transport {
    val name: String
    /** Human-readable adapter name for the UI (e.g. the Bluetooth device name); defaults to [name]. */
    val label: String get() = name
    suspend fun connect()
    suspend fun disconnect()
    suspend fun write(bytes: ByteArray)
    /** Reads until [terminator] is seen (e.g. ELM327 '>' prompt) or the transport times out. */
    suspend fun readUntil(terminator: Byte, timeoutMs: Long = 2000): ByteArray
    val isConnected: Boolean
    /** A reply arriving faster than this was already buffered, so it can't answer the request just sent. */
    val minReplyMs: Long get() = 0
}

/** In-memory transport for unit tests / UI previews, without any real hardware. */
class LoopbackTransport(private val responder: (ByteArray) -> ByteArray) : Transport {
    override val name: String = "loopback"
    private var connected = false
    private var lastResponse: ByteArray = ByteArray(0)

    override suspend fun connect() { connected = true }
    override suspend fun disconnect() { connected = false }
    override suspend fun write(bytes: ByteArray) { lastResponse = responder(bytes) }
    override suspend fun readUntil(terminator: Byte, timeoutMs: Long): ByteArray = lastResponse
    override val isConnected: Boolean get() = connected
}
