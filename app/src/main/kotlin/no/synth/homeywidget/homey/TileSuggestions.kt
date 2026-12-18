package no.synth.homeywidget.homey

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

data class ActionOption(val description: String, val action: TileAction, val icon: TileIcon, val label: String)

/** The actions that make sense for one capability of a device, most likely first. */
fun suggestActions(device: HomeyDevice, capabilityId: String): List<ActionOption> {
    val state = device.capabilitiesObj[capabilityId] ?: return emptyList()
    if (!state.setable) return emptyList()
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
            val step = defaultStep(state)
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

/** The icon for a "turn off" or "unlock" button. */
fun offIcon(icon: TileIcon): TileIcon = when (icon) {
    TileIcon.LIGHT -> TileIcon.LIGHT_OFF
    TileIcon.LOCK -> TileIcon.UNLOCK
    else -> icon
}

/** A twentieth of the range, so 5% for a 0..1 volume. */
fun defaultStep(state: CapabilityState): Double {
    val min = state.min
    val max = state.max
    val fromRange = if (min != null && max != null && max > min) (max - min) / 20 else 1.0
    return maxOf(state.step ?: 0.0, fromRange)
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
