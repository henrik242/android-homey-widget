package no.synth.homeywidget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import no.synth.homeywidget.data.LOCAL_NETWORK_PERMISSION
import no.synth.homeywidget.data.hasLocalNetworkAccess
import no.synth.homeywidget.model.sharedPanels
import no.synth.homeywidget.ui.AppTheme
import no.synth.homeywidget.ui.ConnectionTest
import no.synth.homeywidget.ui.AppViewModel
import no.synth.homeywidget.ui.ConnectionScreen
import no.synth.homeywidget.ui.HomeyStatus
import no.synth.homeywidget.ui.LocalNetworkAccess
import no.synth.homeywidget.ui.PanelScreen
import no.synth.homeywidget.ui.PanelsScreen
import no.synth.homeywidget.ui.SettingsScreen
import no.synth.homeywidget.ui.TileEditorScreen

@Serializable
sealed interface Screen {
    @Serializable data object Panels : Screen
    /** The settings. */
    @Serializable data object Connection : Screen
    @Serializable data object ChangeHomey : Screen
    @Serializable data class PanelDetail(val panelId: String) : Screen
    @Serializable data class TileEditor(val panelId: String, val tileId: String?) : Screen
}

class MainActivity : ComponentActivity() {
    /** A panel to open, from the widget's edit button. */
    private val openPanel = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openPanel.value = intent?.getStringExtra(EXTRA_PANEL_ID)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val vm = viewModel { AppViewModel(app) }
                App(vm, openPanel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPanel.value = intent.getStringExtra(EXTRA_PANEL_ID)
    }

