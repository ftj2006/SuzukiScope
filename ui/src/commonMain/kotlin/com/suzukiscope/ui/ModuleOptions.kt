package com.suzukiscope.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CarRepair
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DeviceHub
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.ui.graphics.vector.ImageVector
import com.suzukiscope.core.elm327.busProtocol
import com.suzukiscope.core.field.FieldDefinition

/** Friendly names for the module id prefixes seen in the field catalog (see reference/extract_fields.py). */
private val friendlyModuleNames = mapOf(
    "4wd" to "4WD",
    "abs" to "ABS / Brakes",
    "adm" to "ADM (Auto Distance)",
    "alc" to "ALC (Auto Light Control)",
    "at" to "Automatic Transmission",
    "bcm" to "Body Control Module",
    "bmu" to "Battery Management",
    "csw" to "Lighting / Turn Signal Switch",
    "dcbs" to "Combined Brake System",
    "ecall" to "eCall",
    "engine" to "Engine",
    "hvac" to "Climate Control (HVAC)",
    "ipc" to "Instrument Cluster",
    "isg" to "Idle Stop/Start (ISG)",
    "mfl" to "Steering Wheel Controls",
    "motoengine" to "Motorcycle Engine",
    "powertrain" to "Powertrain",
    "ps" to "Power Steering",
    "renaultdiesel" to "Diesel Engine",
    "tpms" to "Tyre Pressure (TPMS)",
)

private val moduleIndicators = mapOf(
    "4wd" to "4WD", "abs" to "ABS", "adm" to "ADM", "alc" to "ALC", "at" to "AT",
    "bcm" to "BCM", "bmu" to "BMU", "csw" to "CSW", "dcbs" to "DCBS", "ecall" to "eCall",
    "engine" to "Engine", "hvac" to "HVAC", "ipc" to "IPC", "isg" to "ISG", "mfl" to "MFL",
    "motoengine" to "Moto", "powertrain" to "Powertrain", "ps" to "PS", "renaultdiesel" to "Diesel",
    "tpms" to "TPMS",
)

fun fieldModuleName(field: FieldDefinition): String {
    val prefix = field.id.substringBefore('.')
    return friendlyModuleNames[prefix] ?: moduleIndicators[prefix] ?: prefix.uppercase()
}

/** Short upper-case tag for the config row's module pill: ENG, ABS, BCM, IPC... */
fun fieldModuleTag(field: FieldDefinition): String = when (val prefix = field.id.substringBefore('.')) {
    "engine" -> "ENG"
    "powertrain" -> "PWR"
    "motoengine" -> "MOTO"
    "renaultdiesel" -> "DSL"
    else -> (moduleIndicators[prefix] ?: prefix).uppercase()
}

/** Which read a field comes from, as shown on the config row: the tag (ENG1, BCM2...) and a plain-English description. */
data class TableTag(val tag: String, val description: String, val isMainTable: Boolean)

/**
 * Names every distinct read (address + service + table) by its module tag and a number: all engine tables count up
 * ENG1, ENG2... with ENG1 the one most fields use (engine `21 00`, the fast table). Numbers count only the reads on the
 * same bus (a car is on one), and a module with a single read there gets no number (BCM, not BCM1). Fields with the
 * same tag share one read per cycle; each different tag that is in use adds a read.
 */
