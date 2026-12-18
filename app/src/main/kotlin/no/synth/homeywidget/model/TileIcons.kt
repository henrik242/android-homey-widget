package no.synth.homeywidget.model

import androidx.annotation.DrawableRes
import no.synth.homeywidget.R

/** The drawable for a tile. A lock shows open and a light shows unlit when [active] is false. */
@DrawableRes
fun TileIcon.drawable(active: Boolean? = null): Int = when (this) {
    TileIcon.POWER -> R.drawable.ic_power
    TileIcon.LIGHT -> if (active == false) R.drawable.ic_light_outline else R.drawable.ic_light
    TileIcon.LIGHT_OFF -> R.drawable.ic_light_off
    TileIcon.LOCK -> if (active == false) R.drawable.ic_lock_open else R.drawable.ic_lock
    TileIcon.UNLOCK -> R.drawable.ic_lock_open
    TileIcon.TV -> R.drawable.ic_tv
    TileIcon.SPEAKER -> R.drawable.ic_speaker
    TileIcon.VOLUME_UP -> R.drawable.ic_volume_up
    TileIcon.VOLUME_DOWN -> R.drawable.ic_volume_down
    TileIcon.VOLUME_OFF -> R.drawable.ic_volume_off
    TileIcon.PLAY -> R.drawable.ic_play
    TileIcon.PAUSE -> R.drawable.ic_pause
    TileIcon.PLUS -> R.drawable.ic_plus
    TileIcon.MINUS -> R.drawable.ic_minus
    TileIcon.HOME -> R.drawable.ic_home
    TileIcon.FLOW -> R.drawable.ic_flow
    TileIcon.PLUG -> R.drawable.ic_plug
    TileIcon.THERMOSTAT -> R.drawable.ic_thermostat
    TileIcon.BLINDS -> R.drawable.ic_blinds
}
