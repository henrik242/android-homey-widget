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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.UUID
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.ActionOption
import no.synth.homeywidget.homey.DeviceGroup
import no.synth.homeywidget.homey.FlowRef
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.homey.NO_ZONE
import no.synth.homeywidget.homey.OptionKind
import no.synth.homeywidget.homey.deviceIcon
import no.synth.homeywidget.homey.filterFlows
import no.synth.homeywidget.homey.groupDevices
import no.synth.homeywidget.homey.suggestActions
import no.synth.homeywidget.homey.suggestRockers
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import no.synth.homeywidget.model.drawable

/**
 * Picks an action (device capability or flow), then the label and icon. Each change is saved at
 * once; undo puts back the button as it was when the editor opened.
 */
@Composable
fun TileEditorScreen(
    existing: Tile?,
    devices: Loadable<List<HomeyDevice>>,
    flows: Loadable<List<FlowRef>>,
    onLoad: () -> Unit,
    onSave: (Tile) -> Unit,
    onDelete: (Tile) -> Unit,
    onBack: () -> Unit,
) {
    val original = remember { existing }
    var draft by remember { mutableStateOf(existing) }
    fun change(tile: Tile) {
        draft = tile
        // A button without a label cannot be shown; keep the last saved label until there is one.
        if (tile.label.isNotBlank()) onSave(tile)
    }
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
                change(Tile(
                    id = current?.id ?: UUID.randomUUID().toString(),
                    label = option.label,
                    icon = option.icon,
                    action = option.action,
                ))
                picking = false
            },
        )
    } else {
        TileDetails(
            tile = current,
            supportsRepeat = supportsRepeat(current.action, devices),
            onChange = ::change,
            onChangeAction = { picking = true },
            onUndo = original?.takeIf { it != current }?.let { { change(it) } },
            onDelete = { onDelete(current) },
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
            AppBar(openDevice?.name ?: stringResource(R.string.choose_action), onBack = {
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
                placeholder = { Text(stringResource(R.string.search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconAction(R.drawable.ic_close, stringResource(R.string.clear)) { query = "" }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.devices)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.flows)) })
            }
            if (tab == 0) {
                LoadableContent(devices, onRetry) { list ->
                    val groups = remember(list, query) { groupDevices(list, query) }
                    if (groups.isEmpty()) {
                        Text(stringResource(R.string.no_devices), Modifier.padding(16.dp))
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
                                            if (!device.available) {
                                                Text(device.unavailableMessage ?: stringResource(R.string.unavailable))
                                            }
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
                    if (list.isEmpty()) {
                        Text(stringResource(R.string.no_flows), Modifier.padding(16.dp))
                        return@LoadableContent
                    }
                    LazyColumn {
                        items(list, key = { it.id }) { flow ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    onPicked(ActionOption(OptionKind.FLOW, TileAction.Flow(flow.id, flow.advanced), TileIcon.FLOW, flow.name))
                                },
                                leadingContent = { Icon(painterResource(R.drawable.ic_flow), null) },
                                headlineContent = { Text(flow.name) },
                                supportingContent = { if (flow.advanced) Text(stringResource(R.string.advanced_flow)) },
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
            Text(
                if (group.key == NO_ZONE) stringResource(R.string.zone_other) else group.zone,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${group.devices.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            Icon(
                painterResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                contentDescription = stringResource(if (open) R.string.collapse else R.string.expand),
            )
        }
    }
    HorizontalDivider()
}

/** A heading in the capability list and its choices. [detail] is the capability id, for the curious. */
private data class OptionGroup(val key: String, val title: String, val detail: String?, val options: List<ActionOption>)

@Composable
private fun CapabilityList(device: HomeyDevice, onPicked: (ActionOption) -> Unit) {
    val resources = LocalResources.current
    val groups = remember(device, resources) {
        val words = labelWords(resources)
        val rockers = suggestRockers(device)
            .takeIf { it.isNotEmpty() }
            ?.let { OptionGroup("rockers", resources.getString(R.string.combined), null, it) }
        val single = device.capabilities.ifEmpty { device.capabilitiesObj.keys.toList() }.mapNotNull { id ->
            val options = suggestActions(device, id, words).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            OptionGroup(id, device.capabilitiesObj[id]?.title ?: capabilityName(resources, id), id, options)
        }
        listOfNotNull(rockers) + single
    }
    if (groups.isEmpty()) {
        Text(stringResource(R.string.nothing_to_control), Modifier.padding(16.dp))
        return
    }
    LazyColumn {
        groups.forEach { group ->
            item(key = group.key) {
                Column(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) {
                    Text(group.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    group.detail?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(group.options, key = { "${group.key}/${it.kind}/${it.subject}/${it.capabilityId}" }) { option ->
                ListItem(
                    modifier = Modifier.clickable { onPicked(option) },
                    leadingContent = { Icon(painterResource(option.icon.drawable()), null) },
                    headlineContent = { Text(option.text(resources)) },
                )
            }
            item(key = "${group.key}/divider") { HorizontalDivider() }
        }
    }
}

/** True for press-only buttons (`volume_up` on an IR device), the only kind where repeating makes sense. */
private fun supportsRepeat(action: TileAction, devices: Loadable<List<HomeyDevice>>): Boolean {
    if (action is TileAction.Rocker) return supportsRepeat(action.up, devices)
    if (action !is TileAction.SetValue) return false
    val list = (devices as? Loadable.Loaded)?.value ?: return action.repeat > 1
    val state = list.firstOrNull { it.id == action.deviceId }?.capabilitiesObj?.get(action.capabilityId)
    return state?.isPress == true
}

/** Full row, or at most 3 or 2 grid columns. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidthChoice(span: Int?, onChange: (Int?) -> Unit) {
    val options = listOf(null to R.string.width_full, 3 to R.string.width_3, 2 to R.string.width_2)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.width), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = span == value,
                    onClick = { onChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(stringResource(label)) }
            }
        }
        Text(
            stringResource(R.string.width_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RepeatStepper(repeat: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.presses_per_tap), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange(repeat - 1) }, enabled = repeat > 1) {
            Icon(painterResource(R.drawable.ic_minus), contentDescription = stringResource(R.string.fewer))
        }
        Text("$repeat", style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onChange(repeat + 1) }, enabled = repeat < TileAction.MAX_REPEAT) {
            Icon(painterResource(R.drawable.ic_plus), contentDescription = stringResource(R.string.more))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileDetails(
    tile: Tile,
    supportsRepeat: Boolean,
    onChange: (Tile) -> Unit,
    onChangeAction: () -> Unit,
    /** Null when there is nothing to undo. */
    onUndo: (() -> Unit)?,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    Scaffold(
        topBar = {
            AppBar(stringResource(R.string.button_title), onBack) {
                onUndo?.let { IconAction(R.drawable.ic_undo, stringResource(R.string.undo_changes), it) }
                IconAction(R.drawable.ic_delete, stringResource(R.string.delete_button), onDelete)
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
                label = { Text(stringResource(R.string.label)) },
                isError = tile.label.isBlank(),
                supportingText = if (tile.label.isBlank()) ({ Text(stringResource(R.string.label_needed)) }) else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(describe(resources, tile.action), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onChangeAction) { Text(stringResource(R.string.change_action)) }
            val action = tile.action
            if (supportsRepeat && action is TileAction.SetValue) {
                RepeatStepper(action.repeat) { onChange(tile.copy(action = action.copy(repeat = it))) }
            }
            val down = (action as? TileAction.Rocker)?.down as? TileAction.SetValue
            val up = (action as? TileAction.Rocker)?.up as? TileAction.SetValue
            if (supportsRepeat && down != null && up != null) {
                RepeatStepper(up.repeat) { n ->
                    onChange(tile.copy(action = TileAction.Rocker(down.copy(repeat = n), up.copy(repeat = n))))
                }
            }
            if (tile.isWide) {
                WidthChoice(tile.span) { onChange(tile.copy(span = it)) }
            }
            Text(stringResource(R.string.icon), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TileIcon.entries.forEach { icon ->
                    FilledIconToggleButton(checked = tile.icon == icon, onCheckedChange = { onChange(tile.copy(icon = icon)) }) {
                        Icon(painterResource(icon.drawable()), contentDescription = stringResource(icon.label))
                    }
                }
            }
        }
    }
}