    companion object {
        private const val EXTRA_PANEL_ID = "panelId"

        fun editPanelIntent(context: Context, panelId: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_PANEL_ID, panelId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
private fun App(vm: AppViewModel, openPanel: MutableStateFlow<String?>) {
    val config = vm.config.collectAsStateWithLifecycle().value ?: return
    var stackJson by rememberSaveable { mutableStateOf(Json.encodeToString(listOf<Screen>(Screen.Panels))) }
    val stack = remember(stackJson) { Json.decodeFromString<List<Screen>>(stackJson) }
    fun go(to: Screen) { stackJson = Json.encodeToString(stack + to) }
    fun back() { stackJson = Json.encodeToString(stack.dropLast(1)) }

    BackHandler(enabled = stack.size > 1) { back() }

    val panelToOpen by openPanel.collectAsStateWithLifecycle()
    LaunchedEffect(panelToOpen) {
        val id = panelToOpen ?: return@LaunchedEffect
        openPanel.value = null
        // Keep an open editor for the same panel, so that unsaved changes are not lost.
        val editing = stack.any { it is Screen.PanelDetail && it.panelId == id }
        if (config.panel(id) != null && !editing) {
            stackJson = Json.encodeToString(listOf(Screen.Panels, Screen.PanelDetail(id)))
        }
    }

    val context = LocalContext.current
    val resources = LocalResources.current
    var hasLocalNetwork by remember { mutableStateOf(context.hasLocalNetworkAccess()) }
    LifecycleResumeEffect(Unit) {
        val now = context.hasLocalNetworkAccess()
        // Granted or revoked in the system settings: the widgets show it too.
        if (now != hasLocalNetwork) vm.refreshWidgets()
        hasLocalNetwork = now
        onPauseOrDispose {}
    }
    // After a second denial Android stops asking, and only the system settings can grant it.
    var deniedForever by rememberSaveable { mutableStateOf(false) }
    var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasLocalNetwork = granted
        if (granted) {
            vm.refreshWidgets()
            afterGrant?.invoke()
        } else {
            val activity = context as? ComponentActivity
            deniedForever = activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) == false
            vm.connectionTest.value = ConnectionTest.Failed(resources.getString(R.string.local_network_denied))
        }
        afterGrant = null
    }
    fun withLocalNetwork(block: () -> Unit) {
        when {
            context.hasLocalNetworkAccess() -> block()
            deniedForever -> context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
            else -> {
                afterGrant = block
                permissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
            }
        }
    }
    val demo = config.connection?.demo == true
    val localNetwork = when {
        // The demo needs no network.
        hasLocalNetwork || demo -> LocalNetworkAccess.GRANTED
        deniedForever -> LocalNetworkAccess.OPEN_SETTINGS
        else -> LocalNetworkAccess.ASK
    }

    val test by vm.connectionTest.collectAsStateWithLifecycle()
    val discovery by vm.discovery.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        // Clear only after showing: clearing changes the key and would cancel this effect.
        message?.let { notice ->
            val result = snackbar.showSnackbar(
                notice.text,
                actionLabel = notice.undo?.let { resources.getString(R.string.undo) },
                withDismissAction = notice.undo != null,
                duration = if (notice.undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) notice.undo?.invoke()
            vm.message.value = null
        }
    }
    if (config.connection == null) {
        ConnectionScreen(
            currentUrl = null,
            currentKey = null,
            test = test,
            discovery = discovery,
            hasLocalNetwork = hasLocalNetwork,
            onSearch = { withLocalNetwork { vm.discoverHomeys() } },
            onConnect = { url, key -> withLocalNetwork { vm.connect(url, key) {} } },
            onDemo = { vm.startDemo() },
            onBack = null,
        )
        return
    }

    when (val screen = stack.last()) {
        Screen.Panels -> PanelsScreen(
            config = config,
            localNetwork = localNetwork,
            keyUnreadable = remember(config.connection) { vm.keyUnreadable(config) },
            canPinWidget = vm.canPinWidget,
            onOpenPanel = { go(Screen.PanelDetail(it)) },
            onAddPanel = { name -> vm.addPanel(name) { go(Screen.PanelDetail(it)) } },
            onEditConnection = { go(Screen.Connection) },
            onAllowLocalNetwork = { withLocalNetwork {} },
            // With one panel there is nothing to choose.
            onPinWidget = { vm.pinWidget(config.sharedPanels.singleOrNull()?.id) },
            snackbarHost = snackbar,
        )
        Screen.Connection -> SettingsScreen(
            status = when {
                demo -> HomeyStatus.DEMO
                remember(config.connection) { vm.keyUnreadable(config) } -> HomeyStatus.KEY_UNREADABLE
                else -> HomeyStatus.CONNECTED
            },
            host = config.connection.baseUrl.substringAfter("://"),
            onChangeHomey = { vm.connectionTest.value = ConnectionTest.Idle; go(Screen.ChangeHomey) },
            onBack = { back() },
            snackbarHost = snackbar,
        )
        Screen.ChangeHomey -> ConnectionScreen(
            currentUrl = config.connection.baseUrl.takeUnless { demo },
            currentKey = remember { vm.savedApiKey() },
            test = test,
            discovery = discovery,
            hasLocalNetwork = hasLocalNetwork,
            onSearch = { withLocalNetwork { vm.discoverHomeys() } },
            onConnect = { url, key -> withLocalNetwork { vm.connect(url, key) { back() } } },
            onDemo = null,
            onBack = { back() },
        )
        is Screen.PanelDetail -> {
            val panel = config.panel(screen.panelId) ?: return back()
            PanelScreen(
                panel = panel,
                onBack = { back() },
                onRename = { vm.renamePanel(panel.id, it) },
                onDelete = { vm.deletePanel(panel.id); back() },
                onAddTile = { go(Screen.TileEditor(panel.id, null)) },
                onEditTile = { go(Screen.TileEditor(panel.id, it)) },
                onMoveTile = { id, by -> vm.moveTile(panel.id, id, by) },
                onReorder = { vm.reorderTiles(panel.id, it) },
                snackbarHost = snackbar,
            )
        }
        is Screen.TileEditor -> {
            val panel = config.panel(screen.panelId) ?: return back()
            val tile = panel.tiles.firstOrNull { it.id == screen.tileId }
            val devices by vm.devices.collectAsStateWithLifecycle()
            val flows by vm.flows.collectAsStateWithLifecycle()
            TileEditorScreen(
                existing = tile,
                devices = devices,
                flows = flows,
                onLoad = vm::loadHomeyData,
                onSave = { vm.saveTile(panel.id, it) },
                onDelete = { vm.deleteTile(panel.id, it.id); back() },
                onBack = { back() },
            )
        }
    }
}
