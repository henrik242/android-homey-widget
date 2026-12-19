package no.synth.homeywidget.data

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import no.synth.homeywidget.homey.CapabilityChange
import no.synth.homeywidget.homey.HomeyClient
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.homey.HomeyError
import no.synth.homeywidget.homey.HomeyException
import no.synth.homeywidget.homey.isNetwork
import no.synth.homeywidget.homey.toHomeyError
import no.synth.homeywidget.homey.zoneNames
import no.synth.homeywidget.homey.levelPlan
import no.synth.homeywidget.homey.plan
import no.synth.homeywidget.homey.run
import no.synth.homeywidget.homey.setLevel
import no.synth.homeywidget.model.HomeyConnection
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.deviceCapability
import timber.log.Timber

data class HomeySnapshot(
    val devices: Map<String, HomeyDevice> = emptyMap(),
    val updatedAt: Long = 0,
    /** Why the last refresh failed; null when Homey answered. */
    val error: HomeyError? = null,
    val busyTiles: Set<String> = emptySet(),
    /** Tiles whose label is hidden now: it blinks a few times after a failed tap. */
    val failedTiles: Set<String> = emptySet(),
    /** Why the last tap failed, shown until the failure clears. */
    val failure: HomeyError? = null,
)

/** The result of testing an address and key: where Homey answered, its id, and what the key may not do. */
data class ConnectionCheck(
    val baseUrl: String,
    val devices: Int,
    val missing: Set<Permission>,
    val homeyId: String? = null,
) {
    enum class Permission { ZONES, FLOWS }
}

