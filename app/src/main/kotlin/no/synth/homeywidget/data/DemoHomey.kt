package no.synth.homeywidget.data

import android.content.Context
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.CapabilityState
import no.synth.homeywidget.homey.HomeyClient
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.homey.HomeyFlow
import no.synth.homeywidget.homey.HomeyZone
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

/** Names in the demo, in the app's language. */
data class DemoNames(
    val livingRoom: String = "Living room",
    val hallway: String = "Hallway",
    val kitchen: String = "Kitchen",
    val ceilingLight: String = "Ceiling light",
    val tv: String = "TV",
    val speaker: String = "Speaker",
    val frontDoor: String = "Front door",
    val kitchenLights: String = "Kitchen lights",
    val heatPump: String = "Heat pump",
    val goodNight: String = "Good night",
    val movieTime: String = "Movie time",
    val panel: String = "Demo",
) {
    companion object {
        fun from(context: Context) = DemoNames(
            livingRoom = context.getString(R.string.preview_panel),
            hallway = context.getString(R.string.demo_hallway),
            kitchen = context.getString(R.string.demo_kitchen),
            ceilingLight = context.getString(R.string.preview_light),
            tv = context.getString(R.string.preview_tv),
            speaker = context.getString(R.string.preview_speaker),
            frontDoor = context.getString(R.string.preview_door),
            kitchenLights = context.getString(R.string.demo_kitchen_lights),
            heatPump = context.getString(R.string.demo_heat_pump),
            goodNight = context.getString(R.string.demo_good_night),
            movieTime = context.getString(R.string.demo_movie_time),
            panel = context.getString(R.string.demo_panel),
        )
    }
}

/**
 * A made-up Homey that answers the Web API in memory, so that the app and the widget can be tried
 * without one. Changes last until the app process ends.
 */
class DemoHomey(private val names: DemoNames = DemoNames(), private val latencyMs: Long = 250) {
    private val devices = sampleDevices().associateBy { it.id }.toMutableMap()

    private val zones = listOf(
        HomeyZone(LIVING_ROOM, names.livingRoom),
        HomeyZone(HALLWAY, names.hallway),
        HomeyZone(KITCHEN, names.kitchen),
    ).associateBy { it.id }

    private val flows = listOf(
        HomeyFlow(GOOD_NIGHT, names.goodNight, triggerable = true),
        HomeyFlow(MOVIE_TIME, names.movieTime, triggerable = true),
    ).associateBy { it.id }

    /** A client engine backed by this demo. Each client gets its own engine; they share the state. */
    fun engine(): HttpClientEngine = MockEngine { request ->
        val path = request.url.encodedPath.removePrefix("/api/manager/")
        when {
            request.method == HttpMethod.Get && path == "devices/device/" ->
                json(encode(MapSerializer(String.serializer(), HomeyDevice.serializer()), snapshot()))
            request.method == HttpMethod.Get && path.startsWith("devices/device/") -> {
                val device = synchronized(this@DemoHomey) { devices[path.substringAfterLast('/')] }
                if (device == null) notFound() else json(encode(HomeyDevice.serializer(), device))
            }
            request.method == HttpMethod.Get && path == "zones/zone/" ->
                json(encode(MapSerializer(String.serializer(), HomeyZone.serializer()), zones))
            request.method == HttpMethod.Get && path == "flow/flow/" ->
                json(encode(MapSerializer(String.serializer(), HomeyFlow.serializer()), flows))
            request.method == HttpMethod.Get && path == "flow/advancedflow/" -> json("{}")
            request.method == HttpMethod.Put && "/capability/" in path -> {
                val deviceId = path.removePrefix("devices/device/").substringBefore('/')
                val capabilityId = path.substringAfterLast('/')
                val body = HomeyClient.apiJson.parseToJsonElement(request.body.toByteArray().decodeToString())
                delay(latencyMs)
                if (set(deviceId, capabilityId, body.jsonObject.getValue("value"))) json("null") else notFound()
            }
            request.method == HttpMethod.Post && path.endsWith("/trigger") -> {
                delay(latencyMs)
                if (trigger(path.substringBeforeLast('/').substringAfterLast('/'))) json("{}") else notFound()
            }
            else -> notFound()
        }
    }

    @Synchronized
    private fun snapshot(): Map<String, HomeyDevice> = devices.toMap()

    /** Sets a value as Homey would, with its side effects. False if there is no such capability. */
    @Synchronized
    internal fun set(deviceId: String, capabilityId: String, value: JsonElement): Boolean {
        val device = devices[deviceId] ?: return false
        val state = device.capabilitiesObj[capabilityId] ?: return false
        if (!state.getable) {
            // A press-only button, such as volume up on an IR speaker: nothing to remember.
            return true
        }
        update(deviceId, capabilityId, value)
        val number = value.jsonPrimitive.doubleOrNull
        if (capabilityId == "dim" && number != null) update(deviceId, "onoff", JsonPrimitive(number > 0))
        return true
    }

    @Synchronized
    private fun trigger(flowId: String): Boolean {
        when (flowId) {
            GOOD_NIGHT -> {
                listOf(CEILING_LIGHT, KITCHEN_LIGHTS, TV).forEach { update(it, "onoff", JsonPrimitive(false)) }
                update(FRONT_DOOR, "locked", JsonPrimitive(true))
            }
            MOVIE_TIME -> {
                update(CEILING_LIGHT, "dim", JsonPrimitive(0.2))
                update(CEILING_LIGHT, "onoff", JsonPrimitive(true))
                update(KITCHEN_LIGHTS, "onoff", JsonPrimitive(false))
                update(TV, "onoff", JsonPrimitive(true))
            }
            else -> return false
        }
        return true
    }

