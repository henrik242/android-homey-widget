package no.synth.homeywidget.homey

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlannerTest {
    private fun device(vararg caps: Pair<String, CapabilityState>) =
        HomeyDevice(id = "d", name = "Lamp", capabilitiesObj = mapOf(*caps))

    private fun change(cap: String, value: Any) = CapabilityChange(
        "d", cap,
        when (value) {
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> JsonPrimitive(value.toString())
        },
    )

    @Test
    fun `repeat is clamped to the allowed range`() {
        val set = TileAction.SetValue("d", "volume_up", JsonPrimitive(true), repeat = 99)
        assertEquals(TileAction.MAX_REPEAT, plan(set, null)!!.repeat)
        assertEquals(1, plan(set.copy(repeat = 0), null)!!.repeat)
    }

    @Test
    fun `flows and rockers have no plan`() {
        assertNull(plan(TileAction.Flow("f", false), null))
        val half = TileAction.SetValue("d", "volume_up", JsonPrimitive(true))
        assertNull(plan(TileAction.Rocker(half, half), null))
    }

    @Test
    fun `toggle with an unknown value turns on`() {
        val plan = plan(TileAction.Toggle("d", "onoff"), device("onoff" to CapabilityState(type = "boolean")))!!
        assertEquals(listOf(change("onoff", true)), plan.send)
    }

    @Test
    fun `toggle flips a known value`() {
        val on = device("onoff" to CapabilityState(type = "boolean", value = JsonPrimitive(true)))
        assertEquals(listOf(change("onoff", false)), plan(TileAction.Toggle("d", "onoff"), on)!!.send)
    }

    @Test(expected = HomeyException::class)
    fun `step without the capability fails`() {
        plan(TileAction.Step("d", "dim", 0.1), device())
    }

    @Test(expected = HomeyException::class)
    fun `slider tap without power fails`() {
        plan(TileAction.Slider("d", "volume_set"), device("volume_set" to CapabilityState(type = "number")))
    }

    @Test
    fun `slider tap on a speaker unmutes`() {
        val speaker = device("volume_mute" to CapabilityState(type = "boolean", value = JsonPrimitive(true)))
        assertEquals(listOf(change("volume_mute", false)), plan(TileAction.Slider("d", "volume_set"), speaker)!!.send)
        assertEquals(false, powerOn(speaker))
    }

    @Test
    fun `dim level implies power`() {
        val action = TileAction.Slider("d", "dim")
        val state = CapabilityState(type = "number", min = 0.0, max = 1.0)
        assertEquals(listOf(change("onoff", false)), levelPlan(action, state, 0.0).implied)
        assertEquals(listOf(change("onoff", true)), levelPlan(action, state, 0.3).implied)
        assertEquals(emptyList<CapabilityChange>(), levelPlan(TileAction.Slider("d", "volume_set"), state, 0.3).implied)
    }

    @Test
    fun `level maps onto the range and clamps`() {
        val state = CapabilityState(min = 10.0, max = 30.0)
        assertEquals(20.0, levelValue(state, 0.5), 0.0)
        assertEquals(30.0, levelValue(state, 1.5), 0.0)
        assertEquals(0.25, levelValue(null, 0.25), 0.0)
    }

    @Test
    fun `level fraction is null for an empty range or no value`() {
        assertNull(levelFraction(CapabilityState(min = 1.0, max = 1.0, value = JsonPrimitive(1.0))))
        assertNull(levelFraction(CapabilityState(min = 0.0, max = 1.0)))
        assertEquals(1.0, levelFraction(CapabilityState(min = 0.0, max = 1.0, value = JsonPrimitive(2.0)))!!, 0.0)
    }

    @Test
    fun `step stays inside the range`() {
        val state = CapabilityState(min = 0.0, max = 1.0, step = 0.01, value = JsonPrimitive(0.98))
        assertEquals(1.0, stepValue(state, 0.05), 0.0)
        assertEquals(0.0, stepValue(state.copy(value = JsonPrimitive(0.02)), -0.05), 0.0)
    }

    @Test
    fun `repeated small steps do not drift`() {
        var state = CapabilityState(min = 0.0, max = 1.0, value = JsonPrimitive(0.0))
        repeat(6) { state = state.copy(value = JsonPrimitive(stepValue(state, 0.05))) }
        assertEquals(0.3, state.numberValue!!, 0.0)
    }
}
