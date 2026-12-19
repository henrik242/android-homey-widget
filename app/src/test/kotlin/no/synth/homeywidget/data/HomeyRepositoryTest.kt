package no.synth.homeywidget.data

import androidx.datastore.core.DataStoreFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.homey.DEVICES_JSON
import no.synth.homeywidget.homey.HomeyError
import no.synth.homeywidget.homey.deviceJson
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeyRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private var cipherBroken = false
    private val cipher = object : SecretCipher {
        override fun encrypt(plain: String) = "enc:$plain"
        override fun decrypt(encrypted: String): String {
            if (cipherBroken) throw java.security.GeneralSecurityException("Keystore reset")
            return encrypted.removePrefix("enc:")
        }
    }

    private var timeoutPut = false
    private val unreachable = mutableSetOf<String>()
    private var forbidZones = false
    private var located: String? = null
    private var holdList: CompletableDeferred<Unit>? = null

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
        val repo = HomeyRepository(store, cipher, backgroundScope, clock = { now }, locate = { located }, engineFactory = {
            // On the test dispatcher, so that runCurrent and advanceTimeBy also cover the HTTP calls.
            MockEngine(MockEngineConfig().apply { dispatcher = StandardTestDispatcher(testScheduler) }.apply { addHandler { req ->
                requests += req
                if (req.url.host in unreachable) throw UnknownHostException(req.url.host)
                when {
                    req.url.encodedPath == "/api/manager/system/ping" ->
                        respond("", HttpStatusCode.OK, headersOf("X-Homey-ID", "abc"))
                    req.url.encodedPath == "/api/manager/zones/zone/" ->
                        if (forbidZones) respond("", HttpStatusCode.Forbidden) else respond("{}", HttpStatusCode.OK, json)
                    req.url.encodedPath.startsWith("/api/manager/flow/") && req.method == HttpMethod.Get ->
                        respond("{}", HttpStatusCode.OK, json)
                    req.method == HttpMethod.Put -> {
                        holdPut?.await()
                        if (timeoutPut) throw SocketTimeoutException("slow radio")
                        if (failPut) respond("", HttpStatusCode.InternalServerError) else respond("null", HttpStatusCode.OK, json)
                    }
                    req.method == HttpMethod.Post -> respond("{}", HttpStatusCode.OK, json)
                    req.url.encodedPath != "/api/manager/devices/device/" ->
                        respond(deviceJson(req.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK, json)
                    else -> {
                        holdList?.await()
                        respond(DEVICES_JSON, HttpStatusCode.OK, json)
                    }
                }
            } })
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

    @Test
    fun unreadableKeyIsAnErrorNotACrash() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        cipherBroken = true
        repo.refresh()
        assertEquals(HomeyError.Kind.KEY_UNREADABLE, repo.snapshot.value.error?.kind)
        repo.run(lampToggle)
        assertEquals(setOf("t"), repo.snapshot.value.failedTiles)
    }

    @Test
    fun refreshStartedBeforeATapDoesNotUndoIt() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdList = CompletableDeferred()
        now += 60_000
        val refresh = launch { repo.refresh() }
        runCurrent()
        // The fresh-state rule does not apply, so the tap reads the device on its own.
        repo.run(lampToggle)
        holdList?.complete(Unit)
        refresh.join()
        assertEquals(false, repo.onoff())
    }

    @Test
    fun timeoutKeepsExpectedStateAndReadsBack() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        timeoutPut = true
        requests.clear()
        repo.run(lampToggle)
        assertEquals(false, repo.onoff())
        assertTrue(repo.snapshot.value.failedTiles.isEmpty())
        runCurrent()
        assertEquals(HttpMethod.Get, requests.last().method)
    }

    @Test
    fun failureClearsAfterAWhile() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        failPut = true
        repo.run(lampToggle)
        assertNotNull(repo.snapshot.value.failure)
        advanceTimeBy(3_200)
        assertTrue(repo.snapshot.value.failedTiles.isEmpty())
        assertNull(repo.snapshot.value.failure)
    }

    @Test
    fun flowTapRefreshesAfterward() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.run(Tile("f", "Kino", TileIcon.FLOW, TileAction.Flow("flow1", advanced = false)))
        assertEquals(listOf(HttpMethod.Post), requests.map { it.method })
        advanceTimeBy(1_501)
        // The config read runs on a real IO thread, so wait for the refresh in real time.
        withContext(Dispatchers.Default) { withTimeout(5_000) { repo.snapshot.first { it.updatedAt > 0 } } }
        assertEquals("/api/manager/devices/device/", requests.last { !it.url.encodedPath.endsWith("/ping") }.url.encodedPath)
    }

    @Test
    fun unknownTileTypeDropsOnlyThatTile() {
        val text = """{"panels":[{"id":"p","name":"x","tiles":[""" +
            """{"id":"a","label":"A","icon":"LIGHT","action":{"type":"toggle","deviceId":"d","capabilityId":"onoff"}},""" +
            """{"id":"b","label":"B","icon":"LIGHT","action":{"type":"future","deviceId":"d"}},""" +
            """{"id":"c","label":"C","icon":"NEW_ICON","action":{"type":"toggle","deviceId":"d","capabilityId":"onoff"}}""" +
            """]}],"widgetPanels":{"7":"p"}}"""
        val config = AppConfigSerializer.decode(text)
        assertEquals(listOf("a"), config?.panels?.single()?.tiles?.map { it.id })
        assertEquals(mapOf(7 to "p"), config?.widgetPanels)
        assertNull(AppConfigSerializer.decode("not json"))
    }

    @Test
    fun bareIpPrefersHttpsAndReportsMissingPermissions() = runTest {
        val (_, repo) = repository()
        forbidZones = true
        val check = repo.checkConnection("10.0.0.2", "k")
        assertEquals("https://10-0-0-2.homey.homeylocal.com", check.baseUrl)
        assertEquals(3, check.devices)
        assertEquals(setOf(ConnectionCheck.Permission.ZONES), check.missing)
    }

    @Test
    fun blockedHttpsNameFallsBackToHttp() = runTest {
        val (_, repo) = repository()
        unreachable += "10-0-0-2.homey.homeylocal.com"
        assertEquals("http://10.0.0.2", repo.checkConnection("10.0.0.2", "k").baseUrl)
    }

    @Test
    fun movedHomeyIsFoundAgain() = runTest {
        val (store, repo) = repository()
        repo.saveConnection("http://10.0.0.2", "k", homeyId = "abc")
        unreachable += setOf("10.0.0.2", "abc.connect.athom.com")
        located = "10.0.0.9"
        repo.refresh()
        assertEquals("http://10.0.0.9", store.current().connection?.baseUrl)
        assertNull(repo.snapshot.value.error)
        assertEquals(3, repo.snapshot.value.devices.size)
    }

    @Test
    fun awayFromHomeTheCloudAnswers() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("http://10.0.0.2", "k", homeyId = "abc")
        unreachable += "10.0.0.2"
        repo.refresh()
        assertNull(repo.snapshot.value.error)
        assertEquals(3, repo.snapshot.value.devices.size)
        assertEquals("abc.connect.athom.com", requests.last { it.url.encodedPath == "/api/manager/devices/device/" }.url.host)
    }

    @Test
    fun checkAndRefreshLearnTheHomeyId() = runTest {
        val (store, repo) = repository()
        assertEquals("abc", repo.checkConnection("http://10.0.0.2", "k").homeyId)
        repo.saveConnection("http://10.0.0.2", "k")
        repo.refresh()
        assertEquals("abc", store.current().connection?.homeyId)
    }

    private val lampSlider = Tile("s", "Lamp", TileIcon.LIGHT, TileAction.Slider("lamp1", "dim"))
    private val volumeUp = Tile("v", "Vol", TileIcon.VOLUME_UP, TileAction.SetValue("speaker1", "volume_up", JsonPrimitive(true)))

    private fun HomeyRepository.dim() =
        snapshot.value.devices.getValue("lamp1").capabilitiesObj.getValue("dim").numberValue

    @Test
    fun setLevelShowsLevelAndPowerAtOnce() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdPut = CompletableDeferred()
        requests.clear()
        val job = launch { repo.setLevel(lampSlider, 0.0) }
        runCurrent()
        assertEquals(0.0, repo.dim()!!, 0.0)
        assertEquals(false, repo.onoff())
        holdPut?.complete(Unit)
        job.join()
        val put = requests.single { it.method == HttpMethod.Put }
        assertTrue(put.url.encodedPath.endsWith("/capability/dim"))
        assertEquals(false, repo.onoff())
    }

    @Test
    fun setLevelWithoutCachedRangeReadsTheDeviceFirst() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        requests.clear()
        repo.setLevel(lampSlider, 0.5)
        assertEquals(listOf(HttpMethod.Get, HttpMethod.Put), requests.filter { "/device/lamp1" in it.url.encodedPath }.map { it.method })
    }

    @Test
    fun pressOnlyButtonIsBusyUntilHomeyAnswers() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdPut = CompletableDeferred()
        val job = launch { repo.run(volumeUp) }
        runCurrent()
        assertEquals(setOf("v"), repo.snapshot.value.busyTiles)
        holdPut?.complete(Unit)
        job.join()
        assertTrue(repo.snapshot.value.busyTiles.isEmpty())
    }

    @Test
    fun cancelledTapIsNotLeftBusy() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        holdPut = CompletableDeferred()
        val job = launch { repo.run(volumeUp) }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(repo.snapshot.value.busyTiles.isEmpty())
        assertTrue(repo.snapshot.value.failedTiles.isEmpty())
    }
}
