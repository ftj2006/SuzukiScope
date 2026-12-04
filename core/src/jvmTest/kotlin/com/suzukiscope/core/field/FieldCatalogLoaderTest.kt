package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.math.roundToInt

class FieldCatalogLoaderTest {

    @Test
    fun loadsFullCatalogWithManyDisabledFields() {
        val catalog = FieldCatalogLoader.loadFullCatalog()
        assertTrue(catalog.size > 100, "expected the full extraction catalog to contain many fields, got ${catalog.size}")
        assertTrue(catalog.all { !it.enabled }, "catalog entries should ship disabled by default")
        assertTrue(catalog.map { it.id }.toSet().size == catalog.size, "field ids should be unique")
    }

    @Test
    fun registryMergesCatalogWithoutOverridingExistingEnabledState() {
        val registry = FieldRegistry.withExampleDefaults()
        val before = registry.fields.size
        registry.mergeCatalog(FieldCatalogLoader.loadFullCatalog())
        assertTrue(registry.fields.size > before)
        // Example defaults are still enabled after merging in the (disabled) full catalog.
        assertTrue(registry.fields.filter { it.id.startsWith("engine.coolant_temp") }.all { it.enabled })
    }

    @Test
    fun catalogMergeKeepsEstimatedLateralGEnabledWithoutDuplicates() {
        val registry = FieldRegistry.withExampleDefaults()
        registry.mergeCatalog(FieldCatalogLoader.loadFullCatalog())
        val field = registry.get("abs.can.261_56100_61mb_00.g_sensor_lateral_p18")!!

        assertTrue(field.enabled)
        assertTrue(field.recordEnabled)
        assertEquals("Lateral G (estimated)", field.label)
        assertEquals(-2.56, field.gaugeMin)
        assertEquals(2.54, field.gaugeMax)
        assertEquals(2, field.decimals)
        assertEquals(1, registry.fields.count { it.request == field.request && it.decode == field.decode })
        assertTrue(registry.get("abs.g_meter")?.isGForceMeter == true)
    }

    @Test
    fun unconfirmedCandidatesAreExplicitlyLabelledAndSearchable() {
        val catalog = FieldCatalogLoader.loadFullCatalog().associateBy { it.id }
        val fuelStatus = catalog.getValue("engine.can.00.inferred_fuel_status_p15")
        val wheelSpeed = catalog.getValue("abs.can.261_56100_61mb_00.inferred_wheel_speed_a_p7")

        assertTrue(fuelStatus.label.startsWith("Unconfirmed:"))
        assertTrue("open loop" in fuelStatus.searchTerms)
        assertTrue(wheelSpeed.label.startsWith("Unconfirmed:"))
        assertTrue("wheel slip" in wheelSpeed.searchTerms)
        assertTrue(!fuelStatus.enabled && !wheelSpeed.enabled)

        assertEquals(2, catalog.getValue("engine.can.00.o2_sensor_bank_1_sensor_1_p74").decimals)
        assertEquals(2, catalog.getValue("engine.can.00.o2_sensor_bank_1_sensor_2_p75").decimals)
        assertEquals(2, catalog.getValue("engine.can.00.a_f_sensor_bank1_sensor_1_p82").decimals)
    }