class HomeyRepository(
    private val configStore: ConfigStore,
    private val cipher: SecretCipher,
    /** Runs follow-up work that outlives a tap, such as the refresh after a flow. */
    private val scope: CoroutineScope,
    private val engineFactory: () -> HttpClientEngine = { OkHttp.create() },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Finds the current IP of the Homey with this mDNS id, or null. */
    private val locate: suspend (homeyId: String) -> String? = { null },
    private val demo: Lazy<DemoHomey> = lazy { DemoHomey() },
    /** True when the local address cannot work now, so the cloud relay is tried first. */
    private val preferCloud: () -> Boolean = { false },
) {
    private val _snapshot = MutableStateFlow(HomeySnapshot())
    val snapshot: StateFlow<HomeySnapshot> = _snapshot

    private val refreshLock = Mutex()

    /** Changes of taps still in flight, by tile id. */
    private val pending = mutableMapOf<String, List<CapabilityChange>>()
    private val blinks = mutableMapOf<String, Job>()

    /** Changes Homey confirmed, with when, so a refresh that started earlier does not undo them. */
    private val written = ArrayDeque<Pair<Long, List<CapabilityChange>>>()
    private var cached: Pair<HomeyConnection, HomeyClient>? = null
    private var lastLocateAt = 0L

    @Synchronized
    private fun clientFor(connection: HomeyConnection): HomeyClient {
        cached?.let { (c, client) -> if (c == connection) return client else client.close() }
        if (connection.demo) {
            return HomeyClient(DemoHomey.URL, DEMO_KEY, demo.value.engine()).also { cached = connection to it }
        }
        val key = apiKey(connection)
            ?: throw HomeyException("Cannot decrypt the API key", kind = HomeyError.Kind.KEY_UNREADABLE)
        // Away from home, the cloud relay reaches the same Homey with the same key.
        val cloud = connection.homeyId?.let(HomeyClient::cloudUrl)
        return HomeyClient(connection.baseUrl, key, engineFactory(), cloud, clock, preferCloud)
            .also { cached = connection to it }
    }

    /** The saved API key, or null if it cannot be decrypted (for example after a Keystore reset). */
    fun apiKey(connection: HomeyConnection): String? =
        if (connection.demo) DEMO_KEY else runCatching { cipher.decrypt(connection.encryptedApiKey) }
            .onFailure { Timber.w(it, "Cannot decrypt the saved API key") }
            .getOrNull()

    /** The client for the saved connection, or null without one. Throws if the API key cannot be read. */
    suspend fun client(): HomeyClient? = configStore.current().connection?.let(::clientFor)

    /**
     * Checks an address and key before saving them. Tries each of [HomeyClient.candidateUrls] until
     * one answers, then checks which permissions the key lacks. Throws if none answers.
     */
    suspend fun checkConnection(input: String, apiKey: String): ConnectionCheck {
        var last: Exception? = null
        for (url in HomeyClient.candidateUrls(input)) {
            try {
                return HomeyClient(url, apiKey, engineFactory()).use { client ->
                    val devices = client.devices().size
                    val missing = buildSet {
                        if (forbidden { client.zones() }) add(ConnectionCheck.Permission.ZONES)
                        if (forbidden { client.flows() }) add(ConnectionCheck.Permission.FLOWS)
                    }
                    ConnectionCheck(url, devices, missing, homeyIdOf(client))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!e.toHomeyError().isNetwork) throw e
                Timber.i(e, "No answer at %s", url)
                last = e
            }
        }
        throw last ?: HomeyException("No address to try")
    }

    private suspend fun homeyIdOf(client: HomeyClient): String? = try {
        client.homeyId()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "No Homey id")
        null
    }

    private suspend fun forbidden(block: suspend () -> Unit): Boolean = try {
        block()
        false
    } catch (e: HomeyException) {
        if (e.kind != HomeyError.Kind.FORBIDDEN) throw e
        true
    }

    /** Switches to the made-up Homey of the demo. */
    suspend fun startDemo() {
        configStore.update { it.copy(connection = HomeyConnection(DemoHomey.URL, "", demo = true)) }
        _snapshot.value = HomeySnapshot()
    }

    /** The demo's ready-made panel. */
    fun demoPanel() = demo.value.panel()

    /** Puts back a connection saved earlier, for undo. */
    suspend fun restoreConnection(connection: HomeyConnection) {
        configStore.update { it.copy(connection = connection) }
        _snapshot.value = HomeySnapshot()
    }

    suspend fun saveConnection(baseUrl: String, apiKey: String, homeyId: String? = null) {
        val connection = HomeyConnection(HomeyClient.normalizeBaseUrl(baseUrl), cipher.encrypt(apiKey), homeyId)
        configStore.update { it.copy(connection = connection) }
        _snapshot.value = HomeySnapshot()
    }

    /**
     * After a network error: looks for the Homey by its mDNS id, and saves its new address if the
     * IP changed. True if the address changed. At most once in [LOCATE_INTERVAL_MS].
     */
    private suspend fun relocate(): Boolean {
        val connection = configStore.current().connection ?: return false
        val homeyId = connection.homeyId ?: return false
        if (clock() - lastLocateAt < LOCATE_INTERVAL_MS) return false
        lastLocateAt = clock()
        val ip = locate(homeyId) ?: return false
        val moved = HomeyClient.withAddress(connection.baseUrl, ip)
        if (moved == connection.baseUrl) return false
        Timber.i("Homey moved to %s", ip)
        configStore.update { it.copy(connection = connection.copy(baseUrl = moved)) }
        return true
    }

    /** Fetches all devices unless the last fetch is younger than [maxAgeMs]. */
    suspend fun refresh(maxAgeMs: Long = 0) = refreshLock.withLock {
        if (clock() - _snapshot.value.updatedAt < maxAgeMs && _snapshot.value.error == null) return@withLock
        try {
            fetchAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = e.toHomeyError()
            Timber.w(e, "Refresh failed")
            if (error.isNetwork && relocate()) {
                runCatching { fetchAll() }.onSuccess { return@withLock }
            }
            _snapshot.update { it.copy(error = error) }
        }
    }

    private suspend fun fetchAll() {
        val startedAt = clock()
        val client = client() ?: return
        val devices = client.devices()
        _snapshot.update {
            it.copy(devices = devices, updatedAt = clock(), error = null).withChanges(newerChanges(startedAt))
        }
        learnHomeyId(client)
        // Answered through the cloud: maybe the Homey has a new IP at home.
        if (client.onFallback) scope.launch { relocate() }
    }

    /** Saves the Homey id of a connection made before it was known, so that the cloud relay can be used. */
    private suspend fun learnHomeyId(client: HomeyClient) {
        val connection = configStore.current().connection ?: return
        if (connection.homeyId != null || connection.demo) return
        val id = homeyIdOf(client) ?: return
        configStore.update { config -> config.copy(connection = config.connection?.copy(homeyId = id)) }
    }

    /** Fetches one device, to correct a guessed side effect such as `onoff` after `dim`. */
    private suspend fun refreshDevice(deviceId: String) {
        val startedAt = clock()
        try {
            val device = client()?.device(deviceId) ?: return
            _snapshot.update { it.copy(devices = it.devices + (deviceId to device)).withChanges(newerChanges(startedAt)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Refresh of %s failed", deviceId)
        }
    }

    /** Changes still in flight, and changes Homey confirmed after [since]. */
    private fun newerChanges(since: Long): List<CapabilityChange> = synchronized(pending) {
        pending.values.flatten() + written.filter { (at, _) -> at >= since }.flatMap { it.second }
    }

    /**
     * A tap on [tile]. [action] is one half of a rocker, or the tile's own action. [onShown] runs once
     * the expected result is in [snapshot], before Homey answers.
     */
    suspend fun run(tile: Tile, action: TileAction = tile.action, onShown: suspend () -> Unit = {}) {
        val cached = action.deviceCapability?.let { _snapshot.value.devices[it.first] }
        // The guess for the widget may use old state; the command only uses fresh state.
        val guess = runCatching { plan(action, cached) }.getOrNull()
        val fresh = cached?.takeIf { isFresh() }
        runTile(tile, action, guess?.all.orEmpty(), onShown) { client -> client.run(action, fresh) }
    }

    /** A tap on segment [fraction] (0..1) of a slider tile. */
    suspend fun setLevel(tile: Tile, fraction: Double, onShown: suspend () -> Unit = {}) {
        val action = tile.action as? TileAction.Slider ?: return
        val state = _snapshot.value.devices[action.deviceId]?.capabilitiesObj?.get(action.capabilityId)
        val guess = state?.let { levelPlan(action, it, fraction).all }.orEmpty()
        runTile(tile, action, guess, onShown) { client ->
            // Without a cached range, read it before scaling the level.
            val range = state ?: client.device(action.deviceId).capabilitiesObj[action.capabilityId]
            client.setLevel(action, range, fraction)
        }
    }

    private fun isFresh(): Boolean {
        val lastWrite = synchronized(pending) { written.lastOrNull()?.first ?: 0L }
        return clock() - maxOf(_snapshot.value.updatedAt, lastWrite) < FRESH_MS
    }

    private suspend fun runTile(
        tile: Tile,
        action: TileAction,
        expected: List<CapabilityChange>,
        onShown: suspend () -> Unit,
        block: suspend (HomeyClient) -> List<CapabilityChange>,
    ) {
        synchronized(blinks) { blinks.remove(tile.id) }?.cancel()
        val before = _snapshot.value
        // Show the expected result now; only tiles without one show "...".
        val shown = expected.filter { c -> before.devices[c.deviceId]?.capabilitiesObj?.get(c.capabilityId)?.getable == true }
        synchronized(pending) { pending[tile.id] = shown }
        _snapshot.update { snap ->
            snap.withChanges(shown).copy(
                busyTiles = if (shown.isEmpty()) snap.busyTiles + tile.id else snap.busyTiles,
                failedTiles = snap.failedTiles - tile.id,
            )
        }
        onShown()
        try {
            val client = client() ?: throw HomeyException("No connection", kind = HomeyError.Kind.NO_CONNECTION)
            val changes = block(client)
            synchronized(pending) {
                pending.remove(tile.id)
                written.addLast(clock() to changes)
                while (written.size > MAX_WRITTEN) written.removeFirst()
            }
            _snapshot.update { it.withChanges(changes).copy(busyTiles = it.busyTiles - tile.id) }
            followUp(action)
        } catch (e: CancellationException) {
            synchronized(pending) { pending.remove(tile.id) }
            _snapshot.update { it.copy(busyTiles = it.busyTiles - tile.id) }
            throw e
        } catch (e: Exception) {
            synchronized(pending) { pending.remove(tile.id) }
            if (e.toHomeyError().kind == HomeyError.Kind.TIMEOUT) {
                // A slow radio often carries out the command after Homey stops waiting, so read
                // the result instead of undoing the expected state.
                Timber.w(e, "Tile %s timed out", tile.label)
                _snapshot.update { it.copy(busyTiles = it.busyTiles - tile.id) }
                scope.launch { refresh() }
                return
            }
            Timber.w(e, "Tile %s failed", tile.label)
            _snapshot.update { snap ->
                snap.restore(before, shown).copy(
                    busyTiles = snap.busyTiles - tile.id,
                    failedTiles = snap.failedTiles + tile.id,
                    failure = e.toHomeyError(),
                )
            }
            val blink = scope.launch {
                repeat(BLINKS) {
                    delay(BLINK_MS)
                    _snapshot.update { it.copy(failedTiles = it.failedTiles - tile.id) }
                    delay(BLINK_MS)
                    _snapshot.update { it.copy(failedTiles = it.failedTiles + tile.id) }
                }
                delay(BLINK_MS)
                _snapshot.update { it.copy(failedTiles = it.failedTiles - tile.id, failure = null) }
            }
            synchronized(blinks) { blinks.put(tile.id, blink) }?.cancel()
        }
    }

    /** Picks up side effects Homey makes after a command: anything for a flow, `onoff` after a level. */
    private fun followUp(action: TileAction) {
        val deviceId = when (action) {
            is TileAction.Flow -> null
            is TileAction.Slider, is TileAction.Step -> action.deviceCapability?.first ?: return
            else -> return
        }
        scope.launch {
            delay(FOLLOW_UP_MS)
            if (deviceId == null) refresh() else refreshDevice(deviceId)
        }
    }

    suspend fun devices(): List<HomeyDevice> {
        val client = client() ?: return emptyList()
        val devices = client.devices()
        _snapshot.update { it.copy(devices = devices, updatedAt = clock(), error = null) }
        // Without the zones permission every device is listed under "Other".
        val zones = runCatching { zoneNames(client.zones()) }.getOrDefault(emptyMap())
        return devices.values
            .map { d -> d.copy(zoneName = d.zone?.let { zones[it] } ?: d.zoneName) }
            .sortedWith(compareBy({ it.zoneName?.lowercase() }, { it.name.lowercase() }))
    }

}

private fun HomeySnapshot.withValue(deviceId: String, capabilityId: String, value: JsonElement): HomeySnapshot {
    val device = devices[deviceId] ?: return this
    val state = device.capabilitiesObj[capabilityId] ?: return this
    val updated = device.copy(capabilitiesObj = device.capabilitiesObj + (capabilityId to state.copy(value = value)))
    return copy(devices = devices + (deviceId to updated))
}

private fun HomeySnapshot.withChanges(changes: List<CapabilityChange>): HomeySnapshot =
    changes.fold(this) { acc, c -> acc.withValue(c.deviceId, c.capabilityId, c.value) }

/** Puts back the values [changes] replaced, as they were in [before]. */
private fun HomeySnapshot.restore(before: HomeySnapshot, changes: List<CapabilityChange>): HomeySnapshot =
    changes.fold(this) { acc, c ->
        val old = before.devices[c.deviceId]?.capabilitiesObj?.get(c.capabilityId)?.value ?: return@fold acc
        acc.withValue(c.deviceId, c.capabilityId, old)
    }

/** How long fetched or written state is trusted for planning a toggle or step. */
private const val FRESH_MS = 15_000L

/** Wait before reading the side effects of a command. */
private const val FOLLOW_UP_MS = 1_500L

/** Fewest time between two searches for a Homey that moved. */
private const val LOCATE_INTERVAL_MS = 5 * 60_000L

/** How long a failed tile stays red. */
/** A failed tap hides and shows the tile label this many times, each phase this long. */
private const val BLINKS = 3
private const val BLINK_MS = 450L

/** Confirmed writes kept for refreshes in flight; a refresh never takes longer than a few writes. */
private const val MAX_WRITTEN = 2

/** Stands in for the API key of the demo, which has none. */
private const val DEMO_KEY = "demo"