fun tableTags(fields: List<FieldDefinition>): Map<String, TableTag> {
    data class Key(val address: Int, val mode: Int, val params: List<Int>)
    fun key(f: FieldDefinition) = f.request.let { Key(it.targetAddress, it.mode, it.params) }
    val result = HashMap<String, TableTag>()
    for ((moduleAndBus, group) in fields.filterNot { it.isAppItem }.groupBy { it.id.substringBefore('.') to it.busProtocol }) {
        val prefix = moduleAndBus.first
        val counts = group.groupingBy(::key).eachCount()
        val ordered = counts.keys.sortedWith(
            compareByDescending<Key> { counts.getValue(it) }.thenBy { it.address }.thenBy { it.mode }.thenBy { it.params.joinToString(",") },
        )
        // The most-used table first; the rest in address / table order so the numbers stay put between versions.
        val rest = ordered.drop(1).sortedWith(compareBy<Key> { it.address }.thenBy { it.mode }.thenBy { it.params.joinToString(",") })
        val numbered = listOfNotNull(ordered.firstOrNull()) + rest
        val base = group.first().let(::fieldModuleTag)
        val moduleName = group.first().let(::fieldModuleName)
        for (f in group) {
            val k = key(f)
            val n = numbered.indexOf(k) + 1
            val tag = if (numbered.size == 1) base else base + n
            val table = "%02X %s".format(k.mode, k.params.joinToString(" ") { "%02X".format(it) }).trim()
            val main = prefix == "engine" && n == 1
            val description = if (main) {
                "$tag: $moduleName table $table (address 0x%X). The main fast table: most dashboard fields come from it, so adding more of them costs nothing.".format(k.address)
            } else {
                "$tag: $moduleName table $table (address 0x%X). Fields with the same tag share one read. Each different tag in use adds one read to every cycle (roughly 100-200 ms), so gauges update more slowly.".format(k.address)
            }
            result[f.id] = TableTag(tag, description, main)
        }
    }
    return result
}

fun fieldModuleIcon(field: FieldDefinition): ImageVector = when (field.id.substringBefore('.')) {
    "4wd" -> Icons.Outlined.DirectionsCar
    "abs", "dcbs" -> Icons.Outlined.CarRepair
    "adm", "powertrain" -> Icons.Outlined.DeviceHub
    "alc", "csw" -> Icons.Outlined.LightMode
    "at", "ps", "mfl" -> Icons.Outlined.Tune
    "bcm" -> Icons.Outlined.Memory
    "bmu" -> Icons.Outlined.BatteryChargingFull
    "ecall" -> Icons.Outlined.PhoneInTalk
    "engine", "renaultdiesel" -> Icons.Outlined.Settings
    "hvac" -> Icons.Outlined.Thermostat
    "ipc" -> Icons.Outlined.Dashboard
    "isg" -> Icons.Outlined.PowerSettingsNew
    "motoengine" -> Icons.Outlined.TwoWheeler
    "tpms" -> Icons.Outlined.CarRepair
    else -> Icons.Outlined.DeviceHub
}

/** A module selectable on the DTC screen \u2014 [isCan] picks CAN-UDS (0/0 byte framing) vs
 * KWP2000 K-Line (3/1 byte framing) when reading/clearing codes. */
data class ModuleOption(
    val label: String,
    val targetAddress: Int,
    val isFunctionalAddress: Boolean,
    val isCan: Boolean,
)

/** Distinct modules seen across the loaded fields, for the DTC module picker. */
fun moduleOptionsFrom(fields: List<FieldDefinition>): List<ModuleOption> =
    fields
        .filterNot { it.isAppItem }
        .map { it.id.substringBefore('.') }
        .distinct()
        .map { prefix ->
            val field = fields.first { it.id.substringBefore('.') == prefix }
            ModuleOption(
                label = friendlyModuleNames[prefix] ?: prefix.replaceFirstChar { c -> c.uppercase() },
                targetAddress = field.request.targetAddress,
                isFunctionalAddress = field.request.isFunctionalAddress,
                isCan = field.request.responsePrefixBytes == 0 && field.request.responseSuffixBytes == 0,
            )
        }
        .sortedBy { it.label }

/**
 * The [listed] modules with no sign yet of being in this car: not in the [shown] scan, and never answered in an earlier
 * scan of the same [vin]. The engine always counts as there, and [silent] ones have been tried (they're only listed on request).
 */
internal fun neverReadModules(
    listed: List<ModuleOption>,
    shown: com.suzukiscope.core.dtc.DtcScanReport?,
    history: List<com.suzukiscope.core.dtc.DtcScanReport>,
    vin: String?,
    silent: Set<String>,
): List<ModuleOption> {
    val seen = shown?.modules.orEmpty().mapTo(HashSet()) { it.name }
    history.filter { it.vin == vin }.forEach { report -> report.modules.filter { it.answered }.mapTo(seen) { it.name } }
    return listed.filter { it != DtcViewModel.ENGINE && it.label !in seen && DtcViewModel.moduleKey(it) !in silent }
}
