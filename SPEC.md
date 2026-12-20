# Waypoint — Product & Technical Spec

> App name: **Waypoint**. Repo: `jeelnadaa/waypoint` (public). applicationId: `io.github.jeelnadaa.waypoint` (permanent).
> Status: pre-development. This spec is the source of truth. Change it on purpose, in its own commit.

## 1. What it is

A personal Android navigation app that shows the real world as if it were an open-world video game map.
It works like a normal GPS app (map, search, routes, turn-by-turn) but every part of it can be themed:
the map style, the player arrow, the route line, the HUD, the sounds and the voice that guides you.

Feature parity target: **Game Maps IRL** (Retry Apps), plus character voices, game mechanics and Android Auto.

### Goals
- Full working navigation on Android phones and in **Android Auto**.
- **Themes and voices are packs, not code.** A new theme or voice is added by dropping in a folder, without touching app logic.
- Voice guidance that sounds like a **performed character**, not a robot.
- Every push builds the app in CI. Every push to `main` publishes a release that installed phones pick up automatically.

### Non-goals (for now)
- iOS and CarPlay (planned later; keep core logic free of Android-only assumptions where cheap).
- Play Store distribution. The app is sideloaded for personal use.
- Accounts, cloud sync, social features.

### Content rules (hard rules)
- **Themes are original.** They may evoke a genre ("90s west-coast sandbox", "cyberpunk") but must not copy a specific game's map art, logos, fonts, character names or UI.
- **Voices are original.** No clones of real people (voice actors included) without their documented consent. No downloaded "character voice models" (RVC etc.) of existing characters. Allowed voice sources: a model's built-in voices, voices designed from a text description, and recordings of the owner or people who gave consent.

## 2. Platform and stack

| Area | Choice | Why |
|---|---|---|
| Language / UI | Kotlin, Jetpack Compose | Native Android; Android Auto needs native code anyway |
| applicationId | `io.github.jeelnadaa.waypoint` | Fixed forever; changing it breaks auto-update |
| Min / target SDK | minSdk 26 (Android 8), target latest stable | Matches Game Maps IRL's minimum |
| Map rendering | MapLibre Native Android | Open source, vector tiles, runtime styling, renders on Android Auto surfaces |
| Map tiles | OpenFreeMap (OpenMapTiles schema), no API key | Free; all theme styles target the OpenMapTiles schema |
| Search / geocoding | Photon (komoot), Nominatim as fallback | Free, autocomplete-friendly |
| Routing | Valhalla (public FOSSGIS server first, self-host option) | Turn-by-turn maneuvers, lanes, multiple modes |
| Location | Fused Location Provider | Battery and accuracy |
| Storage | DataStore (settings; saved places and recents as one JSON file); explored cells in a compact binary file; totals and achievements as JSON | No database or annotation processing needed: fast builds, fast start |
| DI | Manual constructor injection (`AppGraph`) | No reflection or code generation: faster startup and faster builds |
| Networking | OkHttp + kotlinx.serialization (no Retrofit) | Smallest, fastest stack; no reflection |
| Reading font | **Satoshi** (Fontshare, ITF Free Font License) | Brand typeface for all reading text. The license allows embedding in the app but not publishing the font files, so they are never committed: the build downloads them from Fontshare (`./gradlew fetchFonts`, CI caches them) |
| Display fonts | One per theme, bundled inside the theme pack (SIL OFL) | Chakra Petch, Anton, Rye, Orbitron, Silkscreen, Press Start 2P, Cinzel |
| Offline maps | MapLibre offline regions + ambient cache | Built into the renderer; no extra tile format |
| Heading | Rotation-vector sensor + GPS course fusion | Arrow follows the phone's direction even when standing still (§4.1) |
| Background work | WorkManager | Update checks, downloads |
| Android Auto | androidx.car.app (Car App Library), NavigationTemplate | Required for navigation apps in the car |
| Build | Gradle Kotlin DSL, version catalog, build cache + configuration cache on | |
| CI/CD | GitHub Actions + GitHub Releases | |
| Voice generation | Python tool in `tools/voicegen`, runs on the owner's PC (NVIDIA GPU) | Voices are pre-generated, never generated while driving |

Free public servers have fair-use limits. All endpoints are configurable so a self-hosted Valhalla/Photon/tile server can be swapped in later.

## 3. Architecture

Gradle modules:

```
:app                 Phone UI (Compose), navigation graph, DI setup
:car                 Android Auto session, screens, map surface renderer
:core:model          Shared data types (Route, Maneuver, Place, GuidanceEvent...)
:core:designsystem   Compose theme from theme tokens, Satoshi + display fonts, components
:core:map            MapLibre wrapper, style loading, markers, route line, camera modes
:core:themes         Theme pack registry, loader, validator
:core:voice          Voice pack registry, loader, validator, phrase picker, audio player
:core:nav            Routing client, guidance engine, off-route detection, rerouting
:core:search         Search client, recent searches
:core:location       Location provider, compass/heading fusion, mock-location support for tests
:core:data           Room DB, DataStore, repositories
:core:update         GitHub release checker, downloader, installer
:feature:game        XP, levels, achievements, fog of war, heat meter, missions
tools/voicegen       Python voice pack pipeline (not part of the APK)
```

