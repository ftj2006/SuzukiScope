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
