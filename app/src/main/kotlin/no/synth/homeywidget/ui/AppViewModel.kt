package no.synth.homeywidget.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import no.synth.homeywidget.HomeyWidgetApplication
import no.synth.homeywidget.data.DemoHomey
import no.synth.homeywidget.R
import no.synth.homeywidget.data.DiscoveredHomey
import no.synth.homeywidget.homey.FlowRef
import no.synth.homeywidget.data.ConnectionCheck
import no.synth.homeywidget.homey.toHomeyError
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.editPanel
import no.synth.homeywidget.model.keepWidgets
import no.synth.homeywidget.model.moveTile
import no.synth.homeywidget.model.withSmallWidget
import no.synth.homeywidget.model.withTileOrder
import no.synth.homeywidget.model.withPanel
import no.synth.homeywidget.model.withTile
import no.synth.homeywidget.model.withTileAt
import no.synth.homeywidget.model.withoutPanel
import no.synth.homeywidget.model.withoutTile
import no.synth.homeywidget.widget.HomeyPanelWidget
import no.synth.homeywidget.widget.HomeyWidgetReceiver
import no.synth.homeywidget.widget.PinnedWidgetReceiver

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
    val message = MutableStateFlow<Notice?>(null)
    val devices = MutableStateFlow<Loadable<List<HomeyDevice>>>(Loadable.Loading)
    val flows = MutableStateFlow<Loadable<List<FlowRef>>>(Loadable.Loading)

    fun savedApiKey(): String? = config.value?.connection?.takeUnless { it.demo }?.let(app.homey::apiKey)

    /** Starts the demo with its ready-made panel. */
    fun startDemo(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            app.homey.startDemo()
            val panel = app.homey.demoPanel()
            app.configStore.update { config -> if (config.panel(panel.id) != null) config else config.withPanel(panel) }
            HomeyPanelWidget().updateAll(app)
            onDone()
        }
    }

    /** True when a connection is saved but its API key cannot be decrypted, as after a device transfer. */
    fun keyUnreadable(config: AppConfig): Boolean = config.connection?.let { app.homey.apiKey(it) == null } == true

    val canPinWidget: Boolean get() = AppWidgetManager.getInstance(app).isRequestPinAppWidgetSupported

    /**
     * Asks the launcher to add a widget. With [panelId] the new widget shows that panel; without,
     * it asks for one.
     */
    fun pinWidget(panelId: String?) {
        // Mutable, so that the launcher can add the new widget id. The intent is explicit.
        val callback = panelId?.let {
            PendingIntent.getBroadcast(
                app, 0,
                Intent(app, PinnedWidgetReceiver::class.java).putExtra(PinnedWidgetReceiver.EXTRA_PANEL_ID, it),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        }
        AppWidgetManager.getInstance(app).requestPinAppWidget(ComponentName(app, HomeyWidgetReceiver::class.java), null, callback)
    }

    fun connect(baseUrl: String, apiKey: String, onDone: () -> Unit) {
        connectionTest.value = ConnectionTest.Running
        viewModelScope.launch {
            try {
                val before = config.value
                val check = app.homey.checkConnection(baseUrl, apiKey)
                // With its id, the Homey can be found again if its IP changes, and reached through the cloud.
                val homeyId = check.homeyId ?: discovery.value.found.firstOrNull { it.address == baseUrl.trim() }?.id
                app.homey.saveConnection(check.baseUrl, apiKey, homeyId)
                // The demo panel's devices are not on a real Homey.
                app.configStore.update { it.withoutPanel(DemoHomey.PANEL_ID) }
                val host = check.baseUrl.substringAfter("://")
                val connected = app.resources.getQuantityString(R.plurals.connected, check.devices, check.devices, host)
                val warnings = check.missing.map { missing ->
                    when (missing) {
                        ConnectionCheck.Permission.ZONES -> app.getString(R.string.missing_zones)
                        ConnectionCheck.Permission.FLOWS -> app.getString(R.string.missing_flows)
                    }
                }
                val undo = before?.connection?.let { previous ->
                    val demoPanel = before.panel(DemoHomey.PANEL_ID)
                    suspend {
                        app.homey.restoreConnection(previous)
                        if (demoPanel != null) {
                            app.configStore.update { if (it.panel(demoPanel.id) != null) it else it.withPanel(demoPanel) }
                        }
                        HomeyPanelWidget().updateAll(app)
                    }
                }
                message.value = Notice((listOf(connected) + warnings).joinToString(" "), undo?.let { u -> { viewModelScope.launch { u() } } })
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
        edit({ it.withPanel(panel) }) { onCreated(panel.id) }
    }

    fun renamePanel(panelId: String, name: String) = edit({ c -> c.editPanel(panelId) { it.copy(name = name) } })

    fun deletePanel(panelId: String) {
        val before = config.value ?: return
        val panel = before.panel(panelId) ?: return
        val index = before.panels.indexOf(panel)
        val widgets = before.widgetPanels.filterValues { it == panelId }
        edit({ it.withoutPanel(panelId) })
        notifyDeleted(panel.name) {
            edit({ c ->
                if (c.panel(panelId) != null) c
                else c.copy(panels = c.panels.toMutableList().apply { add(index.coerceAtMost(size), panel) }, widgetPanels = c.widgetPanels + widgets)
            })
        }
    }

    fun saveTile(panelId: String, tile: Tile) = edit({ c -> c.editPanel(panelId) { it.withTile(tile) } })

    fun deleteTile(panelId: String, tileId: String) {
        val tiles = config.value?.panel(panelId)?.tiles ?: return
        val index = tiles.indexOfFirst { it.id == tileId }.takeIf { it >= 0 } ?: return
        val tile = tiles[index]
        edit({ c -> c.editPanel(panelId) { it.withoutTile(tileId) } })
        notifyDeleted(tile.label) { edit({ c -> c.editPanel(panelId) { it.withTileAt(tile, index) } }) }
    }

    private fun notifyDeleted(name: String, undo: () -> Unit) {
        message.value = Notice(app.getString(R.string.deleted, name), undo)
    }

    fun moveTile(panelId: String, tileId: String, by: Int) = edit({ c -> c.editPanel(panelId) { it.moveTile(tileId, by) } })

    fun reorderTiles(panelId: String, ids: List<String>) = edit({ c -> c.editPanel(panelId) { it.withTileOrder(ids) } })

    /** Gives a small widget its own buttons, then [onOpen] gets the panel that holds them. */
    fun setUpSmallWidget(widgetId: Int, slots: Int, onOpen: (String) -> Unit) {
        val name = app.resources.getQuantityString(R.plurals.small_widget_name, slots, slots)
        viewModelScope.launch {
            app.configStore.update { it.withSmallWidget(widgetId, slots, UUID.randomUUID().toString(), name) }
            HomeyPanelWidget().updateAll(app)
            app.configStore.current().widgetPanels[widgetId]?.let(onOpen)
        }
    }

    fun assignWidget(widgetId: Int, panelId: String, onDone: () -> Unit) =
        edit({ it.copy(widgetPanels = it.widgetPanels + (widgetId to panelId)) }, onDone)

    private var widgetUpdate: Job? = null

    private fun edit(transform: (AppConfig) -> AppConfig, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            app.configStore.update(transform)
            // Edits are saved as they are typed; redraw the widgets once the typing stops.
            widgetUpdate?.cancel()
            widgetUpdate = viewModelScope.launch {
                delay(WIDGET_UPDATE_DELAY_MS)
                HomeyPanelWidget().updateAll(app)
            }
            onDone()
        }
    }

    fun refreshWidgets() {
        viewModelScope.launch { HomeyPanelWidget().updateAll(app) }
    }

    init {
        // A widget removed while the app was not running can leave its entry behind.
        viewModelScope.launch {
            val live = HomeyWidgetReceiver.allWidgetIds(app)
            app.configStore.update { it.keepWidgets(live) }
        }
    }
}

/** A snackbar message, with an action that reverses the change when [undo] is set. */
data class Notice(val text: String, val undo: (() -> Unit)? = null)

private const val WIDGET_UPDATE_DELAY_MS = 400L
