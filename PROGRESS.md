# Progress

Keep this file current at the end of every task (see AGENTS.md §2).

**Current phase:** 0 — Project setup
**Latest release:** none yet

## In progress
- Nothing. Setup and design v1 are done; next is the Android scaffold.

## Next
1. Scaffold the Android project (modules from SPEC.md §3, version catalog, `gradle.properties` with build + configuration cache, signing config from env vars, version from `-PversionCode`/`-PversionName`).
2. First green CI run on `main` and first release `v0.1.x`.
3. Phase 1 features (SPEC.md §4).

## Done
- 2026-12-20 — Wrote SPEC.md, AGENTS.md, CLAUDE.md, README.md, PROGRESS.md.
- 2026-12-20 — Named the app Waypoint; specified themed wording for UI and voices.
- 2026-12-20 — Pushed to `jeelnadaa/waypoint` (repo uses SHA-256 object format). First CI run green (build steps skipped, no app yet).
- 2026-12-20 — applicationId set to `io.github.jeelnadaa.waypoint`.
- 2026-12-20 — Design v1 on the design canvas (see DESIGN.md): cover, design system, seven worlds, 14 phone screens, all-worlds showcase, 2 Android Auto screens. Theme fonts are embedded in the canvas because the canvas cannot load Google Fonts.
- 2026-12-20 — Release keystore created (alias `waypoint-release`), two offline copies kept by the owner on separate drives, four signing secrets added to GitHub.
- 2026-12-20 — Added CI workflow `.github/workflows/android.yml` (build on every push, auto version, Gradle cache, emulator tests and release on `main`). It skips the build steps until the Android project exists. Not run yet: no remote connected.

## Decisions log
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
- None right now.

## Manual test checklist (fill per release that changes nav, voices or themes)
- [ ] Real drive: guidance timing, reroute, arrival
- [ ] Each changed voice pack heard in the car
- [ ] Each changed theme checked day and night
- [ ] Android Auto on the Desktop Head Unit or a real car
- [ ] Update from the previous release installs cleanly
