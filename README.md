# Homey Widget

An Android home screen widget with your own buttons for a Homey Pro: lights, locks, speaker volume,
flows. It talks to the Homey Web API directly on your network. Away from home, it uses Athom's cloud
relay to reach the same Homey with the same API key. There is no other cloud service, account, ads
or tracking.

## Features

- Panels: a panel is a named set of buttons. Each widget shows one panel, and several widgets can
  show the same panel.
- A button can:
  - toggle a boolean capability (`onoff`, `locked`)
  - set a fixed value (`onoff` on, an enum value, a button capability such as `volume_up`)
  - step a number capability up or down (`volume_set`, `dim`), clamped to its range
  - start a flow or an advanced flow
- A button shows the state of its device: toggles light up when on, the lock icon opens when the
  door is unlocked, and step buttons show the current value (for example "35%").
- The widget refreshes when you tap a button, when you tap refresh in its header (shown when the
  widget is tall enough), and every 30 minutes.

## Setup

1. In the Homey app, open Settings > API Keys and create a key. Give it permission to view and
   control devices, to view zones, and to view and start flows. Without zones, devices are not
   grouped by room. Without flows, buttons cannot start flows.
2. Open Homey Widget. It searches the network for the Homey; pick it, or enter its LAN IP
   (`192.168.1.10`). Enter the key. The app tests the connection before it saves it, and tells
   you if the key lacks a permission.

   For a LAN IP the app first tries the Homey's https name
   (`https://192-168-1-10.homey.homeylocal.com`), which has a trusted certificate, so the key is
   not sent in clear text. Some routers block that name (DNS rebinding protection); the app then
   uses plain http.
3. Make a panel and add buttons. Choose a device and then what to do with one of its capabilities,
   or choose a flow.
4. Add the Homey Widget to the home screen and choose the panel. Long-press the widget and choose
   reconfigure to show another panel.

The API key is encrypted with a key in the Android Keystore. There is no cloud backup. A device
transfer keeps the panels, but the Keystore key stays on the old phone, so you enter the API key
again.

If the Homey gets a new IP, the app finds it again by its mDNS id, when it was picked from the
search. A DHCP reservation for the Homey in the router avoids the problem.

Only flows that start with "This flow is started" can be started from a button, so the flow
list shows only those. Flows that need a text or number argument are not supported.

## Build

Requirements: JDK 21 or later and the Android SDK with API 37.2. Open the project in the latest
Android Studio, or use Gradle:

```sh
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:runDebug             # install and launch on a device (ANDROID_SERIAL picks one)
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # lint
```

## Notes

- The app sends the API key as `Authorization: Bearer <key>`, as Athom's API key article
  describes.
- Only Homey Pro (2023 and later) and Homey Pro mini have a local API with API keys.
- Away from home, requests go to `https://<homey id>.connect.athom.com`, Athom's relay to the Homey.
  The app moves there only when a request did not reach the local address, so a command is never
  sent twice. It learns the Homey ID from `/api/manager/system/ping`. Athom does not document this
  relay for API keys, so it can change.

## Privacy

The app collects no data. See [PRIVACY.md](PRIVACY.md).

## License

[GNU General Public License v2.0 or later](LICENSE) (GPL-2.0-or-later).
