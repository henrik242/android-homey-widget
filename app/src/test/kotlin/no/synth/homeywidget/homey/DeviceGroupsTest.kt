package no.synth.homeywidget.homey

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceGroupsTest {
    private val devices: List<HomeyDevice> = HomeyClient.json.decodeFromString<Map<String, HomeyDevice>>(DEVICES_JSON)
        .values.map { d -> d.copy(zoneName = mapOf("z1" to "Stue", "z2" to "Gang")[d.zone]) }

    private val sensor = HomeyDevice(
        id = "t1", name = "Termometer", zoneName = "Stue",
        capabilitiesObj = mapOf("measure_temperature" to CapabilityState(type = "number", setable = false)),
    )

    @Test
    fun groupsByZoneAndDropsSensors() {
        val groups = groupDevices(devices + sensor + devices.first().copy(id = "x", name = "Loose", zoneName = null))
        assertEquals(listOf("Gang", "Stue", NO_ZONE), groups.map { it.zone })
        assertEquals(listOf("Klipsch", "Living room"), groups[1].devices.map { it.name })
    }

    @Test
    fun searchMatchesNameOrZone() {
        assertEquals(listOf("Front door"), groupDevices(devices, "front").flatMap { g -> g.devices.map { it.name } })
        assertEquals(listOf("Stue"), groupDevices(devices, "stu").map { it.zone })
    }
}
