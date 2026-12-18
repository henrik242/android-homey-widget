package no.synth.homeywidget.homey

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceGroupsTest {
    private val devices: List<HomeyDevice> = HomeyClient.apiJson.decodeFromString<Map<String, HomeyDevice>>(DEVICES_JSON)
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

    @Test
    fun zonesWithTheSameNameStayApart() {
        val zones = mapOf(
            "f1" to HomeyZone("f1", "1st floor"), "f2" to HomeyZone("f2", "2nd floor"),
            "b1" to HomeyZone("b1", "Bedroom", parent = "f1"), "b2" to HomeyZone("b2", "Bedroom", parent = "f2"),
        )
        val names = zoneNames(zones)
        assertEquals("Bedroom (1st floor)", names["b1"])
        assertEquals("Bedroom (2nd floor)", names["b2"])
        assertEquals("1st floor", names["f1"])
        val lamp = devices.first { it.name == "Living room" }
        val groups = groupDevices(listOf(
            lamp.copy(id = "a", zone = "b1", zoneName = "Bedroom"),
            lamp.copy(id = "b", zone = "b2", zoneName = "Bedroom"),
        ))
        assertEquals(listOf("b1", "b2"), groups.map { it.key })
    }

    @Test
    fun filtersFlowsByName() {
        val flows = listOf(FlowRef("1", "Movie night", false), FlowRef("2", "Away", true))
        assertEquals(listOf("2"), filterFlows(flows, " away ").map { it.id })
        assertEquals(flows, filterFlows(flows, ""))
    }
}
