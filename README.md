# Waypoint

A personal Android GPS app that makes the real world look and sound like an open-world video game map:
game-style map themes, a player arrow, waypoint routes, character voices for turn-by-turn guidance,
fog of war, XP and achievements, and Android Auto support.

**Status:** Core map, turn-by-turn navigation, game layer, Android Auto, offline routing, offline search, day/night zoom-tiered maps, live route switching, speed limits/lane guidance/heat meter, all 7 worlds, and 7 original Qwen3-TTS character voices are built (see [PROGRESS.md](PROGRESS.md) and [REMAINING.md](REMAINING.md)).

## Features
- **7 original themed worlds** (OpenStreetMap / OpenFreeMap data) with generated zoom-tiered labels and day/night variants (`Auto` sunrise/sunset, `Day`, or `Night`):
  - Built in: **Tactical Ops**, **Street City**, **Frontier**
  - Downloadable packs: **Neon Grid**, **Blockworld**, **Retro 8-bit**, **Fantasy Realm**
- **7 original character voices** generated offline with **Qwen3-TTS-12Hz-1.7B-CustomVoice** (Apache-2.0, Whisper-checked, never cloned from real people):
  - Built in: **Sergeant** (Tactical Ops)
  - Downloadable packs: **Hustler** (Street City), **Outlaw** (Frontier), **Netrunner** (Neon Grid), **Builder** (Blockworld), **Arcade** (Retro 8-bit), **Sage** (Fantasy Realm)
  - Optional chatter lines on long quiet straights and speeding warnings
- **Multi-stop planning with drag-and-drop, mid-trip stops & leg metrics:** add up to 8 stops, drag handles up/down to reorder (recalculates on drop), add another stop mid-trip with the `+` button (synced between phone and Android Auto), toggle pass-through, see the active leg to the next stop highlighted separately from remaining legs, plus both **next-stop** and **overall** time/distance/ETA during the trip and in the foreground notification
- **Shops, buildings & tap-to-waypoint:** zoom-tiered minimal shop/cafe/pharmacy/fuel names (disjoint POI layers, no duplicate labels) and building house numbers across all 21 styles; tap any rendered shop/POI/building on the map to open its sheet or add a stop directly; search includes 1-tap quick category buttons (`Fuel`, `Cafe`, `Restaurant`, `Pharmacy`, `ATM`, `Parking`) and the offline index extracts named shops, amenities, and buildings (filtering junk names)
- **Theme-matched live traffic (optional):** TomTom v4 vector flow overlay rendered with a dark casing for contrast on green worlds, colored with each world's own `traffic.{free,moderate,heavy,severe}` palette, plus a compact 4-swatch legend (`Clear`, `Slow`, `Heavy`, `Jam`) when active. Toggle from the map or Settings and paste a free TomTom developer key locally in Settings (or `TOMTOM_TRAFFIC_KEY` in `local.properties` / CI env; never committed, zero fake traffic); synced to Android Auto too
- **Live route switching (Google-Maps-style):** alternative routes rendered live on the map with ETA delta callout pills; tap any route line or callout pill (or the faster-route banner) to switch during planning or active navigation, on both phone and Android Auto
- **Speed limits & lane guidance:** pulled offline from on-device Valhalla (`trace_attributes`) with online fallback; red speed-limit sign, lane-guidance strip, and Android Auto step lanes
- **Offline routing & offline search:** download region road graphs (Valhalla 3.9.2 on-device) and compact `WPSI1` place indexes per region in Settings → Offline maps
- **Wording follows the theme:** saved places become Waypoints, Hideouts, Nodes, Spawn Points, Save Points or Waystones; arrival titles and voice scripts adapt automatically via the theme `lexicon`
- **Game layer:** fog of war, XP and levels, achievements (including **Clean record** for obeying posted speed limits), multi-stop mission checklist, and **Heat meter** (0–5)
- **Android Auto & deep links:** themed MapLibre map on the car screen with live traffic, multi-stop leg splitting and next-stop travel estimates, pan/zoom/recenter, search, add-stop during a trip (synced back to phone), saved places, route preview with ETA deltas forwarding alternatives into the trip, live route switching, lane guidance, voice through car speakers, `geo:` / `google.navigation:` links on the phone, and `ACTION_NAVIGATE` intents on Auto
- **Auto-update from GitHub Releases** (SHA-256 verified, never interrupts active navigation)
- **Drop-in packs:** extra themes and voices download inside the app (World picker → More worlds, Voices → More voices), SHA-256 and schema checked before installing

