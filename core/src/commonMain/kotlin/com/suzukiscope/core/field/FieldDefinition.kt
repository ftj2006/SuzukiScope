package com.suzukiscope.core.field

import kotlinx.serialization.Serializable

/**
 * User-configurable definition of a single live-data field (a gauge/graph source).
 * Nothing about which fields exist is hardcoded in the app — these are loaded from
 * JSON (see [FieldRegistry]) so users can add/edit/remove fields without a rebuild.
 *
 * NOTE: the request/decode parameters below are placeholders/examples. Suzuki's real
 * per-module DID numbers and scale/offset formulas were NOT recovered from the
 * decompiled sources in this pass (see the sdlmod.data.local and sdlmod.data.value
 * packages for the actual per-module decoders to port next) — verify against a real
 * vehicle/the site's "How to read raw values" guide before trusting them.
 */
@Serializable
data class FieldDefinition(
    val id: String,
    val label: String,
    val unit: String,
    val request: RequestSpec,
    val decode: DecodeSpec,
    val gaugeMin: Double = 0.0,
    val gaugeMax: Double = 100.0,
    /** Degrees clockwise from 3 o'clock where [gaugeMin] sits on the dial (270° sweep); 135 = the
     * default 7:30 start used by every other gauge. Lets a gauge match a real analogue dial's
     * clock positions, e.g. a boost gauge with 0 at 9 o'clock. */
    val gaugeStartAngleDeg: Float = 135f,
    /** Numbered ticks drawn all around the dial at this spacing (e.g. every 0.5 bar), instead of
     * just min/max text at the two arc ends — mimics a real analogue gauge's printed scale. Null = old behaviour. */
    val gaugeMajorTickInterval: Double? = null,
    /** Unlabeled ticks between the numbered ones, at this spacing. Ignored unless [gaugeMajorTickInterval] is set. */
    val gaugeMinorTickInterval: Double? = null,
    /** Numbered spacing on the below-zero side of a numbered dial (e.g. 0.2 bar of vacuum); null = same as [gaugeMajorTickInterval]. */
    val gaugeVacuumMajorTickInterval: Double? = null,
    /** Numbers on a numbered dial are the value divided by this (1000 prints a tachometer's 0-7 for 0-7000 rpm). */
    val gaugeLabelDivisor: Double = 1.0,
    /** For the spacer: its width on Android Auto, in blank characters (the car doesn't say how wide its screen is). */
    val spacerWidth: Int = DEFAULT_SPACER_WIDTH,
    /** Shown as a gauge on the Dashboard. */
    val enabled: Boolean = true,
    /** Included in the CSV log/recorder when logging is running \u2014 independent of [enabled],
     * but defaults to the same pre-selection as [enabled] unless set separately. */
    val recordEnabled: Boolean = enabled,
    /** Gauge turns blue below this value while the part is still warming up, if set. Colour only, no alert. */
    val coldThreshold: Double? = null,
    /** The user has changed [coldThreshold] (possibly to none), so the saved value wins over the built-in one. */
    val coldThresholdEdited: Boolean = false,
    /** Mild indicator level — gauge turns amber at/above this value, if set. */
    val warningThreshold: Double? = null,
    /** Severe level — gauge turns red at/above this value, and triggers a device alert, if set. */
    val criticalThreshold: Double? = null,
    /** On reaching [criticalThreshold] (CAN engine ECU only), flash the real check-engine (MI) lamp a
     * few times then hold it solid until the value drops back below critical, then release it. */
    val flashMiOnCritical: Boolean = false,
    /** Sound a chime, and/or say the field's name, on reaching [criticalThreshold]. */
    val chimeOnCritical: Boolean = true,
    val speakOnCritical: Boolean = false,
    /** Reaching this while the engine is still cold speaks a warning; used on RPM and boost. */
    val coldEngineLimit: Double? = null,
    /** The user has changed [coldEngineLimit] (possibly to none), so the saved value wins over the built-in one. */
    val coldEngineLimitEdited: Boolean = false,
    /** Fixed decimal places to display, e.g. 0 for RPM/Speed, 2 for Boost Pressure. Null = auto. */
    val decimals: Int? = null,
    /** Set by a "test all fields" pass (see FieldRegistry) when polling this field failed/timed
     * out on the vehicle actually tested \u2014 lets the config screen hide it by default without
     * losing it, since it may still work on a different vehicle variant/module. */
    val verifiedNoData: Boolean = false,
    /** Lowest/highest values seen on the real vehicle across drives; the gauge scale follows these once set. */
    val learnedMin: Double? = null,
    val learnedMax: Double? = null,
    /** Android Auto row this field is placed in (see AutoLayoutConfig); null = the remaining rows. */
    val autoRow: Int? = null,
    /** Position within [autoRow] (0 = leftmost); null = first free slot. */
    val autoSlot: Int? = null,
    /** Extra searchable aliases; kept out of the gauge label. */
    val searchTerms: List<String> = emptyList(),
    /** Composite display that uses other fields as inputs and has no scalar reading of its own. */
    val isGForceMeter: Boolean = false,
    /** Derived from the shared engine table by the dashboard instead of decoded as a sensor value. */
    val derivedMetric: DerivedMetric? = null,
    /** User-chosen short name for tight spots (text chips, Android Auto gauges); null = derived from [label]. */
    val shortName: String? = null,
    /** Minimum time between reads of this field; 0 = every polling cycle. Slow fields on their own table stop slowing the fast ones. */
    val updateEveryMs: Long = 0L,
    /** True once the user has set [updateEveryMs]; until then the catalogue's default rate is kept on load. */
    val updateEveryEdited: Boolean = false,
    /** How often this field's module is asked when the adapter is shared; null = [defaultPollPriority]. */
    val priority: PollPriority? = null,
) {
    /** The priority polling uses: the user's choice, else the default for this field. */
    val pollPriority: PollPriority get() = priority ?: defaultPollPriority(this)
    /** What the gauge shows before/without a real reading. A dial that sweeps both sides of zero
     * (e.g. lateral G) rests at 0, not [gaugeMin] — otherwise "no data yet" looks like a full
     * reading pegged at one extreme, filling roughly half the dial with the vacuum-side colour. */
    val restValue: Double get() = if (gaugeMin < 0.0 && gaugeMax > 0.0) 0.0 else gaugeMin

    /** The phone's time as a gauge: placed like any field, but never read from the car or recorded. */
    val isClock: Boolean get() = id == CLOCK_ID

    /** A gap in a text row, pushing what follows it to the right. */
    val isSpacer: Boolean get() = id == SPACER_ID

    /** Drawn by the app itself: never read from the car, recorded or graphed. */
    val isAppItem: Boolean get() = isClock || isSpacer

    companion object {
        const val CLOCK_ID = "app.clock"
        const val SPACER_ID = "app.spacer"
        const val DEFAULT_SPACER_WIDTH = 20
        const val MAX_SPACER_WIDTH = 200
    }
}

