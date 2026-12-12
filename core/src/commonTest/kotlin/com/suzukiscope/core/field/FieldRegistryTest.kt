package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FieldRegistryTest {

    private val table00 = RequestSpec(targetAddress = 0x7E0, mode = 0x21, params = listOf(0x00), responsePrefixBytes = 0, responseSuffixBytes = 0)

    private fun field(id: String, skip: Int, enabled: Boolean = false, bit: Int? = null) =
        FieldDefinition(id, id, "", table00, DecodeSpec(skipBytes = skip, bit = bit), enabled = enabled)

    @Test
    fun shortNameIsTrimmedClearedWhenBlankAndSurvivesSaveAndLoad() {
        val registry = FieldRegistry(listOf(field("engine.fuel_level", 20, enabled = true)))
        registry.setShortName("engine.fuel_level", "  Fuel ")
        assertEquals("Fuel", registry.get("engine.fuel_level")?.shortName)

        val reloaded = FieldRegistry(listOf(field("engine.fuel_level", 20, enabled = true)))
        reloaded.loadFromJson(registry.toJson())
        assertEquals("Fuel", reloaded.get("engine.fuel_level")?.shortName)

        registry.setShortName("engine.fuel_level", "   ")
        assertEquals(null, registry.get("engine.fuel_level")?.shortName)
    }

    @Test
    fun aHiddenTitleSurvivesSaveAndLoad() {
        val registry = FieldRegistry(listOf(field("engine.boost", 20, enabled = true)))
        registry.setHideTitle("engine.boost", true)
        val reloaded = FieldRegistry(listOf(field("engine.boost", 20, enabled = true)))
        reloaded.loadFromJson(registry.toJson())
        assertEquals(true, reloaded.get("engine.boost")?.hideTitle)
    }

    @Test
    fun mergeCatalogLeavesOutFieldsReadingTheSameBytes() {
        val registry = FieldRegistry(listOf(field("engine.temp", 44, enabled = true)))
        registry.mergeCatalog(
            listOf(
                field("engine.can.00.engine_temp_p42", 44),
                field("engine.can.00.fan_p126b0", 128, bit = 0),
                field("at.can.00.fan_copy_p126b0", 128, bit = 0),
                field("engine.can.00.pump_p126b1", 128, bit = 1),
            ),
        )
        assertEquals(listOf("engine.temp", "engine.can.00.fan_p126b0", "engine.can.00.pump_p126b1"), registry.fields.map { it.id })
    }

    @Test
    fun mergeCatalogDropsUnselectedFieldsNoLongerInTheCatalogAndRefreshesDecode() {
        val registry = FieldRegistry()
        registry.mergeCatalog(listOf(field("engine.can.00.old_p1", 3), field("engine.can.00.kept_p2", 4), field("engine.can.00.mine_p5", 7)))
        registry.setEnabled("engine.can.00.mine_p5", true)
        registry.mergeCatalog(listOf(field("engine.can.00.kept_p2", 4, bit = 3)))
        assertEquals(listOf("engine.can.00.kept_p2", "engine.can.00.mine_p5"), registry.fields.map { it.id })
        assertEquals(3, registry.get("engine.can.00.kept_p2")?.decode?.bit)
    }

    @Test
    fun mergeCatalogRefreshesSearchAliasesWithoutChangingSelection() {
        val id = "engine.can.00.test_p17"
        val registry = FieldRegistry(listOf(field(id, 19, enabled = true).copy(searchTerms = listOf("old alias"))))
        registry.mergeCatalog(listOf(field(id, 19).copy(searchTerms = listOf("new alias"))))

        assertEquals(listOf("new alias"), registry.get(id)?.searchTerms)
        assertEquals(true, registry.get(id)?.enabled)
    }

    @Test
    fun throttleFieldsDistinguishPedalActualAndTarget() {
        val fields = FieldRegistry.withExampleDefaults().fields.associateBy { it.id }

        assertEquals("Accelerator pedal", fields.getValue("engine.accelerator_pedal").label)
        assertEquals(65, fields.getValue("engine.accelerator_pedal").decode.skipBytes)
        assertEquals("Throttle plate (actual)", fields.getValue("engine.throttle").label)
        assertEquals(66, fields.getValue("engine.throttle").decode.skipBytes)
        assertEquals("Throttle target", fields.getValue("engine.throttle_target").label)
        assertEquals(67, fields.getValue("engine.throttle_target").decode.skipBytes)
    }

    @Test
    fun estimatedAbsLateralGIsRecordedWithTheCapturedStationaryValue() {
        val field = FieldRegistry.withExampleDefaults().get("abs.can.261_56100_61mb_00.g_sensor_lateral_p18")!!
        val payload = ByteArray(21).apply { this[20] = 0x7F }

        assertEquals("Lateral G", field.label)
        assertEquals("G", field.unit)
        assertEquals(false, field.enabled)
        assertEquals(true, field.recordEnabled)
        assertEquals(-2.56, field.gaugeMin)
        assertEquals(2.54, field.gaugeMax)
        assertEquals(-0.02, FieldCodec.decode(field.decode, payload), 0.0001)
    }

    @Test
    fun gMeterIsASeparateCompositeFieldFromItsLateralSensor() {
        val registry = FieldRegistry.withExampleDefaults()
        val lateral = registry.get("abs.can.261_56100_61mb_00.g_sensor_lateral_p18")!!
        val meter = registry.get("abs.g_meter")!!

        assertTrue(lateral.recordEnabled)
        assertEquals("Lateral G", lateral.label)
        assertTrue(meter.enabled)
        assertTrue(meter.isGForceMeter)
        assertEquals("G-meter", meter.label)
        assertFalse(meter.recordEnabled)
    }

    @Test
    fun upgradesPreviouslySavedLateralGAndThenRespectsLaterUserSelection() {
        val id = "abs.can.261_56100_61mb_00.g_sensor_lateral_p18"
        val oldField = FieldDefinition(
            id = id,
            label = "G sensor (lateral)",
            unit = "G",
            request = RequestSpec(0x261, mode = 0x21, params = listOf(0x00)),
            decode = DecodeSpec(skipBytes = 20, scale = 0.02, offset = -2.56),
            enabled = false,
            recordEnabled = false,
        )
        val registry = FieldRegistry.withExampleDefaults()
        registry.loadFromJson(FieldRegistry(listOf(oldField)).toJson())
        assertTrue(registry.get(id)!!.enabled)
        assertTrue(registry.get(id)!!.recordEnabled)
        assertEquals(-2.56, registry.get(id)!!.gaugeMin)
        assertEquals(2.54, registry.get(id)!!.gaugeMax)

        registry.setEnabled(id, false)
        val restored = FieldRegistry.withExampleDefaults().apply { loadFromJson(registry.toJson()) }
        assertFalse(restored.get(id)!!.enabled)
    }

    @Test
    fun retiredObdFuelTrimsAreDroppedFromSavedSettings() {
        val registry = FieldRegistry.withExampleDefaults()
        val json = registry.toJson().replace("\"engine.rpm\"", "\"engine.fuel_trim_short_obd\"")
        val loaded = FieldRegistry.withExampleDefaults().apply { loadFromJson(json) }
        assertEquals(null, loaded.get("engine.fuel_trim_short_obd"))
    }
}