## Install
1. On your phone, open the repo's **Releases** page and download `app-release.apk` from the latest release.
2. Open it and allow "Install unknown apps" for your browser or file manager when Android asks.
3. After that the app updates itself: when a new release appears it shows an update banner, and you confirm the install.

For Android Auto with a sideloaded app: in the Android Auto app settings, tap the version number repeatedly to unlock developer settings, then enable **Unknown sources**. Open Waypoint on the phone once first and allow location; the car cannot show that permission dialog.

Try Android Auto without a car: install the Desktop Head Unit (SDK Manager → SDK Tools → Android Auto Desktop Head Unit), enable **Start head unit server** in Android Auto's developer settings, then run `adb forward tcp:5277 tcp:5277` and `desktop-head-unit.exe` from `<sdk>/extras/google/auto`.

## Build & Test
Requirements: JDK 21, Android SDK with platform 37.1, NDK `30.0.16248370`, Python 3 (theme styles & tools).

```powershell
./gradlew assembleDebug                      # debug APK (app/build/outputs/apk/debug)
./gradlew lint testDebugUnitTest :core:model:test :core:nav:test :core:search:test :feature:game:test assembleRelease
./gradlew :app:recordRoborazziDebug          # re-record Pixel 8 screenshots (app/src/test/screenshots)
./gradlew connectedDebugAndroidTest          # emulator/device tests
python tools/themegen/generate.py --check    # verify generated map styles (21 styles across 7 worlds)
python tools/packs/build_packs.py            # build downloadable theme & voice pack zips + packs.json
pytest tools/search/tests tools/packs/tests tools/routing/tests tools/voicegen/tests
```

On Windows, run Gradle from PowerShell. The first build downloads the Satoshi font from Fontshare (license: never commit it). CI builds every push; pushes to `main` publish a release that installed apps update to.

## Regenerating Voices
```powershell
cd tools/voicegen
# Generate all 7 original character packs with Qwen3-TTS-12Hz-1.7B-CustomVoice + Whisper QA
python -m voicegen build-all sergeant hustler outlaw netrunner builder arcade sage --model qwen3_custom --batch-size 8 --takes 3
# Optional: design fresh VoiceDesign reference clips for the Qwen3-Base / Chatterbox adapters
python -m voicegen design-ref sergeant
```

## Repo layout
```
SPEC.md        product and technical spec (source of truth)
app/           Android app (screens, view models, built-in themes & sergeant voice, adaptive logo)
core/          modules: model, designsystem, themes, map, location, search, nav, routing, data, update, voice, packs
feature/game   game layer: explored ground, XP, levels, heat meter, achievements
car/           Android Auto (Car App Library screens, lanes, live route switching, map on car surface)
packs/         downloadable themes (neon, blockworld, retro, fantasy) and voices (hustler, outlaw, netrunner, builder, arcade, sage)
tools/voicegen generates character voice packs (Qwen3-TTS CustomVoice / Base + Kokoro + Whisper QA)
tools/search   build_index.py: builds WPSI1 offline search indexes (.github/workflows/search-index.yml)
tools/routing  regions.json + build_region.py: offline routing tiles (.github/workflows/routing-tiles.yml)
tools/packs    builds reproducible pack zips and packs.json
tools/themegen generates zoom-tiered day/night MapLibre styles for all 7 themes
AUDIT_PROMPT.md  feature-by-feature audit prompt for future review passes
DESIGN.md      visual design summary and link to the design canvas
PROGRESS.md    current status, next steps, decisions
REMAINING.md   short list of what is left
AGENTS.md      rules for AI agents and contributors (CLAUDE.md points here)
version.properties   major/minor version; patch comes from CI
.github/workflows/   android.yml, routing-tiles.yml, search-index.yml
```

## Credits
Map data © OpenStreetMap contributors. Tiles by OpenFreeMap. Routing by Valhalla (FOSSGIS). Search by Photon. Satoshi by Indian Type Foundry (Fontshare). Display fonts under the SIL Open Font License. Voices generated with `Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice` (Apache-2.0, original speakers, not cloned from real people).
