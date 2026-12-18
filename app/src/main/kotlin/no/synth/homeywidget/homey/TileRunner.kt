package no.synth.homeywidget.homey

import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction

/** Pause between repeated presses, so an IR receiver sees separate commands. */
const val REPEAT_GAP_MS = 250L

/** A capability value a tile set, for updating the cached state without a refetch. */
data class CapabilityChange(val deviceId: String, val capabilityId: String, val value: JsonPrimitive)

/** Runs a tap on a tile. For a slider this is the power button. */
suspend fun HomeyClient.run(action: TileAction): List<CapabilityChange> = when (action) {
    is TileAction.Flow -> {
        triggerFlow(action.flowId, action.advanced)
        emptyList()
    }
    is TileAction.SetValue -> {
        repeat(action.repeat.coerceIn(1, TileAction.MAX_REPEAT)) { i ->
            if (i > 0) delay(REPEAT_GAP_MS)
            setCapability(action.deviceId, action.capabilityId, action.value)
        }
        listOf(CapabilityChange(action.deviceId, action.capabilityId, action.value))
    }
    is TileAction.Toggle -> toggle(device(action.deviceId), action.capabilityId)
    is TileAction.Step -> {
        val state = device(action.deviceId).capabilitiesObj[action.capabilityId]
            ?: throw HomeyException("Device has no ${action.capabilityId}")
        set(action.deviceId, action.capabilityId, JsonPrimitive(stepValue(state, action.delta)))
    }
    is TileAction.Slider -> {
        val device = device(action.deviceId)
        val power = powerCapability(device) ?: throw HomeyException("${device.name} has no on/off")
        toggle(device, power)
    }
}

/** Sets a slider to [fraction] (0..1) of its capability range. */
suspend fun HomeyClient.setLevel(action: TileAction.Slider, state: CapabilityState?, fraction: Double): List<CapabilityChange> {
    val value = levelValue(state, fraction)
    val changes = set(action.deviceId, action.capabilityId, JsonPrimitive(value))
    // Homey turns a light on when its dim level is set above 0, and off at 0.
    return if (action.capabilityId == "dim") changes + CapabilityChange(action.deviceId, "onoff", JsonPrimitive(value > 0))
    else changes
}

/** The capability the power button of a slider toggles: `onoff`, else `volume_mute`. */
fun powerCapability(device: HomeyDevice): String? =
    listOf("onoff", "volume_mute").firstOrNull { device.capabilitiesObj[it]?.setable == true }

private suspend fun HomeyClient.set(deviceId: String, capabilityId: String, value: JsonPrimitive): List<CapabilityChange> {
    setCapability(deviceId, capabilityId, value)
    return listOf(CapabilityChange(deviceId, capabilityId, value))
}

private suspend fun HomeyClient.toggle(device: HomeyDevice, capabilityId: String): List<CapabilityChange> {
    val current = device.capabilitiesObj[capabilityId]?.booleanValue ?: false
    return set(device.id, capabilityId, JsonPrimitive(!current))
}

fun stepValue(state: CapabilityState, delta: Double): Double {
    val current = state.numberValue ?: state.min ?: 0.0
    val next = (current + delta).coerceIn(state.min ?: Double.NEGATIVE_INFINITY, state.max ?: Double.POSITIVE_INFINITY)
    return round4(next)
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
private fun round4(value: Double) = (value * 10_000).roundToLong() / 10_000.0
