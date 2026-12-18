package no.synth.homeywidget.data

import androidx.datastore.core.DataStoreFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.homey.DEVICES_JSON
import no.synth.homeywidget.homey.deviceJson
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeyRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private object PlainCipher : SecretCipher {
        override fun encrypt(plain: String) = "enc:$plain"
        override fun decrypt(encrypted: String) = encrypted.removePrefix("enc:")
    }

    private var failPut = false
    private var holdPut: CompletableDeferred<Unit>? = null
    private var now = 1_000_000L
    private val requests = mutableListOf<HttpRequestData>()

    private val lampToggle = Tile("t", "Lamp", TileIcon.LIGHT, TileAction.Toggle("lamp1", "onoff"))

    private fun TestScope.repository(): Pair<ConfigStore, HomeyRepository> {
        val store = ConfigStore(
            DataStoreFactory.create(AppConfigSerializer, scope = backgroundScope) { File(tmp.root, "config.json") }
        )
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val repo = HomeyRepository(store, PlainCipher, clock = { now }, engineFactory = {
            MockEngine { req ->
                requests += req
                when {
                    req.method == HttpMethod.Put -> {
                        holdPut?.await()
                        if (failPut) respond("", HttpStatusCode.InternalServerError) else respond("null", HttpStatusCode.OK, json)
                    }
                    req.url.encodedPath != "/api/manager/devices/device/" ->
                        respond(deviceJson(req.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK, json)
                    else -> respond(DEVICES_JSON, HttpStatusCode.OK, json)
                }
            }
        })
        return store to repo
    }

    private fun HomeyRepository.onoff() =
        snapshot.value.devices.getValue("lamp1").capabilitiesObj.getValue("onoff").booleanValue

    @Test
    fun configRoundTripsThroughJson() {
        val config = AppConfig(
            panels = listOf(Panel("p", "Stue", listOf(
                Tile("t1", "Vol +", TileIcon.VOLUME_UP, TileAction.Step("d", "volume_set", 0.05)),
                Tile("t2", "Lys", TileIcon.LIGHT, TileAction.SetValue("d", "onoff", JsonPrimitive(true))),
                Tile("t3", "Kino", TileIcon.FLOW, TileAction.Flow("f", advanced = true)),
                Tile("t4", "Vol", TileIcon.SPEAKER, TileAction.Rocker(
                    TileAction.SetValue("d", "volume_down", JsonPrimitive(true), repeat = 3),
                    TileAction.SetValue("d", "volume_up", JsonPrimitive(true), repeat = 3),
                )),
            ))),
            widgetPanels = mapOf(42 to "p"),
        )
        val text = configJson.encodeToString(AppConfig.serializer(), config)
        assertEquals(config, configJson.decodeFromString(AppConfig.serializer(), text))
    }

    @Test
    fun oldConfigWithoutRepeatReadsAsOne() {
        val old = """{"panels":[{"id":"p","name":"x","tiles":[{"id":"t","label":"Vol","icon":"VOLUME_UP",""" +
            """"action":{"type":"set","deviceId":"d","capabilityId":"volume_up","value":true}}]}]}"""
        val action = configJson.decodeFromString(AppConfig.serializer(), old).panels.single().tiles.single().action
        assertEquals(1, (action as TileAction.SetValue).repeat)
    }

    @Test
    fun savesEncryptedKeyAndRefreshes() = runTest {
        val (store, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        assertEquals("enc:k", store.current().connection?.encryptedApiKey)
        repo.refresh()
        assertEquals(3, repo.snapshot.value.devices.size)
    }

    @Test
    fun freshStateSkipsTheRead() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        requests.clear()
        repo.run(lampToggle)
        assertEquals(listOf(HttpMethod.Put), requests.map { it.method })
        assertEquals(false, repo.onoff())
    }

    @Test
    fun rockerRunsOneHalf() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        val down = TileAction.SetValue("speaker1", "volume_down", JsonPrimitive(true), repeat = 2)
        val tile = Tile("r", "Vol", TileIcon.SPEAKER, TileAction.Rocker(down, down.copy(capabilityId = "volume_up")))
        repo.run(tile, down)
        assertEquals(List(2) { "/api/manager/devices/device/speaker1/capability/volume_down" }, requests.map { it.url.encodedPath })
        assertTrue(repo.snapshot.value.failedTiles.isEmpty())
    }

    @Test
    fun staleStateIsReadFirst() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        now += 60_000
        requests.clear()
        repo.run(lampToggle)
        assertEquals(listOf(HttpMethod.Get, HttpMethod.Put), requests.map { it.method })
    }

    @Test
    fun expectedStateShowsBeforeHomeyAnswers() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdPut = CompletableDeferred()
        var shownEarly: Boolean? = null
        val job = launch { repo.run(lampToggle) { shownEarly = repo.onoff() } }
        runCurrent()
        assertEquals(false, shownEarly)
        assertTrue(repo.snapshot.value.busyTiles.isEmpty())
        holdPut?.complete(Unit)
        job.join()
        assertEquals(false, repo.onoff())
    }

    @Test
    fun failedRunRestoresStateAndMarksTile() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        failPut = true
        repo.run(lampToggle)
        assertEquals(true, repo.onoff())
        assertEquals(setOf("t"), repo.snapshot.value.failedTiles)
    }

    @Test
    fun refreshDuringCommandKeepsExpectedState() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdPut = CompletableDeferred()
        val job = launch { repo.run(lampToggle) }
        runCurrent()
        repo.refresh()
        assertEquals(false, repo.onoff())
        holdPut?.complete(Unit)
        job.join()
    }
}