Rules:
- `:core:*` modules do not depend on `:app` or `:car`. Phone and car UIs share the same core.
- The guidance engine emits **GuidanceEvents** (`TURN_LEFT at 200 m`, `ARRIVED`, `REROUTING`...). It knows nothing about voices or themes. `:core:voice` turns events into audio; the UI turns them into banners.
- Theme and voice logic is data driven. Code must not contain `if (theme == "frontier")`.

## 4. Features

### Phase 1 — Core map (parity foundation)
- Map with pan, zoom, rotate, tilt. Follow mode and recenter button.
- Theme picker with live switching. Ships with 3 built-in themes: Tactical Ops (flagship), Street City, Frontier.
- Player marker per theme that points where the phone faces even when standing still, with a heading cone (§4.1).
- Search with autocomplete, recent searches, tap-on-map reverse geocode.
- Place sheet: name, address, category, coordinates, actions (route, save, share).
- Route A → B, driving / walking / cycling, route alternatives, route line styled by theme.
- **Stops along the way:** add up to 8 stops between start and destination, reorder them by dragging, remove them, or add a stop from search or by long-pressing the map. The route is recalculated in one request; each leg shows its own distance and time. A "stop" is a break point (you arrive there) by default; it can be switched to "pass through" (route goes via it without stopping).
- Saved places: Home, Work and custom places, with icons and owner-given names. Shown on the map, in search results and as quick destinations. What they are called on screen depends on the theme ("Waypoints", "Hideouts", "Save Points"...), see §5.1.
- Settings: units (metric / imperial), default theme, default voice, "voice follows theme" (on by default), map language.
- Offline maps: ambient cache, region download, offline saved places (§4.2).
- Auto-update (see §8).
- Meets the performance budget (§13).

### 4.1 Player marker and heading (Phase 1)
The player arrow always points where the phone is facing, also when standing still, like Google Maps.
- **Standing or slow (< 10 km/h):** heading comes from the compass: `TYPE_ROTATION_VECTOR` (fallback: accelerometer + magnetometer), remapped for the current display rotation, corrected from magnetic to true north with `GeomagneticField` declination.
- **Moving (≥ 10 km/h with a valid GPS bearing):** heading comes from the GPS course, which is steadier in a car. Hysteresis (switch back below 7 km/h) avoids flicker.
- **Smoothing:** circular low-pass filter on the angle (no jumps across 359°→0°), then the marker animates to the target heading on every display frame (`withFrameNanos`), shortest way round.
- **Heading cone:** a soft cone in the theme's player colour in front of the arrow. Its width shows compass accuracy (narrow when accurate, wide when unreliable). Low accuracy for more than a few seconds shows a one-line "wave your phone in a figure 8" hint.
- Sensors are registered only while the map is visible (lifecycle-aware) at `SENSOR_DELAY_UI`, so the compass costs no battery in the background.
- The arrow's position also animates between GPS fixes instead of jumping.

### 4.2 Offline maps (Phase 1)
- **Ambient cache:** every tile the map has shown stays cached (MapLibre ambient cache, 250 MB, least-recently-used eviction). Areas you have seen work offline.
- **Download a region:** pick an area on the map and download its tiles (zoom 0–14 by default; vector tiles overzoom beyond that), plus the style, glyphs and sprites of every installed theme. Shows size estimate, progress, pause/resume, delete. Uses MapLibre `OfflineManager` regions.
- **Offline search:** saved places and recent searches work without network. Online search falls back to these when offline.
- **Offline routing:** not in Phase 1 (needs on-device routing data, Phase 3). Without network, route requests fail with a clear message.
- The app is fully usable with the network off: map, player arrow, compass, saved places, theme switching.