    @Test
    fun motorDataValidatedValuesDecodeFromIntegerBytes() {
        val catalog = FieldCatalogLoader.loadFullCatalog().associateBy { it.id }
        val vectors = listOf(
            Triple("engine.can.00.oil_temp_p8", 119.0, 79.0),
            Triple("engine.can.00.bank_1_p17", 128.0, 0.0),
            Triple("engine.can.00.bank_1_p18", 126.0, -1.56),
            Triple("engine.can.00.bank_1_p21", 126.0, -1.56),
            Triple("engine.can.00.advance_angle_p27", 128.0, 0.0),
            Triple("engine.can.00.fuel_rail_pressure_p28", 60.0, 600.0),
            Triple("engine.can.00.target_fuel_rail_pressure_p30", 68.0, 680.0),
            Triple("engine.can.00.calculated_load_value_p34", 0.0, 0.0),
            Triple("engine.can.00.engine_rpm_p35", 0.0, 0.0),
            Triple("engine.can.00.speed_p40", 0.0, 0.0),
            Triple("engine.can.00.abs_pressure_p41", 84.0, 84.0),
            Triple("engine.can.00.engine_temp_p42", 122.0, 82.0),
            Triple("engine.can.00.intake_temp_p43", 98.0, 58.0),
            Triple("engine.can.00.bar_pressure_p44", 84.0, 84.0),
            Triple("engine.can.00.evap_canister_purge_value_p45", 0.0, 0.0),
            Triple("engine.can.00.wastegate_valve_p47", 9.0, 3.53),
            Triple("engine.can.00.isc_iac_control_throttle_p58", 21.0, 8.24),
            Triple("engine.can.00.main_throttle_sensor_p59", 43.9, 0.86),
            Triple("engine.can.00.assistant_throttle_sensor_p60", 208.1, 4.08),
            Triple("engine.can.00.main_accelerator_sensor_p61", 38.3, 0.75),
            Triple("engine.can.00.assistant_accelerator_sensor_p62", 18.9, 0.37),
            Triple("engine.can.00.acceleration_pedal_position_p63", 0.0, 0.0),
            Triple("engine.can.00.throttle_p64", 26.0, 10.2),
            Triple("engine.can.00.target_throttle_position_p65", 4.0, 1.57),
            Triple("engine.can.00.voltage_p97", 12090.0, 12.09),
            Triple("engine.can.00.fuel_level_p99", 58.0, 22.75),
            Triple("engine.can.00.refrigerant_pressure_p100", 69.0, 760.0),
            Triple("engine.can.00.generator_field_monitor_duty_p103", 39.0, 15.29),
            Triple("engine.can.00.battery_current_p107", 146.0, 14.51),
            Triple("engine.can.00.battery_temperature_p111", 93.0, 53.0),
            Triple("engine.can.00.generator_regulator_voltage_com_p120", 128.0, 12.8),
            Triple("abs.can.00.battery_voltage_p12", 151.0, 11.84),
            Triple("abs.can.00.steering_angle_offset_p14", 136.0, 4.0),
            Triple("abs.can.00.master_cylinder_pressure_p17", 20.0, 0.0),
            Triple("abs.can.00.g_sensor_lateral_p18", 127.0, -0.02),
            Triple("abs.can.00.yaw_rate_sensor_p19", 32767.0, -0.05),
            Triple("abs.can.00.engine_speed_p22", 0.0, 0.0),
        )
        for ((id, rawValue, expected) in vectors) {
            val spec = catalog.getValue(id).decode
            val payload = ByteArray(spec.skipBytes + spec.byteLength)
            val raw = rawValue.roundToInt()
            for (index in 0 until spec.byteLength) {
                payload[spec.skipBytes + index] = (raw shr (8 * (spec.byteLength - index - 1))).toByte()
            }
            assertEquals(expected, FieldCodec.decode(spec, payload), 0.01, id)
        }
    }

    @Test
    fun motorDataAdditionsAreVisibleAndUnsafeDuplicatesAreAbsent() {
        val catalog = FieldCatalogLoader.loadFullCatalog()
        val ids = catalog.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue("engine.can.00.mass_air_flow_p39" !in ids)
        assertTrue("engine.can.00.fuel_system_p15b0" !in ids)
        assertEquals(2, catalog.single { it.id == "engine.can.00.air_flow_p38" }.decode.byteLength)
        val registry = FieldRegistry.withExampleDefaults().apply { mergeCatalog(catalog) }
        val addedIds = listOf(
            "engine.can.00.brake_switch_p125b0",
            "engine.can.00.electric_load_p125b2",
            "engine.can.00.pnp_signal_p127b1",
            "engine.can.00.res_acc_switch_cruise_control_p131b1",
            "engine.can.00.set_coast_switch_cruise_control_p131b3",
            "engine.can.00.on_off_switch_cruise_control_p131b6",
            "abs.can.00.brake_switch_p24",
            "abs.can.00.stability_control_p40b0",
            "abs.can.00.abs_solenoid_fr_out_p43b0",
            "abs.can.00.abs_solenoid_fl_in_p43b1",
            "abs.can.00.abs_solenoid_fl_out_p43b2",
            "abs.can.00.abs_solenoid_rr_in_p43b3",
            "abs.can.00.abs_solenoid_rr_out_p43b4",
            "abs.can.00.abs_solenoid_rl_in_p43b5",
            "abs.can.00.abs_solenoid_rl_out_p43b6",
            "abs.can.00.cut_solenoid_1_p43b7",
            "abs.can.00.solenoid_valve_relay_p44b0",
            "abs.can.00.hill_hold_control_p44b7",
            "abs.can.00.ipc_communication_state_p46b0",
        )
        for (id in addedIds) {
            val field = registry.get(id)
            assertTrue(field != null, "$id was removed by catalogue merging")
            assertTrue(field.label.startsWith("Unconfirmed:") && !field.enabled, id)
        }
        val text = requireNotNull(javaClass.getResourceAsStream("/suzuki-fields-catalog.json")).bufferedReader().use { it.readText() }
        assertEquals(catalog.size, FieldRegistry().apply { loadFromJson(text) }.fields.size)
    }

    @Test
    fun overlappingAndUnvalidatedMotorDataMappingsStayUnchanged() {
        val catalog = FieldCatalogLoader.loadFullCatalog().associateBy { it.id }
        val airflow = catalog.getValue("engine.can.00.air_flow_p38")
        val targetIdle = catalog.getValue("engine.can.00.target_idle_speed_p37")
        val payload = ByteArray(42)
        payload[39] = 105
        payload[40] = 39
        payload[41] = 88
        assertEquals(100.72, FieldCodec.decode(airflow.decode, payload), 0.001)
        assertEquals(1, targetIdle.decode.byteLength)
        assertEquals("PS signal", catalog.getValue("engine.can.00.ps_signal_p132b2").label)
        assertTrue(catalog.getValue("engine.can.00.inferred_clutch_switch_p133b5").label.startsWith("Unconfirmed:"))
    }
}
