package no.synth.homeywidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import no.synth.homeywidget.R
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.drawable

@Composable
fun PanelScreen(
    panel: Panel,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onAddTile: () -> Unit,
    onEditTile: (String) -> Unit,
    onMoveTile: (String, Int) -> Unit,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            AppBar(panel.name, onBack) {
                IconAction(R.drawable.ic_edit, "Rename") { renaming = true }
                IconAction(R.drawable.ic_delete, "Delete panel") { deleting = true }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddTile,
                icon = { Icon(painterResource(R.drawable.ic_plus), null) },
                text = { Text("Add button") },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding), contentPadding = PaddingValues(bottom = 88.dp)) {
            if (panel.tiles.isEmpty()) {
                item {
                    Text(
                        "No buttons yet. Add one for a device, such as a light or a lock, or for a flow.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(panel.tiles, key = { _, t -> t.id }) { index, tile ->
                ListItem(
                    modifier = Modifier.clickable { onEditTile(tile.id) },
                    leadingContent = { Icon(painterResource(tile.icon.drawable()), null) },
                    headlineContent = { Text(tile.label) },
                    supportingContent = { Text(describe(tile.action)) },
                    trailingContent = {
                        Row {
                            if (index > 0) IconAction(R.drawable.ic_arrow_up, "Move up") { onMoveTile(tile.id, -1) }
                            if (index < panel.tiles.lastIndex) {
                                IconAction(R.drawable.ic_arrow_down, "Move down") { onMoveTile(tile.id, 1) }
                            }
                        }
                    },
                )
            }
        }
    }
    if (renaming) {
        NameDialog("Rename panel", panel.name, onDismiss = { renaming = false }) {
            renaming = false
            onRename(it)
        }
    }
    if (deleting) {
        ConfirmDialog("Delete ${panel.name}? Widgets that show it will ask for a new panel.", { deleting = false }) {
            deleting = false
            onDelete()
        }
    }
}

fun describe(action: TileAction): String = when (action) {
    is TileAction.Toggle -> "Toggle ${action.capabilityId}"
    is TileAction.SetValue -> "Set ${action.capabilityId} to ${action.value.content}" +
        if (action.repeat > 1) ", ${action.repeat} times" else ""
    is TileAction.Step -> "${if (action.delta >= 0) "Raise" else "Lower"} ${action.capabilityId} by ${kotlin.math.abs(action.delta)}"
    is TileAction.Slider -> "Slider for ${action.capabilityId}"
    is TileAction.Rocker -> "Down: ${describe(action.down)}. Up: ${describe(action.up)}"
    is TileAction.Flow -> if (action.advanced) "Start advanced flow" else "Start flow"
}