### Phase 2 — Navigation and voices
- Turn-by-turn guidance with banner and next-maneuver preview ("Then ..."). Lane guidance is deferred: Valhalla route responses carry no lane data (it needs a separate trace-attributes request per route); revisit with the self-hosted server.
- Live ETA, remaining distance, arrival time; per-stop arrival ("Checkpoint reached") on multi-stop routes.
- Off-route detection and automatic rerouting from the current position and heading (§7.1).
- Voice guidance from voice packs (§6). Voice follows the theme or is chosen in the voice picker.
- **Fallback voice:** when a pack is missing a line (or no pack is installed yet), the phone's own text-to-speech reads the same themed sentence, so guidance always works. It is replaced by recorded packs as they are generated.
- Voice subtitles on screen (the line the character just said), as in the design.
- Driving HUD mode: big next turn, the map seen through a circular window around the player, speed, arrival time, distance left. (The heat meter joins it in Phase 2b.)
- Speed limits: shown only when the route data carries them; not requested in Phase 2 (deferred, needs Valhalla trace attributes).
- Audio focus: ducks music, routes to car speakers (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`).
- Foreground service (type `location`) while navigating: guidance continues with the screen off; the notification shows the next turn. Screen stays on while the trip screen is visible.

**Phase 2 delivery order** (each step lands with its tests):
1. Guidance engine in `:core:nav` (pure Kotlin, simulated drives in tests).
2. `:core:voice`: voice pack format, loader/validator, variant picker, audio player with ducking, TTS fallback.
3. Trip screen upgrade: guidance banner, subtitles, reroute state, stop arrivals, HUD mode.
4. Foreground navigation service.
5. `tools/voicegen` pipeline (scripts, model adapters, auto-QA, packager) and the first character packs for the Phase 1 worlds (Sergeant, Hustler, Outlaw).

### Phase 2b — Game layer (all optional, toggles in settings)
- **Objective Complete** screen on arrival: themed title ("Objective complete", "Bounty claimed"), XP earned, distance, time, new ground explored, any achievement unlocked.
- **Fog of war (explored ground):** every place you travel is recorded as ~20 m grid cells (stored on the phone only, compact binary file, no database needed). The World map screen dims everything with a fog layer and your explored ground glows on top in the world's colour; the main map shows the fog only when "Fog of war on the map" is switched on (off by default, so everyday navigation stays bright). "Explored" = distinct cells, also shown as km of new ground.
- **XP and levels:** 10 XP per km of new ground, 2 XP per km of known ground, 50 XP per arrival, 25 XP per stop. Level n needs 500·n·(n+1)/2 XP in total. Level titles come from the lexicon key `xp` plus a rank list in the theme (default ranks if none).
- **Achievements** (stored locally): First objective, 10 objectives, 100 objectives, 100 km, 1,000 km, 50 km of new ground, Night shift (10 arrivals between 20:00 and 05:00), Explorer (1,000 distinct cells), Multi-stop (a trip with 3+ stops).
- **Missions:** a multi-stop trip shows its stops as a checklist in the trip screen; each stop ticks off when reached.
- **Pause-menu map ("World map"):** full-screen map styled as a game menu with legend, fog of war, rank (level, XP to next level), totals and achievements. Reached from the home screen's third tab (named by the world's `xp` word, e.g. "Rank").
- **Deferred to when speed limits exist (Phase 3, self-hosted Valhalla trace attributes):** the heat meter, speed-camera warnings and the "Clean record" achievement.
- **Deferred:** day/night style variants (needs a second generated style per theme) and character chatter on long straights (needs `chatter` lines in every voice pack); both follow in Phase 3.

**Phase 2b delivery order:** progress store (cells, totals, achievements) → XP/level rules → arrival screen → fog overlay → mission checklist → world map screen → settings toggles. Every step lands with tests.

### Phase 3 — Car and offline
- Android Auto: map surface with the active theme, NavigationTemplate, search, saved places, voice guidance through the car.
  - Built (2026-12-21): `:car` module, Car App Library 1.8, `minCarApiLevel` 7 (Android Auto 11+). Screens: home/navigation (NavigationTemplate: Search + saved places while browsing; next turn, distance, ETA, mute and End while navigating; themed "rerouting" and "arrived" messages), search (SearchTemplate), saved places and route preview (MapWithContentTemplate + list; tapping a route starts it). The map is the phone's own MapLibre composable drawn on the car surface through a private VirtualDisplay + Presentation, so every world looks the same in the car; pan (Action.PAN, touchpad), pinch and zoom buttons. The car reaches the app only through a `CarHost` interface (phone and car share one navigation session, mute and world); trips started in the car show on the phone and the other way round. NavigationManager gets `navigationStarted/updateTrip/navigationEnded` (instrument cluster, stops other nav apps). Release builds accept only Google's Android Auto hosts; debug builds accept any host (Desktop Head Unit).
  - Sideloaded apps appear in Android Auto only after the owner enables **Unknown sources** in Android Auto's developer settings.
  - Deferred: "navigate to" intents from the Assistant/other apps (`CarContext.ACTION_NAVIGATE`), lane guidance, multi-stop planning in the car (stops are planned on the phone).
- Downloadable extra theme and voice packs from GitHub Releases (built next, before offline routing).
- Offline routing (on-device routing data) and offline search beyond saved places.
  - Engine: Valhalla on the phone via `io.github.rallista:valhalla-mobile` (MIT), so offline routes use the same engine and JSON as online ones. Measured 2026-12-21 (v0.6.6): the arm64 native library is 133 MB raw / 33 MB compressed before stripping, which alone would break the APK budget (§13).
  - Built 2026-12-21 (§7.2): tiles are built in GitHub Actions and hosted on the repo's `routing` release (owner's choice: no server). Stripped with the NDK the engine is 7.6 MB, so the APK stays in budget. The owner's Oracle instance may later serve the same tiles online (optional).

### Later
- iOS + CarPlay (needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement).
- Transit directions.

## 5. Theme system

A theme is a folder. Built-in themes live in `app/src/main/assets/themes/<id>/`. Downloaded themes go to app storage, same layout.

```
themes/<id>/
  theme.json        manifest (below)
  style.json        MapLibre style, OpenMapTiles schema, may use asset:// URLs
  sprites/          sprite sheet (png + json, @1x and @2x)
  glyphs/           optional custom fonts as PBF glyph ranges
  markers/          player.png (or .svg converted), waypoint.png, saved-place icons
  sounds/           ui_click.ogg, objective_complete.ogg, reroute.ogg ...
  preview.png       picker thumbnail
```

`theme.json`:

```json
{
  "schema": 1,
  "id": "neon-grid",
  "name": "Neon Grid",
  "version": "1.0.0",
  "description": "Glowing lines on a black city.",
  "style": "style.json",
  "variants": { "day": "style.json", "night": "style-night.json" },
  "player": { "icon": "markers/player.png", "size_dp": 36, "rotates": true },
  "route": { "color": "#00E5FF", "casing": "#003844", "width_dp": 7, "dash": null, "glow": true },
  "hud": { "font": "glyphs/Orbitron", "primary": "#00E5FF", "accent": "#FF2BD6", "background": "#CC05060A" },
  "sounds": { "objective_complete": "sounds/objective_complete.ogg" },
  "defaultVoice": "netrunner",
  "lexicon": {
    "saved_places": { "one": "Node", "other": "Nodes" },
    "home": "Home Node",
    "destination": "Target",
    "arrived": "Connection established"
  },
  "minAppVersion": 1
}
```

- The loader validates every manifest (required keys, files exist, colors parse) and skips broken packs with a log line instead of crashing.
- A unit test loads and validates every built-in theme.
- Built-in launch themes (original): **Street City** (90s west-coast sandbox), **Frontier** (parchment western), **Neon Grid** (cyberpunk), **Blockworld** (voxel sandbox), **Retro 8-bit** (pixel), **Tactical Ops** (military radar), **Fantasy Realm** (hand-drawn RPG). Phase 1 needs any 3.

### 5.1 Themed wording (lexicon)
Words on screen change with the theme, not just colors. Example: "Saved places" is called **Waypoints** in Tactical Ops and **Hideouts** in Frontier.

- All UI text lives in Android string resources (`strings.xml`), which hold the plain default wording.
- A theme's `lexicon` overrides any of those keys. Lookup order: active theme's lexicon → default string. A theme only lists the words it changes.
- Plurals (`{"one": "Hideout", "other": "Hideouts"}`) and placeholders (`"Arrived at %s"`) are supported.
- Switching theme updates the wording instantly.
- Names the owner gives ("Mom's house") are never renamed. Only generic terms are.
- Validation: every lexicon key must exist in the default strings. Unknown keys fail the pack tests, so typos are caught.
- Android Auto screens use the same lexicon.

Core keys with the launch themes' wording:

| Key | Default | Street City | Frontier | Neon Grid | Blockworld | Retro 8-bit | Tactical Ops | Fantasy Realm |
|---|---|---|---|---|---|---|---|---|
| `saved_places` | Saved places | Safehouses | Hideouts | Nodes | Spawn Points | Save Points | Waypoints | Waystones |
| `home` | Home | The Crib | Homestead | Home Node | Base | Start | HQ | Keep |
| `work` | Work | The Job | Ranch | Corp Node | Workshop | Stage 2 | Ops Center | Guild Hall |
| `destination` | Destination | The Drop | Bounty | Target | Goal | Goal | Objective | Quest |
| `start_navigation` | Start | Let's roll | Ride out | Jack in | Let's go | Press Start | Move out | Begin quest |
| `arrived` | You have arrived | Made it | Bounty claimed | Connection established | Goal reached | Stage clear | Objective complete | Quest complete |
| `search_hint` | Search places | Find a spot | Scout the land | Query the grid | Find a block | Search | Locate target | Seek a place |
| `rerouting` | Rerouting | Switchin' it up | Changin' trails | Recalculating path | New path | Continue? | Re-tasking | The path shifts |
| `xp` | XP | Rep | Notoriety | Data | XP | Points | Rank XP | Renown |

Any other string key can be overridden the same way; this table is the minimum each launch theme defines.

### 5.4 Downloadable packs (themes and voices)

Packs that are not built into the APK are downloaded from the repo's **`packs` release** (a pre-release, so it is never the "latest" release the update checker reads).

- **Sources:** `packs/themes/<id>/` and `packs/voices/<id>/` in the repo, same layout as built-in packs (§5, §6.2). `tools/packs/build_packs.py` zips each folder reproducibly (files at the zip root, sorted, fixed timestamps) and writes `packs.json`. CI publishes them on every push to `main` (job `packs`, before the app release, so a released app never expects a pack the catalog lacks). Zips are uploaded before the catalog.
- **Catalog** (`packs.json`, schema 1): `{schema, packs: [{kind: theme|voice, id, name, description, theme?, version, minApp, size, sha256, file}]}`. `version` is the number of commits that touched the pack folder (grows with every change). `file` is relative to `packs.json`. The app reads it from `BuildConfig.PACKS_URL` and ignores entries with unsafe ids or file names.
- **Install** (`:core:packs`): download with size cap and SHA-256 check → unzip into `files/packs/<themes|voices>/.<id>.partial` (entries that leave the folder, too many files or too many bytes are refused) → the same validation as built-in packs (voice packs also need `SOURCE.md`) → swap into place; the old version is replaced only after the new one is complete. A built-in pack with the same id always wins.
- **In the app:** Voices screen ("More voices") and world picker ("More worlds") list packs not on the phone, with size, progress and errors; downloaded voices can be removed. Picking a world downloads its voice in the background when it is missing (the phone voice speaks until then). The list is fetched only when one of those screens opens.
- **What ships where:** the default world's voice (Sergeant) is built in so a first run works offline; other character voices (Outlaw, Hustler) are downloadable packs. Built-in themes stay in the APK.

## 6. Voice system

### 6.1 Principle: performed, pre-rendered audio
Robotic guidance comes from generating flat sentences live. This app never does that. Every line is generated ahead of time on a PC, checked, and shipped as audio files. While driving, the app only picks and plays clips.

### 6.2 Voice pack format

```
voices/<id>/
  voice.json
  clips/*.ogg       Opus, 48 kHz mono, ~32 kbps, loudness-normalized
  preview.ogg
  SOURCE.md         where the voice identity came from (built-in voice / designed / consenting person)
```

`voice.json` maps events to clip variants:

```json
{
  "schema": 1,
  "id": "outlaw",
  "name": "The Outlaw",
  "theme": "frontier",
  "units": ["metric", "imperial"],
  "lines": {
    "turn_left": {
      "200m": [ { "file": "clips/tl_200m_a.ogg", "text": "Two hundred. Bear left, partner." },
                { "file": "clips/tl_200m_b.ogg", "text": "Left in two hundred." } ],
      "now":  [ { "file": "clips/tl_now_a.ogg", "text": "Left here!" } ]
    },
    "arrive": { "now": [ { "file": "clips/arrive_a.ogg", "text": "Bounty claimed." } ] },
    "reroute": { "now": [ { "file": "clips/reroute_a.ogg", "text": "Lost the trail. Changin' course." } ] }
  }
}
```
- Inner keys are distance bucket keys (`200m`, `1.5km`, `500ft`, `0.25mi`...) or `now`. Every clip carries its `text`, which is shown as the on-screen subtitle.
- Event keys: `depart`, `continue`, `turn_left`, `turn_right`, `slight_left`, `slight_right`, `sharp_left`, `sharp_right`, `uturn`, `keep_left`, `keep_right`, `ramp_left`, `ramp_right`, `exit_left`, `exit_right`, `merge`, `roundabout`, `ferry`, `arrive_soon`, `arrive`, `arrive_stop`, `reroute`, `back_on_route`. Valhalla maneuver types map onto these (`VoiceEvents`).
- Required in every pack: `depart`, `turn_left`, `turn_right`, `arrive_soon`, `arrive`, `arrive_stop`, `reroute`. Anything missing falls back to the phone's text-to-speech reading a themed sentence.

- **Events** (Phase 2 ships the set listed under the format below; speeding, speed cameras, traffic, chatter, saved-place and GPS events arrive with Phase 2b): depart, continue, turn left/right, slight left/right, sharp left/right, U-turn, keep left/right, merge, on-ramp, off-ramp, roundabout exit 1–6, ferry, arrive soon, arrive, arrive at a stop, arrive home, arrive at work, arrive at a saved place, depart home, reroute, missed turn, speeding, speed camera, traffic ahead, long straight (chatter), GPS lost, GPS back.
- **Distance buckets**: metric 50, 100, 200, 300, 500, 800 m, 1, 1.5, 2, 3, 5 km. Imperial 100, 300, 500, 1000 ft, ¼, ½, ¾, 1, 2, 3, 5 mi. The guidance engine snaps to the nearest bucket.
- **Whole sentences, no stitching**: every (maneuver × distance) combination is rendered as one complete sentence, so intonation is natural. Stitching (`distance clip + maneuver clip`) is only a fallback for missing combinations.
- **Variants**: 2–5 per line. The picker never plays the same variant twice in a row.
- **Street names** are not spoken by character voices (it sounds more natural). Optional setting: a quiet neutral system TTS reads them.
- A unit test validates every built-in voice pack: every required event has at least one clip, and every referenced file exists.

### 6.3 Generation pipeline (`tools/voicegen`, Python)
1. **Character bible** (`characters/<id>/character.yaml`): personality, speech style, slang, pace, energy, voice description.
2. **Script** (`characters/<id>/script.yaml`): every event × distance written in character, several variants each, with emotion/style hints. Lines are short (under ~3 s).
3. **Voice identity**: from a model's built-in speaker, a voice designed from a text description, or a consenting person's recording. Documented in `SOURCE.md`.
4. **Generate** 4–8 takes per line through a model adapter (one adapter per TTS model, same interface).
5. **Auto-QA** for each take:
   - Whisper transcription must match the script text (word error rate 0 after normalization).
   - Speaker similarity to the reference voice above a threshold (ECAPA embeddings).
   - Naturalness score (UTMOS or similar), duration limits, no clipping, no long silences.
   - Best take wins.
6. **Human review**: a small CLI plays the winners; approve, or regenerate with different settings.
7. **Post-processing**: trim, de-click, add a short breath where natural, loudness-normalize to −16 LUFS, theme FX chain (radio band-pass for Tactical Ops, light bit-crush for Retro, subtle room tone for others), encode Opus.
8. **Package** to the voice pack format; built-in packs are copied into app assets, extra packs are zipped for Releases.

### 6.4 Model choice
Open TTS rankings change month to month, so the pipeline is model-agnostic and the choice is made by a **blind listening bake-off** on the same 20 lines per character, re-run when a new model appears.

Shortlist (Dec 2026), checked for local use on an NVIDIA GPU:
- **Higgs Audio V3**: top of the open-weight blind-test rankings. Non-commercial license: fine for personal use only.
- **IndexTTS2**: explicit emotion control and duration control (good for fitting lines to timing).
- **Fish Audio S2 Pro**, **Step Audio EditX** (can edit emotion/style of an existing clip), **Breeze TTS 2**: newer high-ranking candidates to include in the bake-off.
- **Chatterbox**: MIT license, emotion-exaggeration control; marked retired research since Aug 2026 but still usable.
- **Kokoro**: fast, small, less expressive. Used for the neutral fallback voice.

If the app is ever distributed beyond personal use, every model license must be re-checked.

### 6.5 Launch characters (original)
| Voice id | Character | Default theme |
|---|---|---|
| hustler | Laid-back, cocky street hustler | Street City |
| outlaw | Gravelly old outlaw | Frontier |
| netrunner | Calm, slightly glitchy AI | Neon Grid |
| builder | Cheerful, goofy builder | Blockworld |
| arcade | Hyped 8-bit announcer | Retro 8-bit |
| sergeant | Strict radio drill sergeant | Tactical Ops |
| sage | Dramatic wizard narrator | Fantasy Realm |
| neutral | Plain clear guide | any |

### 6.6 Themed words in voice lines
- Each character speaks the vocabulary of its **home theme** (`theme` in `voice.json`). The Outlaw says "Back at the homestead"; the Sergeant says "Waypoint reached".
- Scripts write themed terms as placeholders, e.g. `Welcome back to the {lex:home}`. `voicegen` fills them from the home theme's lexicon before generating, so if a theme's wording changes, the affected lines are regenerated.
- The script check fails if a line uses a default term ("saved place", "destination") where the home theme defines its own word.
- Saved-place events (`arrive_home`, `arrive_work`, `arrive_saved`, `depart_home`) use the themed generic term, never the owner's custom name.
- **Voice follows theme** (setting, on by default) keeps screen words and spoken words matched. If the owner picks a voice from another theme, the screen follows the theme and the voice keeps its own character's words.

## 7. Navigation engine (`:core:nav`)

**Who computes what.** Route geometry, distances, travel times and turn instructions come from **Valhalla**, an open-source routing engine (public FOSSGIS server now, self-hostable later). Place search comes from **Photon**. Our own code does everything on the phone: decoding the route line (polyline6), tracking progress along it (distance left, ETA, off-route detection), heading fusion, and deciding when to announce what.

**Multi-stop routes.** One Valhalla request carries the ordered list of locations: start, stops, destination. Stops are `type: "break"` (arrive there, a leg ends) or `"through"` (pass via, no leg). The response has one leg per break; the app shows per-leg and total distance/time, and during navigation announces each stop as it is reached (`arrive_stop` voice event, themed: "Waypoint reached", "Checkpoint"...). Limit: 8 stops (keeps requests fast and within public-server fair use). Alternatives are only requested for routes without stops (Valhalla limitation).
- Requests routes from Valhalla with costing per mode, returns alternatives and maneuvers (lanes and speed limits need trace attributes: deferred).
- Map-matches the GPS position to the route (snap within tolerance).
- Announces each maneuver at bucketed distances scaled by speed (e.g. highway: 2 km, 500 m, now; city: 300 m, 100 m, now).
- Off-route when the position is more than ~40 m from the route for more than ~5 s (tunable); then plays `reroute` and requests a new route from the current position and heading.
- Recomputes ETA continuously.
- Fully testable with recorded GPS traces (GPX) and recorded Valhalla responses; no network needed in tests.

### 7.1 Guidance engine (Phase 2)
`GuidanceEngine` is pure Kotlin. Input: the active route, each GPS fix (position, speed, accuracy) and a clock. Output: `GuidanceState` (next maneuver, distance to it, the one after, remaining distance/time, off-route flag) and a stream of `GuidanceEvent`s for the voice and UI.
- **Announcement points** per maneuver, chosen by current speed so the driver hears it ~the same time ahead:
  - fast (>= 80 km/h): 2 km, 500 m, now
  - normal (>= 30 km/h): 500 m, 200 m, now
  - slow / walking / cycling: 200 m, 50 m, now
  - "now" fires when the maneuver is within max(30 m, 4 s of travel).
  Each point fires at most once per maneuver; the spoken distance is snapped to the nearest bucket of §6.2.
- **Depart** on start; **arrive soon** at 300 m before the destination; **arrived** within 25 m (or passing the end); **arrive at a stop** for every intermediate break location, then guidance continues with the next leg.
- **Off route:** distance to the route > max(40 m, 1.5 x GPS accuracy) for more than 5 s → `REROUTING` event and a new route request from the current position (heading passed to Valhalla as `heading` so it does not route backwards). At most one reroute every 10 s. Back within 25 m cancels the off-route state.
- Clock and fixes are injected, so tests replay whole drives in milliseconds.

### 7.2 Offline routing (Phase 3)

Valhalla runs on the phone (`io.github.rallista:valhalla-mobile`, MIT, embeds Valhalla 3.9.2) over a region's tile extract. No server is needed: tiles are built and hosted on GitHub.

- **Regions:** `tools/routing/regions.json` (id, name, Geofabrik extract URL, bbox, two test points). Launch regions: India, plus Monaco as a tiny test region for the pipeline.
- **Build:** `.github/workflows/routing-tiles.yml` (manual per region, and monthly for fresh OpenStreetMap data) runs `tools/routing/build_region.py`: download the extract → build admins, timezones and tiles with the official `ghcr.io/valhalla/valhalla:3.9.2` image (same version as the engine in the app; a test asserts they match) → `valhalla_build_extract` → a test route must succeed → gzip and split into parts under GitHub's 2 GB file limit.
- **Hosting:** the `routing` pre-release (never "latest"). `routing.json` (schema 1): `{schema, areas: [{id, name, bbox, version (yyyymmdd), valhalla, tarSize, tarSha256, parts: [{file, size, sha256}]}]}`. Parts are uploaded before the catalog; a region's older parts are deleted after. Regions are built one at a time so catalog updates never race.
- **Install** (`:core:routing`): Settings → Offline maps → Offline routing lists regions with size and state. The phone streams the parts one after another, checks each part's size and SHA-256 while downloading, unpacks the gzip on the fly (no second copy on disk), checks the unpacked `tiles.tar` size and SHA-256, then swaps it in (`files/routing/<id>/tiles.tar` + `area.json`). Free space for the unpacked tiles plus 200 MB is required first. Areas built for another Valhalla version are ignored.
- **Routing:** `HybridRouter` routes on the phone when a downloaded region's bbox contains every stop, else with the online server; if the phone's engine fails it falls back online. The engine stays open between routes and reopens when regions change. Same request and response JSON as the server, so `ValhallaClient.parse` and the guidance engine are unchanged.
- **Size:** the stripped arm64 engine is 7.6 MB (release APK about 26 MB); stripping needs the NDK (`ndkVersion` pinned, installed in CI).
- **Not offline yet:** search beyond saved places and recents (needs a geocoding index per region, later).

## 8. Auto-update
- Each push to `main` publishes a GitHub Release `vX.Y.Z` with `app-release.apk` and `update.json`:
  `{ "versionCode": 42, "versionName": "0.1.42", "sha256": "...", "notes": "...", "minSupportedVersionCode": 1 }`
- The app checks the latest release on launch and every 6 hours (WorkManager, network required).
- If `versionCode` is newer: show an in-app banner and a notification. Optional setting: auto-download on Wi-Fi.
- Download to app cache, verify SHA-256, install with `PackageInstaller`. Android shows its own confirm dialog; silent installs are not possible for sideloaded apps.
- Needs `REQUEST_INSTALL_PACKAGES` and a one-time "Install unknown apps" permission for this app.
- Never interrupts active navigation; it waits until the trip ends.
- Release APKs are always signed with the **same keystore** (stored in GitHub Secrets). A different key means Android refuses the update. The keystore must be backed up outside GitHub.
- The update source (`owner/repo`, currently `jeelnadaa/waypoint`) is a build config value. The repo is public, so the app reads releases without a token.

## 9. Versioning and CI/CD
- `version.properties` holds `VERSION_MAJOR` and `VERSION_MINOR`, changed by hand for big milestones.
- CI sets the patch number and `versionCode` automatically from the workflow run number:
  `versionName = MAJOR.MINOR.<run>`, `versionCode = <run>`. Nobody edits versionCode by hand.
  The workflow file must not be renamed (that resets the run counter).
- Local builds get `versionCode 1` and `versionName MAJOR.MINOR.0-local`.
- **Every push, any branch**: lint, unit tests, assemble debug + release APK, upload as workflow artifact.
- **Push to `main`**: also emulator instrumented tests, then publish the GitHub Release that phones auto-update to.
- **Caching**: `gradle/actions/setup-gradle` (dependency + build cache), Gradle build cache and configuration cache enabled in `gradle.properties`, AVD snapshot cache for the emulator job.
- Signing secrets (set in the repo): `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
- The Gradle signing config reads `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` from the environment. If they are missing (local builds), the release build is left unsigned instead of failing.
- Release key: alias `waypoint-release`, PKCS12, RSA 4096. Cert SHA-256 `D2:BB:3B:7E:7A:76:6A:3D:88:3A:AF:36:69:BF:DA:27:8A:B3:74:68:DF:F1:10:14:8F:19:96:0C:6F:93:3A:BB`. Offline copies are kept by the owner outside the repo; never commit or regenerate it.

## 10. Testing strategy
"Done" means tested. CI must be green before anything reaches `main`.

| Layer | Tools | What |
|---|---|---|
| Unit (JVM) | JUnit5, Turbine, MockK | Guidance engine against GPX traces, off-route/reroute, distance bucketing, route parsing from fixtures, ETA |
| Packs | JUnit | Every built-in theme and voice pack loads and validates |
| Network clients | MockWebServer | Search, routing, update checker (newer / same / older / corrupt download / bad hash) |
| Data | Room in-memory | Saved places, fog of war, XP |
| UI | Compose UI tests + Robolectric | Search flow, theme picker, place sheet, nav banner |
| Screenshots | Roborazzi | Each theme's HUD and key screens; diffs reviewed on change |
| Heading | JUnit + fake sensor/GPS streams | Compass heading while stationary, switch to GPS course above 10 km/h and back below 7, smoothing across 359°→0°, accuracy → cone width |
| Offline | Instrumented | Region download state machine, app works with network off (map, saved places, theme switch) |
| Instrumented | Emulator in CI | App launch smoke, map renders per theme, simulated drive with mock locations end to end |
| Performance | Macrobenchmark (Phase 1.5) | Cold start, frame timing while panning; budgets in §13 |
| Android Auto | `androidx.car.app:app-testing` | Screens/templates unit tests; manual check on the Desktop Head Unit (DHU) before Phase 3 sign-off |
| Voicegen | pytest | Script covers all events × buckets, packager output matches schema |
| Manual | Checklist in PROGRESS.md | Real drive with each new voice/theme before marking a phase done |

## 11. Permissions and privacy
- Location (fine, background only while navigating via foreground service), notifications, `REQUEST_INSTALL_PACKAGES`, internet, foreground service.
- All personal data (saved places, history, fog of war, stats) stays on the device. No analytics.
- Search and routing requests go to the configured servers; nothing else leaves the phone.

## 12. Open decisions
- Self-host Valhalla on the owner's Oracle instance (Ampere A1 free tier is enough for one country's routing data; the planet is not). Needs: which region, instance shape/disk, HTTPS endpoint. The app only needs `VALHALLA_URL` changed.

## 13. Performance budget ("insanely fast")
Measured on a mid-range phone (Pixel 6a class) with a release build.

| Metric | Budget |
|---|---|
| Cold start to first map frame | < 700 ms |
| Warm start | < 250 ms |
| Map pan/zoom | 60 fps (120 on 120 Hz screens), < 1% janky frames |
| Theme switch | < 150 ms, no map reload flash |
| Search results after typing stops | < 300 ms online (150 ms debounce, previous request cancelled), instant offline |
| Route request to line on map | < 1 s on a normal connection |
| APK size (arm64, incl. built-in voice packs) | < 30 MB |

How:
- No reflection anywhere on the hot path: manual dependency injection (`AppGraph`), kotlinx.serialization, no Retrofit.
- MapLibre is initialised once at process start; theme styles are read from assets (never the network) and parsed off the main thread.
- R8 full mode, resource shrinking; release builds are arm64-v8a only (debug builds add x86_64 for the emulator).
- Baseline profile and startup profile (generated by a `:baselineprofile` module on the CI emulator once it exists; Phase 1.5).
- OkHttp with a 50 MB disk cache and HTTP/2; requests cancelled when the screen that asked for them goes away.
- Compose: stable/immutable UI models, `derivedStateOf` for scroll-driven state, no work in composition, lazy lists with keys.
- StrictMode in debug builds; any disk or network on the main thread fails the debug build's tests.
- Macrobenchmark startup and frame-timing tests run in CI on the emulator when Phase 1.5 adds them; regressions over 10% fail the build.
