package com.suzukiscope.core.ecu

import com.suzukiscope.core.fuel.FuelState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Phone-local vehicle identity and ECU mileage data, kept separate for each VIN. */
class VehicleProfileStore {
    @Serializable
    data class Profile(
        val friendlyName: String? = null,
        val ecuTables: String = "",
        val fuel: FuelState = FuelState(),
    )

    @Serializable
    private data class Saved(
        val activeVin: String? = null,
        val fuelTracking: Boolean = false,
        val vehicles: Map<String, Profile> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val vehicles = LinkedHashMap<String, Profile>()
    var activeVin: String? = null
        private set

    /** Whether refills are detected and recorded; off until the driver turns it on. */
    var fuelTracking: Boolean = false
        private set

    /** Turning tracking on forgets each saved level, so fuel added while it was off isn't logged as one refill. */
    fun setFuelTracking(enabled: Boolean) {
        if (enabled && !fuelTracking) {
            vehicles.keys.toList().forEach { vin ->
                val profile = vehicles.getValue(vin)
                vehicles[vin] = profile.copy(fuel = profile.fuel.copy(lastLitres = null))
            }
        }
        fuelTracking = enabled
    }

    /** Every car this phone has a profile for. */
    val knownVins: Set<String> get() = vehicles.keys.toSet()

    fun profileFor(vin: String?): Profile? = normalizeVin(vin)?.let(vehicles::get)

    fun select(vin: String?) {
        activeVin = normalizeVin(vin)
    }

    fun setFriendlyName(vin: String, name: String) {
        val key = normalizeVin(vin) ?: return
        val current = vehicles[key] ?: Profile()
        vehicles[key] = current.copy(friendlyName = name.trim().takeIf(String::isNotEmpty))
    }

    fun setEcuTables(vin: String, tables: String) {
        val key = normalizeVin(vin) ?: return
        val current = vehicles[key] ?: Profile()
        vehicles[key] = current.copy(ecuTables = tables)
    }

    fun setFuel(vin: String, fuel: FuelState) {
        val key = normalizeVin(vin) ?: return
        val current = vehicles[key] ?: Profile()
        vehicles[key] = current.copy(fuel = fuel)
    }

    fun toJson(): String = json.encodeToString(
        Saved.serializer(),
        Saved(activeVin = activeVin, fuelTracking = fuelTracking, vehicles = vehicles.toMap()),
    )

    fun loadJson(text: String) {
        val saved = json.decodeFromString(Saved.serializer(), text)
        vehicles.clear()
        saved.vehicles.forEach { (vin, profile) ->
            normalizeVin(vin)?.let { vehicles[it] = profile }
        }
        activeVin = normalizeVin(saved.activeVin)
        fuelTracking = saved.fuelTracking
    }

    private fun normalizeVin(vin: String?): String? = vin
        ?.trim()
        ?.uppercase()
        ?.takeIf { it.length == VIN_LENGTH }

    companion object {
        private const val VIN_LENGTH = 17
    }
}