package com.suzukiscope.probe

import com.suzukiscope.core.ecu.KnownModule
import com.suzukiscope.core.session.Elm327LiveDataSource
import java.io.File

/**
 * Maps which diagnostic services a module accepts, without writing anything:
 * - write-type services are sent as the bare service byte (no identifier, no data), so there is nothing to
 *   write; the negative reply code still says whether the service exists (11 = no; 12/13 = yes but wrong
 *   format; 33 = yes but locked),
 * - security access only asks for seeds (odd sub-functions); no key is ever sent, so no lock-out counter runs,
 * - session changes skip the programming sessions (02, 85) and return to the default session after each one.
 */
private val PROBES = listOf(
    "3E" to "tester present (bare)", "3E00" to "tester present", "3E01" to "tester present (response wanted)",
    "1001" to "session 01 (UDS default)", "1003" to "session 03 (UDS extended)",
    "1081" to "session 81 (KWP default)", "1083" to "session 83", "1086" to "session 86", "1087" to "session 87",
    "1089" to "session 89", "1090" to "session 90", "1092" to "session 92 (KWP extended)", "10C0" to "session C0",
    "10FA" to "session FA", "10FB" to "session FB",
    "2701" to "seed level 01", "2703" to "seed level 03", "2705" to "seed level 05", "2707" to "seed level 07",
    "2709" to "seed level 09", "2711" to "seed level 11", "2741" to "seed level 41", "2761" to "seed level 61",
    "22F190" to "read VIN DID", "22F187" to "read part number DID", "2201A0" to "read DID 01A0",
    "1800FF00" to "read DTCs (KWP)", "1902FF" to "read DTCs (UDS)", "17FF00" to "read DTC status",
    "23" to "read memory (bare)", "3B" to "write local id (bare)", "2E" to "write DID (bare)",
    "2F" to "IO control by DID (bare)", "30" to "IO control by local id (bare)", "31" to "routine (bare)", "3D" to "write memory (bare)",
    "34" to "request download (bare)", "35" to "request upload (bare)", "3A" to "SZ? 3A (bare)",
    "38" to "routine by address (bare)", "2C" to "define id (bare)", "AA" to "periodic read (bare)",
)

private val NRC = mapOf(
    "10" to "general reject", "11" to "service not supported", "12" to "sub-function not supported",
    "13" to "wrong length/format", "22" to "conditions not correct", "24" to "sequence error",
    "31" to "out of range", "33" to "security access denied", "35" to "invalid key", "36" to "too many attempts",
    "37" to "time delay not expired", "78" to "pending", "7E" to "not supported in this session",
    "7F" to "service not supported in this session",
)

suspend fun services(source: Elm327LiveDataSource, modules: List<KnownModule>, runDir: File, log: (String) -> Unit = ::println) {
    val out = StringBuilder()
    for (module in modules) {
        val header = "== ${module.short} (%03X)".format(module.canId)
        log(header); out.appendLine(header)
        source.client.configureCan(module.canId)
        try {
            for ((hex, label) in PROBES) {
                val reply = runCatching { source.client.sendCommand(hex, 2000) }.getOrElse { "error: ${it.message}" }
                val clean = reply.replace(" ", "").replace("\r", " ").trim()
                val nrc = Regex("7F[0-9A-F]{2}([0-9A-F]{2})").find(clean)?.groupValues?.get(1)
                val meaning = when {
                    clean.isEmpty() || clean.contains("NODATA") -> "no reply"
                    nrc != null -> "NRC $nrc ${NRC[nrc] ?: ""}"
                    else -> "POSITIVE"
                }
                val line = "%-10s %-32s %-40s %s".format(hex, label, clean.take(40), meaning)
                log(line); out.appendLine(line)
                if (hex.startsWith("10") && meaning == "POSITIVE") {
                    // Back to the default session before the next probe.
                    val back = runCatching { source.client.sendCommand("1081", 2000) }.getOrDefault("")
                    val back2 = runCatching { source.client.sendCommand("1001", 2000) }.getOrDefault("")
                    val l = "           back to default: 1081 -> $back, 1001 -> $back2"
                    log(l); out.appendLine(l)
                }
            }
        } finally {
            source.resetBusState()
        }
    }
    File(runDir, "services.txt").writeText(out.toString())
}
