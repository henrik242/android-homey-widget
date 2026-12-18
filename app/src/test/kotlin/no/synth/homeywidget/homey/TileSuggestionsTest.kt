package no.synth.homeywidget.homey

import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileSuggestionsTest {
    private val devices: Map<String, HomeyDevice> =
        HomeyClient.json.decodeFromString(DEVICES_JSON)

    @Test
    fun booleanGetableOffersToggleFirst() {
        val options = suggestActions(devices.getValue("lock1"), "locked")
        assertEquals(TileAction.Toggle("lock1", "locked"), options.first().action)
        assertEquals(TileIcon.LOCK, options.first().icon)
    }

    @Test
    fun buttonCapabilityIsPress() {
        val options = suggestActions(devices.getValue("speaker1"), "volume_up")
        assertEquals(listOf(TileAction.SetValue("speaker1", "volume_up", JsonPrimitive(true))), options.map { it.action })
        assertEquals(TileIcon.VOLUME_UP, options.single().icon)
    }

    @Test
    fun volumeStepsByFivePercent() {
        val options = suggestActions(devices.getValue("speaker1"), "volume_set")
        assertEquals(listOf(0.05, -0.05), options.mapNotNull { (it.action as? TileAction.Step)?.delta })
    }

    @Test
    fun dimOffersSliderFirst() {
        val first = suggestActions(devices.getValue("lamp1"), "dim").first()
        assertEquals(TileAction.Slider("lamp1", "dim"), first.action)
        assertEquals(TileIcon.LIGHT, first.icon)
    }

    @Test
    fun offButtonsGetOffIcons() {
        val lamp = suggestActions(devices.getValue("lamp1"), "onoff").single { it.description.startsWith("Turn off") }
        assertEquals(TileIcon.LIGHT_OFF, lamp.icon)
        val lock = suggestActions(devices.getValue("lock1"), "locked").single { it.description.startsWith("Turn off") }
        assertEquals(TileIcon.UNLOCK, lock.icon)
    }

    @Test
    fun levelsMapToRange() {
        val range = CapabilityState(min = 10.0, max = 30.0, value = JsonPrimitive(15))
        assertEquals(20.0, levelValue(range, 0.5), 0.0)
        assertEquals(0.25, levelFraction(range) ?: -1.0, 0.0)
        assertEquals(1.0, levelValue(null, 1.5), 0.0)
    }

    @Test
    fun deviceIconsFollowClass() {
        assertEquals(TileIcon.LIGHT, deviceIcon(devices.getValue("lamp1")))
        assertEquals(TileIcon.LOCK, deviceIcon(devices.getValue("lock1")))
        assertEquals(TileIcon.SPEAKER, deviceIcon(devices.getValue("speaker1")))
        val socket = HomeyDevice(id = "s", name = "Plugg", `class` = "socket")
        assertEquals(TileIcon.PLUG, deviceIcon(socket))
        assertEquals(TileIcon.HOME, deviceIcon(socket.copy(`class` = "vacuumcleaner")))
    }

    @Test
    fun pressPairsAndRangesBecomeRockers() {
        val rockers = suggestRockers(devices.getValue("speaker1")).map { it.action as TileAction.Rocker }
        assertEquals(
            TileAction.Rocker(
                TileAction.SetValue("speaker1", "volume_down", JsonPrimitive(true)),
                TileAction.SetValue("speaker1", "volume_up", JsonPrimitive(true)),
            ),
            rockers[0],
        )
        assertEquals(TileAction.Rocker(TileAction.Step("speaker1", "volume_set", -0.05), TileAction.Step("speaker1", "volume_set", 0.05)), rockers[1])
        assertTrue(suggestRockers(devices.getValue("lock1")).isEmpty())
    }

    @Test
    fun readOnlyCapabilityOffersNothing() {
        assertTrue(suggestActions(devices.getValue("lock1"), "measure_battery").isEmpty())
    }

    @Test
    fun stepClampsAndRounds() {
        val volume = devices.getValue("speaker1").capabilitiesObj.getValue("volume_set")
        assertEquals(1.0, stepValue(volume.copy(value = JsonPrimitive(0.98)), 0.05), 0.0)
        assertEquals(0.0, stepValue(volume.copy(value = JsonPrimitive(0.02)), -0.05), 0.0)
        assertEquals(0.3, stepValue(volume.copy(value = JsonPrimitive(0.25)), 0.05), 0.0)
    }

    @Test
    fun formatsValues() {
        val dim = devices.getValue("lamp1").capabilitiesObj.getValue("dim")
        assertEquals("40%", formatValue(dim))
        val battery = devices.getValue("lock1").capabilitiesObj.getValue("measure_battery")
        assertEquals("80 %", formatValue(battery))
        val volume = devices.getValue("speaker1").capabilitiesObj.getValue("volume_set")
        assertEquals("30%", formatValue(volume))
    }

    @Test
    fun thermostatStepsOneDeviceStep() {
        val target = CapabilityState(type = "number", min = 4.0, max = 35.0, step = 0.5, value = JsonPrimitive(21.0))
        assertEquals(0.5, defaultStep("target_temperature", target), 0.0)
        val dim = CapabilityState(type = "number", min = 0.0, max = 1.0, step = 0.01)
        assertEquals(0.05, defaultStep("dim", dim), 0.0)
        val coarse = CapabilityState(type = "number", min = 0.0, max = 100.0, step = 10.0)
        assertEquals(10.0, defaultStep("x", coarse), 0.0)
    }

    @Test
    fun stepsLandOnTheStepGrid() {
        val target = CapabilityState(type = "number", min = 4.0, max = 35.0, step = 0.5, value = JsonPrimitive(21.3))
        // 21.3 + 0.5 = 21.8, which is nearest to 22.0 on the 0.5 grid.
        assertEquals(22.0, stepValue(target, 0.5), 0.0)
        assertEquals(21.5, stepValue(target.copy(value = JsonPrimitive(21.0)), 0.5), 0.0)
        assertEquals(35.0, stepValue(target.copy(value = JsonPrimitive(34.8)), 0.5), 0.0)
    }

    @Test
    fun maintenanceActionsAreNotOffered() {
        val device = HomeyDevice(
            id = "m", name = "Meter",
            capabilitiesObj = mapOf(
                "button.reset_meter" to CapabilityState(type = "boolean", getable = false, maintenanceAction = true),
            ),
        )
        assertTrue(suggestActions(device, "button.reset_meter").isEmpty())
    }
}
