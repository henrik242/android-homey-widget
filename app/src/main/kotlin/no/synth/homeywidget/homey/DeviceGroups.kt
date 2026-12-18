package no.synth.homeywidget.homey

data class DeviceGroup(val zone: String, val devices: List<HomeyDevice>)

const val NO_ZONE = "Other"

/** True if a button can do something with at least one capability. */
fun HomeyDevice.isControllable(): Boolean =
    capabilitiesObj.keys.any { suggestActions(this, it).isNotEmpty() }

/**
 * Controllable devices grouped by zone, zones sorted by name. A non-blank [query] keeps devices whose
 * name or zone contains it.
 */
fun groupDevices(devices: List<HomeyDevice>, query: String = ""): List<DeviceGroup> {
    val q = query.trim()
    return devices
        .filter { it.isControllable() }
        .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.zoneName?.contains(q, ignoreCase = true) == true }
        .groupBy { it.zoneName ?: NO_ZONE }
        .map { (zone, list) -> DeviceGroup(zone, list.sortedBy { it.name.lowercase() }) }
        .sortedWith(compareBy({ it.zone == NO_ZONE }, { it.zone.lowercase() }))
}

fun filterFlows(flows: List<FlowRef>, query: String): List<FlowRef> {
    val q = query.trim()
    return if (q.isEmpty()) flows else flows.filter { it.name.contains(q, ignoreCase = true) }
}
