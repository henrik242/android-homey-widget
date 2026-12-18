package no.synth.homeywidget.widget

import android.content.Context
import kotlinx.serialization.json.JsonPrimitive
import no.synth.homeywidget.R
import no.synth.homeywidget.data.HomeySnapshot
import no.synth.homeywidget.homey.CapabilityState
import no.synth.homeywidget.homey.HomeyDevice
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import no.synth.homeywidget.model.TileAction
import no.synth.homeywidget.model.TileIcon

/** Made-up devices for the widget picker preview. */
internal object PreviewSamples {
    private fun boolean(value: Boolean) = CapabilityState(type = "boolean", value = JsonPrimitive(value))
    private val press = CapabilityState(type = "boolean", getable = false)

    fun panel(context: Context) = Panel(
        id = "preview",
        name = context.getString(R.string.preview_panel),
        tiles = listOf(
            Tile("l", context.getString(R.string.preview_light), TileIcon.LIGHT, TileAction.Toggle("light", "onoff")),
            Tile("d", context.getString(R.string.preview_door), TileIcon.LOCK, TileAction.Toggle("door", "locked")),
            Tile("t", context.getString(R.string.preview_tv), TileIcon.TV, TileAction.Toggle("tv", "onoff")),
            Tile("s", context.getString(R.string.preview_lamp), TileIcon.LIGHT, TileAction.Slider("lamp", "dim")),
            Tile(
                "v", context.getString(R.string.preview_speaker), TileIcon.SPEAKER,
                TileAction.Rocker(
                    TileAction.SetValue("speaker", "volume_down", JsonPrimitive(true)),
                    TileAction.SetValue("speaker", "volume_up", JsonPrimitive(true)),
                ),
            ),
        ),
    )

    fun snapshot(context: Context) = HomeySnapshot(
        devices = listOf(
            HomeyDevice("light", "", capabilitiesObj = mapOf("onoff" to boolean(true))),
            HomeyDevice("door", "", capabilitiesObj = mapOf("locked" to boolean(true))),
            HomeyDevice("tv", "", capabilitiesObj = mapOf("onoff" to boolean(false))),
            HomeyDevice(
                "lamp", context.getString(R.string.preview_lamp),
                capabilitiesObj = mapOf(
                    "onoff" to boolean(true),
                    "dim" to CapabilityState(type = "number", value = JsonPrimitive(0.6), min = 0.0, max = 1.0),
                ),
            ),
            HomeyDevice("speaker", "", capabilitiesObj = mapOf("volume_up" to press, "volume_down" to press)),
        ).associateBy { it.id },
    )
}
