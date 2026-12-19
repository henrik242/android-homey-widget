# Privacy policy

Homey Widget is an Android app with home screen widgets that control devices and flows on your own
Homey Pro, over the local network or, away from home, through Athom's cloud relay.

Last updated: 2026-12-19

## Summary

The app has no user accounts, no analytics, no crash reporting, no ads and no tracking. The
developer receives no data from the app. Everything it stores stays on your phone, and it talks
only to your Homey: on your local network, or through Athom's cloud relay when your Homey cannot be
reached locally.

## Data stored on your device

- The address of your Homey, its ID, and the API key you enter. The API key
  is encrypted with a key in the Android Keystore that never leaves the phone.
- Your panels: their names, the buttons on them, and which widget shows which panel.

This data is kept in the app's private storage. It is not included in cloud backups. When you move
to a new phone with a cable or a direct transfer, the panels are copied, but the API key is not:
the app asks you to enter it again.

The app keeps the current state of your devices (names, rooms, on or off, levels) in memory only,
to show it in the widget.

## Network connections

- **Your Homey.** The app sends requests to the Homey Web API on your local network, with your API
  key, to read devices, rooms and flows and to control them. It uses https through Athom's
  `homeylocal.com` name when your network allows it. That name resolves to your Homey's local
  address, so the traffic itself stays on your network. If your router blocks that name, the app
  uses plain http on the local network.
- **Athom's cloud relay.** When your Homey does not answer on the local network, for example when
  you are away from home, the app sends the same requests with your API key over https to
  `<your Homey ID>.connect.athom.com`. Athom forwards them to your Homey. Athom's privacy policy
  applies to that service. The app tries the local network again after a few minutes.
- **Network discovery.** To find your Homey, the app listens for its announcement on the local
  network (mDNS). Nothing is sent outside your network.
- **Web links.** "Open Homey web interface" opens your Homey's web page, or `my.homey.app` when no
  address is entered yet, in your browser. The browser and Athom's own privacy policy apply there.

## Permissions

- **Internet** and **local network access**, to reach your Homey locally and through the cloud
  relay.
- **Network state**, to see if the phone is on wifi. On mobile data the app goes straight to the
  cloud relay. The app does not request
  location, contacts, camera, microphone or storage access.

## Children

The app is not directed at children and collects no data from anyone.

## Changes

Changes to this policy are published in this file, with a new date above.

## Contact

Open an issue in this repository.
