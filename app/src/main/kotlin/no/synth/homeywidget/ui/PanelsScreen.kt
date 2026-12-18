package no.synth.homeywidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.synth.homeywidget.R
import no.synth.homeywidget.model.AppConfig

/** What the local network permission allows now, and how to get it. */
enum class LocalNetworkAccess { GRANTED, ASK, OPEN_SETTINGS }

@Composable
fun PanelsScreen(
    config: AppConfig,
    localNetwork: LocalNetworkAccess,
    keyUnreadable: Boolean,
    canPinWidget: Boolean,
    onOpenPanel: (String) -> Unit,
    onAddPanel: (String) -> Unit,
    onEditConnection: () -> Unit,
    onAllowLocalNetwork: () -> Unit,
    onPinWidget: () -> Unit,
    snackbarHost: SnackbarHostState,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            AppBar(stringResource(R.string.panels_title)) {
                IconAction(R.drawable.ic_settings, stringResource(R.string.settings), onEditConnection)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            if (config.panels.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { adding = true },
                    icon = { Icon(painterResource(R.drawable.ic_plus), null) },
                    text = { Text(stringResource(R.string.new_panel)) },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
        ) {
            if (keyUnreadable) {
                item {
                    Notice(
                        title = stringResource(R.string.key_unreadable_title),
                        text = stringResource(R.string.error_key_unreadable),
                        action = stringResource(R.string.enter_key),
                        onAction = onEditConnection,
                    )
                }
            }
            if (localNetwork != LocalNetworkAccess.GRANTED) {
                item {
                    Notice(
                        title = stringResource(R.string.local_network_off),
                        text = stringResource(R.string.local_network_needed),
                        action = stringResource(
                            if (localNetwork == LocalNetworkAccess.OPEN_SETTINGS) R.string.open_settings else R.string.allow
                        ),
                        onAction = onAllowLocalNetwork,
                    )
                }
            }
            if (config.panels.isEmpty()) {
                item {
                    Text(stringResource(R.string.panels_empty), style = MaterialTheme.typography.bodyLarge)
                }
                item {
                    Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.create_first_panel))
                    }
                }
                return@LazyColumn
            }
            item {
                Text(stringResource(R.string.panels_intro), style = MaterialTheme.typography.bodyMedium)
            }
            if (config.widgetPanels.isEmpty() && canPinWidget) {
                item {
                    Notice(
                        title = stringResource(R.string.add_widget_title),
                        text = stringResource(R.string.add_widget_text),
                        action = stringResource(R.string.add_widget),
                        onAction = onPinWidget,
                        error = false,
                    )
                }
            }
            items(config.panels, key = { it.id }) { panel ->
                val widgets = config.widgetPanels.values.count { it == panel.id }
                Card(Modifier.fillMaxWidth().clickable { onOpenPanel(panel.id) }) {
                    ListItem(
                        headlineContent = { Text(panel.name) },
                        supportingContent = {
                            val buttons = pluralStringResource(R.plurals.panel_summary_buttons, panel.tiles.size, panel.tiles.size)
                            Text(
                                if (widgets == 0) {
                                    buttons
                                } else {
                                    stringResource(
                                        R.string.panel_summary,
                                        buttons,
                                        pluralStringResource(R.plurals.panel_summary_widgets, widgets, widgets),
                                    )
                                }
                            )
                        },
                    )
                }
            }
        }
    }
    if (adding) {
        NameDialog(title = stringResource(R.string.new_panel), initial = "", onDismiss = { adding = false }) {
            adding = false
            onAddPanel(it)
        }
    }
}

@Composable
private fun Notice(title: String, text: String, action: String, onAction: () -> Unit, error: Boolean = true) {
    val colors = if (error) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    } else {
        CardDefaults.cardColors()
    }
    Card(Modifier.fillMaxWidth(), colors = colors) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(title) },
            supportingContent = { Text(text) },
            trailingContent = { TextButton(onClick = onAction) { Text(action) } },
        )
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text(stringResource(R.string.name)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
