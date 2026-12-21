# Progress

Keep this file current at the end of every task (see AGENTS.md §2).

**Current phase:** 3 — Car and offline (Android Auto, downloadable packs, offline routing done; offline search left)
**Latest release:** v0.1.17 (offline routing; India routing tiles published)

## In progress
- Phase 3 — Car and offline (SPEC.md §4 Phase 3). Android Auto, downloadable packs and offline routing built (below). Next: owner tries India offline routing on the phone; then offline search (geocoding index per region).

## Next
Short list for the owner: [REMAINING.md](REMAINING.md).

1. Owner: install v0.1.17+ and run the manual checklist below on a real phone and in the car (India offline routing, voice downloads, Android Auto).
2. Offline search for India (place index per region) — last Phase 3 item.
3. Speed limits and lane guidance from on-device Valhalla (`trace_attributes` on the downloaded tiles; no server needed now) → unlocks heat meter, speed-camera warnings and the "Clean record" achievement (SPEC.md Phase 2b deferrals).
4. Day/night style per world; character chatter lines on long straights.
5. More worlds as downloadable packs (Neon Grid, Blockworld, Retro 8-bit, Fantasy Realm) with their voices.
6. Android Auto: "navigate to" from the Assistant/other apps (also `geo:` links on the phone); stops in the car.
7. Phase 1.5 performance: baseline profile + macrobenchmark startup/frame tests (SPEC.md §13).
8. Voice bake-off (SPEC.md §6.4): expressive models vs Kokoro; owner listens blind and picks.

