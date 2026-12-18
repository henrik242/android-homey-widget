# AGENTS.md

Android-only Homey Pro home screen widget (`no.synth.homeywidget`). Single `:app` module,
Jetpack Glance for the widget, Compose for the app.

## Build & Test

- Build: `./gradlew :app:assembleDebug`
- Install + launch: `./gradlew :app:runDebug` (`ANDROID_SERIAL` picks the device)
- Test: `./gradlew :app:testDebugUnitTest`
- Lint: `./gradlew :app:lintDebug`

## Layout

- `model/`: stored config (`AppConfig`, `Panel`, `Tile`, `TileAction`). Kept as JSON in a
  DataStore (`data/ConfigStore`). Changing a `@SerialName` breaks stored configs.
- `homey/`: `HomeyClient` (Ktor, Web API), API models, `TileRunner` (what a tile does) and
  `TileSuggestions` (capability to actions, icons, value text). Pure Kotlin, unit-tested with
  Ktor `MockEngine`.
- `data/HomeyRepository`: owns the client and the in-memory `HomeySnapshot` (device states,
  busy and failed tiles) that the widget collects.
- `widget/`: Glance widget, its receiver, action callbacks and the configure activity.
- `ui/`: Compose screens. Navigation is a small serializable back stack in `MainActivity`.

## Code Guidelines

- Manual constructor injection, no DI framework. Dependencies are lazy properties on
  `HomeyWidgetApplication`, reached with `context.app`.
- Use Timber for logging, never `println` or `Log.*`.
- Never use the Kotlin `!!` operator.
- After a config change, call `HomeyPanelWidget().updateAll(context)`.
- The API key is stored encrypted (`KeystoreSecretCipher`). Never log it or store it in plain text.

## Writing Style (commits, comments, docs)

- Keep commit messages and code comments brief. No emojis, no long dashes.
- No AI attribution in commits or PRs.
- Never push. The repository owner pushes.
