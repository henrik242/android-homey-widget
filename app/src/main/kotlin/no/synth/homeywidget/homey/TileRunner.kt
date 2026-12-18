package no.synth.homeywidget.homey

import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction

/** Pause between repeated presses, so an IR receiver sees separate commands. */
const val REPEAT_GAP_MS = 250L

/** A capability value a tile set, for updating the cached state without a refetch. */
data class CapabilityChange(val deviceId: String, val capabilityId: String, val value: JsonPrimitive)

/**
 * What a tap does: the values to [send] ([repeat] times each), plus values Homey changes as a
 * side effect ([implied]), such as `onoff` after `dim`.
 */
data class Plan(
    val send: List<CapabilityChange>,
    val implied: List<CapabilityChange> = emptyList(),
    val repeat: Int = 1,
) {
    val all: List<CapabilityChange> get() = send + implied
}

/** True if planning [action] needs the current device state. */
fun needsState(action: TileAction): Boolean =
    action is TileAction.Toggle || action is TileAction.Step || action is TileAction.Slider

/** The plan for a tap, from what is known about [device]. Null for flows, which set no capability. */
fun plan(action: TileAction, device: HomeyDevice?): Plan? = when (action) {
    is TileAction.Flow -> null
    // A rocker runs one of its halves, never itself.
    is TileAction.Rocker -> null
    is TileAction.SetValue -> Plan(
        listOf(CapabilityChange(action.deviceId, action.capabilityId, action.value)),
        repeat = action.repeat.coerceIn(1, TileAction.MAX_REPEAT),
    )
    is TileAction.Toggle -> {
        val current = device?.capabilitiesObj?.get(action.capabilityId)?.booleanValue ?: false
        Plan(listOf(CapabilityChange(action.deviceId, action.capabilityId, JsonPrimitive(!current))))
    }
    is TileAction.Step -> {
        val state = device?.capabilitiesObj?.get(action.capabilityId)
            ?: throw HomeyException("Device has no ${action.capabilityId}")
        Plan(listOf(CapabilityChange(action.deviceId, action.capabilityId, JsonPrimitive(stepValue(state, action.delta)))))
    }
    is TileAction.Slider -> {
        val power = device?.let(::powerCapability) ?: throw HomeyException("${device?.name ?: "Device"} has no on/off")
        val current = device.capabilitiesObj[power]?.booleanValue ?: false
        Plan(listOf(CapabilityChange(action.deviceId, power, JsonPrimitive(!current))))
    }
}

/** The plan for setting a slider to [fraction] (0..1) of its capability range. */
fun levelPlan(action: TileAction.Slider, state: CapabilityState?, fraction: Double): Plan {
    val value = levelValue(state, fraction)
    val send = listOf(CapabilityChange(action.deviceId, action.capabilityId, JsonPrimitive(value)))
    // Homey turns a light on when its dim level is set above 0, and off at 0.
    val implied = if (action.capabilityId == "dim") {
        listOf(CapabilityChange(action.deviceId, "onoff", JsonPrimitive(value > 0)))
    } else {
        emptyList()
    }
    return Plan(send, implied)
}

/** Sends a plan. Returns every value it changed. */
suspend fun HomeyClient.execute(plan: Plan): List<CapabilityChange> {
    plan.send.forEach { change ->
        repeat(plan.repeat) { i ->
            if (i > 0) delay(REPEAT_GAP_MS)
            setCapability(change.deviceId, change.capabilityId, change.value)
        }
    }
    return plan.all
}

/**
 * Runs a tap on a tile. For a slider this is the power button. [known] is the device state to plan
 * from; without it, the state is read from Homey first when the action needs it.
 */
suspend fun HomeyClient.run(action: TileAction, known: HomeyDevice? = null): List<CapabilityChange> {
    if (action is TileAction.Flow) {
        triggerFlow(action.flowId, action.advanced)
        return emptyList()
    }
    if (action is TileAction.Rocker) throw HomeyException("A rocker runs its down or up half")
    val target = when (action) {
        is TileAction.Toggle -> action.deviceId
        is TileAction.Step -> action.deviceId
        is TileAction.Slider -> action.deviceId
        else -> null
    }
    val device = if (needsState(action) && known == null && target != null) device(target) else known
    return execute(requireNotNull(plan(action, device)))
}

/** Sets a slider to [fraction] (0..1) of its capability range. */
suspend fun HomeyClient.setLevel(action: TileAction.Slider, state: CapabilityState?, fraction: Double): List<CapabilityChange> =
    execute(levelPlan(action, state, fraction))

/** The capability the label of a slider toggles: `onoff`, else `volume_mute`. */
fun powerCapability(device: HomeyDevice): String? =
    listOf("onoff", "volume_mute").firstOrNull { device.capabilitiesObj[it]?.setable == true }

/** Whether [device] is on, from its power capability. `volume_mute` is true when the sound is off. */
fun powerOn(device: HomeyDevice): Boolean? {
    val power = powerCapability(device) ?: return null
    val value = device.capabilitiesObj[power]?.booleanValue ?: return null
    return if (power == "volume_mute") !value else value
}

/** True for volume capabilities, which get speaker icons. */
fun isVolume(capabilityId: String): Boolean = capabilityId.substringAfterLast('.').startsWith("volume")

/** [delta] added to the current value, on the capability's step grid and within its range. */
fun stepValue(state: CapabilityState, delta: Double): Double {
    val current = state.numberValue ?: state.min ?: 0.0
    val step = state.step?.takeIf { it > 0 }
    val origin = state.min ?: 0.0
    val raw = current + delta
    val snapped = if (step == null) raw else origin + kotlin.math.round((raw - origin) / step) * step
    return round4(snapped.coerceIn(state.min ?: Double.NEGATIVE_INFINITY, state.max ?: Double.POSITIVE_INFINITY))
}

fun levelValue(state: CapabilityState?, fraction: Double): Double {
    val min = state?.min ?: 0.0
    val max = state?.max ?: 1.0
    return round4(min + fraction.coerceIn(0.0, 1.0) * (max - min))
}

/** Where the current value sits in the range, 0..1. */
fun levelFraction(state: CapabilityState?): Double? {
    val value = state?.numberValue ?: return null
    val min = state.min ?: 0.0
    val max = state.max ?: 1.0
    return if (max > min) ((value - min) / (max - min)).coerceIn(0.0, 1.0) else null
}

// Avoids 0.30000000000000004 from repeated 0.05 steps.
internal fun round4(value: Double) = (value * 10_000).roundToLong() / 10_000.0
