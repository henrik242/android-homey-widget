package no.synth.homeywidget.homey

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

// The Web API docs leave most of these fields untyped, so every field is optional.

@Serializable
data class HomeyDevice(
    val id: String,
    val name: String,
    val zone: String? = null,
    val zoneName: String? = null,
    val `class`: String? = null,
    val available: Boolean = true,
    val capabilities: List<String> = emptyList(),
    val capabilitiesObj: Map<String, CapabilityState> = emptyMap(),
)

@Serializable
data class CapabilityState(
    val id: String? = null,
    val type: String? = null,
    val title: String? = null,
    val value: JsonElement = JsonNull,
    val getable: Boolean = true,
    val setable: Boolean = true,
    val min: Double? = null,
    val max: Double? = null,
    val step: Double? = null,
    val decimals: Int? = null,
    val units: String? = null,
    val values: List<EnumValue> = emptyList(),
) {
    val booleanValue: Boolean? get() = (value as? JsonPrimitive)?.booleanOrNull
    val numberValue: Double? get() = (value as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
    val stringValue: String? get() = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
}

@Serializable
data class EnumValue(val id: String, val title: String? = null)

@Serializable
data class HomeyZone(val id: String, val name: String, val parent: String? = null)

@Serializable
data class HomeyFlow(val id: String, val name: String, val enabled: Boolean = true, val triggerable: Boolean = true)

data class FlowRef(val id: String, val name: String, val advanced: Boolean)
