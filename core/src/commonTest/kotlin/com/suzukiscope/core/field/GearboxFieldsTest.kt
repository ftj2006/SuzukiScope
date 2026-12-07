package com.suzukiscope.core.field

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GearboxFieldsTest {
    // A `7E1 21 05` reply recorded in 5th gear on the 2026-12-07 automatic drive.
    private val reply = "6105145417E07C2FA30C680715FFFFFFFFFF03E8013002D101EEFF01A40064FFFFFF03EC012E02D0FF00C801A30063FFFFFF117200001002F202F282540000001BD00000FF0675FFFFFF0FFF0FFF0000FFFF000E0500FF7F00FFFFFFFFFFFF1E77FF7D1E03E3030B03532E0000FFFFFFFFFFFFFF00FF00FF0000C0000004FF00FFFF0000".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val registry = FieldRegistry.withExampleDefaults()

    @Test
    fun gearboxOilTemperatureAndConverterSlipDecodeFromTheRecordedTable() {
        val oil = registry.get("at.oil_temp")!!
        val slip = registry.get("at.converter_slip")!!
        assertEquals(84.0, FieldCodec.decode(oil.decode, reply))
        assertEquals(-184.5, FieldCodec.decode(slip.decode, reply))
        assertFalse(oil.enabled || slip.enabled)
        assertEquals(0x7E1, oil.request.targetAddress)
        assertEquals(oil.request, slip.request)
    }

    @Test
    fun leverPositionAndTorqueDecodeFromTheRecordedTable() {
        val lever = registry.get("at.lever_position")!!
        val torque = registry.get("at.torque")!!
        assertEquals("M", lever.decode.valueLabels?.get(FieldCodec.decode(lever.decode, reply).toInt()))
        assertEquals((((reply[55].toInt() and 0xFF) shl 8) or (reply[56].toInt() and 0xFF)) * 0.25 - 200.0, FieldCodec.decode(torque.decode, reply))
        assertFalse(lever.enabled || torque.enabled)
    }
}
