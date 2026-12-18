package no.synth.homeywidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.util.UUID
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.ActionOption
import no.synth.homeywidget.homey.DeviceGroup
import no.synth.homeywidget.homey.FlowRef
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.homey.deviceIcon
import no.synth.homeywidget.homey.filterFlows
import no.synth.homeywidget.homey.groupDevices
import no.synth.homeywidget.homey.suggestActions
import no.synth.homeywidget.homey.suggestRockers
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import no.synth.homeywidget.model.drawable

/** Picks an action (device capability or flow), then the label and icon. */
@Composable
fun TileEditorScreen(
    existing: Tile?,
    devices: Loadable<List<HomeyDevice>>,
    flows: Loadable<List<FlowRef>>,
    onLoad: () -> Unit,
    onSave: (Tile) -> Unit,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
) {
    var draft by remember { mutableStateOf(existing) }
    var picking by rememberSaveable { mutableStateOf(existing == null) }
    LaunchedEffect(Unit) { onLoad() }

    val current = draft
    if (picking || current == null) {
        ActionPicker(
            devices = devices,
            flows = flows,
            onRetry = onLoad,
            onBack = if (current == null) onBack else ({ picking = false }),
            onPicked = { option ->
                draft = Tile(
                    id = current?.id ?: UUID.randomUUID().toString(),
                    label = option.label,
                    icon = option.icon,
                    action = option.action,
                )
                picking = false
            },
        )
    } else {
        TileDetails(
            tile = current,
            isButton = isButton(current.action, devices),
            onChange = { draft = it },
            onChangeAction = { picking = true },
            onSave = { onSave(current) },
            onDelete = onDelete,
            onBack = onBack,
        )
    }
}

