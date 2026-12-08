package com.suzukiscope.core.dtc

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One code found in a scan, with its Suzuki description and raw status byte when the module gave one. */
@Serializable
data class ScanCode(val code: String, val status: Int? = null, val description: String? = null)

/**
 * One module's part of a scan: its codes, or why it couldn't be read. [answered] is false when it stayed silent.
 * [readAtMs] is set when the module was read again on its own after the scan. [clearedAtMs] and [clearedCodes]
 * record a clear: the codes the module showed before it, while [codes] holds what was read back afterwards.
 */
@Serializable
data class ScanModule(
    val name: String,
    val codes: List<ScanCode>,
    val answered: Boolean,
    val error: String? = null,
    val readAtMs: Long? = null,
    val clearedAtMs: Long? = null,
    val clearedCodes: List<ScanCode> = emptyList(),
)

/**
 * A fault scan, stamped with time, VIN and odometer. A full scan reads every module in one go; reading one module
 * afterwards replaces just that module's entry. [partial] marks a report started by a single read, with no full
 * scan behind it, so it isn't used to tell new codes from old.
 */
@Serializable
data class DtcScanReport(
    val timeMs: Long,
    val vin: String? = null,
    val odometerKm: Int? = null,
    val modules: List<ScanModule>,
    val partial: Boolean = false,
) {
    val totalCodes: Int get() = modules.sumOf { it.codes.size }

    /** This report with [module] in place of the entry of the same name, or added at the end. */
    fun withModule(module: ScanModule): DtcScanReport {
        val at = modules.indexOfFirst { it.name == module.name }
        return copy(modules = if (at < 0) modules + module else modules.toMutableList().apply { set(at, module) })
    }

    /** Module-and-code keys, so two scans can be compared. */
    fun codeKeys(): Set<String> = modules.flatMap { m -> m.codes.map { "${m.name}|${it.code}" } }.toSet()

    /**
     * Plain-text report for sharing, e.g. with a garage; [time] is the scan time already formatted. [ids] adds each
     * module's part and software numbers under it.
     */
    fun toText(time: String, formatTime: (Long) -> String = { it.toString() }, ids: List<SavedModuleIds> = emptyList()): String = buildString {
        appendLine(if (partial) "SuzukiScope fault read (not a full scan)" else "SuzukiScope fault scan")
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
                } + (module.readAtMs?.let { " (read again ${formatTime(it)})" } ?: ""),
            )
            module.clearedAtMs?.let { at ->
                appendLine("  Cleared ${formatTime(at)}; before that it showed: " + module.clearedCodes.joinToString(" ") { it.code }.ifEmpty { "no codes" })
            }
            for (code in module.codes) {
                append("  ${code.code}  ${code.description ?: "No description in the Suzuki list"}")
                code.status?.let { append(" - ${plainDtcStatus(it)}") }
                appendLine()
            }
            ids.firstOrNull { it.name == module.name }?.let { saved ->
                saved.error?.let { appendLine("  Identity: $it") }
                for (field in saved.fields) appendLine("  ${field.label}: ${field.value}")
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
