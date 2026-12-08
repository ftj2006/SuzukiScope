package com.suzukiscope.ui

import com.suzukiscope.core.fuel.FuelRefill

/** "About 24 L added at 52,310 km", or "23.6 L added …" once the pump figure is in. */
fun refillTitle(refill: FuelRefill): String {
    val added = refill.pumpLitres?.let { "%.1f L added".format(it) } ?: "About %.0f L added".format(refill.litresAdded)
    return added + refill.odometerKm?.let { " at %,d km".format(it) }.orEmpty()
}

/** The pump litres typed by the driver (a comma or point decimal), or null if it isn't a plausible fill. */
fun parsePumpLitres(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= MAX_PUMP_LITRES }

/** The 37 L tank plus room for what the filler neck takes. */
private const val MAX_PUMP_LITRES = 45.0

/** What the tank before this refill did, or why there is no figure. */
fun tankEconomy(refill: FuelRefill): String {
    val per100 = refill.litresPer100Km ?: return "No economy figure for the last tank yet"
    return "Last tank: %.1f L/100 km (%.1f km/L) over %,d km".format(per100, 100 / per100, refill.tankKm)
}
