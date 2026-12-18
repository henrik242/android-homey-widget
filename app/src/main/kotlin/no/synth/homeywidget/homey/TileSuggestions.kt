package no.synth.homeywidget.homey

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

data class ActionOption(val description: String, val action: TileAction, val icon: TileIcon, val label: String)

/** The actions that make sense for one capability of a device, most likely first. */
fun suggestActions(device: HomeyDevice, capabilityId: String): List<ActionOption> {
    val state = device.capabilitiesObj[capabilityId] ?: return emptyList()
    if (!state.setable || state.maintenanceAction) return emptyList()
    val title = state.title ?: capabilityId
    val name = device.name
    val icon = iconFor(device, capabilityId)
    return when (state.type) {
        "boolean" -> if (!state.getable) {
            listOf(ActionOption("Press", TileAction.SetValue(device.id, capabilityId, JsonPrimitive(true)), icon, "$name $title"))
        } else {
            listOf(
                ActionOption("Toggle", TileAction.Toggle(device.id, capabilityId), icon, name),
                ActionOption("Turn on / set true", TileAction.SetValue(device.id, capabilityId, JsonPrimitive(true)), icon, "$name on"),
                ActionOption("Turn off / set false", TileAction.SetValue(device.id, capabilityId, JsonPrimitive(false)),
                    offIcon(icon), "$name off"),
            )
        }
        "number" -> {
            val step = defaultStep(capabilityId, state)
            val slider = if (state.min != null && state.max != null) {
                listOf(ActionOption("Slider", TileAction.Slider(device.id, capabilityId),
                    if (capabilityId.startsWith("volume")) TileIcon.SPEAKER else icon, name))
            } else {
                emptyList()
            }
            slider + listOf(
                ActionOption("Step up by ${formatNumber(step)}", TileAction.Step(device.id, capabilityId, step),
                    if (capabilityId.startsWith("volume")) TileIcon.VOLUME_UP else TileIcon.PLUS, "$name +"),
                ActionOption("Step down by ${formatNumber(step)}", TileAction.Step(device.id, capabilityId, -step),
                    if (capabilityId.startsWith("volume")) TileIcon.VOLUME_DOWN else TileIcon.MINUS, "$name -"),
            )
        }
        "enum" -> state.values.map { v ->
            ActionOption("Set ${v.title ?: v.id}", TileAction.SetValue(device.id, capabilityId, JsonPrimitive(v.id)), icon,
                "$name ${v.title ?: v.id}")
        }
        else -> emptyList()
    }
}

/**
 * Combined down/up buttons for a device: press-only pairs such as `volume_down`/`volume_up`, and
 * steps for number capabilities with a range such as `volume_set`.
 */
fun suggestRockers(device: HomeyDevice): List<ActionOption> {
    val caps = device.capabilitiesObj
    val presses = caps.keys.filter { it.endsWith("_up") }.sorted().mapNotNull { up ->
        val down = up.removeSuffix("_up") + "_down"
        val upState = caps[up] ?: return@mapNotNull null
        val downState = caps[down] ?: return@mapNotNull null
        if (!upState.isPress || !downState.isPress || upState.maintenanceAction) return@mapNotNull null
        val base = up.removeSuffix("_up").substringAfterLast('.')
        ActionOption(
            "Down/up: ${down} / ${up}",
            TileAction.Rocker(
                down = TileAction.SetValue(device.id, down, JsonPrimitive(true)),
                up = TileAction.SetValue(device.id, up, JsonPrimitive(true)),
            ),
            if (base == "volume") TileIcon.SPEAKER else TileIcon.PLUS,
            if (base == "volume") device.name else "${device.name} ${base.replace('_', ' ')}",
        )
    }
    val steps = caps.filter { (_, s) -> s.type == "number" && s.setable && !s.maintenanceAction && s.min != null && s.max != null }
        .keys.sorted().map { id ->
            val state = caps.getValue(id)
            val step = defaultStep(id, state)
            ActionOption(
                "Down/up by ${formatNumber(step)}: $id",
                TileAction.Rocker(TileAction.Step(device.id, id, -step), TileAction.Step(device.id, id, step)),
                if (id.startsWith("volume")) TileIcon.SPEAKER else iconFor(device, id),
                device.name,
            )
        }
    return presses + steps
}

/** The icon for a "turn off" or "unlock" button. */
fun offIcon(icon: TileIcon): TileIcon = when (icon) {
    TileIcon.LIGHT -> TileIcon.LIGHT_OFF
    TileIcon.LOCK -> TileIcon.UNLOCK
    else -> icon
}

/**
 * About a twentieth of the range (5% for a 0..1 volume), in whole steps of the capability. A target
 * temperature moves one step, usually 0.5 degrees.
 */
fun defaultStep(capabilityId: String, state: CapabilityState): Double {
    val step = state.step?.takeIf { it > 0 }
    if (capabilityId.startsWith("target_temperature")) return step ?: 0.5
    val min = state.min
    val max = state.max
    val fromRange = if (min != null && max != null && max > min) (max - min) / 20 else 1.0
    if (step == null) return fromRange
    return round4(step * maxOf(1.0, kotlin.math.round(fromRange / step)))
}

/** An icon for the device itself, from its Homey class. */
fun deviceIcon(device: HomeyDevice): TileIcon = when (device.`class`) {
    "light" -> TileIcon.LIGHT
    "lock" -> TileIcon.LOCK
    "tv" -> TileIcon.TV
    "speaker", "amplifier" -> TileIcon.SPEAKER
    "socket" -> TileIcon.PLUG
    "thermostat", "heater", "airconditioning" -> TileIcon.THERMOSTAT
    "windowcoverings", "blinds", "curtain", "sunshade" -> TileIcon.BLINDS
    "button", "remote" -> TileIcon.POWER
    else -> TileIcon.HOME
}

fun iconFor(device: HomeyDevice, capabilityId: String): TileIcon = when {
    capabilityId == "locked" -> TileIcon.LOCK
    capabilityId == "volume_up" -> TileIcon.VOLUME_UP
    capabilityId == "volume_down" -> TileIcon.VOLUME_DOWN
    capabilityId == "volume_mute" -> TileIcon.VOLUME_OFF
    capabilityId.startsWith("speaker_playing") -> TileIcon.PLAY
    device.`class` == "light" || capabilityId == "dim" -> TileIcon.LIGHT
    device.`class` == "tv" -> TileIcon.TV
    device.`class` == "speaker" || device.`class` == "amplifier" -> TileIcon.SPEAKER
    capabilityId == "onoff" && deviceIcon(device) == TileIcon.HOME -> TileIcon.POWER
    else -> deviceIcon(device)
}

fun formatNumber(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else "%.2f".format(value).trimEnd('0').trimEnd('.')

/** Short text for a capability value on a tile: "35%", "21.5 °C", "On". */
fun formatValue(state: CapabilityState): String? {
    state.booleanValue?.let { return null }
    state.stringValue?.let { s -> return state.values.firstOrNull { it.id == s }?.title ?: s }
    val n = state.numberValue ?: return null
    return if (state.min == 0.0 && state.max == 1.0 && (state.units.isNullOrEmpty() || state.units == "%")) {
        "${(n * 100).toInt()}%"
    } else {
        listOfNotNull(formatNumber(n), state.units).joinToString(" ")
    }
}
