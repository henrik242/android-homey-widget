# Release Deployment

Fastlane is pinned in the root `Gemfile`/`Gemfile.lock` and run through Bundler, both locally and in
CI (`ruby/setup-ruby` with `bundler-cache: true`).

```sh
fastlane/bundle.sh
bundle exec fastlane android deploy
```

Bump the pinned version with `fastlane/bundle.sh update` and commit `Gemfile.lock`.

## How to Release

Trigger **Release Android** from the GitHub Actions tab with "Run workflow" on `main`. It builds a
signed AAB, uploads it to the chosen Play Store track, and tags the version.

Upload the first build of a new app by hand in the Play Console. The API accepts only updates to an
app that already has a build.

Leave the What's New inputs blank to use `fastlane/whats_new/en.txt` and `no.txt`.

## Version Scheme

- Tag format: `v{commit_count}` (e.g., `v12`)
- `versionCode` = commit count, `versionName` = `"{count}.{sha} {date}"`

## Secrets

Release secrets, in the `production` environment:

| Secret | Content |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | Upload keystore, `base64 -i upload.jks` |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |
| `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` | Play service account key, `base64 -i key.json` |

Repository secrets for CI debug builds, so that each APK installs over the last one:
`DEBUG_KEYSTORE_BASE64`, `DEBUG_STORE_PASSWORD`, `DEBUG_KEY_ALIAS`, `DEBUG_KEY_PASSWORD`.

Local release builds read the `SIGNING_*` values from the environment or `local.properties`.

## Play Console

- Privacy policy URL: the `PRIVACY.md` file of this repository.
- Data safety: the app collects no data and shares no data. The API key and panels stay on the
  device, and the API key is encrypted.
- Data safety: data in transit is not always encrypted. Local network traffic to the Homey uses
  http when the router blocks `homeylocal.com`.
- Data safety: away from home, the API key and device commands go over https to Athom's cloud
  relay, which forwards them to the user's own Homey. Review the "collected" and "shared" answers
  for this.
- App access: "All or some functionality is restricted". Add one instruction named `Demo mode`,
  with no username or password, and this text:

  > The app has no accounts and no sign-in. It controls a Homey Pro smart home hub on the user's
  > network with an API key that the user creates on their own Homey. To test without a Homey, tap
  > "Try without a Homey" on the first screen. This starts a demo with made-up devices and a
  > ready-made panel. All features work in the demo: edit panels and buttons, add the widget to the
  > home screen, and tap its buttons. Nothing is sent over the network in demo mode.

- Content rating: utility, with no user content.
- Ads: none.
- Target audience: adults (18+), not directed at children.

