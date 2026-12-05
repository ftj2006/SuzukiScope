package com.suzukiscope.probe

import com.suzukiscope.core.elm327.Elm327Client
import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.transport.WifiTransport
import java.io.File

/**
 * Passive bus capture: ELM327 monitor-all (ATMA) in silent mode, so the adapter neither sends
 * frames nor acknowledges them. Writes "elapsed_ms ID data" lines to bus.log until [shouldStop].
 */
suspend fun listen(
    host: String,
    port: Int,
    runDir: File,
    maxMs: Long,
    shouldStop: () -> Boolean,
    /** "ID/MASK" in hex, e.g. 300/700 for 0x300-0x3FF; null captures everything. */
    filter: String? = null,
    log: (String) -> Unit = ::println,
) {
    val transport = WifiTransport(host, port)
    val client = Elm327Client(transport)
    client.connect()
    try {
        client.reset()
        client.initProtocol(Elm327Protocol.CAN_11BIT_500K)
        val filterCommands = filter?.split('/')?.let { (id, mask) -> listOf("ATCF$id", "ATCM$mask") }.orEmpty()
        for (setting in listOf("ATCSM1", "ATH1", "ATS1", "ATCAF0", "ATAL") + filterCommands) {
            log("  $setting: ${client.sendCommand(setting)}")
        }
        val out = File(runDir, "bus.log").bufferedWriter()
        var frames = 0
        var restarts = 0
        val start = System.currentTimeMillis()
        out.use {
            transport.write("ATMA\r".encodeToByteArray())
            log("Listening (silent). Frames are counted below.")
            var lastReport = start
            var lastFrame = start
            while (!shouldStop() && System.currentTimeMillis() - start < maxMs) {
                val line = try {
                    transport.readUntil('\r'.code.toByte(), 1000).decodeToString().trim()
                } catch (e: java.net.SocketTimeoutException) {
                    ""
                }
                val now = System.currentTimeMillis()
                if (line.isEmpty() && now - lastFrame > 1500) {
                    // An overflow ends with a bare prompt and no line break: stop, drain and start again.
                    transport.write("\r".encodeToByteArray())
                    runCatching { transport.readUntil('>'.code.toByte(), 500) }
                    out.write("${now - start} RESTART idle\n")
                    restarts++
                    transport.write("ATMA\r".encodeToByteArray())
                    lastFrame = now
                }
                if (line.isNotEmpty()) lastFrame = now
                when {
                    line.isEmpty() -> {}
                    line.contains(">") || line.contains("BUFFER FULL") || line.contains("STOPPED") -> {
                        // The adapter stopped monitoring (its buffer overflowed): note it and start again.
                        out.write("${now - start} RESTART $line\n")
                        restarts++
                        transport.write("ATMA\r".encodeToByteArray())
                    }
                    line == "ATMA" -> {}
                    else -> {
                        out.write("${now - start} $line\n")
                        frames++
                    }
                }
                if (now - lastReport >= 5000) {
                    log("  ${(now - start) / 1000} s: $frames frames${if (restarts > 0) ", $restarts restarts" else ""}")
                    lastReport = now
                }
            }
        }
        // Any character stops monitoring; then wait for the prompt.
        transport.write("\r".encodeToByteArray())
        runCatching { transport.readUntil('>'.code.toByte(), 2000) }
        log("Captured $frames frames in ${(System.currentTimeMillis() - start) / 1000} s ($restarts restarts).")
    } finally {
        runCatching { client.disconnect() }
    }
}
