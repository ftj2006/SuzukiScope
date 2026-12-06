package com.suzukiscope.ui

fun displayUnit(unit: String): String = when (unit) {
    "percent", "%" -> "%"
    "A" -> "A"
    "G" -> "g"
    "bar" -> "bar"
    "days" -> "days"
    "volt" -> "V"
    "celsius" -> "°C"
    "kpa" -> "kPa"
    "mpa" -> "MPa"
    "km" -> "km"
    "km/h", "kmh" -> "km/h"
    "m" -> "m"
    "mA" -> "mA"
    "mbar" -> "mbar"
    "mm" -> "mm"
    "rpm" -> "rpm"
    "g" -> "g"
    "degreeAngle" -> "°"
    "degreeS" -> "°/s"
    "degreeCrankAngle" -> "° crank angle"
    "gPerS" -> "g/s"
    "msec" -> "ms"
    "mVolt" -> "mV"
    "Wm2" -> "W/m²"
    "kmL" -> "km/L"
    "lMin" -> "L/min"
    "tireBar" -> "bar"
    "Nm" -> "N·m"
    "ms2" -> "m/s²"
    "state", "code", "raw" -> ""
    else -> unit
}

/** Short names for text-row chips (phone and Android Auto), so more fields fit on the one line. */
private val CHIP_LABELS = mapOf(
    "Engine RPM" to "RPM",
    "Oil Temperature" to "Oil",
    "Water Temperature" to "Water",
    "Boost (absolute)" to "Boost abs",
    "Boost (relative)" to "Boost",
    "Throttle Position" to "TPS",
    "Battery Voltage" to "Batt",
    "Power reduction" to "Power",
    "Power reduction (long-term)" to "Power LT",
    "Fuel trim short-term (OBD)" to "STFT",
    "Fuel trim long-term (OBD)" to "LTFT",
    "Short term fuel trim" to "STFT",
    "Long term fuel trim" to "LTFT",
    "Total fuel trim" to "Total trim",
    "Throttle plate (actual)" to "Throttle",
    "Accelerator pedal" to "Pedal",
    "Throttle target" to "Thr target",
    "Intake air temperature" to "IAT",
    "Lateral G" to "Lat G",
    "Longitudinal G" to "Long G",
)

fun chipLabel(label: String): String =
    CHIP_LABELS[label] ?: label.substringBefore(" (").let { if (it.length > 12) it.take(11) + "\u2026" else it }

/** The field's own short name when set, otherwise one derived from its label. */
fun compactLabel(field: com.suzukiscope.core.field.FieldDefinition): String =
    field.shortName?.takeIf { it.isNotBlank() } ?: chipLabel(field.label)

/** One text-row entry with the label inline: "Gear: 5", "Oil: 24°C", "Boost: 0.01 bar"; a dash when there's no reading. */
/** Just the value and unit of a text-row entry: "24°C", "0.01 bar", or a dash with no reading. */
fun chipValue(unit: String, value: Double?, decimals: Int?, available: Boolean = true): String {
    val shownUnit = displayUnit(unit)
    val number = if (value != null && available) formatValue(value, decimals) else "\u2013"
    return when {
        shownUnit.isBlank() -> number
        shownUnit.startsWith("\u00B0") || shownUnit == "%" -> number + shownUnit
        else -> "$number $shownUnit"
    }
}

fun chipText(field: com.suzukiscope.core.field.FieldDefinition, value: Double?, available: Boolean = true): String =
    chipText(compactLabel(field), field.unit, value, field.decimals, available, labelIsShort = true)

fun chipText(label: String, unit: String, value: Double?, decimals: Int?, available: Boolean = true, labelIsShort: Boolean = false): String =
    "${if (labelIsShort) label else chipLabel(label)}: ${chipValue(unit, value, decimals, available)}"

/**
 * Centre of a dial's empty gap, in degrees clockwise from 3 o'clock, when that gap isn't at the bottom
 * (e.g. the boost gauge, whose scale runs from 6 o'clock round to 3 o'clock, leaves the bottom-right empty).
 * There the Peak text goes in the gap instead of under the value, where the scale's own numbers sit.
 * Null for an ordinary dial with its gap at the bottom.
 */
fun gaugeGapAngleDeg(startAngleDeg: Float, sweepDeg: Float = 270f): Float? {
    val gap = ((startAngleDeg + sweepDeg + (360f - sweepDeg) / 2f) % 360f + 360f) % 360f
    return gap.takeIf { kotlin.math.abs(it - 90f) > 20f }
}

