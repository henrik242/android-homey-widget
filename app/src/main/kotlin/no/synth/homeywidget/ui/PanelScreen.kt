package no.synth.homeywidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import no.synth.homeywidget.R
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.drawable
import no.synth.homeywidget.widget.tileSpan
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PanelScreen(
    panel: Panel,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onAddTile: () -> Unit,
    onEditTile: (String) -> Unit,
    onMoveTile: (String, Int) -> Unit,
    onReorder: (List<String>) -> Unit,
    snackbarHost: SnackbarHostState,
) {
    val resources = LocalResources.current
    var renaming by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            AppBar(panel.name, onBack) {
                // A small widget's buttons go with the widget, so they have no name or delete of their own.
                if (panel.slots == null) {
                    IconAction(R.drawable.ic_edit, stringResource(R.string.rename)) { renaming = true }
                    IconAction(R.drawable.ic_delete, stringResource(R.string.delete_panel), onDelete)
                }
            }
        },
        floatingActionButton = {
            val full = panel.slots?.let { slots -> panel.tiles.sumOf { tileSpan(it, slots) } >= slots } == true
            if (!full) {
                ExtendedFloatingActionButton(
                    onClick = onAddTile,
                    icon = { Icon(painterResource(R.drawable.ic_plus), null) },
                    text = { Text(stringResource(R.string.add_button)) },
                )
            }
        },
    ) { padding ->
        // The dragged order, shown at once and saved when the drag ends.
        var order by remember(panel.tiles) { mutableStateOf(panel.tiles) }
        val haptics = LocalHapticFeedback.current
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            order = order.toMutableList().apply {
                val fromIndex = indexOfFirst { it.id == from.key }
                val toIndex = indexOfFirst { it.id == to.key }
                if (fromIndex >= 0 && toIndex >= 0) add(toIndex, removeAt(fromIndex))
            }
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val moveUp = stringResource(R.string.move_up)
        val moveDown = stringResource(R.string.move_down)
        LazyColumn(
            modifier = Modifier.padding(padding),
            state = listState,
            contentPadding = PaddingValues(bottom = 88.dp),
        ) {
            if (panel.tiles.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.panel_empty),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(order, key = { it.id }) { tile ->
                ReorderableItem(reorderState, key = tile.id) { dragging ->
                    val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "drag")
                    val index = order.indexOf(tile)
                    Surface(shadowElevation = elevation) {
                        ListItem(
                            modifier = Modifier.clickable { onEditTile(tile.id) }.semantics {
                                // Dragging needs a finger; these do the same for a screen reader.
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction(moveUp) { onMoveTile(tile.id, -1); true }.takeIf { index > 0 },
                                    CustomAccessibilityAction(moveDown) { onMoveTile(tile.id, 1); true }
                                        .takeIf { index < order.lastIndex },
                                )
                            },
                            leadingContent = { Icon(painterResource(tile.icon.drawable()), null) },
                            headlineContent = { Text(tile.label) },
                            supportingContent = { Text(describe(resources, tile.action)) },
                            trailingContent = {
                                Icon(
                                    painterResource(R.drawable.ic_drag_handle),
                                    contentDescription = null,
                                    modifier = Modifier.minimumInteractiveComponentSize().draggableHandle(
                                        onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDragStopped = { onReorder(order.map { it.id }) },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
    if (renaming) {
        NameDialog(stringResource(R.string.rename_panel), panel.name, onDismiss = { renaming = false }) {
            renaming = false
            onRename(it)
        }
    }
}

