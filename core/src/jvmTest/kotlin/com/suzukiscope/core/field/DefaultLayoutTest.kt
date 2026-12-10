package com.suzukiscope.core.field

import com.suzukiscope.core.layout.AutoLayoutConfig
import com.suzukiscope.core.layout.shownFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DefaultLayoutTest {
    private val registry = FieldRegistry.withExampleDefaults().apply {
        mergeCatalog(FieldCatalogLoader.loadFullCatalog())
        applyDefaultLayout()
    }

    private fun row(index: Int) = AutoLayoutConfig().shownFields(registry.fields)
        .filter { it.autoRow == index }.sortedBy { it.autoSlot }.map { it.label }

    private fun parked() = registry.fields.filter { it.enabled && it.autoRow == null }.map { it.label }.toSet()

    @Test
    fun everyDefaultGaugeExistsAndSitsWhereAgreed() {
        assertEquals(emptyList(), FieldRegistry.DEFAULT_LAYOUT_IDS.filter { registry.get(it) == null })
        assertEquals(listOf("Outside temperature", "Fuel in tank", "Total fuel trim", "Speed", "Gear"), row(0))
        assertEquals(listOf("G-meter", "Power and torque (estimated)", "Timing advance", "Engine RPM", "Boost (relative)"), row(1))
        assertEquals(
            listOf("Power reduction", "Intake air temperature (B)", "Battery Voltage", "Water Temperature", "Oil Temperature"),
            row(2),
        )
        assertEquals(setOf("Mass air flow", "Fuel rail pressure", "Short term fuel trim", "Long term fuel trim", "Throttle plate (actual)"), parked())
    }

    @Test
    fun outsideTemperatureIsReadOnceAMinute() {
        assertEquals(60_000L, registry.get("bcm.can.08.outside_temperature_p0")!!.updateEveryMs)
    }

    @Test
    fun anAutomaticSwapsBatteryForGearboxTemperatureInPlace() {
        registry.useGearboxGauge()
        assertEquals("Gearbox oil temperature", row(2)[2])
        assertNull(registry.get("engine.battery_voltage")!!.autoRow)
    }

    @Test
    fun aMovedBatteryGaugeIsLeftAlone() {
        registry.setAutoPlacement("engine.battery_voltage", 0, 0)
        registry.useGearboxGauge()
        assertEquals(false, registry.get("at.oil_temp")!!.enabled)
    }

    @Test
    fun anOlderInstallSwapsPowerForPowerAndTorqueInPlace() {
        val twin = com.suzukiscope.core.session.PowerTorqueGauge.ID
        // As laid out before 1.6.61.
        registry.setEnabled(twin, false)
        registry.setAutoPlacement(twin, null, null)
        registry.setEnabled("engine.power_estimate", true)
        registry.setAutoPlacement("engine.power_estimate", 1, 1)
        registry.usePowerTorqueGauge()
        assertEquals("Power and torque (estimated)", row(1)[1])
        assertEquals(false, registry.get("engine.power_estimate")!!.enabled)
    }

    @Test
    fun aMovedPowerGaugeIsLeftAlone() {
        val twin = com.suzukiscope.core.session.PowerTorqueGauge.ID
        registry.setEnabled(twin, false)
        registry.setAutoPlacement(twin, null, null)
        registry.setEnabled("engine.power_estimate", true)
        registry.setAutoPlacement("engine.power_estimate", 0, 0)
        registry.usePowerTorqueGauge()
        assertEquals(false, registry.get(twin)!!.enabled)
    }

    @Test
    fun resetKeepsTheUsersLimits() {
        registry.setThresholds("engine.oil_temp", 100.0, 105.0)
        registry.setEnabled("engine.knock_events", true)
        registry.applyDefaultLayout()
        assertEquals(105.0, registry.get("engine.oil_temp")!!.criticalThreshold)
        assertEquals(false, registry.get("engine.knock_events")!!.enabled)
    }
}

class DefaultLayoutOverVariantsTest {
    @Test
    fun resetStillFindsOutsideTemperatureWhenAnotherVariantWasPicked() {
        val catalog = FieldCatalogLoader.loadFullCatalog()
        val variant = catalog.first { it.id == "bcm.can.gv32_08.outside_temperature_p0" }
        val registry = FieldRegistry.withExampleDefaults()
        registry.add(variant.copy(enabled = true))
        registry.mergeCatalog(catalog)
        registry.applyDefaultLayout()
        assertEquals(0, registry.get("bcm.can.08.outside_temperature_p0")?.autoRow)
    }

    @Test
    fun savedLayoutsGainTheColdLimitUnlessTheUserCleared() {
        val older = FieldRegistry.withExampleDefaults()
        older.setColdThreshold("engine.water_temp", null)
        val saved = older.toJson()

        val registry = FieldRegistry.withExampleDefaults().apply { loadFromJson(saved) }

        assertEquals(70.0, registry.get("engine.oil_temp")?.coldThreshold)
        assertEquals(50.0, registry.get("at.oil_temp")?.coldThreshold)
        assertNull(registry.get("engine.water_temp")?.coldThreshold)
    }

    @Test
    fun alertChoicesAndColdEngineLimitsSurviveASave() {
        val older = FieldRegistry.withExampleDefaults()
        older.setAlertSounds("engine.oil_temp", chime = false, speak = true)
        older.setColdEngineLimit("engine.rpm", 3500.0)

        val registry = FieldRegistry.withExampleDefaults().apply { loadFromJson(older.toJson()) }

        assertEquals(false, registry.get("engine.oil_temp")?.chimeOnCritical)
        assertEquals(true, registry.get("engine.oil_temp")?.speakOnCritical)
        assertEquals(3500.0, registry.get("engine.rpm")?.coldEngineLimit)
        assertEquals(0.5, registry.get("engine.boost_relative")?.coldEngineLimit)
    }
}
