package com.suzukiscope.core.dtc

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One `1A xx` identification value a module returned (bytes after the `5A xx` echo). */
class ModuleIdentifier(val id: Int, val data: ByteArray) {
    val label: String get() = LABELS[id] ?: "1A %02X".format(id)

    /** Readable value: the text in it, a programming date, or hex; null when it is only padding. */
    val text: String?
        get() {
            if (data.all { it == 0.toByte() || it == 0xFF.toByte() }) return null
            if (id == 0x99) date()?.let { return it }
            val runs = Regex("[ -~]{3,}").findAll(data.map { (it.toInt() and 0xFF).toChar() }.joinToString(""))
                .map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
            return if (runs.isNotEmpty()) runs.joinToString(" · ") else data.joinToString(" ") { "%02X".format(it) }
        }

    // 20 19 04 24 = 2019-04-24 (BCD).
    private fun date(): String? {
        val digits = data.joinToString("") { "%02X".format(it) }.takeLast(8)
        if (digits.length < 8 || !digits.all(Char::isDigit)) return null
        val month = digits.substring(4, 6).toInt()
        val day = digits.substring(6, 8).toInt()
        if (month !in 1..12 || day !in 1..31) return null
        return "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
    }

    companion object {
        // Names for the identifiers the ZC33S modules answer (7 Dec 2026 ident sweep); the rest show as "1A xx".
        private val LABELS = mapOf(
            0x80 to "Identification block",
            0x8A to "Part number",
            0x8B to "Part number (2)",
            0x8C to "Part number (3)",
            0x8E to "Base part number",
            0x90 to "VIN",
            0x98 to "Programming tool",
            0x99 to "Programming date",
            0x9E to "Software",
            0x9F to "Software (2)",
        )
    }
}

/** A module's identification, or why it gave none. */
data class ModuleIdentity(val name: String, val address: Int, val identifiers: List<ModuleIdentifier>, val error: String? = null) {
    /** Only the identifiers that hold something readable. */
    val shown: List<Pair<String, String>> get() = identifiers.mapNotNull { id -> id.text?.let { id.label to it } }
}

/** Plain-text report for sharing. */
fun List<ModuleIdentity>.toReportText(header: String): String = buildString {
    appendLine(header)
    for (module in this@toReportText) {
        appendLine()
        appendLine("%s (0x%03X)".format(module.name, module.address))
        if (module.error != null) appendLine("  ${module.error}")
        for ((label, value) in module.shown) appendLine("  $label: $value")
    }
}.trimEnd()

/** One readable identification value, e.g. "Part number" to "33910-53S..". */
@Serializable
data class IdField(val label: String, val value: String)

/** A module's identification as kept on the phone for one car ([vin]), so it shows without reading it again. */
@Serializable
data class SavedModuleIds(
    val vin: String?,
    val name: String,
    val address: Int,
    val readAtMs: Long,
    val fields: List<IdField>,
    val error: String? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val listSerializer = ListSerializer(serializer())
        fun listToJson(list: List<SavedModuleIds>): String = json.encodeToString(listSerializer, list)
        fun listFromJson(text: String): List<SavedModuleIds> = json.decodeFromString(listSerializer, text)
    }
}

fun ModuleIdentity.toSaved(vin: String?, readAtMs: Long) =
    SavedModuleIds(vin, name, address, readAtMs, shown.map { (label, value) -> IdField(label, value) }, error)
