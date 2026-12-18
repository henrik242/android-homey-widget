package no.synth.homeywidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import no.synth.homeywidget.R
import no.synth.homeywidget.model.AppConfig

@Composable
fun PanelsScreen(
    config: AppConfig,
    onOpenPanel: (String) -> Unit,
    onAddPanel: (String) -> Unit,
    onEditConnection: () -> Unit,
    onAllowLocalNetwork: (() -> Unit)?,
    snackbarHost: SnackbarHostState,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = { AppBar("Homey Widget") { IconAction(R.drawable.ic_settings, "Connection", onEditConnection) } },
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(painterResource(R.drawable.ic_plus), null) },
                text = { Text("New panel") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        ) {
            if (onAllowLocalNetwork != null) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text("Local network access is off") },
                            supportingContent = { Text("The app and the widget cannot reach the Homey without it.") },
                            trailingContent = { TextButton(onClick = onAllowLocalNetwork) { Text("Allow") } },
                        )
                    }
                }
            }
            item {
                Text(
                    "A panel is a set of buttons. Add the Homey Widget to your home screen and choose a " +
                        "panel for it. Several widgets can show the same panel.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(config.panels, key = { it.id }) { panel ->
                val widgets = config.widgetPanels.values.count { it == panel.id }
                Card(Modifier.fillMaxWidth().clickable { onOpenPanel(panel.id) }) {
                    ListItem(
                        headlineContent = { Text(panel.name) },
                        supportingContent = {
                            Text("${panel.tiles.size} buttons, on $widgets widget${if (widgets == 1) "" else "s"}")
                        },
                    )
                }
            }
        }
    }
    if (adding) {
        NameDialog(title = "New panel", initial = "", onDismiss = { adding = false }) {
            adding = false
            onAddPanel(it)
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
