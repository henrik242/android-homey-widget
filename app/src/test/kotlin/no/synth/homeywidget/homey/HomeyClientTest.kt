package no.synth.homeywidget.homey

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeyClientTest {
    private val requests = mutableListOf<Pair<HttpRequestData, String>>()

    private fun client(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { req -> routes(req) },
    ) = HomeyClient("192.168.1.10/", "secret-key", MockEngine { req ->
        requests += req to ((req.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString() ?: "")
        handler(req)
    })

    private fun MockRequestHandleScope.json(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.routes(req: HttpRequestData): HttpResponseData {
        val path = req.url.encodedPath
        return when {
            path == "/api/manager/devices/device/" -> json(DEVICES_JSON)
            path.startsWith("/api/manager/devices/device/") && "/capability/" !in path && req.method == HttpMethod.Get ->
                json(deviceJson(path.substringAfterLast('/')))
            path == "/api/manager/flow/flow/" -> json(
                """{"f1": {"id": "f1", "name": "Movie night", "triggerable": true},""" +
                    """ "f2": {"id": "f2", "name": "At sunset", "triggerable": false},""" +
                    """ "f3": {"id": "f3", "name": "Old", "triggerable": true, "enabled": false},""" +
                    """ "f4": {"id": "f4", "name": "Broken", "triggerable": true, "broken": true}}"""
            )
            path == "/api/manager/flow/advancedflow/" ->
                json("""{"a1": {"id": "a1", "name": "away mode", "triggerable": true, "cards": {}}}""")
            req.method == HttpMethod.Put || req.method == HttpMethod.Post -> json("null")
            else -> respond("not found", HttpStatusCode.NotFound)
        }
    }

    @Test
    fun parsesDevicesAndSendsBearerKey() = runTest {
        val devices = client().devices()
        assertEquals(setOf("lamp1", "lock1", "speaker1"), devices.keys)
        val lamp = devices.getValue("lamp1")
        assertEquals(true, lamp.capabilitiesObj.getValue("onoff").booleanValue)
        assertEquals(0.4, lamp.capabilitiesObj.getValue("dim").numberValue)
        assertFalse(devices.getValue("speaker1").capabilitiesObj.getValue("volume_up").getable)
        val request = requests.single().first
        assertEquals("http://192.168.1.10/api/manager/devices/device/", request.url.toString())
        assertEquals("Bearer secret-key", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun toggleFlipsCurrentValue() = runTest {
        val set = client().run(TileAction.Toggle("lock1", "locked"))
        assertEquals(listOf(CapabilityChange("lock1", "locked", JsonPrimitive(true))), set)
        val (put, body) = requests.last()
        assertEquals(HttpMethod.Put, put.method)
        assertEquals("/api/manager/devices/device/lock1/capability/locked", put.url.encodedPath)
        assertEquals("""{"value":true}""", body)
    }

    @Test
    fun knownStateSkipsTheRead() = runTest {
        val lock: HomeyDevice = HomeyClient.apiJson.decodeFromString(deviceJson("lock1"))
        client().run(TileAction.Toggle("lock1", "locked"), known = lock)
        assertEquals(listOf(HttpMethod.Put), requests.map { it.first.method })
    }

    @Test
    fun pressSetsTrue() = runTest {
        client().run(TileAction.SetValue("speaker1", "volume_up", JsonPrimitive(true)))
        assertEquals(1, requests.size)
        assertEquals("""{"value":true}""", requests.single().second)
    }

    @Test
    fun pressRepeats() = runTest {
        client().run(TileAction.SetValue("speaker1", "volume_up", JsonPrimitive(true), repeat = 3))
        assertEquals(3, requests.size)
        assertTrue(requests.all { it.first.url.encodedPath == "/api/manager/devices/device/speaker1/capability/volume_up" })
    }

    @Test
    fun stepReadsAndClamps() = runTest {
        val set = client().run(TileAction.Step("speaker1", "volume_set", 0.05))
        assertEquals(JsonPrimitive(0.35), set.single().value)
        assertEquals("""{"value":0.35}""", requests.last().second)
    }

    @Test
    fun triggersBothFlowKinds() = runTest {
        val c = client()
        assertTrue(c.run(TileAction.Flow("f1", advanced = false)).isEmpty())
        c.run(TileAction.Flow("a1", advanced = true))
        assertEquals("/api/manager/flow/flow/f1/trigger", requests[0].first.url.encodedPath)
        assertEquals("/api/manager/flow/advancedflow/a1/trigger", requests[1].first.url.encodedPath)
        assertTrue(requests.all { it.first.method == HttpMethod.Post })
    }

    @Test
    fun sliderPowerTogglesOnoff() = runTest {
        val set = client().run(TileAction.Slider("lamp1", "dim"))
        assertEquals(listOf(CapabilityChange("lamp1", "onoff", JsonPrimitive(false))), set)
        assertEquals("/api/manager/devices/device/lamp1/capability/onoff", requests.last().first.url.encodedPath)
    }

    @Test
    fun speakerSliderPowerTogglesMute() = runTest {
        val set = client().run(TileAction.Slider("speaker1", "volume_set"))
        assertEquals(listOf(CapabilityChange("speaker1", "volume_mute", JsonPrimitive(true))), set)
    }

    @Test
    fun setLevelScalesToRangeAndTurnsLightOn() = runTest {
        val dim = CapabilityState(type = "number", min = 0.0, max = 1.0)
        val set = client().setLevel(TileAction.Slider("lamp1", "dim"), dim, 0.6)
        assertEquals("""{"value":0.6}""", requests.single().second)
        assertEquals(CapabilityChange("lamp1", "onoff", JsonPrimitive(true)), set.last())
    }

    @Test
    fun dimZeroMarksLightOff() = runTest {
        val dim = CapabilityState(type = "number", min = 0.0, max = 1.0)
        val set = client().setLevel(TileAction.Slider("lamp1", "dim"), dim, 0.0)
        assertEquals("""{"value":0.0}""", requests.single().second)
        assertEquals(CapabilityChange("lamp1", "onoff", JsonPrimitive(false)), set.last())
    }

    @Test
    fun listsOnlyStartableFlowsSorted() = runTest {
        assertEquals(listOf("away mode", "Movie night"), client().flows().map { it.name })
    }

    @Test
    fun errorStatusThrows() = runTest {
        val c = client { respond("""{"error":"Missing Scopes"}""", HttpStatusCode.Forbidden) }
        val e = runCatching { c.devices() }.exceptionOrNull()
        assertTrue(e is HomeyException)
        assertEquals(403, (e as HomeyException).status)
        assertEquals(HomeyError.Kind.FORBIDDEN, e.toHomeyError().kind)
    }

    @Test
    fun normalizesBaseUrl() {
        assertEquals("http://10.0.0.2", HomeyClient.normalizeBaseUrl(" 10.0.0.2/ "))
        assertEquals("https://10-0-0-2.homey.homeylocal.com", HomeyClient.normalizeBaseUrl("https://10-0-0-2.homey.homeylocal.com/api/"))
        assertEquals("http://10.0.0.2", HomeyClient.normalizeBaseUrl("HTTP://10.0.0.2/web/#/devices"))
        assertEquals("http://10.0.0.2:8080", HomeyClient.normalizeBaseUrl("10.0.0.2:8080/api"))
    }

    @Test
    fun bareIpTriesHttpsNameFirst() {
        assertEquals(
            listOf("https://10-0-0-2.homey.homeylocal.com", "http://10.0.0.2"),
            HomeyClient.candidateUrls(" 10.0.0.2/ "),
        )
        assertEquals(listOf("http://homey.lan"), HomeyClient.candidateUrls("homey.lan"))
    }

    @Test
    fun movedHomeyKeepsItsUrlForm() {
        assertEquals("http://10.0.0.9", HomeyClient.withAddress("http://10.0.0.2", "10.0.0.9"))
        assertEquals(
            "https://10-0-0-9.homey.homeylocal.com",
            HomeyClient.withAddress("https://10-0-0-2.homey.homeylocal.com", "10.0.0.9"),
        )
    }

    @Test
    fun networkErrorsAreClassified() {
        assertEquals(HomeyError.Kind.UNREACHABLE, java.net.UnknownHostException("x").toHomeyError().kind)
        assertEquals(HomeyError.Kind.TIMEOUT, java.net.SocketTimeoutException("x").toHomeyError().kind)
        assertEquals(HomeyError.Kind.UNAUTHORIZED, HomeyException("x", 401).toHomeyError().kind)
        assertEquals(HomeyError.Kind.NOT_FOUND, HomeyException("x", 404).toHomeyError().kind)
        assertEquals(HomeyError.Kind.OTHER, IllegalStateException("x").toHomeyError().kind)
    }
}
