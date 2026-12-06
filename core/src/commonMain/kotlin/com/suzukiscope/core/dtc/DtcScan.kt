package com.suzukiscope.core.dtc

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One code found in a scan, with its Suzuki description and raw status byte when the module gave one. */
@Serializable
data class ScanCode(val code: String, val status: Int? = null, val description: String? = null)

/** One module's part of a scan: its codes, or why it couldn't be read. [answered] is false when it stayed silent. */
@Serializable
data class ScanModule(val name: String, val codes: List<ScanCode>, val answered: Boolean, val error: String? = null)

/** A whole-car fault scan: every module read in one go, stamped with time, VIN and odometer. */
@Serializable
data class DtcScanReport(
    val timeMs: Long,
    val vin: String? = null,
    val odometerKm: Int? = null,
    val modules: List<ScanModule>,
) {
    val totalCodes: Int get() = modules.sumOf { it.codes.size }

    /** Module-and-code keys, so two scans can be compared. */
    fun codeKeys(): Set<String> = modules.flatMap { m -> m.codes.map { "${m.name}|${it.code}" } }.toSet()

    /** Plain-text report for sharing, e.g. with a garage; [time] is the scan time already formatted. */
    fun toText(time: String): String = buildString {
        appendLine("SuzukiScope fault scan")
        appendLine("Date: $time")
        vin?.let { appendLine("VIN: $it") }
        odometerKm?.let { appendLine("Odometer: %,d km".format(it)) }
        appendLine("Total: $totalCodes code(s)")
        for (module in modules) {
            appendLine()
            appendLine(
                module.name + ": " + when {
                    !module.answered -> "didn't answer" + (module.error?.let { " ($it)" } ?: "")
                    module.error != null -> module.error
                    module.codes.isEmpty() -> "no codes"
                    else -> "${module.codes.size} code(s)"
                },
            )
            for (code in module.codes) {
                append("  ${code.code}  ${code.description ?: "No description in the Suzuki list"}")
                code.status?.let { append(" - ${plainDtcStatus(it)}") }
                appendLine()
            }
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val listSerializer = ListSerializer(serializer())
        fun listToJson(reports: List<DtcScanReport>): String = json.encodeToString(listSerializer, reports)
        fun listFromJson(text: String): List<DtcScanReport> = json.decodeFromString(listSerializer, text)
    }
}

/** KWP2000 statusOfDTC in plain words: "Present now, check-engine light on". */
fun plainDtcStatus(status: Int): String {
    val state = when ((status shr 5) and 0x03) {
        3 -> "present now"
        2 -> "intermittent"
        1 -> "stored, not present now"
        else -> "not currently detected"
    }
    val lamp = if (status and 0x80 != 0) ", warning light on" else ""
    return state.replaceFirstChar { it.uppercase() } + lamp
}
