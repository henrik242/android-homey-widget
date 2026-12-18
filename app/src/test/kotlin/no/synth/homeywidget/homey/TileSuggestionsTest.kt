package no.synth.homeywidget.homey

import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TileSuggestionsTest {
    private val devices: Map<String, HomeyDevice> =
        HomeyClient.apiJson.decodeFromString(DEVICES_JSON)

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
        val lamp = suggestActions(devices.getValue("lamp1"), "onoff").single { it.kind == OptionKind.TURN_OFF }
        assertEquals(TileIcon.LIGHT_OFF, lamp.icon)
        val lock = suggestActions(devices.getValue("lock1"), "locked").single { it.kind == OptionKind.TURN_OFF }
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

    private val sep = DecimalFormatSymbols.getInstance().decimalSeparator

    @Test
    fun formatNumberTrimsInAnyLocale() {
        for (locale in listOf(Locale.US, Locale.forLanguageTag("nb-NO"))) {
            val before = Locale.getDefault()
            Locale.setDefault(locale)
            try {
                assertEquals("2", formatNumber(1.999999))
                assertEquals("2", formatNumber(2.0))
                assertEquals("0", formatNumber(-0.000001))
                val s = DecimalFormatSymbols.getInstance().decimalSeparator
                assertEquals("0${s}05", formatNumber(0.05))
                assertEquals("2${s}5", formatNumber(2.5))
            } finally {
                Locale.setDefault(before)
            }
        }
    }

    @Test
    fun formatValueShowsPercentForUnitRange() {
        assertEquals("35%", formatValue(CapabilityState(min = 0.0, max = 1.0, value = JsonPrimitive(0.35))))
        assertEquals("21${sep}5 °C", formatValue(CapabilityState(min = 5.0, max = 30.0, units = "°C", value = JsonPrimitive(21.5))))
        assertEquals("3", formatValue(CapabilityState(value = JsonPrimitive(3.0))))
        assertEquals("21${sep}4 °C", formatValue(CapabilityState(units = "°C", value = JsonPrimitive(21.37))))
    }

    @Test
    fun formatValueUsesEnumTitlesAndSkipsBooleans() {
        val state = CapabilityState(type = "enum", values = listOf(EnumValue("heat", "Heating")), value = JsonPrimitive("heat"))
        assertEquals("Heating", formatValue(state))
        assertEquals("cool", formatValue(state.copy(value = JsonPrimitive("cool"))))
        assertEquals(null, formatValue(CapabilityState(value = JsonPrimitive(true))))
        assertEquals(null, formatValue(CapabilityState()))
    }

    @Test
    fun readOnlyCapabilitiesGetNoActions() {
        val device = HomeyDevice("d", "Sensor", capabilitiesObj = mapOf("measure_temperature" to CapabilityState(type = "number", setable = false)))
        assertTrue(suggestActions(device, "measure_temperature").isEmpty())
        assertTrue(suggestActions(device, "missing").isEmpty())
        assertTrue(suggestRockers(device).isEmpty())
    }

    @Test
    fun numberWithoutRangeHasStepsButNoSlider() {
        val device = HomeyDevice("d", "Thing", capabilitiesObj = mapOf("level" to CapabilityState(type = "number")))
        val kinds = suggestActions(device, "level").map { it.kind }
        assertEquals(listOf(OptionKind.STEP_UP, OptionKind.STEP_DOWN), kinds)
    }

    @Test
    fun defaultStepFollowsTheGrid() {
        assertEquals(0.05, defaultStep("volume_set", CapabilityState(min = 0.0, max = 1.0)), 1e-9)
        assertEquals(0.5, defaultStep("target_temperature", CapabilityState(min = 5.0, max = 35.0)), 0.0)
        assertEquals(1.0, defaultStep("target_temperature", CapabilityState(min = 5.0, max = 35.0, step = 1.0)), 0.0)
        // 100 / 20 = 5 is 2.5 steps of 2; rounding to even gives 2 steps.
        assertEquals(4.0, defaultStep("level", CapabilityState(min = 0.0, max = 100.0, step = 2.0)), 0.0)
        assertEquals(1.0, defaultStep("level", CapabilityState(min = 3.0, max = 3.0)), 0.0)
    }

    @Test
    fun labelsUseTheGivenWords() {
        val words = LabelWords(on = "på", off = "av")
        val labels = suggestActions(devices.getValue("lamp1"), "onoff", words).map { it.label }
        assertTrue(labels.any { it.endsWith(" på") } && labels.any { it.endsWith(" av") })
    }
}