@Serializable
enum class DerivedMetric {
    POWER_REDUCTION,
    POWER_REDUCTION_LONG,
    AIRFLOW_AVAILABLE,
    THROTTLE_REDUCTION,
    TIMING_DEFICIT_SHORT,
    TIMING_DEFICIT_LONG,
    BOOST_DEFICIT,
    /** Retired; kept so settings saved by earlier versions still parse. */
    LONGITUDINAL_G,
    /** The smoothed fuel level in litres, see [com.suzukiscope.core.fuel.FuelTracker]. */
    FUEL_LITRES,
    /** Sudden timing pulls since connecting, see [com.suzukiscope.core.session.PowerLimitValues.knockEvent]. */
    KNOCK_EVENTS,
    /** Engine power worked out from air flow, see [com.suzukiscope.core.session.PowerEstimate]. */
    POWER_ESTIMATE,
    /** Engine torque from the same air-flow power figure and RPM, see [com.suzukiscope.core.session.PowerEstimate.torqueNm]. */
    TORQUE_ESTIMATE,
    /** The twin-arc gauge: its value is estimated kW; it also feeds [com.suzukiscope.core.session.PowerTorqueGauge.TORQUE_ID]. */
    POWER_AND_TORQUE,
}

/** How to build the KWP2000/UDS request for this field. */
@Serializable
data class RequestSpec(
    /** Target module address byte (K-Line physical/functional address, or CAN ID for UDS). */
    val targetAddress: Int,
    val isFunctionalAddress: Boolean = false,
    /** Diagnostic service/mode byte, e.g. 0x21 ReadDataByLocalIdentifier, 0x22 ReadDataByCommonIdentifier. */
    val mode: Int,
    /** Identifier/parameter bytes appended after the mode byte. */
    val params: List<Int> = emptyList(),
    /**
     * Raw bytes to strip from the front of the ELM327 answer before decoding — e.g. the 3-byte
     * KWP2000/ISO 14230 header (format+target+source) that ELM327 includes unless "AT H0" is set.
     * 0 for CAN/UDS responses (ELM327 normally reports just the data bytes for those).
     */
    val responsePrefixBytes: Int = 3,
    /** Trailing bytes to strip — e.g. the 1-byte K-Line checksum. 0 for CAN/UDS. */
    val responseSuffixBytes: Int = 1,
)

