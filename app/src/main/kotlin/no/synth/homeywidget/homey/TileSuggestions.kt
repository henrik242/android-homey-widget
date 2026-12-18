package no.synth.homeywidget.homey

import kotlin.math.round
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

/** The kinds of choice the editor offers. The UI turns each into words. */
enum class OptionKind {
    TOGGLE, TURN_ON, TURN_OFF, PRESS, SLIDER, STEP_UP, STEP_DOWN, SET, ROCKER, ROCKER_STEP, FLOW,
}

/**
 * One choice in the editor. [subject] is what it acts on (a capability title or enum value),
 * [amount] the step size, both for the words the UI shows.
 */
data class ActionOption(
    val kind: OptionKind,
    val action: TileAction,
    val icon: TileIcon,
    val label: String,
    val capabilityId: String? = null,
    val subject: String? = null,
    val amount: String? = null,
)

/** Words used in default button labels, so that the UI can translate them. */
data class LabelWords(val on: String = "on", val off: String = "off")

/** The actions that make sense for one capability of a device, most likely first. */
fun suggestActions(device: HomeyDevice, capabilityId: String, words: LabelWords = LabelWords()): List<ActionOption> {
    val state = device.capabilitiesObj[capabilityId] ?: return emptyList()
    if (!state.setable || state.maintenanceAction) return emptyList()
    val title = state.title ?: capabilityId
    val name = device.name
    val icon = iconFor(device, capabilityId)
    fun option(kind: OptionKind, action: TileAction, icon: TileIcon, label: String, subject: String? = title, amount: String? = null) =
        ActionOption(kind, action, icon, label, capabilityId, subject, amount)
    return when (state.type) {
        "boolean" -> if (!state.getable) {
            listOf(option(OptionKind.PRESS, TileAction.SetValue(device.id, capabilityId, JsonPrimitive(true)), icon, "$name $title"))
        } else {
            listOf(
                option(OptionKind.TOGGLE, TileAction.Toggle(device.id, capabilityId), icon, name),
                option(OptionKind.TURN_ON, TileAction.SetValue(device.id, capabilityId, JsonPrimitive(true)), icon,
                    "$name ${words.on}"),
                option(OptionKind.TURN_OFF, TileAction.SetValue(device.id, capabilityId, JsonPrimitive(false)),
                    offIcon(icon), "$name ${words.off}"),
            )
        }
        "number" -> {
            val step = formatNumber(defaultStep(capabilityId, state))
            val delta = defaultStep(capabilityId, state)
            val volume = isVolume(capabilityId)
            val slider = if (state.min != null && state.max != null) {
                listOf(option(OptionKind.SLIDER, TileAction.Slider(device.id, capabilityId), if (volume) TileIcon.SPEAKER else icon, name))
            } else {
                emptyList()
            }
            slider + listOf(
                option(OptionKind.STEP_UP, TileAction.Step(device.id, capabilityId, delta),
                    if (volume) TileIcon.VOLUME_UP else TileIcon.PLUS, "$name +", amount = step),
                option(OptionKind.STEP_DOWN, TileAction.Step(device.id, capabilityId, -delta),
                    if (volume) TileIcon.VOLUME_DOWN else TileIcon.MINUS, "$name -", amount = step),
            )
        }
        "enum" -> state.values.map { v ->
            val valueTitle = v.title ?: v.id
            option(OptionKind.SET, TileAction.SetValue(device.id, capabilityId, JsonPrimitive(v.id)), icon,
                "$name $valueTitle", subject = valueTitle)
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
        val base = up.removeSuffix("_up")
        val volume = isVolume(base)
        val subject = base.substringAfterLast('.').replace('_', ' ')
        ActionOption(
            OptionKind.ROCKER,
            TileAction.Rocker(
                down = TileAction.SetValue(device.id, down, JsonPrimitive(true)),
                up = TileAction.SetValue(device.id, up, JsonPrimitive(true)),
            ),
            if (volume) TileIcon.SPEAKER else TileIcon.PLUS,
            if (volume) device.name else "${device.name} $subject",
            capabilityId = up,
            subject = subject,
        )
    }
    val steps = caps.filter { (_, s) -> s.type == "number" && s.setable && !s.maintenanceAction && s.min != null && s.max != null }
        .keys.sorted().map { id ->
            val state = caps.getValue(id)
            val step = defaultStep(id, state)
            ActionOption(
                OptionKind.ROCKER_STEP,
                TileAction.Rocker(TileAction.Step(device.id, id, -step), TileAction.Step(device.id, id, step)),
                if (isVolume(id)) TileIcon.SPEAKER else iconFor(device, id),
                device.name,
                capabilityId = id,
                subject = state.title ?: id,
                amount = formatNumber(step),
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
    return round4(step * maxOf(1.0, round(fromRange / step)))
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

/** A short number in the user's locale with at most [decimals] decimals: "2", "0.05", "21,5". */
fun formatNumber(value: Double, decimals: Int = 2): String {
    val rounded = round4(value)
    if (rounded == rounded.toLong().toDouble()) return rounded.toLong().toString()
    // Locales with a decimal comma give "2,50"; trim zeros and either separator.
    return "%.${decimals}f".format(rounded).trimEnd('0').trimEnd('.', ',').let { if (it == "-0") "0" else it }
}

/** Short text for a capability value on a tile: "35%", "21.5 °C", "On". */
fun formatValue(state: CapabilityState): String? {
    state.booleanValue?.let { return null }
    state.stringValue?.let { s -> return state.values.firstOrNull { it.id == s }?.title ?: s }
    val n = state.numberValue ?: return null
    return if (state.min == 0.0 && state.max == 1.0 && (state.units.isNullOrEmpty() || state.units == "%")) {
        "${(n * 100).toInt()}%"
    } else {
        // One decimal is enough on a tile: 21.5 °C, not 21.37 °C.
        listOfNotNull(formatNumber(n, decimals = 1), state.units).joinToString(" ")
    }
}
