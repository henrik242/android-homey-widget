package no.synth.homeywidget.homey

/** Devices of one zone. [key] is the zone id; [zone] is its name for display. */
data class DeviceGroup(val key: String, val zone: String, val devices: List<HomeyDevice>)

const val NO_ZONE = "Other"

/** True if a button can do something with at least one capability. */
fun HomeyDevice.isControllable(): Boolean =
    capabilitiesObj.keys.any { suggestActions(this, it).isNotEmpty() }

/**
 * Controllable devices grouped by zone id, zones sorted by name. A non-blank [query] keeps devices
 * whose name or zone contains it.
 */
fun groupDevices(devices: List<HomeyDevice>, query: String = ""): List<DeviceGroup> {
    val q = query.trim()
    return devices
        .filter { it.isControllable() }
        .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.zoneName?.contains(q, ignoreCase = true) == true }
        .groupBy { if (it.zoneName == null) NO_ZONE else it.zone ?: it.zoneName }
        .map { (key, list) ->
            DeviceGroup(key, list.firstNotNullOfOrNull { it.zoneName } ?: NO_ZONE, list.sortedBy { it.name.lowercase() })
        }
        .sortedWith(compareBy({ it.key == NO_ZONE }, { it.zone.lowercase() }))
}

/**
 * Zone names for display. Zones that share a name get their parent's name too, as in
 * "Bedroom (1st floor)", so that they stay apart.
 */
fun zoneNames(zones: Map<String, HomeyZone>): Map<String, String> {
    val shared = zones.values.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
    return zones.mapValues { (_, zone) ->
        val parent = zone.parent?.let { zones[it]?.name }
        if (zone.name.lowercase() in shared && parent != null) "${zone.name} ($parent)" else zone.name
    }
}

fun filterFlows(flows: List<FlowRef>, query: String): List<FlowRef> {
    val q = query.trim()
    return if (q.isEmpty()) flows else flows.filter { it.name.contains(q, ignoreCase = true) }
}