/** How to turn the raw response payload into a physical value. */
@Serializable
data class DecodeSpec(
    /** Bytes to skip at the start of the response payload (e.g. echoed mode+DID bytes). */
    val skipBytes: Int = 0,
    val byteLength: Int = 1,
    val signed: Boolean = false,
    val scale: Double = 1.0,
    val offset: Double = 0.0,
    /** If set, the value at this offset (same length/sign/scale) is subtracted, e.g. barometric from manifold pressure. */
    val subtractSkipBytes: Int? = null,
    /** If set, only [bitCount] bits starting at this bit (0 = least significant) are used, before scale/offset. */
    val bit: Int? = null,
    val bitCount: Int = 1,
    /** Gear indicator: the decoded value is RPM, divided by the speed byte here; matched to [gearRatios] (RPM per km/h). */
    val gearSpeedSkipBytes: Int? = null,
    val gearRatios: List<Double>? = null,
    /** Used instead of [gearRatios] when the vehicle has an automatic gearbox (a TCM answered at connect). */
    val automaticGearRatios: List<Double>? = null,
    /**
     * Automatic gearbox: the gear the TCM reports, at this offset of the same reply (0xFF on manual cars). When it
     * holds a known value it's used instead of the RPM/speed estimate; see [FieldCodec.automaticGear].
     */
    val automaticGearSkipBytes: Int? = null,
    /** Names for coded values (a lever position, say), shown instead of the number. */
    val valueLabels: Map<Int, String>? = null,
)

/**
 * How often a field's module is read while other modules are read too. One request reads a module's whole table, so a
 * module runs at the speed of its fastest field and every field on it updates together.
 */
@Serializable
enum class PollPriority(val label: String) {
    /** Every cycle. */
    FAST("Fast"),
    /** Takes turns with the other normal modules, every second cycle, while any module is fast. */
    NORMAL("Normal"),
    /** At most every few seconds. */
    SLOW("Slow"),
}

/** Engine fields (CAN 7E0, K-Line 10) and the G-meter's sensors are fast; fields read every 10 s or slower are slow. */
fun defaultPollPriority(field: FieldDefinition): PollPriority = when {
    field.updateEveryMs >= 10_000L -> PollPriority.SLOW
    field.request.targetAddress == 0x7E0 || field.request.targetAddress == 0x10 -> PollPriority.FAST
    field.id in G_METER_IDS -> PollPriority.FAST
    else -> PollPriority.NORMAL
}

private val G_METER_IDS = setOf(
    com.suzukiscope.core.gforce.GForceFieldIds.METER,
    com.suzukiscope.core.gforce.GForceFieldIds.LATERAL,
    com.suzukiscope.core.gforce.GForceFieldIds.LONGITUDINAL,
)
