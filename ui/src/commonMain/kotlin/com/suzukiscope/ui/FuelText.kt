package com.suzukiscope.ui

import com.suzukiscope.core.fuel.FuelRefill

/** "About 24 L added at 52,310 km". */
fun refillTitle(refill: FuelRefill): String =
    "About %.0f L added".format(refill.litresAdded) + (refill.odometerKm?.let { " at %,d km".format(it) }.orEmpty())

/** What the tank before this refill did, or why there is no figure. */
fun tankEconomy(refill: FuelRefill): String {
    val per100 = refill.litresPer100Km ?: return "No economy figure for the last tank yet"
    return "Last tank: %.1f L/100 km (%.1f km/L) over %,d km".format(per100, 100 / per100, refill.tankKm)
}
