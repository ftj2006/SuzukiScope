package com.suzukiscope.ui

import com.suzukiscope.core.field.FieldDefinition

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
    "Power reduction" to "Power loss",
    "Power (estimated)" to "Est power",
    "Power reduction (long-term)" to "Loss LT",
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
    "Intake air temperature (B)" to "IAT",
    "Outside temperature" to "Outside",
    "Fuel in tank" to "Fuel",
    "Timing advance" to "Timing",
    "Mass air flow" to "Air flow",
    "Longitudinal G" to "Long G",
    "Gearbox oil temperature" to "Gbox oil",
    "Converter slip" to "Slip",
    "Lever position" to "Lever",
    "Gearbox torque (estimated)" to "Torque~",
)

fun chipLabel(label: String): String =
    CHIP_LABELS[label] ?: label.substringBefore(" (").let { if (it.length > 12) it.take(11) + "\u2026" else it }

/** The field's own short name when set, otherwise one derived from its label. */
fun compactLabel(field: com.suzukiscope.core.field.FieldDefinition): String =
    field.shortName?.takeIf { it.isNotBlank() } ?: chipLabel(field.label)

/** One text-row entry with the label inline: "Gear: 5", "Oil: 24°C", "Boost: 0.01 bar"; a dash when there's no reading. */
/** Just the value and unit of a text-row entry: "24°C", "0.01 bar", or a dash with no reading. */
fun chipValue(unit: String, value: Double?, decimals: Int?, available: Boolean = true, text: ((Double) -> String)? = null): String {
    val shownUnit = displayUnit(unit)
    val number = if (value != null && available) text?.invoke(value) ?: formatValue(value, decimals) else "\u2013"
    return when {
        shownUnit.isBlank() -> number
        shownUnit.startsWith("\u00B0") || shownUnit == "%" -> number + shownUnit
        else -> "$number $shownUnit"
    }
}

/** Which limit a field's reading is past, or null: the same cold/warning/critical rule the dials use to colour their value. */
fun limitLevelOf(field: com.suzukiscope.core.field.FieldDefinition, value: Double?, available: Boolean = true): LimitLevel? = when {
    value == null || !available -> null
    field.criticalThreshold != null && value >= field.criticalThreshold!! -> LimitLevel.CRITICAL
    field.warningThreshold != null && value >= field.warningThreshold!! -> LimitLevel.WARNING
    field.coldThreshold != null && value < field.coldThreshold!! -> LimitLevel.COLD
    else -> null
}

fun chipText(field: com.suzukiscope.core.field.FieldDefinition, value: Double?, available: Boolean = true): String =
    if (field.isClock) ClockText.line() else chipText(compactLabel(field), field.unit, value, field.decimals, available, labelIsShort = true, text = { valueText(field, it) })

fun chipText(
    label: String, unit: String, value: Double?, decimals: Int?, available: Boolean = true, labelIsShort: Boolean = false,
    text: ((Double) -> String)? = null,
): String =
    "${if (labelIsShort) label else chipLabel(label)}: ${chipValue(unit, value, decimals, available, text)}"

/** A field's reading as text: "R", "P" or "N" on an automatic's gear, otherwise the number. */
fun valueText(field: com.suzukiscope.core.field.FieldDefinition, value: Double): String =
    (if (field.decode.automaticGearSkipBytes != null) com.suzukiscope.core.field.FieldCodec.gearText(value) else null)
        ?: field.decode.valueLabels?.get(value.toInt())
        ?: formatValue(value, field.decimals)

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



/** One mark on a numbered dial: thick and labelled (or thick and bare) when [major], otherwise a small tick. */
data class DialTick(val value: Double, val major: Boolean, val label: String?) {
    /** On the below-zero side, which is drawn smaller than the boost side. */
    val vacuum: Boolean get() = value < -1e-9
}

/**
 * The marks of a numbered boost-style dial, laid out like a real gauge: the boost side is numbered every [major]
 * (0, 0.5, 1.0...), the vacuum side every [vacuumMajor] as plain magnitudes (0.2, 0.4...), with small ticks every
 * [minor] in between. The end of the vacuum side is numbered too (1.0).
 */
fun dialTicks(min: Double, max: Double, major: Double, minor: Double?, vacuumMajor: Double?, labelDivisor: Double = 1.0): List<DialTick> {
    val out = ArrayList<DialTick>()
    var v = if (min < 0) 0.0 else kotlin.math.ceil(min / major - 1e-9) * major
    while (v <= max + 1e-6) {
        val shown = v / labelDivisor
        val text = when {
            kotlin.math.abs(v) < 1e-9 -> "0"
            labelDivisor != 1.0 && kotlin.math.abs(shown - Math.rint(shown)) < 1e-6 -> Math.rint(shown).toLong().toString()
            else -> "%.1f".format(shown)
        }
        out += DialTick(v, true, text)
        v += major
    }
    if (min < 0) {
        val step = vacuumMajor ?: major
        var n = 1
        while (-step * n >= min - 1e-6) {
            val at = -step * n
            out += DialTick(at, true, "%.1f".format(kotlin.math.abs(at)))
            n++
        }
    }
    if (minor != null && minor > 0) {
        val majors = out.map { it.value }
        var m = kotlin.math.ceil(min / minor - 1e-9) * minor
        while (m <= max + 1e-6) {
            if (majors.none { kotlin.math.abs(it - m) < 1e-6 }) out += DialTick(m, false, null)
            m += minor
        }
    }
    return out
}

/** The longest a field's chip is expected to get: the ends of its scale and any words it can read. */
fun widestChipText(field: FieldDefinition): String {
    // With no set number of decimals a whole number prints without ".0", so also measure just inside each end of
    // the scale: -30 is shorter than the -29.9 a live reading can show.
    val inside = if (field.decimals == null) 0.1 else 0.0
    val numbers = listOf(field.gaugeMin, field.gaugeMax, field.gaugeMin + inside, field.gaugeMax - inside)
    val words = field.decode.valueLabels?.keys?.map { it.toDouble() }.orEmpty()
    return (numbers + words).map { chipText(field, it) }.maxBy { it.length }
}

/** Text rows hold each item at its longest so far, so a changing reading doesn't move its neighbours. The scale
 * gives a starting width; a reading that turns out longer (past the scale, say) widens its item once and it stays. */
class HeldChipWidths {
    private val longest = HashMap<String, String>()

    /** The longest of [field]'s expected widest, [current] and everything shown before. */
    fun hold(field: FieldDefinition, current: String): String {
        // A renamed field starts again.
        val key = field.id + "|" + current.substringBefore(':')
        return listOfNotNull(longest[key], widestChipText(field), current).maxBy { it.length }.also { longest[key] = it }
    }
}

/** A typed number, with a decimal point or comma; null when blank or not a number. */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** [text] with its sign flipped, for number keyboards without a minus key. */
fun flipSign(text: String): String = text.trim().let { if (it.startsWith("-")) it.drop(1) else "-$it" }
