package com.suzukiscope.core.session

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Each vehicle's learned power reference, keyed by VIN and kept on the phone only. */
class PowerReferenceStore {
    @Serializable
    private data class Saved(val vehicles: Map<String, PowerLimitDetector.Snapshot> = emptyMap())

    @Serializable
    data class ExportedVehicle(
        val vehicleId: String,
        val reference: PowerLimitDetector.Snapshot,
        val comparisonReferenceName: String? = null,
        val comparisonReference: PowerLimitDetector.Snapshot? = null,
    )

    @Serializable
    data class Export(
        val format: String = FORMAT,
        val exportedAtMs: Long,
        val airflowCell: String = "gear/rpm in ${PowerLimitDetector.AIRFLOW_RPM_BIN} rpm steps; also used for boost",
        val timingCell: String = "gear/rpm in ${PowerLimitDetector.TIMING_RPM_BIN} rpm steps/MAP in ${PowerLimitDetector.TIMING_MAP_BIN} kPa steps",
        val airflowCorrection: String = "g/s x sqrt((charge-air temp C + 273.15) / 298.15); no baro or humidity correction",
        val learningRule: String = "full pedal, actual and target throttle >= 95%, MAP >= ambient + ${PowerLimitDetector.MIN_BOOST_ABOVE_BARO_KPA.toInt()} kPa and settled " +
            "(${PowerLimitDetector.MIN_SETTLED_SAMPLES} replies rising < ${PowerLimitDetector.SPOOL_RISE_KPA.toInt()} kPa), no fuel cut; " +
            "reference = 3rd-best of >= ${PowerLimitDetector.MIN_REFERENCE_SAMPLES} samples",
        val reduction: String = "100 x (1 - airflow/reference x (1 - ${PowerLimitDetector.SPARK_LOSS_PER_DEG2} x timing deficit^2)); " +
            "long-term = median of up to ${PowerLimitDetector.LONG_TERM_SAMPLES} settled full-pedal readings, at most one per second",
        val vehicles: List<ExportedVehicle>,
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val detectors = LinkedHashMap<String, PowerLimitDetector>()

    fun detectorFor(vin: String): PowerLimitDetector = detectors.getOrPut(vin) { createDetector(vin) }

    private fun createDetector(vin: String, snapshot: PowerLimitDetector.Snapshot? = null): PowerLimitDetector =
        PowerLimitDetector().also { detector ->
            snapshot?.let(detector::load)
            if (hasBoosterReference(vin) && !detector.preferLearnedReference) {
                detector.useComparisonBaseline(BoosterPowerReference.NAME, BoosterPowerReference.snapshot)
            }
        }

    fun hasBoosterReference(vin: String): Boolean = anonymousId(vin) == BoosterPowerReference.VEHICLE_ID

    fun setBoosterReference(vin: String, enabled: Boolean) {
        require(hasBoosterReference(vin))
        val detector = detectorFor(vin)
        if (enabled) detector.useComparisonBaseline(BoosterPowerReference.NAME, BoosterPowerReference.snapshot)
        else detector.useLearnedBaseline()
    }

    fun vehicleCount(): Int = detectors.size

    fun reset(vin: String) { detectors[vin]?.reset() }

    fun toJson(): String = json.encodeToString(Saved.serializer(), Saved(detectors.mapValues { it.value.snapshot() }))

    fun loadJson(text: String) {
        val saved = json.decodeFromString(Saved.serializer(), text)
        detectors.clear()
        saved.vehicles.forEach { (vin, snapshot) -> detectors[vin] = createDetector(vin, snapshot) }
    }

    /** One export per stored car, keyed by VIN, so that each file can be saved in that car's folder. */
    fun exportJsonByVin(nowMs: Long): Map<String, String> = detectors.mapValues { (vin, detector) ->
        val vehicle = ExportedVehicle(
            anonymousId(vin), detector.snapshot(), detector.referenceName,
            BoosterPowerReference.snapshot.takeIf { detector.referenceName == BoosterPowerReference.NAME },
        )
        json.encodeToString(Export.serializer(), Export(exportedAtMs = nowMs, vehicles = listOf(vehicle)))
    }

    companion object {
        const val FORMAT = "suzukiscope-power-reference-v1"

        /** Stable per-VIN id (FNV-1a 64-bit) so exports from several phones can be merged without the full VIN. */
        fun anonymousId(vin: String): String {
            var hash = -0x340d631b7bdddcdbL
            for (c in vin) {
                hash = hash xor c.code.toLong()
                hash *= 0x100000001b3L
            }
            return hash.toULong().toString(16).padStart(16, '0')
        }
    }
}
