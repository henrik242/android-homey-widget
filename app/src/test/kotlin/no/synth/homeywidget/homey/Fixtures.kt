package no.synth.homeywidget.homey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

const val DEVICES_JSON = """
{
  "lamp1": {
    "id": "lamp1", "name": "Living room", "zone": "z1", "class": "light",
    "capabilities": ["onoff", "dim"],
    "capabilitiesObj": {
      "onoff": {"id": "onoff", "type": "boolean", "title": "Turned on", "value": true, "getable": true, "setable": true},
      "dim": {"id": "dim", "type": "number", "title": "Dim level", "value": 0.4, "min": 0, "max": 1, "step": 0.01, "units": "%"}
    },
    "settings": {"anything": 1}
  },
  "lock1": {
    "id": "lock1", "name": "Front door", "zone": "z2", "class": "lock",
    "capabilities": ["locked", "measure_battery"],
    "capabilitiesObj": {
      "locked": {"id": "locked", "type": "boolean", "title": "Locked", "value": false, "getable": true, "setable": true},
      "measure_battery": {"id": "measure_battery", "type": "number", "value": 80, "setable": false, "units": "%"}
    }
  },
  "speaker1": {
    "id": "speaker1", "name": "Klipsch", "zone": "z1", "class": "speaker",
    "capabilities": ["volume_set", "volume_up", "volume_down", "volume_mute"],
    "capabilitiesObj": {
      "volume_set": {"id": "volume_set", "type": "number", "value": 0.3, "min": 0, "max": 1, "step": 0.01},
      "volume_up": {"id": "volume_up", "type": "boolean", "value": null, "getable": false, "setable": true},
      "volume_down": {"id": "volume_down", "type": "boolean", "value": null, "getable": false, "setable": true},
      "volume_mute": {"id": "volume_mute", "type": "boolean", "value": false}
    }
  }
}
"""

const val ZONES_JSON = """{"z1": {"id": "z1", "name": "Living room", "parent": null}, "z2": {"id": "z2", "name": "Hall", "parent": "z1"}}"""

/** One device of [DEVICES_JSON], as GET /api/manager/devices/device/:id returns it. */
fun deviceJson(id: String): String = Json.parseToJsonElement(DEVICES_JSON).jsonObject.getValue(id).toString()
