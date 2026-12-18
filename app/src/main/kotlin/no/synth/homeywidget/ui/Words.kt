package no.synth.homeywidget.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import kotlin.math.abs
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.ActionOption
import no.synth.homeywidget.homey.LabelWords
import no.synth.homeywidget.homey.OptionKind
import no.synth.homeywidget.homey.formatNumber
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

fun labelWords(res: Resources) =
    LabelWords(on = res.getString(R.string.label_on), off = res.getString(R.string.label_off))

/** A capability in plain words: "brightness" for `dim`, "volume up" for `volume_up`. */
fun capabilityName(res: Resources, capabilityId: String): String = when (capabilityId) {
    "onoff" -> res.getString(R.string.cap_onoff)
    "dim" -> res.getString(R.string.cap_dim)
    "locked" -> res.getString(R.string.cap_locked)
    "volume", "volume_set" -> res.getString(R.string.cap_volume_set)
    "volume_up" -> res.getString(R.string.cap_volume_up)
    "volume_down" -> res.getString(R.string.cap_volume_down)
    "volume_mute" -> res.getString(R.string.cap_volume_mute)
    "target_temperature" -> res.getString(R.string.cap_target_temperature)
    "windowcoverings_set" -> res.getString(R.string.cap_windowcoverings_set)
    else -> capabilityId.substringAfterLast('.').replace('_', ' ')
}

/** What a choice in the editor does. */
fun ActionOption.text(res: Resources): String {
    val lock = capabilityId == "locked"
    val subject = subject.orEmpty()
    return when (kind) {
        OptionKind.TOGGLE -> res.getString(if (lock) R.string.option_toggle_lock else R.string.option_toggle)
        OptionKind.TURN_ON -> res.getString(if (lock) R.string.option_lock else R.string.option_turn_on)
        OptionKind.TURN_OFF -> res.getString(if (lock) R.string.option_unlock else R.string.option_turn_off)
        OptionKind.PRESS -> res.getString(R.string.option_press)
        OptionKind.SLIDER -> res.getString(R.string.option_slider)
        OptionKind.STEP_UP -> res.getString(R.string.option_step_up, amount.orEmpty())
        OptionKind.STEP_DOWN -> res.getString(R.string.option_step_down, amount.orEmpty())
        OptionKind.SET -> res.getString(R.string.option_set, subject)
        OptionKind.ROCKER -> res.getString(R.string.option_rocker, subject.replaceFirstChar { it.uppercase() })
        OptionKind.ROCKER_STEP -> res.getString(R.string.option_rocker_step, subject, amount.orEmpty())
        OptionKind.FLOW -> res.getString(R.string.does_flow)
    }
}

/** What a button does, for the panel list. */
fun describe(res: Resources, action: TileAction): String = when (action) {
    is TileAction.Toggle -> if (action.capabilityId == "locked") {
        res.getString(R.string.does_toggle_lock)
    } else {
        res.getString(R.string.does_toggle, capabilityName(res, action.capabilityId))
    }
    is TileAction.SetValue -> {
        val name = capabilityName(res, action.capabilityId)
        val value = action.value
        when {
            action.capabilityId == "locked" -> res.getString(if (value.content == "true") R.string.does_lock else R.string.does_unlock)
            action.repeat > 1 ->
                res.getQuantityString(R.plurals.does_press_times, action.repeat, action.repeat, name)
            value.isString -> res.getString(R.string.does_set, name, value.content)
            value.content == "false" -> res.getString(R.string.does_turn_off, name)
            action.capabilityId == "onoff" -> res.getString(R.string.does_turn_on, name)
            else -> res.getString(R.string.does_press, name)
        }
    }
    is TileAction.Step -> {
        val name = capabilityName(res, action.capabilityId)
        val amount = formatNumber(abs(action.delta))
        res.getString(if (action.delta >= 0) R.string.does_raise else R.string.does_lower, name, amount)
    }
    is TileAction.Slider -> res.getString(R.string.does_slider, capabilityName(res, action.capabilityId))
    is TileAction.Rocker -> {
        val capability = action.up.let { (it as? TileAction.Step)?.capabilityId ?: (it as? TileAction.SetValue)?.capabilityId }
        val name = capability?.removeSuffix("_up")?.let { capabilityName(res, it) }.orEmpty()
        res.getString(R.string.does_rocker, name)
    }
    is TileAction.Flow -> res.getString(if (action.advanced) R.string.does_advanced_flow else R.string.does_flow)
}

@get:StringRes
val TileIcon.label: Int
    get() = when (this) {
        TileIcon.POWER -> R.string.icon_power
        TileIcon.LIGHT -> R.string.icon_light
        TileIcon.LIGHT_OFF -> R.string.icon_light_off
        TileIcon.LOCK -> R.string.icon_lock
        TileIcon.UNLOCK -> R.string.icon_unlock
        TileIcon.TV -> R.string.icon_tv
        TileIcon.SPEAKER -> R.string.icon_speaker
        TileIcon.VOLUME_UP -> R.string.icon_volume_up
        TileIcon.VOLUME_DOWN -> R.string.icon_volume_down
        TileIcon.VOLUME_OFF -> R.string.icon_volume_off
        TileIcon.PLAY -> R.string.icon_play
        TileIcon.PAUSE -> R.string.icon_pause
        TileIcon.PLUS -> R.string.icon_plus
        TileIcon.MINUS -> R.string.icon_minus
        TileIcon.HOME -> R.string.icon_home
        TileIcon.FLOW -> R.string.icon_flow
        TileIcon.PLUG -> R.string.icon_plug
        TileIcon.THERMOSTAT -> R.string.icon_thermostat
        TileIcon.BLINDS -> R.string.icon_blinds
    }
