# Instructions for every agent working in this repo

These rules apply to any AI agent or human contributor. Read this file fully before doing anything.

## 1. Before you start
1. Read `SPEC.md` (what we build and how), `DESIGN.md` (how it looks) and `PROGRESS.md` (where we are, what is next).
2. If your task conflicts with `SPEC.md`, stop and ask the owner. Do not silently diverge.
3. Work on the next item in `PROGRESS.md` unless the owner asked for something else.

## 2. Always keep PROGRESS.md and README.md current
- **PROGRESS.md** is updated at the end of **every** task, in the same commit as the work:
  - move finished items to *Done* with the date (YYYY-MM-DD),
  - update *In progress* and *Next*,
  - record decisions in *Decisions log* and new questions in *Open decisions*,
  - note anything left broken, skipped or untested. Be honest: never mark something done that is not tested.
- **README.md** is updated whenever something user-facing changes: features, install steps, build steps, settings, themes, voices, repo layout.
- **SPEC.md** is changed only on purpose (owner request or an agreed decision), in its own commit, and logged in PROGRESS.md.

## 3. Builds, versions and releases
- Every push to **any branch** triggers `.github/workflows/android.yml`: lint, unit tests, debug + release APKs. Only a push that changes nothing but `site/` or `wrangler.jsonc` (the web page) does not.
- Every push to **`main`** also runs emulator tests and **publishes a GitHub Release that installed phones auto-update to**. Treat `main` as production:
  - run `./gradlew lint testDebugUnitTest` locally (or confirm a green CI run on a branch) before pushing to `main`,
  - never push a known-broken build to `main`.
- **Versions are automatic.** CI sets `versionCode` = workflow run number and `versionName` = `MAJOR.MINOR.<run>`.
  - Never hand-edit `versionCode` or the patch number.
  - Change `VERSION_MAJOR` / `VERSION_MINOR` in `version.properties` only when the owner asks or a phase is finished.
  - Never rename `android.yml` (it resets the run counter and the version would go backwards).
- **Build cache stays on.** Keep `org.gradle.caching=true` and `org.gradle.configuration-cache=true` in `gradle.properties` and `gradle/actions/setup-gradle` in CI. Fix cache problems; do not disable caching to make them go away.
- **Never change** the `applicationId` or the release signing key after the first release. Either one breaks auto-update for installed apps.

## 4. Auto-update must keep working
- The update checker (`:core:update`) reads the latest GitHub Release and its `update.json`.
- Do not change the release asset names (`app-release.apk`, `update.json`) or the `update.json` format without updating both the workflow and the app in the same commit, plus tests.
- The `packs`, `routing`, `places`, `buildings` and `basemap` releases must stay pre-releases (never "latest"); the tile builder's Valhalla version must match the engine in `valhalla-mobile` (a test checks it), and `packs.json` keeps its schema unless the app and `tools/packs` change together (SPEC.md §5.4).
- Updates must never interrupt active navigation.

## 5. Testing ("test the app properly")
- Commands: `./gradlew lint testDebugUnitTest assembleRelease` (same as CI), `./gradlew :app:recordRoborazziDebug` for screenshots, `python tools/themegen/generate.py --check` for theme styles.
- UI tests and screenshots use the Pixel 8 size (`PIXEL_8` qualifiers in app tests; `pixel_8` emulator profile in CI).
- On Windows, run Gradle from PowerShell (the bash sandbox blocks the loopback sockets Gradle and the Android CLI need).
- Emulator tests on this PC: `tools\ci\local_tests.ps1` (all) or `-Tests ClassName`. Use it before pushing; CI takes much longer.
- No feature is done without tests. Follow SPEC.md §10.
- Minimum for every change: unit tests for new logic, and existing tests still green.
- New theme or voice pack: the pack validation tests must pass.
- Navigation logic: add or update a GPX-trace test.
- UI change: update Compose UI tests and Roborazzi screenshots; review the screenshot diff.
- Android Auto change: car-app-testing unit tests, plus a manual Desktop Head Unit check noted in PROGRESS.md.
- If you could not run something (for example the emulator tests), say so in PROGRESS.md and in your report.

## 6. Themes and voices are packs, not code
- New themes go in `app/src/main/assets/themes/<id>/` (built in) or `packs/themes/<id>/` (downloadable) following SPEC.md §5. New voices go in `packs/voices/<id>/` (downloadable, the default) or `app/src/main/assets/voices/<id>/` only for the default world's voice, following §6 and §5.4.
- No theme- or voice-specific `if`/`when` branches in Kotlin. If a theme needs something new, add a field to the manifest schema (bump `schema`, keep old packs loading) and document it in SPEC.md.
- Voice lines are generated with `tools/voicegen` and pass its auto-QA before they are committed.
- **No hard-coded UI text.** Every user-facing string goes in `strings.xml` and is read through the themed-text lookup, so a theme's `lexicon` can rename it (SPEC.md §5.1). This includes Android Auto screens and notifications.
- A new themed term means: add the key to the default `strings.xml`, give each built-in theme its word, and update the table in SPEC.md §5.1.
- Voice scripts use `{lex:key}` placeholders for themed terms, never the default word (SPEC.md §6.6).

## 7. Content rules (hard rules, no exceptions)
- Themes are **original**. Never copy a specific game's map art, logos, fonts, character names, UI or sound effects.
- Voices are **original**. Never clone a real person's voice (voice actors included) without their documented consent. Never download or use voice models of existing characters (RVC models and similar). Every voice pack has a `SOURCE.md` saying where its voice came from.
- Respect map data licenses: show OpenStreetMap / OpenFreeMap attribution on the map.

## 8. Code conventions
- Kotlin, Jetpack Compose, Hilt, coroutines + Flow. Follow the module layout in SPEC.md §3; `:core:*` never depends on `:app` or `:car`.
- UI follows `DESIGN.md` and the design canvas it links: tokens only, Satoshi for reading text, the theme's display font for big numbers and titles, no decorative pills or chips.
- Dependencies go through `gradle/libs.versions.toml`.
- Keep endpoints (tiles, search, routing, update repo) in build config, not hard-coded in classes.
- Android Auto screens use Car App Library templates and follow driver-distraction rules.

## 9. Git
- Small, focused commits with clear messages ("Add off-route detection to guidance engine").
- Never commit secrets: keystores (`*.jks`, `*.keystore`), `local.properties`, API keys, `.env`.
- Never commit Satoshi font files (license forbids publishing them); they are downloaded at build time and gitignored.
- Commit or push only when the owner asks, or when the task they gave you includes it.
- Do not rewrite history on `main` (no force-push).
