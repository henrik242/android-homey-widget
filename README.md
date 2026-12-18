# Homey Widget

An Android home screen widget with your own buttons for a Homey Pro: lights, locks, speaker volume,
flows. It talks to the Homey Web API directly on your network. There is no cloud service, account,
ads or tracking.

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
   control devices and to view and start flows.
2. Open Homey Widget and enter the Homey address and the key. The address can be the LAN IP
   (`192.168.1.10`) or the local https name (`https://192-168-1-10.homey.homeylocal.com`).
   The app tests the connection before it saves it.
3. Make a panel and add buttons. Choose a device and then what to do with one of its capabilities,
   or choose a flow.
4. Add the Homey Widget to the home screen and choose the panel. Long-press the widget and choose
   reconfigure to show another panel.

The API key is encrypted with a key in the Android Keystore. App data is left out of backups and
device transfers, so you enter the key again on a new phone.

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

- The Homey Web API docs do not describe API key authentication. The app sends the key as
  `Authorization: Bearer <key>`.
- Only Homey Pro (2023 and later) and Homey Pro mini have a local API with API keys.

## License

[GNU General Public License v2.0 or later](LICENSE) (GPL-2.0-or-later).
