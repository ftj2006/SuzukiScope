package com.suzukiscope.core.field

import com.suzukiscope.core.fuel.FuelTracker
import com.suzukiscope.core.gforce.GForceFieldIds
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

/**
 * Holds the set of user-configurable [FieldDefinition]s (loaded from/saved to JSON),
 * so fields/gauges shown in the UI are never hardcoded in app code.
 */
class FieldRegistry(initial: List<FieldDefinition> = emptyList()) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val _fields = LinkedHashMap<String, FieldDefinition>()
    val fields: List<FieldDefinition> get() = _fields.values.toList()

    // Each field's built-in scale (code default or catalog), kept separately because learning overwrites gaugeMin/gaugeMax.
    private val defaultRanges = HashMap<String, Pair<Double, Double>>()
    fun defaultRange(id: String): Pair<Double, Double>? = defaultRanges[id]

    init {
        initial.forEach {
            _fields[it.id] = it
            defaultRanges[it.id] = it.gaugeMin to it.gaugeMax
        }
    }

    fun add(field: FieldDefinition) { _fields[field.id] = field }
    fun remove(id: String) { _fields.remove(id) }
    fun setEnabled(id: String, enabled: Boolean) {
        _fields[id]?.let { _fields[id] = it.copy(enabled = enabled) }
    }
    fun setRecordEnabled(id: String, recordEnabled: Boolean) {
        _fields[id]?.let { _fields[id] = it.copy(recordEnabled = recordEnabled) }
    }
    fun setThresholds(id: String, warningThreshold: Double?, criticalThreshold: Double?) {
        _fields[id]?.let { _fields[id] = it.copy(warningThreshold = warningThreshold, criticalThreshold = criticalThreshold) }
    }
    fun setSpacerWidth(width: Int) {
        _fields[FieldDefinition.SPACER_ID]?.let {
            _fields[it.id] = it.copy(spacerWidth = width.coerceIn(1, FieldDefinition.MAX_SPACER_WIDTH))
        }
    }
    fun setColdThreshold(id: String, coldThreshold: Double?) {
        _fields[id]?.takeIf { it.coldThreshold != coldThreshold }?.let {
            _fields[id] = it.copy(coldThreshold = coldThreshold, coldThresholdEdited = true)
        }
    }
    fun setShortName(id: String, shortName: String?) {
        _fields[id]?.let { _fields[id] = it.copy(shortName = shortName?.trim()?.ifBlank { null }) }
    }
    /** Sets a field's polling priority; null goes back to its default. */
    fun setPriority(id: String, priority: PollPriority?) {
        _fields[id]?.let { _fields[id] = it.copy(priority = priority) }
    }
    fun setUpdateEveryMs(id: String, updateEveryMs: Long) {
        val rate = updateEveryMs.coerceAtLeast(0L)
        // Saving a field's other settings passes its rate back unchanged; only a real change counts as the user's own.
        _fields[id]?.takeIf { it.updateEveryMs != rate }?.let { _fields[id] = it.copy(updateEveryMs = rate, updateEveryEdited = true) }
    }
    fun setFlashMiOnCritical(id: String, flashMiOnCritical: Boolean) {
        _fields[id]?.let { _fields[id] = it.copy(flashMiOnCritical = flashMiOnCritical) }
    }
    fun setAlertSounds(id: String, chime: Boolean, speak: Boolean) {
        _fields[id]?.let { _fields[id] = it.copy(chimeOnCritical = chime, speakOnCritical = speak) }
    }
    fun setColdEngineLimit(id: String, limit: Double?) {
        _fields[id]?.takeIf { it.coldEngineLimit != limit }?.let {
            _fields[id] = it.copy(coldEngineLimit = limit, coldEngineLimitEdited = true)
        }
    }
    fun setGaugeMax(id: String, gaugeMax: Double) {
        _fields[id]?.let { _fields[id] = it.copy(gaugeMax = gaugeMax) }
    }
    fun setGaugeMin(id: String, gaugeMin: Double) {
        _fields[id]?.let { _fields[id] = it.copy(gaugeMin = gaugeMin) }
    }
    fun setVerifiedNoData(id: String, noData: Boolean) {
        _fields[id]?.let { _fields[id] = it.copy(verifiedNoData = noData) }
    }
    fun setLearnedRange(id: String, min: Double?, max: Double?) {
        _fields[id]?.let { _fields[id] = it.copy(learnedMin = min, learnedMax = max) }
    }
    fun get(id: String): FieldDefinition? = _fields[id]

    fun setAutoPlacement(id: String, autoRow: Int?, autoSlot: Int?) {
        _fields[id]?.let { _fields[id] = it.copy(autoRow = autoRow, autoSlot = autoSlot) }
    }

    /** Picks and places exactly the fields of a saved layout, in its order; limits, scales, names and recording are kept. */
    fun applyLayout(layout: List<com.suzukiscope.core.layout.LayoutField>) {
        val places = layout.associateBy { it.id }
        for (field in _fields.values.toList()) {
            val place = places[field.id]
            _fields[field.id] = field.copy(enabled = place != null, autoRow = place?.row, autoSlot = place?.slot)
        }
        reorder(layout.map { it.id })
    }

    /**
     * Puts the dashboard rows and Parked gauges back to the default layout; every other field returns to All fields.
     * Limits, names and scales the user chose are kept.
     */
    fun applyDefaultLayout(automatic: Boolean = false) {
        for (field in _fields.values.toList()) {
            val place = DEFAULT_LAYOUT[field.id]
            val picked = place != null || field.id in DEFAULT_PARKED_IDS
            _fields[field.id] = withCatalogDefaults(field).copy(
                enabled = picked,
                recordEnabled = field.recordEnabled || (picked && !field.isGForceMeter),
                autoRow = place?.first,
                autoSlot = place?.second,
            )
        }
        if (automatic) useGearboxGauge()
    }

    /**
     * On an automatic, gearbox oil temperature takes battery voltage's default place and battery voltage is parked.
     * Does nothing once either has been moved.
     */
    fun useGearboxGauge() {
        val battery = _fields[BATTERY_ID] ?: return
        val gearbox = _fields[GEARBOX_OIL_ID]?.takeIf { !it.enabled } ?: return
        val (row, slot) = DEFAULT_LAYOUT.getValue(BATTERY_ID)
        if (!battery.enabled || battery.autoRow != row || battery.autoSlot != slot) return
        _fields[GEARBOX_OIL_ID] = gearbox.copy(enabled = true, recordEnabled = true, autoRow = row, autoSlot = slot)
        _fields[BATTERY_ID] = battery.copy(autoRow = null, autoSlot = null)
    }

    /**
     * Swaps the plain power gauge for the power and torque gauge, once, on installs from before 1.6.61; only when the
     * power gauge is still where the default layout put it.
     */
    fun usePowerTorqueGauge() {
        val power = _fields[POWER_ID] ?: return
        val twin = _fields[com.suzukiscope.core.session.PowerTorqueGauge.ID]?.takeIf { !it.enabled } ?: return
        val (row, slot) = DEFAULT_LAYOUT.getValue(com.suzukiscope.core.session.PowerTorqueGauge.ID)
        if (!power.enabled || power.autoRow != row || power.autoSlot != slot) return
        _fields[com.suzukiscope.core.session.PowerTorqueGauge.ID] =
            twin.copy(enabled = true, recordEnabled = power.recordEnabled, autoRow = row, autoSlot = slot)
        _fields[POWER_ID] = power.copy(enabled = false, recordEnabled = false, autoRow = null, autoSlot = null)
    }

    // Some catalogue entries have no useful scale or update rate; replaces only the original ones.
    private fun withCatalogDefaults(source: FieldDefinition): FieldDefinition {
        val slow = CATALOG_UPDATE_EVERY_MS[source.id]?.takeIf { source.updateEveryMs == 0L }
        val field = if (slow == null) source else source.copy(updateEveryMs = slow)
        val (original, better) = CATALOG_SCALES[field.id] ?: return field
        if (field.gaugeMin to field.gaugeMax != original) return field
        defaultRanges[field.id] = better
        return field.copy(gaugeMin = better.first, gaugeMax = better.second)
    }

    /** Puts [ids] first, in that order; every other field keeps its relative order after them. */
    fun reorder(ids: List<String>) {
        val reordered = LinkedHashMap<String, FieldDefinition>()
        for (id in ids) _fields[id]?.let { reordered[id] = it }
        for ((id, field) in _fields) if (id !in reordered) reordered[id] = field
        _fields.clear()
        _fields.putAll(reordered)
    }

    /**
     * Adds catalog entries not already present, without disturbing existing ones' enabled state/order;
     * existing ones pick up catalog label/unit/request/decode changes. An entry reading the same bytes
     * as a field listed before it is a duplicate and is left out, and unselected catalog fields that
     * the catalog no longer has are dropped. Fields in [keep] (used by another saved layout) count as selected.
     */
    fun mergeCatalog(catalog: List<FieldDefinition>, keep: Set<String> = emptySet()) {
        val catalogIds = catalog.mapTo(HashSet()) { it.id }
        _fields.values.removeAll { isCatalogId(it.id) && it.id !in catalogIds && !it.enabled && it.id !in keep }
        for (field in catalog) {
            val existing = _fields[field.id]
            _fields[field.id] = existing?.copy(
                label = field.label, unit = field.unit, searchTerms = field.searchTerms,
                request = field.request, decode = field.decode, decimals = field.decimals, derivedMetric = field.derivedMetric,
                // Older saves wrote "every cycle" for fields read slowly by default; a rate the user never set keeps the default.
                updateEveryMs = CATALOG_UPDATE_EVERY_MS[field.id]
                    ?.takeIf { !existing.updateEveryEdited && existing.updateEveryMs == 0L } ?: existing.updateEveryMs,
            )
                ?: withCatalogDefaults(field)
            if (field.id !in defaultRanges) defaultRanges[field.id] = field.gaugeMin to field.gaugeMax
        }
        // The default layout's ids are never the duplicate that goes, or a reset couldn't place them.
        val removable = { field: FieldDefinition ->
            isCatalogId(field.id) && !field.enabled && field.id !in DEFAULT_LAYOUT_IDS && field.id !in keep
        }
        val seen = _fields.values.filterNot(removable).flatMapTo(HashSet()) { dataKeys(it) }
        _fields.values.removeAll { field ->
            if (!removable(field)) return@removeAll false
            val keys = dataKeys(field)
            val duplicate = keys.any { it in seen }
            if (!duplicate) seen.addAll(keys)
            duplicate
        }
    }

    // Built-in ids are "<module>.<name>"; catalog ids are "<module>.<bus>.<table>.<name>".
    private fun isCatalogId(id: String) = id.count { it == '.' } >= 3

    private fun dataKeys(field: FieldDefinition): List<Any> =
        if (field.derivedMetric != null || field.isAppItem) emptyList() else listOf(field.request to field.decode)
            .map { (request, decode) ->
                listOf(
                    request.targetAddress, request.isFunctionalAddress, request.mode, request.params,
                    decode.skipBytes, decode.byteLength, decode.bit, decode.bitCount, decode.subtractSkipBytes,
                )
            }

    /** Moves [id] one place earlier/later in display order (delta = -1 up, +1 down). */
    fun move(id: String, delta: Int) {
        val order = _fields.keys.toMutableList()
        val from = order.indexOf(id)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.size - 1)
        if (to == from) return
        order.removeAt(from)
        order.add(to, id)
        val reordered = LinkedHashMap<String, FieldDefinition>()
        for (key in order) reordered[key] = _fields.getValue(key)
        _fields.clear()
        _fields.putAll(reordered)
    }

    fun toJson(): String = json.encodeToString(fields)

    /**
     * Applies only the user-editable properties from the saved JSON (enabled/recordEnabled/
     * gaugeMax/thresholds/order) on top of the code-defined field, rather than replacing it
     * wholesale — otherwise a stale save from before a code change (e.g. a new [FieldDefinition
     * .decimals] value) would silently override it forever.
     */
    fun loadFromJson(text: String) {
        val loaded: List<FieldDefinition> = json.decodeFromString(text)
        val merged = LinkedHashMap<String, FieldDefinition>()
        for (persisted in loaded) {
            if (persisted.id == GForceFieldIds.RETIRED_SPEED_LONGITUDINAL || persisted.id in RETIRED_OBD_FIELD_IDS) continue
            val existing = _fields[persisted.id]
            val upgradeEstimatedLateralG =
                persisted.id == ESTIMATED_LATERAL_G_ID && persisted.label == "G sensor (lateral)"
            merged[persisted.id] = existing?.copy(
                enabled = if (upgradeEstimatedLateralG) true else persisted.enabled,
                recordEnabled = if (upgradeEstimatedLateralG) true else persisted.recordEnabled,
                gaugeMax = if (upgradeEstimatedLateralG) existing.gaugeMax else persisted.gaugeMax,
                gaugeMin = if (upgradeEstimatedLateralG) existing.gaugeMin else persisted.gaugeMin,
                coldThreshold = if (persisted.coldThresholdEdited) persisted.coldThreshold else existing.coldThreshold,
                coldThresholdEdited = persisted.coldThresholdEdited,
                warningThreshold = persisted.warningThreshold,
                criticalThreshold = persisted.criticalThreshold,
                flashMiOnCritical = persisted.flashMiOnCritical,
                chimeOnCritical = persisted.chimeOnCritical,
                speakOnCritical = persisted.speakOnCritical,
                coldEngineLimit = if (persisted.coldEngineLimitEdited) persisted.coldEngineLimit else existing.coldEngineLimit,
                coldEngineLimitEdited = persisted.coldEngineLimitEdited,
                shortName = persisted.shortName,
                // Older saves wrote "every cycle" for fields the catalogue reads slowly (outside temperature); a rate
                // the user never set keeps the default. A non-zero rate saved before the flag existed was the user's.
                updateEveryMs = if (persisted.updateEveryEdited || persisted.updateEveryMs != 0L) persisted.updateEveryMs else existing.updateEveryMs,
                updateEveryEdited = persisted.updateEveryEdited,
                priority = persisted.priority,
                verifiedNoData = persisted.verifiedNoData,
                learnedMin = persisted.learnedMin,
                learnedMax = persisted.learnedMax,
                autoRow = persisted.autoRow,
                autoSlot = persisted.autoSlot,
                spacerWidth = persisted.spacerWidth,
            ) ?: persisted
        }
        for ((id, field) in _fields) {
            if (merged.containsKey(id)) continue
            // A gauge new to an existing install doesn't appear on its dashboard by itself.
            merged[id] = if (loaded.isNotEmpty() && id in DEFAULT_LAYOUT_IDS) {
                field.copy(enabled = false, recordEnabled = false, autoRow = null, autoSlot = null)
            } else {
                field
            }
        }
        _fields.clear()
        _fields.putAll(merged)
    }

    companion object {
        // The OBD-II fuel trims were removed: this car's engine ECU rejects OBD mode 01, so they never returned data.
        private val RETIRED_OBD_FIELD_IDS = setOf("engine.fuel_trim_short_obd", "engine.fuel_trim_long_obd")
        private const val ESTIMATED_LATERAL_G_ID = GForceFieldIds.LATERAL
        private val TCM_05 = RequestSpec(targetAddress = 0x7E1, mode = 0x21, params = listOf(0x05), responsePrefixBytes = 0, responseSuffixBytes = 0)
        private val ABS_00 = RequestSpec(targetAddress = 0x261, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0)

        // Suzuki engine block (mode 0x21, local id 0x00): 210 bytes in 31 CAN frames, about 200 ms per read.
        private val SUZUKI_ENGINE_00 = RequestSpec(targetAddress = 2016, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0)

        /**
         * Default gauges: Oil Temperature, Water Temperature, Boost Pressure, RPM, Throttle
         * plate (actual), Speed — all read from a single verified request (mode 0x21,
         * CAN target 0x7E0/2016, local id 0x00) traced to com.malykh.szviewer.common.sdlmod.data
         * .local.engine.Engine_CAN_00_Local$ (its `oilTemp`/`engineTemp`/`boostPressure`/
         * `engineRpm`/`throttle`/`speed`/`voltage` getters), resolved via the
         * SuzukiLocal(Address, part#, part#, localId) constructor pattern in
         * reference/extract_fields.py — see core/src/jvmMain/resources
         * /suzuki-fields-catalog.json entries under "engine.can.00.*" for the same data.
         * Oil/RPM thresholds are the user's specified track-day limits; others are left unset
         * (configurable per-field via ConfigScreen once real limits are known for the vehicle).
         */
        fun withExampleDefaults(): FieldRegistry = FieldRegistry(
            listOf(
                FieldDefinition(
                    id = "engine.oil_temp",
                    label = "Oil Temperature",
                    unit = "\u00B0C",
                    request = RequestSpec(targetAddress = 2016, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0),
                    decode = DecodeSpec(skipBytes = 10, byteLength = 1, offset = -40.0),
                    gaugeMin = 0.0,
                    gaugeMax = 120.0,
                    coldThreshold = 70.0,
                    warningThreshold = 110.0,
                    criticalThreshold = 120.0,
                ),
                FieldDefinition(
                    id = "engine.water_temp",
                    label = "Water Temperature",
                    unit = "\u00B0C",
                    request = RequestSpec(targetAddress = 2016, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0),
                    decode = DecodeSpec(skipBytes = 44, byteLength = 1, offset = -40.0),
                    gaugeMin = 0.0,
                    gaugeMax = 120.0,
                    coldThreshold = 70.0,
                    warningThreshold = 110.0,
                    criticalThreshold = 120.0,
                ),
                FieldDefinition(
                    id = "engine.boost_pressure",
                    label = "Boost (absolute)",
                    unit = "bar",
                    // Charge pressure before the throttle (byte 149, kPa); 0.01 converts to bar.
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 149, byteLength = 1, scale = 0.01),
                    gaugeMin = 0.0,
                    gaugeMax = 2.7,
                    decimals = 2,
                ),
                FieldDefinition(
                    id = "engine.boost_relative",
                    label = "Boost (relative)",
                    unit = "bar",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 43, byteLength = 1, scale = 0.01, subtractSkipBytes = 46),
                    // Intake manifold pressure (byte 43, 27-29 kPa at idle) minus barometric (byte 46). Byte 149 is the
                    // charge pressure before the throttle, which sits at baro at idle and would never show vacuum.
                    // Fixed to real gauge clock positions: -1 bar at 6 o'clock, 0 at 9, 1 at 12, 2 at 3.
                    gaugeMin = -1.0,
                    gaugeMax = 2.0,
                    gaugeStartAngleDeg = 90f,
                    coldEngineLimit = 0.5,
                    // Numbered scale all the way round, like a real bar gauge's printed face.
                    gaugeMajorTickInterval = 0.5,
                    gaugeMinorTickInterval = 0.1,
                    gaugeVacuumMajorTickInterval = 0.2,
                    warningThreshold = 1.45,
                    criticalThreshold = 1.5,
                    decimals = 2,
                    enabled = false,
                ),
                FieldDefinition(
                    id = "engine.rpm",
                    label = "Engine RPM",
                    unit = "rpm",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 37, byteLength = 2, scale = 0.25),
                    coldEngineLimit = 4000.0,
                    gaugeMin = 0.0,
                    gaugeMax = 7000.0,
                    warningThreshold = 6000.0,
                    criticalThreshold = 6500.0,
                    decimals = 0,
                    // Tachometer face: 0-7 (x1000) with a tick every 250 rpm; the amber and red zones follow the limits.
                    gaugeMajorTickInterval = 1000.0,
                    gaugeMinorTickInterval = 250.0,
                    gaugeLabelDivisor = 1000.0,
                ),
                FieldDefinition(
                    id = "engine.throttle",
                    label = "Throttle plate (actual)",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 66, byteLength = 1, scale = 0.39215686274509803),
                    gaugeMin = 0.0,
                    gaugeMax = 100.0,
                    searchTerms = listOf("actual throttle", "throttle blade", "throttle position"),
                ),
                FieldDefinition(
                    id = "engine.accelerator_pedal",
                    label = "Accelerator pedal",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 65, byteLength = 1, scale = 0.39215686274509803),
                    gaugeMin = 0.0,
                    gaugeMax = 100.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("pedal position", "throttle pedal", "accelerator position"),
                ),
                FieldDefinition(
                    id = "engine.throttle_target",
                    label = "Throttle target",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 67, byteLength = 1, scale = 0.39215686274509803),
                    gaugeMin = 0.0,
                    gaugeMax = 100.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("target throttle", "target throttle position", "requested throttle"),
                ),
                FieldDefinition(
                    id = "engine.speed",
                    label = "Speed",
                    unit = "km/h",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 42, byteLength = 1),
                    gaugeMin = 100.0,
                    gaugeMax = 160.0,
                    warningThreshold = 140.0,
                    criticalThreshold = 150.0,
                    decimals = 0,
                ),
                FieldDefinition(
                    id = "engine.gear",
                    label = "Gear",
                    unit = "",
                    // RPM ÷ km/h per gear: 6MT learned from the 2026-11-17 drive, 6AT from the 2026-12-01 automatic car's
                    // plateaus (official 4.044/2.370/1.555/1.159/0.851/0.672 x 3.683 gives 130/76/50/37/27/22 on 195/45R17).
                    // 0 = neutral, clutch, torque-converter slip or changing gear. Automatics report their real gear in
                    // byte 108 (0xFF on manuals), used instead when present: R, P and N show as letters.
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(
                        skipBytes = 37,
                        byteLength = 2,
                        scale = 0.25,
                        gearSpeedSkipBytes = 42,
                        gearRatios = listOf(127.0, 72.5, 53.8, 40.8, 32.3, 28.0),
                        automaticGearRatios = listOf(127.0, 78.5, 51.5, 38.5, 28.0, 22.0),
                        automaticGearSkipBytes = 108,
                    ),
                    gaugeMin = 0.0,
                    gaugeMax = 6.0,
                    decimals = 0,
                ),
                // Automatic gearbox, `7E1 21 05`; both worked out from the 2026-12-07 6AT recording.
                FieldDefinition(
                    id = "at.oil_temp",
                    label = "Gearbox oil temperature",
                    unit = "\u00B0C",
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 6, byteLength = 1, offset = -40.0),
                    gaugeMin = 0.0,
                    gaugeMax = 140.0,
                    coldThreshold = 50.0,
                    decimals = 0,
                    updateEveryMs = 2_000,
                    enabled = false,
                    searchTerms = listOf("atf", "transmission fluid temperature", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.converter_slip",
                    label = "Converter slip",
                    unit = "rpm",
                    // Engine speed (bytes 50-51) minus gearbox input shaft speed (bytes 2-3); about 0 when locked up.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 50, byteLength = 2, scale = 0.25, subtractSkipBytes = 2),
                    gaugeMin = -500.0,
                    gaugeMax = 1500.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("torque converter", "lock-up", "lockup", "tcc", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.lever_position",
                    label = "Lever position",
                    unit = "",
                    // 14 is manual mode; it also shows for a few seconds at a time with the lever in D (paddle use, unconfirmed).
                    request = TCM_05,
                    decode = DecodeSpec(
                        skipBytes = 83,
                        byteLength = 1,
                        valueLabels = mapOf(8 to "R", 9 to "N", 10 to "P", 11 to "D", 14 to "M"),
                    ),
                    gaugeMin = 8.0,
                    gaugeMax = 14.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("selector", "range", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.torque",
                    label = "Gearbox torque (estimated)",
                    unit = "Nm",
                    // Bytes 55-56: about 790 at idle, 715 on the overrun, 1600 at full pedal; the scale is a fit.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 55, byteLength = 2, scale = 0.25, offset = -200.0),
                    gaugeMin = -50.0,
                    gaugeMax = 300.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("torque", "gearbox", "automatic"),
                ),
                // More `7E1 21 05` bytes from the 2026-12-07 to 12-09 automatic recordings (reference/ENGINE_2100_FIELD_FINDINGS.md).
                FieldDefinition(
                    id = "at.gear",
                    label = "Gearbox gear",
                    unit = "",
                    // Byte 84, the same value the engine repeats in byte 108: 1-6, 0 while changing, 8 reverse, 9 P or N.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 84, byteLength = 1, valueLabels = mapOf(0 to "-", 8 to "R", 9 to "P/N")),
                    gaugeMin = 0.0,
                    gaugeMax = 6.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("gear", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.coolant_temp",
                    label = "Gearbox's coolant reading",
                    unit = "\u00B0C",
                    // Byte 59: within 2 °C of the engine's coolant in over 98% of samples.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 59, byteLength = 1, offset = -40.0),
                    gaugeMin = 0.0,
                    gaugeMax = 130.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("coolant", "water", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.engine_rpm",
                    label = "Gearbox's engine speed",
                    unit = "rpm",
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 50, byteLength = 2, scale = 0.25),
                    gaugeMin = 0.0,
                    gaugeMax = 7000.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("rpm", "engine speed", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.battery_voltage",
                    label = "Gearbox supply voltage (estimated)",
                    unit = "V",
                    // Byte 7: follows the engine's battery reading (r = 0.99) about 0.3 V lower; the scale is a fit.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 7, byteLength = 1, scale = 0.257),
                    gaugeMin = 9.0,
                    gaugeMax = 16.0,
                    enabled = false,
                    searchTerms = listOf("battery", "voltage", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "at.vehicle_speed",
                    label = "Unconfirmed: gearbox vehicle speed",
                    unit = "km/h",
                    // Byte 106 tracks the output shaft (r = 0.996); not yet checked against the engine's speed.
                    request = TCM_05,
                    decode = DecodeSpec(skipBytes = 106, byteLength = 1),
                    gaugeMin = 0.0,
                    gaugeMax = 240.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("speed", "unconfirmed", "gearbox", "automatic"),
                ),
                FieldDefinition(
                    id = "engine.battery_voltage",
                    label = "Battery Voltage",
                    unit = "V",
                    request = RequestSpec(targetAddress = 2016, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0),
                    decode = DecodeSpec(skipBytes = 99, byteLength = 2, scale = 0.001),
                    gaugeMin = 9.0,
                    gaugeMax = 16.0,
                    enabled = false,
                ),
                FieldDefinition(
                    id = "engine.fuel_litres",
                    label = "Fuel in tank",
                    unit = "L",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 101, byteLength = 1, scale = FuelTracker.TANK_LITRES / 255),
                    gaugeMin = 0.0,
                    gaugeMax = FuelTracker.TANK_LITRES,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("fuel level", "litres", "liters", "tank", "petrol"),
                    // Shown smoothed: single readings slosh by many litres.
                    derivedMetric = DerivedMetric.FUEL_LITRES,
                ),
                FieldDefinition(
                    id = "engine.power_reduction",
                    label = "Power reduction",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 60.0,
                    warningThreshold = 10.0,
                    criticalThreshold = 25.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("power limit", "torque limit", "power cut", "knock", "timing retard", "limited power"),
                    derivedMetric = DerivedMetric.POWER_REDUCTION,
                ),
                FieldDefinition(
                    id = "engine.power_reduction_long",
                    label = "Power reduction (long-term)",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 30.0,
                    // Healthy weekend driving settled at 2-5% (normal spread below the learned best).
                    warningThreshold = 8.0,
                    criticalThreshold = 15.0,
                    decimals = 1,
                    enabled = false,
                    searchTerms = listOf("long-term power loss", "limp mode", "derate", "safety trend", "octane", "learned retard"),
                    derivedMetric = DerivedMetric.POWER_REDUCTION_LONG,
                ),
                FieldDefinition(
                    id = "engine.power_estimate",
                    label = "Power (estimated)",
                    unit = "kW",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 150.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("kw", "horsepower", "hp", "power output", "air flow"),
                    derivedMetric = DerivedMetric.POWER_ESTIMATE,
                ),
                FieldDefinition(
                    id = "engine.torque_estimate",
                    label = "Torque (estimated)",
                    unit = "Nm",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 350.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("nm", "torque output", "air flow"),
                    derivedMetric = DerivedMetric.TORQUE_ESTIMATE,
                ),
                FieldDefinition(
                    id = com.suzukiscope.core.session.PowerTorqueGauge.ID,
                    label = "Power and torque (estimated)",
                    unit = "kW",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    // The torque arc uses the Torque (estimated) field's range.
                    gaugeMin = 0.0,
                    gaugeMax = 150.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("kw", "nm", "torque", "dyno", "pull", "0-100", "air flow"),
                    derivedMetric = DerivedMetric.POWER_AND_TORQUE,
                ),
                FieldDefinition(
                    id = "engine.knock_events",
                    label = "Knock events (estimated)",
                    unit = "",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 29),
                    gaugeMin = 0.0,
                    gaugeMax = 20.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("knock", "detonation", "timing retard", "ignition pull", "octane"),
                    derivedMetric = DerivedMetric.KNOCK_EVENTS,
                ),
                FieldDefinition(
                    id = "engine.power_detail_airflow",
                    label = "Power detail: airflow vs best",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 100.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("power reduction", "airflow estimate", "boost withheld", "limp mode"),
                    derivedMetric = DerivedMetric.AIRFLOW_AVAILABLE,
                ),
                FieldDefinition(
                    id = "engine.power_detail_throttle",
                    label = "Power detail: throttle cut vs pedal",
                    unit = "%",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 100.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("power reduction", "torque intervention", "throttle cut", "pedal vs target"),
                    derivedMetric = DerivedMetric.THROTTLE_REDUCTION,
                ),
                FieldDefinition(
                    id = "engine.power_detail_boost",
                    label = "Power detail: MAP below reference",
                    unit = "kPa",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 43),
                    gaugeMin = 0.0,
                    gaugeMax = 80.0,
                    decimals = 0,
                    enabled = false,
                    searchTerms = listOf("boost deficit", "manifold pressure", "power reduction"),
                    derivedMetric = DerivedMetric.BOOST_DEFICIT,
                ),
                FieldDefinition(
                    id = "engine.power_detail_timing",
                    label = "Power detail: timing below best",
                    unit = "deg",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 15.0,
                    decimals = 1,
                    enabled = false,
                    searchTerms = listOf("power reduction", "ignition retard", "knock", "timing loss"),
                    derivedMetric = DerivedMetric.TIMING_DEFICIT_SHORT,
                ),
                FieldDefinition(
                    id = "engine.power_detail_timing_long",
                    label = "Power detail: timing below best (long-term)",
                    unit = "deg",
                    request = SUZUKI_ENGINE_00,
                    decode = DecodeSpec(skipBytes = 40, byteLength = 2),
                    gaugeMin = 0.0,
                    gaugeMax = 10.0,
                    decimals = 1,
                    enabled = false,
                    searchTerms = listOf("power reduction", "limp mode", "learned retard", "octane", "knock adaptation"),
                    derivedMetric = DerivedMetric.TIMING_DEFICIT_LONG,
                ),
                FieldDefinition(
                    id = ESTIMATED_LATERAL_G_ID,
                    label = "Lateral G",
                    unit = "G",
                    request = ABS_00,
                    decode = DecodeSpec(skipBytes = 20, byteLength = 1, scale = 0.02, offset = -2.56),
                    gaugeMin = -2.56,
                    gaugeMax = 2.54,
                    decimals = 2,
                    enabled = false,
                    recordEnabled = true,
                    searchTerms = listOf("g force", "lateral acceleration", "abs", "esp"),
                ),
                FieldDefinition(
                    id = GForceFieldIds.METER,
                    label = "G-meter",
                    unit = "",
                    request = ABS_00,
                    decode = DecodeSpec(),
                    gaugeMin = -1.5,
                    gaugeMax = 1.5,
                    decimals = 2,
                    enabled = true,
                    recordEnabled = false,
                    isGForceMeter = true,
                    searchTerms = listOf("g-meter", "g meter", "gmeter", "g force", "lateral acceleration", "braking", "acceleration"),
                ),
                FieldDefinition(
                    id = FieldDefinition.CLOCK_ID,
                    label = "Clock",
                    unit = "",
                    // Never sent: the clock shows the phone's time (see FieldDefinition.isClock).
                    request = ABS_00,
                    decode = DecodeSpec(),
                    enabled = false,
                    recordEnabled = false,
                    searchTerms = listOf("time", "digital clock"),
                ),
                FieldDefinition(
                    id = FieldDefinition.SPACER_ID,
                    label = "Spacer (text rows)",
                    unit = "",
                    // Never sent (see FieldDefinition.isSpacer).
                    request = ABS_00,
                    decode = DecodeSpec(),
                    enabled = false,
                    recordEnabled = false,
                    searchTerms = listOf("gap", "blank", "align right"),
                ),
                FieldDefinition(
                    id = GForceFieldIds.LONGITUDINAL,
                    label = "Longitudinal G",
                    unit = "G",
                    request = ABS_00,
                    // ABS byte 13, 0x80 at rest; confirmed against speed change on the 2026-12-04 drive.
                    decode = DecodeSpec(skipBytes = 13, byteLength = 1, scale = 0.02, offset = -2.56),
                    gaugeMin = -2.56,
                    gaugeMax = 2.54,
                    decimals = 2,
                    enabled = false,
                    recordEnabled = true,
                    searchTerms = listOf("g force", "longitudinal acceleration", "abs", "esp"),
                ),
            ),
        ).apply { applyDefaultLayout() }

        private const val BATTERY_ID = "engine.battery_voltage"
        private const val GEARBOX_OIL_ID = "at.oil_temp"
        private const val POWER_ID = "engine.power_estimate"

        // A new install's dashboard as row to slot: a text row (its last slot left open) above two rows of gauges, the
        // most important on the right, nearest the driver. Some ids are catalogue fields, placed once the catalogue is merged.
        private val DEFAULT_LAYOUT: Map<String, Pair<Int, Int>> = mapOf(
            "bcm.can.08.outside_temperature_p0" to (0 to 0),
            "engine.fuel_litres" to (0 to 1),
            "engine.can.00.bank_1_p21" to (0 to 2),
            "engine.speed" to (0 to 3),
            "engine.gear" to (0 to 4),
            GForceFieldIds.METER to (1 to 0),
            com.suzukiscope.core.session.PowerTorqueGauge.ID to (1 to 1),
            "engine.can.00.advance_angle_p27" to (1 to 2),
            "engine.rpm" to (1 to 3),
            "engine.boost_relative" to (1 to 4),
            "engine.power_reduction" to (2 to 0),
            "engine.can.00.intake_air_temperature_p145" to (2 to 1),
            BATTERY_ID to (2 to 2),
            "engine.water_temp" to (2 to 3),
            "engine.oil_temp" to (2 to 4),
        )
        private val DEFAULT_PARKED_IDS = setOf(
            "engine.can.00.air_flow_p38",
            "engine.can.00.fuel_rail_pressure_p28",
            "engine.can.00.bank_1_p17",
            "engine.can.00.bank_1_p18",
            "engine.throttle",
        )

        /** Every field the default layout uses, including the automatic's. */
        val DEFAULT_LAYOUT_IDS: Set<String> = DEFAULT_LAYOUT.keys + DEFAULT_PARKED_IDS + GEARBOX_OIL_ID

        // Outside temperature barely changes and is the only gauge read from the body module.
        private val CATALOG_UPDATE_EVERY_MS = mapOf("bcm.can.08.outside_temperature_p0" to 60_000L)

        private val UNSET_SCALE = 0.0 to 100.0
        private val CATALOG_SCALES: Map<String, Pair<Pair<Double, Double>, Pair<Double, Double>>> = mapOf(
            "engine.can.00.intake_air_temperature_p145" to ((-40.0 to 215.0) to (0.0 to 100.0)),
            "engine.can.00.air_flow_p38" to (UNSET_SCALE to (0.0 to 160.0)),
            "engine.can.00.advance_angle_p27" to (UNSET_SCALE to (-20.0 to 60.0)),
            "engine.can.00.bank_1_p17" to (UNSET_SCALE to (-30.0 to 30.0)),
            "engine.can.00.bank_1_p18" to (UNSET_SCALE to (-30.0 to 30.0)),
            "engine.can.00.bank_1_p21" to (UNSET_SCALE to (-30.0 to 30.0)),
            "engine.can.00.fuel_rail_pressure_p28" to (UNSET_SCALE to (0.0 to 25_000.0)),
        )
    }
}
