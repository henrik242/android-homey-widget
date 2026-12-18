package no.synth.homeywidget.data

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import no.synth.homeywidget.homey.CapabilityChange
import no.synth.homeywidget.homey.HomeyClient
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.homey.run
import no.synth.homeywidget.homey.setLevel
import no.synth.homeywidget.model.HomeyConnection
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import timber.log.Timber

data class HomeySnapshot(
    val devices: Map<String, HomeyDevice> = emptyMap(),
    val updatedAt: Long = 0,
    val error: String? = null,
    val busyTiles: Set<String> = emptySet(),
    val failedTiles: Set<String> = emptySet(),
)

class HomeyRepository(
    private val configStore: ConfigStore,
    private val cipher: SecretCipher,
    private val engineFactory: () -> HttpClientEngine = { OkHttp.create() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _snapshot = MutableStateFlow(HomeySnapshot())
    val snapshot: StateFlow<HomeySnapshot> = _snapshot

    private val refreshLock = Mutex()
    private var cached: Pair<HomeyConnection, HomeyClient>? = null

    @Synchronized
    private fun clientFor(connection: HomeyConnection): HomeyClient {
        cached?.let { (c, client) -> if (c == connection) return client else client.close() }
        return HomeyClient(connection.baseUrl, cipher.decrypt(connection.encryptedApiKey), engineFactory())
            .also { cached = connection to it }
    }

    /** The saved API key, or null if it cannot be decrypted (for example after a Keystore reset). */
    fun apiKey(connection: HomeyConnection): String? =
        runCatching { cipher.decrypt(connection.encryptedApiKey) }
            .onFailure { Timber.w(it, "Cannot decrypt the saved API key") }
            .getOrNull()

    suspend fun client(): HomeyClient? = configStore.current().connection?.let(::clientFor)

    /** Checks an address and key before saving them. Returns the number of devices. */
    suspend fun testConnection(baseUrl: String, apiKey: String): Int =
        HomeyClient(baseUrl, apiKey, engineFactory()).use { it.devices().size }

    suspend fun saveConnection(baseUrl: String, apiKey: String) {
        val connection = HomeyConnection(HomeyClient.normalizeBaseUrl(baseUrl), cipher.encrypt(apiKey))
        configStore.update { it.copy(connection = connection) }
        _snapshot.value = HomeySnapshot()
    }

    /** Fetches all devices unless the last fetch is younger than [maxAgeMs]. */
    suspend fun refresh(maxAgeMs: Long = 0) = refreshLock.withLock {
        if (clock() - _snapshot.value.updatedAt < maxAgeMs && _snapshot.value.error == null) return@withLock
        val client = client() ?: return@withLock
        try {
            val devices = client.devices()
            _snapshot.update { it.copy(devices = devices, updatedAt = clock(), error = null) }
        } catch (e: Exception) {
            Timber.w(e, "Refresh failed")
            _snapshot.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
        }
    }

    /** A tap on [tile]. */
    suspend fun run(tile: Tile) = runTile(tile) { client -> client.run(tile.action) }

    /** A tap on segment [fraction] (0..1) of a slider tile. */
    suspend fun setLevel(tile: Tile, fraction: Double) {
        val action = tile.action as? TileAction.Slider ?: return
        val state = _snapshot.value.devices[action.deviceId]?.capabilitiesObj?.get(action.capabilityId)
        runTile(tile) { client ->
            // Without a cached range, read it before scaling the level.
            val range = state ?: client.device(action.deviceId).capabilitiesObj[action.capabilityId]
            client.setLevel(action, range, fraction)
        }
    }

    private suspend fun runTile(tile: Tile, block: suspend (HomeyClient) -> List<CapabilityChange>) {
        val client = client() ?: return
        _snapshot.update { it.copy(busyTiles = it.busyTiles + tile.id, failedTiles = it.failedTiles - tile.id) }
        try {
            val changes = block(client)
            _snapshot.update { snap ->
                changes.fold(snap) { acc, c -> acc.withValue(c.deviceId, c.capabilityId, c.value) }
                    .copy(busyTiles = snap.busyTiles - tile.id)
            }
            // A flow can change any device, so pick up its effects.
            if (tile.action is TileAction.Flow) {
                delay(1_500)
                refresh()
            }
        } catch (e: Exception) {
            Timber.w(e, "Tile ${tile.label} failed")
            _snapshot.update { it.copy(busyTiles = it.busyTiles - tile.id, failedTiles = it.failedTiles + tile.id) }
        }
    }

    suspend fun devices(): List<HomeyDevice> {
        val client = client() ?: return emptyList()
        val devices = client.devices()
        _snapshot.update { it.copy(devices = devices, updatedAt = clock(), error = null) }
        val zones = runCatching { client.zones() }.getOrDefault(emptyMap())
        return devices.values
            .map { d -> if (d.zoneName == null) d.copy(zoneName = d.zone?.let { zones[it]?.name }) else d }
            .sortedWith(compareBy({ it.zoneName?.lowercase() }, { it.name.lowercase() }))
    }
}

private fun HomeySnapshot.withValue(deviceId: String, capabilityId: String, value: kotlinx.serialization.json.JsonPrimitive): HomeySnapshot {
    val device = devices[deviceId] ?: return this
    val state = device.capabilitiesObj[capabilityId] ?: return this
    val updated = device.copy(capabilitiesObj = device.capabilitiesObj + (capabilityId to state.copy(value = value)))
    return copy(devices = devices + (deviceId to updated))
}