@Composable
private fun ActionPicker(
    devices: Loadable<List<HomeyDevice>>,
    flows: Loadable<List<FlowRef>>,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onPicked: (ActionOption) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deviceId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    val openDevice = (devices as? Loadable.Loaded)?.value?.firstOrNull { it.id == deviceId }

    Scaffold(
        topBar = {
            AppBar(openDevice?.name ?: "Choose what the button does", onBack = {
                if (openDevice != null) deviceId = null else onBack()
            })
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (openDevice != null) {
                CapabilityList(openDevice, onPicked)
                return@Column
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Clear") { query = "" }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Devices") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Flows") })
            }
            if (tab == 0) {
                LoadableContent(devices, onRetry) { list ->
                    val groups = remember(list, query) { groupDevices(list, query) }
                    if (groups.isEmpty()) {
                        Text("No devices found.", Modifier.padding(16.dp))
                        return@LoadableContent
                    }
                    LazyColumn {
                        groups.forEach { group ->
                            // Searching opens every matching zone.
                            val open = query.isNotBlank() || group.key in expanded
                            item(key = "zone/${group.key}") {
                                ZoneHeader(group, open) {
                                    expanded = if (group.key in expanded) expanded - group.key else expanded + group.key
                                }
                            }
                            if (open) {
                                items(group.devices, key = { it.id }) { device ->
                                    ListItem(
                                        modifier = Modifier.clickable { deviceId = device.id },
                                        leadingContent = { Icon(painterResource(deviceIcon(device).drawable()), null) },
                                        headlineContent = { Text(device.name) },
                                        supportingContent = {
                                            if (!device.available) Text(device.unavailableMessage ?: "Unavailable")
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LoadableContent(flows, onRetry) { all ->
                    val list = remember(all, query) { filterFlows(all, query) }
                    LazyColumn {
                        items(list, key = { it.id }) { flow ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    onPicked(ActionOption("Start", TileAction.Flow(flow.id, flow.advanced), TileIcon.FLOW, flow.name))
                                },
                                leadingContent = { Icon(painterResource(R.drawable.ic_flow), null) },
                                headlineContent = { Text(flow.name) },
                                supportingContent = { if (flow.advanced) Text("Advanced flow") },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoneHeader(group: DeviceGroup, open: Boolean, onToggle: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(group.zone, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                "${group.devices.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            Icon(
                painterResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                contentDescription = if (open) "Collapse" else "Expand",
            )
        }
    }
    HorizontalDivider()
}

@Composable
private fun CapabilityList(device: HomeyDevice, onPicked: (ActionOption) -> Unit) {
    val rockers = suggestRockers(device)
    val groups = listOfNotNull(rockers.takeIf { it.isNotEmpty() }?.let { COMBINED to it }) +
        device.capabilities.ifEmpty { device.capabilitiesObj.keys.toList() }
            .mapNotNull { id -> suggestActions(device, id).takeIf { it.isNotEmpty() }?.let { id to it } }
    if (groups.isEmpty()) {
        Text("This device has nothing a button can control.", Modifier.padding(16.dp))
        return
    }
    LazyColumn {
        groups.forEach { (capabilityId, options) ->
            item(key = capabilityId) {
                val title = device.capabilitiesObj[capabilityId]?.title ?: capabilityId
                Text(
                    if (capabilityId == COMBINED) "Combined down/up" else "$title ($capabilityId)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(options, key = { "$capabilityId/${it.description}" }) { option ->
                ListItem(
                    modifier = Modifier.clickable { onPicked(option) },
                    leadingContent = { Icon(painterResource(option.icon.drawable()), null) },
                    headlineContent = { Text(option.description) },
                )
            }
            item(key = "$capabilityId/divider") { HorizontalDivider() }
        }
    }
}

private const val COMBINED = "\u0000combined"

/** A press-only capability (`volume_up` on an IR device), the only kind where repeating makes sense. */
private fun isButton(action: TileAction, devices: Loadable<List<HomeyDevice>>): Boolean {
    if (action is TileAction.Rocker) return isButton(action.up, devices)
    if (action !is TileAction.SetValue) return false
    val list = (devices as? Loadable.Loaded)?.value ?: return action.repeat > 1
    val state = list.firstOrNull { it.id == action.deviceId }?.capabilitiesObj?.get(action.capabilityId)
    return state?.type == "boolean" && !state.getable
}

/** Full row, or at most 3 or 2 grid columns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidthChoice(span: Int?, onChange: (Int?) -> Unit) {
    val options = listOf(null to "Full row", 3 to "3 tiles", 2 to "2 tiles")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Width", style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = span == value,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label) }
            }
        }
        Text(
            "At most this wide; a narrower widget fits fewer.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RepeatStepper(repeat: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Presses per tap", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(repeat - 1) }, enabled = repeat > 1) {
            Icon(painterResource(R.drawable.ic_minus), contentDescription = "Fewer")
        }
        Text("$repeat", style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onChange(repeat + 1) }, enabled = repeat < TileAction.MAX_REPEAT) {
            Icon(painterResource(R.drawable.ic_plus), contentDescription = "More")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileDetails(
    tile: Tile,
    isButton: Boolean,
    onChange: (Tile) -> Unit,
    onChangeAction: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            AppBar("Button", onBack) {
                onDelete?.let { IconAction(R.drawable.ic_delete, "Delete button") { deleting = true } }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = tile.label,
                onValueChange = { onChange(tile.copy(label = it)) },
                label = { Text("Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Action: ${describe(tile.action)}", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onChangeAction) { Text("Change action") }
            val action = tile.action
            if (isButton && action is TileAction.SetValue) {
                RepeatStepper(action.repeat) { onChange(tile.copy(action = action.copy(repeat = it))) }
            }
            val down = (action as? TileAction.Rocker)?.down as? TileAction.SetValue
            val up = (action as? TileAction.Rocker)?.up as? TileAction.SetValue
            if (isButton && down != null && up != null) {
                RepeatStepper(up.repeat) { n ->
                    onChange(tile.copy(action = TileAction.Rocker(down.copy(repeat = n), up.copy(repeat = n))))
                }
            }
            if (tile.isWide) {
                WidthChoice(tile.span) { onChange(tile.copy(span = it)) }
            }
            Text("Icon", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TileIcon.entries.forEach { icon ->
                    FilledIconToggleButton(checked = tile.icon == icon, onCheckedChange = { onChange(tile.copy(icon = icon)) }) {
                        Icon(painterResource(icon.drawable()), contentDescription = icon.name)
                    }
                }
            }
            Button(onClick = onSave, enabled = tile.label.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
    if (deleting && onDelete != null) {
        ConfirmDialog("Delete ${tile.label}?", { deleting = false }) {
            deleting = false
            onDelete()
        }
    }
}
