package no.synth.homeywidget.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.homey.HomeyClient
import no.synth.homeywidget.homey.HomeyException
import no.synth.homeywidget.homey.groupDevices
import no.synth.homeywidget.homey.run
import no.synth.homeywidget.homey.setLevel
import no.synth.homeywidget.model.TileAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoHomeyTest {
    private val demo = DemoHomey(latencyMs = 0)
    private val client = HomeyClient(DemoHomey.URL, "demo", demo.engine())

    @Test
    fun `devices are grouped into rooms`() = runTest {
        val devices = client.devices().values.toList()
        val zones = client.zones()
        val named = devices.map { d -> d.copy(zoneName = zones[d.zone]?.name) }
        assertEquals(listOf("Hallway", "Kitchen", "Living room"), groupDevices(named, "").map { it.zone }.sorted())
    }

    @Test
    fun `every button on the demo panel works`() = runTest {
        for (tile in demo.panel().tiles) {
            when (val action = tile.action) {
                is TileAction.Rocker -> {
                    client.run(action.down)
                    client.run(action.up)
                }
                is TileAction.Slider -> client.setLevel(action, client.device(action.deviceId).capabilitiesObj[action.capabilityId], 0.5)
                else -> client.run(action)
            }
        }
    }

    @Test
    fun `toggling remembers the new state`() = runTest {
        val tv = demo.panel().tiles.single { it.id == "demo-tv" }.action as TileAction.Toggle
        client.run(tv)
        assertEquals(JsonPrimitive(true), demo.value(tv.deviceId, "onoff"))
        client.run(tv)
        assertEquals(JsonPrimitive(false), demo.value(tv.deviceId, "onoff"))
    }

    @Test
    fun `dimming to zero turns the light off`() = runTest {
        val slider = demo.panel().tiles.single { it.id == "demo-ceiling" }.action as TileAction.Slider
        client.setLevel(slider, client.device(slider.deviceId).capabilitiesObj["dim"], 0.0)
        assertEquals(JsonPrimitive(false), demo.value(slider.deviceId, "onoff"))
    }

    @Test
    fun `good night turns lights off and locks the door`() = runTest {
        val flow = client.flows().single { it.name == "Good night" }
        client.triggerFlow(flow.id, flow.advanced)
        assertEquals(JsonPrimitive(false), demo.value("demo-ceiling-light", "onoff"))
        assertEquals(JsonPrimitive(true), demo.value("demo-front-door", "locked"))
    }

    @Test
    fun `target temperature steps on its grid and stays in range`() = runTest {
        val heat = demo.panel().tiles.single { it.id == "demo-heat" }.action as TileAction.Rocker
        repeat(30) { client.run(heat.up) }
        assertEquals(30.0, demo.value("demo-heat-pump", "target_temperature")!!.content.toDouble(), 0.0)
    }

    @Test
    fun `unknown devices answer not found`() = runTest {
        val error = runCatching { client.device("nope") }.exceptionOrNull()
        assertTrue(error is HomeyException && error.status == 404)
    }
}
