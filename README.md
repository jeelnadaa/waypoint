# Waypoint

A personal Android GPS app that makes the real world look and sound like an open-world video game map:
game-style map themes, a player arrow, waypoint routes, character voices for turn-by-turn guidance,
fog of war, XP and achievements, and Android Auto support.

**Status:** Phase 1 (core map) built. See [PROGRESS.md](PROGRESS.md) for where things stand, [SPEC.md](SPEC.md) for the product and technical spec, and [DESIGN.md](DESIGN.md) for the visual design.

## Planned features
- Real map (OpenStreetMap data) with switchable original themes: Street City, Frontier, Neon Grid, Blockworld, Retro 8-bit, Tactical Ops, Fantasy Realm
- Search, routes for driving / walking / cycling, saved places
- Offline routing: download a region (Settings → Offline maps → Offline routing, e.g. India) and routes are planned on the phone with no internet
- Wording follows the theme: saved places become Waypoints, Hideouts or Save Points; "You have arrived" becomes "Objective complete" or "Bounty claimed". Character voices use the same words.
- Turn-by-turn navigation with performed character voices (pre-rendered, not robotic)
- Game layer: objective-complete arrivals, fog of war, XP, achievements, heat meter, missions
- Android Auto: the themed map on the car screen, search, saved places, route choice, turn-by-turn with the character voice through the car speakers
- Auto-update from GitHub Releases
- New themes and voices are drop-in packs; extra voices and worlds download inside the app (Voices → More voices, world picker → More worlds), checked before they are used

## Install (once the first release exists)
1. On your phone, open the repo's **Releases** page and download `app-release.apk` from the latest release.
2. Open it and allow "Install unknown apps" for your browser or file manager when Android asks.
3. After that the app updates itself: when a new release appears it shows an update banner, and you confirm the install.

For Android Auto with a sideloaded app: in the Android Auto app settings, tap the version number repeatedly to unlock developer settings, then enable **Unknown sources**. Open Waypoint on the phone once first and allow location; the car cannot show that permission dialog.

Try Android Auto without a car: install the Desktop Head Unit (SDK Manager → SDK Tools → Android Auto Desktop Head Unit), enable **Start head unit server** in Android Auto's developer settings, then run `adb forward tcp:5277 tcp:5277` and `desktop-head-unit.exe` from `<sdk>/extras/google/auto`.

## Build
Requirements: JDK 21, Android SDK with platform 37.1, Python 3 (theme styles).

```
./gradlew assembleDebug              # debug APK (app/build/outputs/apk/debug)
./gradlew lint testDebugUnitTest     # what CI runs before building
./gradlew :app:recordRoborazziDebug  # re-record Pixel 8 screenshots (app/src/test/screenshots)
./gradlew connectedDebugAndroidTest  # emulator/device tests
python tools/themegen/generate.py    # regenerate map styles after editing a theme.json
```

The first build downloads the Satoshi font from Fontshare (license: never commit it). CI builds every push; pushes to `main` publish a release that installed apps update to.

## Repo layout
```
SPEC.md        product and technical spec (source of truth)
app/           the Android app (screens, view models, theme packs in assets/themes)
core/          modules: model, designsystem, themes, map, location, search, nav, routing, data, update, voice, packs
feature/game   game layer: explored ground, XP, levels, achievements
car/           Android Auto (Car App Library screens, map on the car surface)
tools/voicegen generates character voice packs (Kokoro + Whisper check)
packs/         downloadable theme and voice packs (published to the "packs" release by CI)
tools/routing  regions.json + build_region.py: offline routing tiles, built by .github/workflows/routing-tiles.yml
tools/packs    builds the pack zips and packs.json
tools/themegen generates each theme's MapLibre style from its theme.json
DESIGN.md      visual design summary and link to the design canvas
PROGRESS.md    current status, next steps, decisions
REMAINING.md   short list of what is left
AGENTS.md      rules for AI agents and contributors (CLAUDE.md points here)
version.properties   major/minor version; patch comes from CI
.github/workflows/android.yml   build, test, release
```

## Credits
Map data © OpenStreetMap contributors. Tiles by OpenFreeMap.
