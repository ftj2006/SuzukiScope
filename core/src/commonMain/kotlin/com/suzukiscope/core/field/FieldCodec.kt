package com.suzukiscope.core.field

/** Gearbox type, detected at connect from whether the TCM answers; [tag] is shown on the gear gauge. */
enum class Transmission(val tag: String) { MANUAL("MT"), AUTOMATIC("AT") }

/** Decodes a raw diagnostic response payload into a physical value, per [DecodeSpec]. */
object FieldCodec {

    fun decode(spec: DecodeSpec, payload: ByteArray, transmission: Transmission = Transmission.MANUAL): Double {
        val reference = spec.subtractSkipBytes?.let { rawAt(spec, payload, it) } ?: 0L
        val value = (rawAt(spec, payload, spec.skipBytes) - reference) * spec.scale + spec.offset
        spec.automaticGearSkipBytes?.let { at ->
            if (payload.size > at) automaticGear(payload[at].toInt() and 0xFF)?.let { return it }
        }
        val ratios = gearRatios(spec, transmission) ?: return value
        val speedAt = spec.gearSpeedSkipBytes ?: return value
        require(payload.size > speedAt) { "Payload too short: need ${speedAt + 1} bytes, got ${payload.size}" }
        return gear(value, (payload[speedAt].toInt() and 0xFF).toDouble(), ratios).toDouble()
    }

    /** Non-numbered gears, coded below zero and shown as letters (see [gearText]). */
    const val GEAR_REVERSE = -1.0
    const val GEAR_PARK = -2.0
    const val GEAR_NEUTRAL = -3.0
    const val GEAR_PARK_OR_NEUTRAL = -4.0

    /** Lever positions in the automatic gearbox's `7E1 21 05` byte 83 (lever check, 2026-12-07). */
    const val LEVER_NEUTRAL = 9
    const val LEVER_PARK = 10

    /**
     * The gear an automatic's TCM reports in the engine's `21 00` byte 108: 1-6 engaged, 0 changing gear,
     * 8 reverse, 9 park **or** neutral (only the gearbox's lever byte tells those apart; see [parkOrNeutral]).
     * Null for anything else, including 0xFF on manual cars, so the RPM/speed estimate is used instead.
     */
    fun automaticGear(raw: Int): Double? = when (raw) {
        in 0..6 -> raw.toDouble()
        8 -> GEAR_REVERSE
        9 -> GEAR_PARK_OR_NEUTRAL
        else -> null
    }

    /** Park or neutral from the gearbox's lever byte; stays "either" when that isn't known. */
    fun parkOrNeutral(lever: Int?): Double = when (lever) {
        LEVER_PARK -> GEAR_PARK
        LEVER_NEUTRAL -> GEAR_NEUTRAL
        else -> GEAR_PARK_OR_NEUTRAL
    }

    /** "R", "P", "N" or "P/N" for those gear values, else null (the number is shown). */
    fun gearText(value: Double): String? = when (value) {
        GEAR_REVERSE -> "R"
        GEAR_PARK -> "P"
        GEAR_NEUTRAL -> "N"
        GEAR_PARK_OR_NEUTRAL -> "P/N"
        else -> null
    }

    fun gearRatios(spec: DecodeSpec, transmission: Transmission): List<Double>? =
        if (transmission == Transmission.AUTOMATIC) spec.automaticGearRatios ?: spec.gearRatios else spec.gearRatios

    /** 1-based gear whose RPM per km/h is within 6% of the reading, or 0 when stopped, coasting or changing gear. */
    fun gear(rpm: Double, kmh: Double, ratios: List<Double>): Int {
        if (kmh < MIN_GEAR_KMH || rpm < MIN_GEAR_RPM) return 0
        val ratio = rpm / kmh
        val index = ratios.indices.minByOrNull { kotlin.math.abs(ratios[it] - ratio) } ?: return 0
        return if (kotlin.math.abs(ratio - ratios[index]) / ratios[index] < GEAR_TOLERANCE) index + 1 else 0
    }

    private const val MIN_GEAR_KMH = 10.0
    private const val MIN_GEAR_RPM = 900.0
    private const val GEAR_TOLERANCE = 0.06

    private fun rawAt(spec: DecodeSpec, payload: ByteArray, skipBytes: Int): Long {
        require(payload.size >= skipBytes + spec.byteLength) {
            "Payload too short: need ${skipBytes + spec.byteLength} bytes, got ${payload.size}"
        }
        var raw = 0L
        for (i in 0 until spec.byteLength) {
            raw = (raw shl 8) or (payload[skipBytes + i].toLong() and 0xFF)
        }
        spec.bit?.let { return (raw shr it) and ((1L shl spec.bitCount) - 1) }
        if (spec.signed) {
            val bits = spec.byteLength * 8
            val signBit = 1L shl (bits - 1)
            if (raw and signBit != 0L) raw -= (1L shl bits)
        }
        return raw
    }

    /** Builds the request byte sequence (mode + params) to send for this field, per [RequestSpec]. */
    fun buildRequestPayload(spec: RequestSpec): ByteArray =
        byteArrayOf(spec.mode.toByte()) + spec.params.map { it.toByte() }.toByteArray()
}
