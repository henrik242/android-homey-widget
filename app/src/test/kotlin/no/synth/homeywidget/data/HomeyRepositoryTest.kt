package no.synth.homeywidget.data

import androidx.datastore.core.DataStoreFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.test.TestScope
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

    private fun TestScope.repository(): Pair<ConfigStore, HomeyRepository> {
        val store = ConfigStore(
            DataStoreFactory.create(AppConfigSerializer, scope = backgroundScope) { File(tmp.root, "config.json") }
        )
        val repo = HomeyRepository(store, PlainCipher, engineFactory = {
            MockEngine { req ->
                when {
                    req.method == HttpMethod.Put && failPut -> respond("", HttpStatusCode.InternalServerError)
                    req.method == HttpMethod.Put -> respond("null", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    req.url.encodedPath != "/api/manager/devices/device/" -> respond(
                        deviceJson(req.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(DEVICES_JSON, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
        })
        return store to repo
    }

    @Test
    fun configRoundTripsThroughJson() {
        val config = AppConfig(
            panels = listOf(Panel("p", "Stue", listOf(
                Tile("t1", "Vol +", TileIcon.VOLUME_UP, TileAction.Step("d", "volume_set", 0.05)),
                Tile("t2", "Lys", TileIcon.LIGHT, TileAction.SetValue("d", "onoff", JsonPrimitive(true))),
                Tile("t3", "Kino", TileIcon.FLOW, TileAction.Flow("f", advanced = true)),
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
    fun runUpdatesSnapshotOptimistically() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        repo.refresh()
        repo.run(Tile("t", "Lamp", TileIcon.LIGHT, TileAction.Toggle("lamp1", "onoff")))
        val onoff = repo.snapshot.value.devices.getValue("lamp1").capabilitiesObj.getValue("onoff")
        assertEquals(false, onoff.booleanValue)
        assertTrue(repo.snapshot.value.busyTiles.isEmpty())
    }

    @Test
    fun failedRunMarksTile() = runTest {
        val (_, repo) = repository()
        repo.saveConnection("10.0.0.2", "k")
        failPut = true
        repo.run(Tile("t", "Lamp", TileIcon.LIGHT, TileAction.Toggle("lamp1", "onoff")))
        assertEquals(setOf("t"), repo.snapshot.value.failedTiles)
    }
}