    private fun update(deviceId: String, capabilityId: String, value: JsonElement) {
        val device = devices[deviceId] ?: return
        val state = device.capabilitiesObj[capabilityId] ?: return
        devices[deviceId] = device.copy(capabilitiesObj = device.capabilitiesObj + (capabilityId to state.copy(value = value)))
    }

    /** The value of a capability, for tests. */
    @Synchronized
    internal fun value(deviceId: String, capabilityId: String): JsonPrimitive? =
        devices[deviceId]?.capabilitiesObj?.get(capabilityId)?.value as? JsonPrimitive

    private fun sampleDevices(): List<HomeyDevice> {
        val press = CapabilityState(type = "boolean", getable = false, setable = true)
        fun onoff(on: Boolean) = CapabilityState(type = "boolean", value = JsonPrimitive(on))
        fun device(id: String, name: String, zone: String, cls: String, vararg caps: Pair<String, CapabilityState>) =
            HomeyDevice(id, name, zone = zone, `class` = cls, capabilities = caps.map { it.first }, capabilitiesObj = mapOf(*caps))
        return listOf(
            device(
                CEILING_LIGHT, names.ceilingLight, LIVING_ROOM, "light",
                "onoff" to onoff(true),
                "dim" to CapabilityState(type = "number", value = JsonPrimitive(0.6), min = 0.0, max = 1.0, step = 0.01, units = "%"),
            ),
            device(TV, names.tv, LIVING_ROOM, "tv", "onoff" to onoff(false)),
            device(
                SPEAKER, names.speaker, LIVING_ROOM, "speaker",
                "volume_up" to press,
                "volume_down" to press,
                "volume_mute" to CapabilityState(type = "boolean", value = JsonPrimitive(false)),
            ),
            device(FRONT_DOOR, names.frontDoor, HALLWAY, "lock", "locked" to CapabilityState(type = "boolean", value = JsonPrimitive(true))),
            device(KITCHEN_LIGHTS, names.kitchenLights, KITCHEN, "light", "onoff" to onoff(false)),
            device(
                HEAT_PUMP, names.heatPump, KITCHEN, "thermostat",
                "target_temperature" to CapabilityState(
                    type = "number", value = JsonPrimitive(21.0), min = 16.0, max = 30.0, step = 0.5, units = "°C",
                ),
                "measure_temperature" to CapabilityState(type = "number", value = JsonPrimitive(20.5), setable = false, units = "°C"),
            ),
        )
    }

    /** A ready-made panel with one button of each kind. */
    fun panel(): Panel = Panel(
        id = PANEL_ID,
        name = names.panel,
        tiles = listOf(
            Tile("demo-ceiling", names.ceilingLight, TileIcon.LIGHT, TileAction.Slider(CEILING_LIGHT, "dim")),
            Tile("demo-tv", names.tv, TileIcon.TV, TileAction.Toggle(TV, "onoff")),
            Tile("demo-door", names.frontDoor, TileIcon.LOCK, TileAction.Toggle(FRONT_DOOR, "locked")),
            Tile("demo-kitchen", names.kitchenLights, TileIcon.LIGHT, TileAction.Toggle(KITCHEN_LIGHTS, "onoff")),
            Tile(
                "demo-speaker", names.speaker, TileIcon.SPEAKER,
                TileAction.Rocker(
                    TileAction.SetValue(SPEAKER, "volume_down", JsonPrimitive(true)),
                    TileAction.SetValue(SPEAKER, "volume_up", JsonPrimitive(true)),
                ),
            ),
            Tile(
                "demo-heat", names.heatPump, TileIcon.THERMOSTAT,
                TileAction.Rocker(
                    TileAction.Step(HEAT_PUMP, "target_temperature", -0.5),
                    TileAction.Step(HEAT_PUMP, "target_temperature", 0.5),
                ),
            ),
            Tile("demo-night", names.goodNight, TileIcon.FLOW, TileAction.Flow(GOOD_NIGHT, advanced = false)),
            Tile("demo-movie", names.movieTime, TileIcon.PLAY, TileAction.Flow(MOVIE_TIME, advanced = false)),
        ),
    )

    private fun <T> encode(serializer: KSerializer<T>, value: T) =
        HomeyClient.apiJson.encodeToString(serializer, value)

    private fun MockRequestHandleScope.json(body: String): HttpResponseData =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.notFound(): HttpResponseData = respond("", HttpStatusCode.NotFound)

    companion object {
        /** The address saved for the demo. `.invalid` can never reach a real host. */
        const val URL = "http://demo.invalid"
        const val PANEL_ID = "demo"

        private const val LIVING_ROOM = "demo-living-room"
        private const val HALLWAY = "demo-hallway"
        private const val KITCHEN = "demo-kitchen"
        private const val CEILING_LIGHT = "demo-ceiling-light"
        private const val TV = "demo-tv"
        private const val SPEAKER = "demo-speaker"
        private const val FRONT_DOOR = "demo-front-door"
        private const val KITCHEN_LIGHTS = "demo-kitchen-lights"
        private const val HEAT_PUMP = "demo-heat-pump"
        private const val GOOD_NIGHT = "demo-good-night"
        private const val MOVIE_TIME = "demo-movie-time"
    }
}
