package com.suzukiscope.core.field

import kotlin.math.abs

/**
 * Whether a field counts as critical for alerts and the check-engine lamp. It starts at the critical threshold and,
 * once there, ends only when the reading has dropped [CRITICAL_MARGIN] of the gauge's scale below it, so a reading
 * hovering at the limit alerts once.
 */
fun FieldDefinition.isCritical(value: Double, wasCritical: Boolean): Boolean {
    val threshold = criticalThreshold ?: return false
    val margin = if (wasCritical) abs(gaugeMax - gaugeMin) * CRITICAL_MARGIN else 0.0
    return value >= threshold - margin
}

const val CRITICAL_MARGIN = 0.03
