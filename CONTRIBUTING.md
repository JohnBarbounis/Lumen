# Contributing to Lumen

Pull requests are welcome: bug fixes, polish and new features alike. For anything big, open an issue first so we can
agree on the approach before you spend time on it.

## Build

You need JDK 17 or newer and the Android SDK with platform 37.2.

- **Android Studio:** open the project folder and run the `app` configuration.
- **Command line:** `./gradlew :app:assembleDebug` (on Windows, `gradlew.bat`).

Discord Rich Presence needs the Discord Social SDK, which isn't in the repo. Download `discord_partner_sdk.aar` from
Discord's developer portal and put it in `app/libs/` before building.

The debug build installs next to a release build as `dev.odinportal.lumen.home.dev`, so you can try changes without
touching your real setup. No API keys or signing files are needed.

## Tests

Run these before opening a pull request (CI runs the same):

```bash
./gradlew testDebugUnitTest :app:assembleDebug :app:lintDebug
```

New behaviour needs a test: JUnit for logic, Robolectric for Compose UI. If you touch the artwork or IGDB workers in
`server/`, run `node --test` in that folder too.

If you change the Room schema, add a migration in `core/.../db/LumenMigrations.kt`, export the schema and add a
migration test. Players' profiles, favourites and play history must survive every upgrade.

## Style

- **Controller first.** Everything must work with the D-pad and A/B, and by touch. Focus should always be visible and
  never get lost.
- **Match the theme.** Use the existing theme tokens, sizing and components (rows, dialogs, menus) rather than new
  one-off styles.
- **Keep copy short and plain,** in sentence case.
- Keep changes focused: one fix or feature per pull request, no unrelated refactors.

## Translations

Lumen is English only for 1.0. Translations will come after 1.0; there's no need to send them yet.