## Done
- 2026-12-21 — **Recenter fix** (owner report: recenter did not zoom in or fix the orientation): following now starts by flying to the player at street zoom (17, north-up and flat; heading-up: 17.5, turned to your direction, 45° tilt), then keeps the mode's orientation every frame (north-up resets leftover rotation/tilt). The trip screen gets a recenter button when the map was panned. Tests: camera targets (2), recenter cycle + trip button (1). **Not yet checked on a phone** (MapLibre's camera does not run in JVM tests).
- 2026-12-21 — **Offline routing** (Phase 3, SPEC.md §7.2): `:core:routing` with Valhalla 3.9.2 on the phone (valhalla-mobile, stripped engine 7.6 MB, release APK ~26 MB), `HybridRouter` (phone inside downloaded regions, online elsewhere, falls back online if the phone's engine fails), region catalog and installer (per-part SHA-256, on-the-fly gunzip, unpacked-tiles SHA-256, free-space check), Offline routing section in Settings → Offline maps. Tiles: `tools/routing/build_region.py` + `routing-tiles.yml` (official Valhalla 3.9.2 image, test route, split under 2 GB) publishing to the `routing` pre-release. Regions: Monaco (pipeline test) and India. CI now installs the NDK so native libraries are stripped. Tests: 7 routing tests, 1 UI test, 4 script tests, plus an emulator test that routes Monaco with the native engine on the device (passes in CI; CI bundles verified tiles because the emulator has no internet). Published tiles: Monaco (0.4 MB) and **India: 1.75 GB download, 4.5 GB on the phone, built in ~34 min on GitHub, test route Delhi → Noida 29.7 km**. **Not yet verified:** downloading India and routing on a real phone (owner).
- 2026-12-21 — **Downloadable theme and voice packs** (Phase 3, SPEC.md §5.4): `:core:packs` (catalog, size + SHA-256 checked download, zip-escape and zip-bomb safe unzip, same validation as built-in packs, atomic swap), packs load from app storage (`PackLocation`: style URI, fonts, clips), "More voices" / "More worlds" lists with size, progress, errors, remove; a world's voice downloads in the background when picked. Outlaw and Hustler moved to `packs/voices` (Sergeant stays built in): release APK 24.2 → 17.9 MB. `tools/packs/build_packs.py` + CI job `packs` publish to the `packs` pre-release before each app release. Tests: 10 pack tests (incl. escaping zips, checksum, invalid packs, real theme), 2 UI tests, 3 script tests; 138 Gradle tests green, lint clean. **Not yet verified end to end:** the first real download from the `packs` release (exists after this push's CI run) on a phone.
- 2026-12-21 — **Android Auto** (Phase 3 step 1): `:car` module (Car App Library 1.8, min Car API 7). Themed map on the car surface (same MapLibre composable via VirtualDisplay + Presentation), pan/pinch/zoom/recenter, Search, saved places (world's words, Home/Work first), route preview with 1–3 routes, turn-by-turn NavigationTemplate (next turn arrow, road, distance, ETA, mute, End), themed rerouting/arrival messages, NavigationManager trip updates. Phone and car share one trip (start in either, end in either), world and mute via `CarHost`/`TripStarter`. Tests: 14 car tests (templates, themed words, search → preview → start, saved places, maneuver and distance mapping, gestures) + 4 app tests (shared trip, world, mute); 124 total green, lint clean, release APK 24.2 MB. **Not yet checked on the Desktop Head Unit or a real car** (needs a phone with Android Auto; owner checklist below).
- 2026-12-21 — **First character voice packs** (Phase 2 step 5): Sergeant (Tactical Ops), Hustler (Street City), Outlaw (Frontier), 354 lines each, metric + imperial, Kokoro-82M (Apache-2.0) built-in speakers, all 1,062 lines pass the Whisper word check. Release APK 24 MB with all three packs (now arm64-only; debug keeps x86_64 for the emulator). voicegen: `--only` to redo single lines, pace-varied takes (Kokoro is deterministic, so seeded retakes were identical), homophone-aware word check; three templates reworded where the voice slurred. **Not yet heard on a phone by the owner.**
- 2026-12-21 — **Phase 2b game layer**: `:feature:game` (explored ~20 m cells in a compact binary file, trip tracker that ignores GPS jitter and jumps, XP/levels, 9 achievements, progress store), arrival screen ("Objective complete" with XP, rank bar, this trip's distance/time/new ground, unlocked achievements, save destination), mission checklist for multi-stop trips, World map screen (fog of war, rank, totals, achievements, legend) on the third home tab, "Fog of war on the map" setting. Heat meter, speed cameras, day/night styles and chatter deferred (SPEC.md Phase 2b).
- 2026-12-21 — Tests: 106 JVM/Robolectric tests green (+7 game rules, +2 session/game integration, +world map and arrival screens).
- 2026-12-20 — First release **v0.1.6** published by CI (all jobs green incl. emulator tests on the Pixel 8 profile).
- 2026-12-20 — **Phase 2 steps 1–4 and the voicegen pipeline**: guidance engine (speed-based announcement points, stop arrivals, off-route after 5 s with 10 s reroute limit, heading-aware rerouting), `:core:voice` (voice.json with subtitle text per clip, validator, no-repeat variant picker, audio focus with ducking, phone-TTS fallback with themed sentences), navigation session in a foreground service (guidance continues with the screen off, next turn in the notification), trip screen with next/then turns, voice subtitles, mute, reroute state and Driving HUD, voice picker, `tools/voicegen` (scripts with `{lex:}` words, Kokoro/Chatterbox adapters, Whisper word check, loudness normalisation, Opus packager) with 3 character scripts.
- 2026-12-20 — Performance fix found by the CI emulator test: compass jitter kept the arrow animating and the UI recomposing ~16×/s while standing still. Deadbands added (map and view model).
- 2026-12-20 — Tests: 93 JVM/Robolectric tests green locally (+16 guidance engine simulated drives, +7 voice director, +4 navigation session, +3 voice pack, +deadband, voice picker screen); 8 voicegen pytest tests green.
- 2026-12-20 — Wrote SPEC.md, AGENTS.md, CLAUDE.md, README.md, PROGRESS.md.
- 2026-12-20 — Named the app Waypoint; specified themed wording for UI and voices.
- 2026-12-20 — **Phase 1 implemented**: 10 Gradle modules (SPEC.md §3), MapLibre map with 3 theme packs (Tactical Ops, Street City, Frontier), compass-following player arrow with heading cone (§4.1), Photon search with offline fallback, place sheet, saved places with themed names, Valhalla routes with alternatives and up to 8 stops (reorder, pass-through), basic trip view (next turn, time/distance left, heading-up), offline maps (ambient cache + area download), settings, GitHub auto-update with SHA-256 check, Satoshi + per-theme display fonts.
- 2026-12-20 — Tests: 65 JVM/Robolectric tests green locally (geo, formatting, route progress, polyline, Valhalla incl. stops, Photon, heading fusion incl. 7/10 km/h hysteresis, theme packs, lexicon/validator, places/settings, update checker incl. bad checksum, tile maths, trip maths, Pixel 8 screen tests). Emulator smoke test written; runs on CI only (no local emulator). Real-file DataStore test skipped on Windows, runs on CI.
- 2026-12-20 — CI emulator test caught a crash: the compass read the screen rotation from the application context (throws on Android 11+). Fixed via DisplayManager; regression test `CompassSensorTest` added.
- 2026-12-20 — Pushed to `jeelnadaa/waypoint` (repo uses SHA-256 object format). First CI run green (build steps skipped, no app yet).
- 2026-12-20 — applicationId set to `io.github.jeelnadaa.waypoint`.
- 2026-12-20 — Design v1 on the design canvas (see DESIGN.md): cover, design system, seven worlds, 14 phone screens, all-worlds showcase, 2 Android Auto screens. Theme fonts are embedded in the canvas because the canvas cannot load Google Fonts.
- 2026-12-20 — Release keystore created (alias `waypoint-release`), two offline copies kept by the owner on separate drives, four signing secrets added to GitHub.
- 2026-12-20 — Added CI workflow `.github/workflows/android.yml` (build on every push, auto version, Gradle cache, emulator tests and release on `main`). It skips the build steps until the Android project exists. Not run yet: no remote connected.

## Decisions log
- 2026-12-21 — Offline routing without a server (owner's choice): tiles built in GitHub Actions, hosted on the `routing` pre-release; India is the first real region. The owner's Oracle instance stays optional (online server with the same tiles).
- 2026-12-21 — Downloadable packs live on a `packs` pre-release in this repo (no extra hosting, no token); pack versions = commits touching the pack folder; only the default world's voice is built in.
- 2026-12-21 — Offline routing (valhalla-mobile, MIT) measured at 133 MB raw / 33 MB compressed for arm64 before stripping; it waits for the Valhalla region decision and shares that region's tiles.
- 2026-12-21 — Android Auto: `minCarApiLevel` 7 (MapWithContentTemplate, Header); the car map reuses the phone's map composable on a VirtualDisplay so themes need nothing car-specific; `:car` talks to the app only through `CarHost`.
- 2026-12-21 — Release APK is arm64-v8a only (24 MB with three voice packs); debug keeps x86_64 for the CI emulator.
- 2026-12-21 — Voice packs: Kokoro-82M built-in speakers (bm_george and others), lines that fail the Whisper check at every pace are reworded in the character script rather than shipped slurred.
- 2026-12-20 — Phase 2: phone text-to-speech is the fallback voice until character packs exist; packs are pre-rendered with Kokoro-82M first (Apache-2.0, built-in speakers), the expressive-model bake-off (Chatterbox, IndexTTS2, Higgs Audio) follows.
- 2026-12-20 — Speed limits deferred (Valhalla route responses do not carry them; needs trace attributes). Recorded in SPEC.md.
- 2026-12-20 — Phase 1 storage: DataStore (preferences + one JSON file) instead of Room; Room arrives with fog of war (Phase 2b). Faster builds, no annotation processing.
- 2026-12-20 — Toolchain: AGP 9.5.3 (built-in Kotlin), Kotlin 2.5.0, Gradle 9.9.4, compileSdk 37.1, targetSdk 37, minSdk 26, MapLibre 13.8.0, JDK 21.
- 2026-12-20 — Satoshi is downloaded at build time (`fetchFonts`), never committed (its license forbids publishing the files in a public repo).
- 2026-12-20 — UI tests and screenshots run at Pixel 8 size (412×915 dp); CI emulator uses the `pixel_8` profile.
- 2026-12-20 — Design: Tactical Ops is the flagship world; Inter for all reading text, a display font per world; no decorative pills or chips.
- 2026-12-20 — Theme fonts ship inside the app and theme packs; nothing loads fonts from the network at runtime.
- 2026-12-20 — applicationId `io.github.jeelnadaa.waypoint` (permanent). Repo stays public so auto-update needs no token.
- 2026-12-20 — App name: **Waypoint**, repo `jeelnadaa/waypoint`.
- 2026-12-20 — Themes rename UI words through a `lexicon` (e.g. Saved places → Waypoints / Hideouts); voices speak their home theme's words (SPEC.md §5.1, §6.6).
- 2026-12-20 — Android first; iOS/CarPlay later.
- 2026-12-20 — Native Kotlin + Compose (not Flutter): Android Auto needs native code and phone + car can share one core.
- 2026-12-20 — Map stack: MapLibre + OpenFreeMap tiles, Photon search, Valhalla routing (all free, swappable).
- 2026-12-20 — Voices: open-source TTS, pre-rendered offline on the owner's PC; model chosen by blind bake-off (SPEC.md §6.4).
- 2026-12-20 — Original themes and voices only; no cloned real voices or existing character voice models.
- 2026-12-20 — Versions come from the CI run number; releases on every push to `main`; app self-updates from GitHub Releases.

## Open decisions
- Optional online Valhalla on the owner's Oracle instance (same India tiles): waits for SSH access to be restored.

## Manual test checklist (fill per release that changes nav, voices or themes)
- [ ] Real drive: guidance timing, reroute, arrival
- [ ] Each changed voice pack heard in the car
- [ ] Each changed theme checked day and night
- [ ] Android Auto on the Desktop Head Unit or a real car: app shows in the launcher, map draws in the world's style, pan/zoom, search → route → start, turn card updates, voice through car speakers, End, trip started in car shows on phone
- [ ] Update from the previous release installs cleanly
