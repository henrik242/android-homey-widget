package no.synth.homeywidget.ui

import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import no.synth.homeywidget.HomeyWidgetApplication
import no.synth.homeywidget.homey.FlowRef
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.widget.HomeyPanelWidget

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

class AppViewModel(private val app: HomeyWidgetApplication) : ViewModel() {
    val config: StateFlow<AppConfig?> = app.configStore.config
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val connectionTest = MutableStateFlow<ConnectionTest>(ConnectionTest.Idle)
    val devices = MutableStateFlow<Loadable<List<HomeyDevice>>>(Loadable.Loading)
    val flows = MutableStateFlow<Loadable<List<FlowRef>>>(Loadable.Loading)

    fun connect(baseUrl: String, apiKey: String, onDone: () -> Unit) {
        connectionTest.value = ConnectionTest.Running
        viewModelScope.launch {
            try {
                app.homey.testConnection(baseUrl, apiKey)
                app.homey.saveConnection(baseUrl, apiKey)
                connectionTest.value = ConnectionTest.Idle
                refreshWidgets()
                onDone()
            } catch (e: Exception) {
                connectionTest.value = ConnectionTest.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun loadHomeyData() {
        devices.value = Loadable.Loading
        flows.value = Loadable.Loading
        viewModelScope.launch {
            devices.value = runCatching { app.homey.devices() }
                .fold({ Loadable.Loaded(it) }, { Loadable.Failed(it.message ?: "Error") })
        }
        viewModelScope.launch {
            flows.value = runCatching { app.homey.client()?.flows().orEmpty() }
                .fold({ Loadable.Loaded(it) }, { Loadable.Failed(it.message ?: "Error") })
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
            refreshWidgets()
            onDone()
        }
    }

    private suspend fun refreshWidgets() = HomeyPanelWidget().updateAll(app)
}
