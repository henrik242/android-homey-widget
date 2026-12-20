package no.synth.homeywidget.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** Everything the app stores. The API key is kept encrypted, see `SecretCipher`. */
@Serializable
data class AppConfig(
    val connection: HomeyConnection? = null,
    val panels: List<Panel> = emptyList(),
    /** App widget id to panel id. */
    val widgetPanels: Map<Int, String> = emptyMap(),
) {
    fun panel(id: String?): Panel? = panels.firstOrNull { it.id == id }
}

@Serializable
data class HomeyConnection(
    val baseUrl: String,
    val encryptedApiKey: String,
    /** The Homey's id from mDNS, to find it again if its IP changes. */
    val homeyId: String? = null,
    /** The made-up Homey of the demo, not a real one. */
    val demo: Boolean = false,
)

@Serializable
data class Panel(
    val id: String,
    val name: String,
    val tiles: List<Tile> = emptyList(),
    /**
     * Set for the buttons of one small fixed-size widget: it has room for this many. Such a panel
     * is not in the panel list, and goes when its widget goes.
     */
    val slots: Int? = null,
)

@Serializable
data class Tile(
    val id: String,
    val label: String,
    val icon: TileIcon,
    val action: TileAction,
    /** Most grid columns a slider or rocker takes; null fills the row. */
    val span: Int? = null,
) {
    val isWide: Boolean get() = action is TileAction.Slider || action is TileAction.Rocker
}

@Serializable
sealed interface TileAction {
    /** Flips a boolean capability such as `onoff` or `locked`. */
    @Serializable
    @SerialName("toggle")
    data class Toggle(val deviceId: String, val capabilityId: String) : TileAction

    /**
     * Sets a fixed value. A button capability (`volume_up`) is set to `true`, [repeat] times for
     * IR devices that cannot set a level directly.
     */
    @Serializable
    @SerialName("set")
    data class SetValue(
        val deviceId: String,
        val capabilityId: String,
        val value: JsonPrimitive,
        val repeat: Int = 1,
    ) : TileAction

    /** Adds [delta] to a number capability such as `volume_set`, clamped to its range. */
    @Serializable
    @SerialName("step")
    data class Step(val deviceId: String, val capabilityId: String, val delta: Double) : TileAction

    /** A row of level segments for a number capability with a range (`dim`, `volume_set`). Its label toggles power. */
    @Serializable
    @SerialName("slider")
    data class Slider(val deviceId: String, val capabilityId: String) : TileAction

    /** One row with a down half and an up half, such as `volume_down` and `volume_up`. */
    @Serializable
    @SerialName("rocker")
    data class Rocker(val down: TileAction, val up: TileAction) : TileAction

    @Serializable
    @SerialName("flow")
    data class Flow(val flowId: String, val advanced: Boolean) : TileAction

    companion object {
        const val MAX_REPEAT = 10
    }
}

val TileAction.deviceCapability: Pair<String, String>?
    get() = when (this) {
        is TileAction.Toggle -> deviceId to capabilityId
        is TileAction.SetValue -> deviceId to capabilityId
        is TileAction.Step -> deviceId to capabilityId
        is TileAction.Slider -> deviceId to capabilityId
        is TileAction.Rocker -> up.deviceCapability
        is TileAction.Flow -> null
    }

@Serializable
enum class TileIcon {
    POWER, LIGHT, LIGHT_OFF, LOCK, UNLOCK, TV, SPEAKER, VOLUME_UP, VOLUME_DOWN, VOLUME_OFF, PLAY, PAUSE, PLUS, MINUS, HOME, FLOW, PLUG, THERMOSTAT, BLINDS,
}
