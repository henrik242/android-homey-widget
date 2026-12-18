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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import no.synth.homeywidget.MainActivity
import no.synth.homeywidget.app
import no.synth.homeywidget.ui.AppBar
import no.synth.homeywidget.ui.AppTheme
import no.synth.homeywidget.ui.AppViewModel

/** Shown when a widget is placed or reconfigured: picks the panel it shows. */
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
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val vm = viewModel { AppViewModel(app) }
                val config = vm.config.collectAsStateWithLifecycle().value ?: return@AppTheme
                val selected = config.widgetPanels[widgetId]
                Scaffold(topBar = { AppBar("Choose a panel") }) { padding ->
                    Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (config.connection == null || config.panels.isEmpty()) {
                            Text(
                                if (config.connection == null) "Connect to your Homey first, then make a panel of buttons."
                                else "Make a panel of buttons first.",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(config.panels, key = { it.id }) { panel ->
                                ListItem(
                                    modifier = Modifier.clickable {
                                        vm.assignWidget(widgetId, panel.id) {
                                            setResult(RESULT_OK, result)
                                            finish()
                                        }
                                    },
                                    leadingContent = { RadioButton(selected = panel.id == selected, onClick = null) },
                                    headlineContent = { Text(panel.name) },
                                    supportingContent = { Text("${panel.tiles.size} buttons") },
                                )
                            }
                        }
                        Button(onClick = { startActivity(Intent(this@WidgetConfigureActivity, MainActivity::class.java)) }) {
                            Text("Edit panels")
                        }
                    }
                }
            }
        }
    }
}
