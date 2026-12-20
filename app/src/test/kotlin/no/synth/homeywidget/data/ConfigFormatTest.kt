package no.synth.homeywidget.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.HomeyConnection
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Test

/** The saved file format. A change here breaks configs that users already have. */
class ConfigFormatTest {
    private val golden = """
        {
          "connection": {"baseUrl": "https://192-168-1-10.homey.homeylocal.com", "encryptedApiKey": "c2VjcmV0", "homeyId": "abc123", "demo": false},
          "panels": [{
            "id": "p1",
            "name": "Living room",
            "tiles": [
              {"id": "t1", "label": "Lamp", "icon": "LIGHT", "action": {"type": "toggle", "deviceId": "lamp", "capabilityId": "onoff"}, "span": null},
              {"id": "t2", "label": "Vol +", "icon": "VOLUME_UP", "action": {"type": "set", "deviceId": "tv", "capabilityId": "volume_up", "value": true, "repeat": 3}, "span": null},
              {"id": "t3", "label": "Heat", "icon": "THERMOSTAT", "action": {"type": "step", "deviceId": "heater", "capabilityId": "target_temperature", "delta": 0.5}, "span": null},
              {"id": "t4", "label": "Lamp", "icon": "LIGHT", "action": {"type": "slider", "deviceId": "lamp", "capabilityId": "dim"}, "span": 2},
              {"id": "t5", "label": "TV", "icon": "SPEAKER", "action": {"type": "rocker",
                "down": {"type": "set", "deviceId": "tv", "capabilityId": "volume_down", "value": true, "repeat": 1},
                "up": {"type": "set", "deviceId": "tv", "capabilityId": "volume_up", "value": true, "repeat": 1}}, "span": null},
              {"id": "t6", "label": "Movie", "icon": "FLOW", "action": {"type": "flow", "flowId": "f1", "advanced": true}, "span": null}
            ],
            "slots": null
          }, {
            "id": "s1",
            "name": "Widget with 2 buttons",
            "tiles": [],
            "slots": 2
          }],
          "widgetPanels": {"42": "p1", "43": "s1"}
        }
    """.trimIndent()

    private val expected = AppConfig(
        connection = HomeyConnection("https://192-168-1-10.homey.homeylocal.com", "c2VjcmV0", "abc123"),
        panels = listOf(
            Panel(
                "p1", "Living room",
                listOf(
                    Tile("t1", "Lamp", TileIcon.LIGHT, TileAction.Toggle("lamp", "onoff")),
                    Tile("t2", "Vol +", TileIcon.VOLUME_UP, TileAction.SetValue("tv", "volume_up", JsonPrimitive(true), repeat = 3)),
                    Tile("t3", "Heat", TileIcon.THERMOSTAT, TileAction.Step("heater", "target_temperature", 0.5)),
                    Tile("t4", "Lamp", TileIcon.LIGHT, TileAction.Slider("lamp", "dim"), span = 2),
                    Tile(
                        "t5", "TV", TileIcon.SPEAKER,
                        TileAction.Rocker(
                            TileAction.SetValue("tv", "volume_down", JsonPrimitive(true)),
                            TileAction.SetValue("tv", "volume_up", JsonPrimitive(true)),
                        ),
                    ),
                    Tile("t6", "Movie", TileIcon.FLOW, TileAction.Flow("f1", advanced = true)),
                ),
            ),
            Panel("s1", "Widget with 2 buttons", slots = 2),
        ),
        widgetPanels = mapOf(42 to "p1", 43 to "s1"),
    )

    @Test
    fun `the saved format decodes`() {
        assertEquals(expected, AppConfigSerializer.decode(golden))
    }

    @Test
    fun `encoding gives the saved format`() {
        val encoded = configJson.encodeToString(AppConfig.serializer(), expected)
        assertEquals(Json.parseToJsonElement(golden), Json.parseToJsonElement(encoded))
    }

    @Test
    fun `an old config without newer fields decodes with defaults`() {
        val old = """{"connection": {"baseUrl": "http://10.0.0.2", "encryptedApiKey": "k"},
            "panels": [{"id": "p", "name": "P", "tiles": [{"id": "t", "label": "L", "icon": "POWER",
            "action": {"type": "set", "deviceId": "d", "capabilityId": "onoff", "value": true}}]}]}"""
        val config = AppConfigSerializer.decode(old)!!
        assertEquals(null, config.connection?.homeyId)
        assertEquals(false, config.connection?.demo)
        assertEquals(1, (config.panels.single().tiles.single().action as TileAction.SetValue).repeat)
        assertEquals(emptyMap<Int, String>(), config.widgetPanels)
    }
}
