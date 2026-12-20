package no.synth.homeywidget.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import no.synth.homeywidget.MainActivity
import no.synth.homeywidget.R
import no.synth.homeywidget.app
import no.synth.homeywidget.model.sharedPanels
import no.synth.homeywidget.ui.AppBar
import no.synth.homeywidget.ui.AppTheme
import no.synth.homeywidget.ui.AppViewModel

/**
 * Shown when a widget is placed or reconfigured. A new widget picks the panel it shows, and a new
 * small widget gets its own buttons. The settings of a widget that shows a panel go straight to
 * that panel's editor.
 */
class WidgetConfigureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val slots = HomeyWidgetReceiver.slotsOf(this, widgetId)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val vm = viewModel { AppViewModel(app) }
                val config = vm.config.collectAsStateWithLifecycle().value ?: return@AppTheme
                val selected = config.widgetPanels[widgetId]?.takeIf { config.panel(it) != null }
                fun openEditor(panelId: String) {
                    if (isFinishing) return
                    setResult(RESULT_OK, result)
                    finish()
                    // Some launchers get the result only when they are in front again, and drop the
                    // widget if another screen comes first. So open the editor a little later.
                    val app = this@WidgetConfigureActivity.app
                    app.appScope.launch {
                        delay(EDITOR_DELAY_MS)
                        app.startActivity(MainActivity.editPanelIntent(app, panelId))
                    }
                }
                if (selected == null && slots != null && config.connection != null) {
                    LaunchedEffect(Unit) { vm.setUpSmallWidget(widgetId, slots, ::openEditor) }
                    return@AppTheme
                }
                if (selected != null) {
                    LaunchedEffect(Unit) { openEditor(selected) }
                    return@AppTheme
                }
                Scaffold(topBar = { AppBar(stringResource(R.string.choose_panel)) }) { padding ->
                    Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (config.connection == null || config.sharedPanels.isEmpty()) {
                            Text(
                                stringResource(if (config.connection == null) R.string.connect_first else R.string.make_panel_first),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(config.sharedPanels, key = { it.id }) { panel ->
                                ListItem(
                                    modifier = Modifier.clickable {
                                        vm.assignWidget(widgetId, panel.id) {
                                            setResult(RESULT_OK, result)
                                            finish()
                                        }
                                    },
                                    // One tap picks the panel, so a plain list rather than radio buttons.
                                    headlineContent = { Text(panel.name) },
                                    supportingContent = {
                                        val buttons = pluralStringResource(R.plurals.panel_summary_buttons, panel.tiles.size, panel.tiles.size)
                                        Text(if (panel.id == selected) "$buttons. ${stringResource(R.string.shown_now)}" else buttons)
                                    },
                                )
                            }
                        }
                        Button(onClick = { startActivity(Intent(this@WidgetConfigureActivity, MainActivity::class.java)) }) {
                            Text(stringResource(if (config.connection == null) R.string.connect_to_homey else R.string.edit_panels))
                        }
                    }
                }
            }
        }
    }
}

private const val EDITOR_DELAY_MS = 600L
