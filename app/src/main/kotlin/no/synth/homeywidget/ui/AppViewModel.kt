package no.synth.homeywidget.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import no.synth.homeywidget.HomeyWidgetApplication
import no.synth.homeywidget.R
import no.synth.homeywidget.data.DiscoveredHomey
import no.synth.homeywidget.homey.FlowRef
import no.synth.homeywidget.data.ConnectionCheck
import no.synth.homeywidget.homey.toHomeyError
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.widget.HomeyPanelWidget
import no.synth.homeywidget.widget.HomeyWidgetReceiver

private const val DISCOVERY_MS = 10_000L

sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Loaded<T>(val value: T) : Loadable<T>
    data class Failed(val message: String) : Loadable<Nothing>
}

sealed interface ConnectionTest {
    data object Idle : ConnectionTest
    data object Running : ConnectionTest
    data class Failed(val message: String) : ConnectionTest
}

data class DiscoveryState(
    val searching: Boolean = false,
    val found: List<DiscoveredHomey> = emptyList(),
    val error: String? = null,
)

class AppViewModel(private val app: HomeyWidgetApplication) : ViewModel() {
    val discovery = MutableStateFlow(DiscoveryState())
    private var discoveryJob: Job? = null

    /** Searches the LAN for [DISCOVERY_MS]. */
    fun discoverHomeys() {
        discoveryJob?.cancel()
        discovery.value = DiscoveryState(searching = true)
        discoveryJob = viewModelScope.launch {
            try {
                withTimeoutOrNull(DISCOVERY_MS) {
                    app.discovery.discover().collect { discovery.value = discovery.value.copy(found = it) }
                }
                discovery.value = discovery.value.copy(searching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                discovery.value = discovery.value.copy(searching = false, error = e.message)
            }
        }
    }

    val config: StateFlow<AppConfig?> = app.configStore.config
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val connectionTest = MutableStateFlow<ConnectionTest>(ConnectionTest.Idle)

    /** A one-time message for the snackbar. */
    val message = MutableStateFlow<String?>(null)
    val devices = MutableStateFlow<Loadable<List<HomeyDevice>>>(Loadable.Loading)
    val flows = MutableStateFlow<Loadable<List<FlowRef>>>(Loadable.Loading)

    fun savedApiKey(): String? = config.value?.connection?.let(app.homey::apiKey)

    /** True when a connection is saved but its API key cannot be decrypted, as after a device transfer. */
    fun keyUnreadable(config: AppConfig): Boolean = config.connection?.let { app.homey.apiKey(it) == null } == true

    val canPinWidget: Boolean get() = AppWidgetManager.getInstance(app).isRequestPinAppWidgetSupported

    /** Asks the launcher to add a widget; the configure screen then picks its panel. */
    fun pinWidget() {
        AppWidgetManager.getInstance(app).requestPinAppWidget(ComponentName(app, HomeyWidgetReceiver::class.java), null, null)
    }

    fun connect(baseUrl: String, apiKey: String, onDone: () -> Unit) {
        connectionTest.value = ConnectionTest.Running
        viewModelScope.launch {
            try {
                val check = app.homey.checkConnection(baseUrl, apiKey)
                // A Homey picked from the search can be found again if its IP changes.
                val homeyId = discovery.value.found.firstOrNull { it.address == baseUrl.trim() }?.id
                app.homey.saveConnection(check.baseUrl, apiKey, homeyId)
                val host = check.baseUrl.substringAfter("://")
                val connected = app.resources.getQuantityString(R.plurals.connected, check.devices, check.devices, host)
                val warnings = check.missing.map { missing ->
                    when (missing) {
                        ConnectionCheck.Permission.ZONES -> app.getString(R.string.missing_zones)
                        ConnectionCheck.Permission.FLOWS -> app.getString(R.string.missing_flows)
                    }
                }
                message.value = (listOf(connected) + warnings).joinToString(" ")
                connectionTest.value = ConnectionTest.Idle
                HomeyPanelWidget().updateAll(app)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                connectionTest.value = ConnectionTest.Failed(e.toHomeyError().text(app))
            }
        }
    }

    fun loadHomeyData() {
        devices.value = Loadable.Loading
        flows.value = Loadable.Loading
        viewModelScope.launch {
            devices.value = runCatching { app.homey.devices() }
                .fold({ Loadable.Loaded(it) }, { Loadable.Failed(it.toHomeyError().text(app)) })
        }
        viewModelScope.launch {
            flows.value = runCatching { app.homey.client()?.flows().orEmpty() }
                .fold({ Loadable.Loaded(it) }, { Loadable.Failed(it.toHomeyError().text(app)) })
        }
    }

    fun addPanel(name: String, onCreated: (String) -> Unit = {}) {
        val panel = Panel(id = UUID.randomUUID().toString(), name = name)
        edit({ it.copy(panels = it.panels + panel) }) { onCreated(panel.id) }
    }

    fun renamePanel(panelId: String, name: String) = editPanel(panelId) { it.copy(name = name) }

    fun deletePanel(panelId: String) = edit({ config ->
        config.copy(
            panels = config.panels.filterNot { it.id == panelId },
            widgetPanels = config.widgetPanels.filterValues { it != panelId },
        )
    })

    fun saveTile(panelId: String, tile: Tile) = editPanel(panelId) { panel ->
        val index = panel.tiles.indexOfFirst { it.id == tile.id }
        panel.copy(tiles = if (index < 0) panel.tiles + tile else panel.tiles.toMutableList().also { it[index] = tile })
    }

    fun deleteTile(panelId: String, tileId: String) = editPanel(panelId) { panel ->
        panel.copy(tiles = panel.tiles.filterNot { it.id == tileId })
    }

    fun moveTile(panelId: String, tileId: String, by: Int) = editPanel(panelId) { panel ->
        val from = panel.tiles.indexOfFirst { it.id == tileId }
        val to = from + by
        if (from < 0 || to !in panel.tiles.indices) return@editPanel panel
        panel.copy(tiles = panel.tiles.toMutableList().also { it.add(to, it.removeAt(from)) })
    }

    fun assignWidget(widgetId: Int, panelId: String, onDone: () -> Unit) =
        edit({ it.copy(widgetPanels = it.widgetPanels + (widgetId to panelId)) }, onDone)

    private fun editPanel(panelId: String, transform: (Panel) -> Panel) = edit({ config ->
        config.copy(panels = config.panels.map { if (it.id == panelId) transform(it) else it })
    })

    private fun edit(transform: (AppConfig) -> AppConfig, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            app.configStore.update(transform)
            HomeyPanelWidget().updateAll(app)
            onDone()
        }
    }

    fun refreshWidgets() {
        viewModelScope.launch { HomeyPanelWidget().updateAll(app) }
    }

    init {
        // A widget removed while the app was not running can leave its entry behind.
        viewModelScope.launch {
            val live = AppWidgetManager.getInstance(app)
                .getAppWidgetIds(ComponentName(app, HomeyWidgetReceiver::class.java)).toSet()
            app.configStore.update { config ->
                val kept = config.widgetPanels.filterKeys { it in live }
                if (kept.size == config.widgetPanels.size) config else config.copy(widgetPanels = kept)
            }
        }
    }
}
