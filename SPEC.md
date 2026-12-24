# Waypoint — Product & Technical Spec

> App name: **Waypoint**. Repo: `jeelnadaa/waypoint` (public). applicationId: `io.github.jeelnadaa.waypoint` (permanent).
> Status: in daily development; releases ship from `main`. This spec is the source of truth. Change it on purpose, in its own commit.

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
| Search / geocoding | Downloaded places database (Overture Maps + OpenStreetMap, SQLite FTS5) first, Photon online on top; Nominatim for opening hours | Every shop, instantly and offline (§7.3) |
| Live traffic, incidents, satellite | TomTom, with the owner's own free key | The only good free tier; everything works without it (§7.4) |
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
- Route A → B by car, motorbike ("Bike"), bicycle ("Cycle") or on foot, each with its own times (§7.5), route alternatives, route line styled by theme.
- **Stops along the way:** add up to 8 stops between start and destination, reorder them by dragging, remove them, or add a stop from search or by long-pressing the map. The route is recalculated in one request; each leg shows its own distance and time. A "stop" is a break point (you arrive there) by default; it can be switched to "pass through" (route goes via it without stopping).
- Saved places: Home, Work and custom places, with icons and owner-given names. Shown on the map, in search results and as quick destinations. What they are called on screen depends on the theme ("Waypoints", "Hideouts", "Save Points"...), see §5.1.
- Settings: units (metric / imperial), default theme, default voice, "voice follows theme" (on by default), map language.
- Offline maps: ambient cache, region download, offline saved places (§4.2).
- Auto-update (see §8).
- Meets the performance budget (§13).

### 4.1 Player marker and heading (Phase 1)
On foot the arrow points where the phone is facing, also when standing still. In a vehicle it points the way the vehicle drives, however the phone lies (agreed 2026-12-24).
- **On foot or standing:** heading comes from the compass: `TYPE_ROTATION_VECTOR` (fallback: accelerometer + magnetometer), remapped for the current display rotation, corrected from magnetic to true north with `GeomagneticField` declination.
- **In a vehicle (agreed 2026-12-24, replaces the switch at 10 and 7 km/h):** the direction is locked to the way driven, from the GPS course, and to the road once that is known. It stays locked at lights and in queues. "In a vehicle" means a trip by car, motorbike or bicycle, the map shown on a car's screen, or 10 km/h reached. Without a trip or a car screen the compass comes back when the phone is turned by more than 35° while standing (to see which road lies left), after 25 s at walking pace, or after a minute without GPS. Reversing for a moment does not turn the arrow.
- **Calm compass (agreed 2026-12-24):** changes under 8° are not shown while the phone is held still. Fixed steps (4 or 8 directions) were considered and not used: the arrow would jump.
- **On foot (agreed 2026-12-22):** the compass leads, so the arrow turns with the phone. When four fixes in a row agree on a direction (0.7 m/s or more) and the compass is unsure or off by more than 50°, the direction walked is used until they agree again (25°) or walking stops. If the GPS is silent for 5 s, the compass takes over.
- **Smoothing:** circular low-pass filter on the angle (no jumps across 359°→0°), then the marker animates to the target heading on every display frame (`withFrameNanos`), shortest way round.
- **Heading cone:** a soft cone in the theme's player colour in front of the arrow. Its width shows compass accuracy (narrow when accurate, wide when unreliable). Low accuracy for more than a few seconds shows a one-line "wave your phone in a figure 8" hint.
- Sensors are registered only while the map is visible (lifecycle-aware) at `SENSOR_DELAY_UI`, so the compass costs no battery in the background.
- **Gliding (`PlayerGlide`):** a fix comes once a second; the arrow is drawn on every frame. Between fixes it carries on at the speed driven. During a trip it moves along the route's own line, round every bend, so sideways GPS error disappears; what a new fix corrects is blended in over about a second. The arrow does not roll back for a small error, but it goes back with the owner: after two fixes that say it moves against the road, or three that lie behind it. It then points the way it moves. Without new positions it carries on for up to 10 s. How old a position already is when it arrives (up to 1.5 s) is made up for: the arrow is where the vehicle is now. It leaves the line as soon as two fixes in a row point down another road. Arrow, camera and the first stretch of the route line are drawn in the same frame.
- **Recalibrating (agreed 2026-12-22):** by itself, the GPS is asked anew when it has said nothing for 12 s (then 25 s, then every 60 s). By hand, "Recalibrate position" (World button, Settings, and the compass hint) forgets all earlier fixes and compass readings, takes no remembered position, and matches the trip to the road again; more than 40 m off the route, a new way is found at once. A sheet shows how accurate GPS and compass are.
- **Which road (`RoadKeeper`, agreed 2026-12-24):** GPS is some metres off, about as much as the two sides of a divided road, or a road and its service lane, are apart. In a vehicle the last eight positions together are laid onto the downloaded roads (Valhalla map matching on the phone). The slow drift of the GPS across the road is learned and taken out (`GpsDrift`, a Kalman filter). Another road is believed only when it fits at least 4 m better at least twice in a row and 24 m in total. Phone, car and guidance share the result. Without a trip the arrow also stays on the road this way; more than 15 m from any road (a car park, a yard) it is left where the GPS says. Without downloaded roads the rules of §7.1 apply alone.
  - Replayed with the app's own code on real roads of Delhi with simulated GPS errors of about 5 m: other side of the road noticed in 57 of 60 cases, half of them within 5 s, nine in ten within 8 s; one false alarm in 16 hours on the route; without a trip the arrow was off the road 0.7 to 1.8% of the time instead of 8 to 27%.
- **Without GPS (`BlindDrive`, agreed 2026-12-24):** during a trip by vehicle the way goes on along the route at the speed last driven, and with it distances and voice. In a tunnel (known from the downloaded roads or the online server) up to its end and for at most two minutes; elsewhere for 15 s. Never closer than 80 m to a stop, so a car park without GPS is no arrival. Positions vaguer than 50 m do not count meanwhile.
- **Why a position is off (`LocationQuality`, agreed 2026-12-24):** the map says when the phone's location is switched off, when the app may only know the approximate position, and when the help of Wi-Fi and mobile networks is off, each with a button that solves it. The last one can be declined for good.
- **Impossible fixes (`FixFilter`):** a jump the phone cannot have made at its speed, and vague fixes while good ones arrive, are ignored (at most five in a row). While standing, the position is held. A position more than 65 m from the road (150 m with a vague GPS) never counts as arriving or as reaching a stop.

### 4.2 Offline maps (Phase 1)
- **Ambient cache:** every tile the map has shown stays cached (MapLibre ambient cache, 250 MB, least-recently-used eviction). Areas you have seen work offline.
- **Download a region:** pick an area on the map and download its tiles (zoom 0–14 by default; vector tiles overzoom beyond that), plus terrain and every font. The downloader only reads styles over HTTPS, so it is given a small shared recipe, `tools/themegen/offline-style.json` (raw GitHub URL in build config); the worlds' own styles and pictures are already on the phone. Tiles use one fixed address (`/planet/latest/`): the versioned address of the TileJSON changes weekly and would orphan downloaded areas. Cached tiles are revalidated once a month. Shows size estimate, progress, pause/resume, delete. Uses MapLibre `OfflineManager` regions.
- **A whole country in one download** (agreed 2026-12-22): Settings → Offline maps → "All of India" fetches the base map (every zoom to 14), the extra buildings (§5.3), roads (§7.2) and places (§7.3), with one button and one progress bar. An interrupted download carries on; each file is checked by size and SHA-256.
  - *Build:* `.github/workflows/basemap.yml` cuts the country out of the planet with Planetiler and puts it on the `basemap` pre-release in parts, with `basemap.json` (schema 1).
  - *Drawing:* `TileServer` sits inside the app between the map engine and the internet, so one style works everywhere. A tile comes from the downloaded country when it lies wholly inside it, else from the internet, and from the country's file again when there is no connection. Letters are kept once seen, and fetched with the country.
- **Updates of downloads** (agreed 2026-12-23): everything downloaded (map, buildings, roads, places, worlds, voices) has an "Update" button when a newer version is out, and Settings → Offline maps starts with one button for all of them, or "Check for updates". This is data, so it is the same in the Google Play edition (§8).
  - The lists are asked for when the app starts, when Settings opens (at most once an hour) and every time Offline maps opens. What is on the phone is never taken for the list.
  - The map and Settings show a banner with what is new and how large it is; "Later" hides it until something newer appears. On mobile data it leads to Offline maps instead of starting.
  - **By themselves** (owner, 2026-12-23; replaces "large downloads never start by themselves"): twice a day a background job looks for newer data and installs it, in both editions. Only for what is already on the phone, only on Wi-Fi while charging, never during a trip, and only when at least 1 GB stays free afterwards. A notification says what was updated. The switch "Update by itself on Wi-Fi" in Settings turns it off, together with the app's, worlds' and voices' own updates. The buttons stay for those who do not want to wait.
  - Android may stop background work after about ten minutes, so every download keeps what has arrived and carries on from there, also after a restart. When there is no room for that, places and roads are unpacked straight from the internet and start over.
  - **Fresh data on GitHub** (`.github/workflows/data-refresh.yml`, `tools/refresh`): a daily job looks at how old each published list is and starts the builds that are due: base map, roads and places after 14 days, buildings after 90. A build that failed is therefore tried again the next day; when something is twice as old as it should be, the job fails, which GitHub reports by e-mail. The same job switches the data workflows on again, because GitHub stops schedules in a repository without activity for 60 days. The four builds have no schedule of their own.
  - A build's version is the date, or one more than the published version when that is not older: a second build on one day must also be offered.
  - Of the buildings only the squares on the phone are updated. The old version works until the new one is complete.
  - A release keeps only its newest files. When a listed file is gone, the app asks for the list again and goes on with the file that replaced it.
  - Areas drawn by hand carry no version: they show their date and can be downloaded again. The map engine never asks again for tiles it has, so the old ones, and the tiles kept from looking around, go first.
- **Offline search:** the places database (§7.3), saved places and recent searches work without network.
- **Offline routing:** §7.2. Outside downloaded regions, route requests without network fail with a clear message.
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
  - Built (2026-12-21): `:car` module, Car App Library 1.8, `minCarApiLevel` 7 (Android Auto 11+). Screens: home/navigation (NavigationTemplate: Search + saved places while browsing; next turn, distance, ETA, mute and End while navigating; themed "rerouting" and "arrived" messages), search (SearchTemplate), saved places and route preview (MapWithContentTemplate + list; tapping a route shows it, its button starts it). The map is the phone's own MapLibre composable drawn on the car surface through a private VirtualDisplay + Presentation, so every world looks the same in the car; pan (Action.PAN, touchpad), pinch and zoom buttons. The car reaches the app only through a `CarHost` interface (phone and car share one navigation session, mute and world); trips started in the car show on the phone and the other way round. NavigationManager gets `navigationStarted/updateTrip/navigationEnded` (instrument cluster, stops other nav apps). Release builds accept only Google's Android Auto hosts; debug builds accept any host (Desktop Head Unit).
  - Google requires navigation apps to be installed by Google Play for real cars; the "Unknown sources" switch does not cover the Car App Library (corrected 2026-12-23, Google's documentation). The owner's aftermarket screen lists the sideloaded app all the same. The way that does not depend on that is the Google Play edition on a private test track (§8, `docs/ANDROID-AUTO.md`).
  - The trip notification is made for the car (`CarAppExtender`), so the next turn can also show beside other apps.
  - The car has what the phone has (agreed 2026-12-22). While navigating: add a stop, mute, menu, End (four buttons are the library's limit). The menu lists the stops ahead (go there next, leave out), the other ways with their time difference, world, voice, day/night and, with a TomTom key, traffic and satellite (added 2026-12-24); what is picked in the car changes the phone too. While browsing: Continue (a trip that was cut short), Search, saved places, menu. The turn card also shows the turn after the next, on the last stretch the stop itself, every lane with the right ones bright, and takes the world's colour when white text is readable on it (4.5:1).
  - The car map shows the same as the phone's: numbered stops, saved places, live traffic, accidents and road works (asked for once for both), satellite, speed and speed limit, and it zooms with the speed and the next turn. The zoom buttons override that until recenter; leaving a route preview goes back to following.
  - The map fits any landscape screen (`CarLayout`, agreed 2026-12-22): signs scale with the part of the screen the cards leave free (0.8 to 1.5), stand one above the other when it is narrow, and while driving the arrow sits low so more of the road ahead shows. Checked at 800x480 (most 7-inch screens), 1280x720 and 1920x720.
  - Buttons in the world's look (agreed 2026-12-24): Android Auto draws buttons, lists and panels itself, the same for every app. What an app may bring is the picture on a button and the colour of one main button per screen. So every picture is a small panel in the world's colours and corners (`CarIcons`), and the main button (Search, Start, End) has the world's accent colour. The speed sign and the labels on the routes use the world's corners and numbers.
  - All ways at once (agreed 2026-12-24): while the map follows, the recenter button is a "ways" button when there are other ways. It shows them all in the free part of the screen, from here to the end, with time and distance on the map and in the list. The map is fitted again when the car's panels leave another part free.
  - A map that opens while following begins in its final view, never easing there from another one (2026-12-24): fewer streets to load, so they show sooner.
  - Lists respect the car's row limit (often six while driving); a last row "More" leads on. Search offers one-tap searches (fuel, food, cash, parking...) and the last places before anything is typed, because the keyboard is blocked while driving.
  - "Navigate to" from the Assistant or other apps opens a route preview or a search. Planning several stops before setting off is done on the phone.
- Downloadable extra theme and voice packs from GitHub Releases (built next, before offline routing).
- Offline routing (on-device routing data) and offline search beyond saved places.
  - Engine: Valhalla on the phone via `io.github.rallista:valhalla-mobile` (MIT), so offline routes use the same engine and JSON as online ones. Measured 2026-12-21 (v0.6.6): the arm64 native library is 133 MB raw / 33 MB compressed before stripping, which alone would break the APK budget (§13).
  - Built 2026-12-21 (§7.2): tiles are built in GitHub Actions and hosted on the repo's `routing` release (owner's choice: no server). Stripped with the NDK the engine is 7.6 MB, so the APK stays in budget. The owner's Oracle instance may later serve the same tiles online (optional).

### Later
- iOS + CarPlay (needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement).
- Transit directions.

### Phase 4 — Everyday map (agreed 2026-12-22)
The owner's goal: good enough to replace Google Maps, in our own way, with everything different per world.
- **The map shows everything the data has:** §5.2.
- **Everyday extras (agreed 2026-12-22):** stops on the way, open now, shared map links, speak to search (§7.3); share your arrival time and position as text from the trip's quick menu; the parked car is remembered when a drive ends at its destination, forgotten when the next drive starts, and walking is the default way back to it.
- **Any two places** (agreed 2026-12-22): every row of the planner can be changed, the start too (search, your position, or a point on the map). "Distance" on a place page measures to any second place, by road and in a straight line. When the start is not where you are, the app offers to start from your position.
- **Changing a running trip:** the destination row opens "Your trip": stops ahead can be moved, taken out or added. One change at a time; if the new route cannot be worked out, the trip stays as it was and says why.
- **Cut short:** what is still ahead is written down while driving. If Android closes the app or the phone restarts, the map offers to continue for six hours.
- **Small window:** leaving the app during a trip keeps the next turn and the map in a floating window (Android picture-in-picture; can be turned off).
- **From the launcher:** a long press on the app icon goes home, to work, to the parked car, or finds fuel.
- **Backup:** saved places can be written to a file and read back. "Saved Places.json" from Google Takeout is read too.
- **Every building:** §5.3, also offline and while navigating (agreed 2026-12-22).
- **Places:** §7.3. Place page with opening hours, call, website, save, share, coordinates; category search ("petrol", "medical store") with pins and "search this area"; tap anything on the map.
- **Traffic:** §7.4. ETAs, route choice and rerouting use it.
- **Quick menu** (layers button, on the map and, with the label "World", during a trip): world, voice, day/night, traffic, satellite. Worlds and voices that are not on the phone are listed as well: one tap downloads one and switches to it. Switching never interrupts guidance; the next spoken line already uses the new voice.
- **During a trip:** tap another route on the map or in the list; each shows its difference from *staying on the current route from here*. A route that is at least 90 s faster is offered. The camera widens with speed and closes in before a turn; an arrow painted on the road shows the turn.
- **Route options:** avoid tolls, highways, ferries; phone and online router.
- **Driving side:** roundabouts turn clockwise where people drive on the left, with the exit number, on the phone and in the car.
- **Not possible with open data, on purpose not faked:** reviews, photos, live busyness, Street View, public-transport times.

## 5. Theme system

A theme is a folder. Built-in themes live in `app/src/main/assets/themes/<id>/`. Downloaded themes go to app storage, same layout.

```
themes/<id>/
  theme.json        manifest (below)
  style*.json       MapLibre styles (base, day, night), generated by tools/themegen; never edited by hand
  sprite*.png/json  badges, shields and arrows in the world's shape and colours (@1x and @2x), generated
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

Look of the interface and of what the app draws on the map (`theme.json`, all optional, defaults in brackets):

| Field | Values | Used for |
|---|---|---|
| `ui.corners` | `round` (default), `cut`, `pixel`, `notch` | Every panel, button and tile |
| `map.poiShape` | `circle` (default), `square`, `diamond`, `hex`, `pixel` | Place badges and pins |
| `map.arrow` | `dart` (default), `chevron`, `needle`, `pixel`, `blade` | Player arrow |
| `map.routeGlow` | `true` / `false` (default) | Glow under the route |
| `map.traffic` | `free`, `moderate`, `heavy`, `severe` | Traffic colours |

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

| Key | Default | Street City | Frontier | Neon Grid | Blockworld | Retro 8-bit | Tactical Ops | Fantasy Realm | Ashlands | Ink Blade | Deep Orbit | Black Tide |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| `saved_places` | Saved places | Safehouses | Hideouts | Nodes | Spawn Points | Save Points | Waypoints | Waystones | Shelters | Dojos | Stations | Coves |
| `home` | Home | The Crib | Homestead | Home Node | Base | Start | HQ | Keep | Bunker | Hearth | Homeworld | Home port |
| `work` | Work | The Job | Ranch | Corp Node | Workshop | Stage 2 | Ops Center | Guild Hall | The Grind | The Duty | Command deck | The Docks |
| `destination` | Destination | The Drop | Bounty | Target | Goal | Goal | Objective | Quest | Safe zone | Final gate | Landing site | Treasure |
| `start_navigation` | Start | Let's roll | Ride out | Jack in | Let's go | Press Start | Move out | Begin quest | Keep moving | Begin the path | Launch | Set sail |
| `arrived` | You have arrived | Made it | Bounty claimed | Connection established | Goal reached | Stage clear | Objective complete | Quest complete | Still alive | The path is complete | Touchdown | Land ho |
| `search_hint` | Search places | Find a spot | Scout the land | Query the grid | Find a block | Search | Locate target | Seek a place | Scavenge the area | Seek a place | Scan the sector | Search the charts |
| `rerouting` | Rerouting | Switchin' it up | Changin' trails | Recalculating path | New path | Continue? | Re-tasking | The path shifts | Finding another way | The path bends | Plotting a new course | Changing course |
| `xp` | XP | Rep | Notoriety | Data | XP | Points | Rank XP | Renown | Survival | Honor | Light years | Doubloons |

Any other string key can be overridden the same way; this table is the minimum each launch theme defines.

### 5.2 Generated map styles
`tools/themegen/generate.py` turns each world's colours into three complete styles (base, day, night). CI fails when they are out of date (`--check`).
- **Layers:** land use (residential, commercial, industrial, school, hospital, military, cemetery, farm, sand, forest), hill shading (terrarium tiles), water with names, parks, runways, tunnels, bridges, every road class with its casing, one-way arrows, paths, rail, metro, borders, 3D buildings, house numbers, street names, route shields, airports, peaks, place names by importance.
- **Places:** `categories.py` maps every OpenMapTiles class to one of about 80 badges. Pictures are from Maki and Temaki (both CC0), drawn by `sprites.py` in the world's own badge shape and colours. Landmarks appear first, corner shops last.
- **Readable everywhere** (agreed 2026-12-22): every name on the map has a solid outline and at least 6:1 contrast against it (place names 9:1). Numbers and text drawn on a coloured ground take whichever of the world's colours reads at 4.5:1, else black or white. Panel text is at least 4.5:1 on both panel colours. Tests check every world, by day and by night.
- **Sources:** `omt` (vector tiles), `buildings` (§5.3), `terrain`, and two that the app fills itself: `places` (from the places database) and `results` (search pins).
- Downloadable packs name their pictures `wp-pack://…`; the installer rewrites that to the folder on the phone.

### 5.3 Buildings OpenStreetMap does not have
OpenStreetMap, and so the base map, has only a small part of India's buildings. The rest is drawn from outlines found in aerial photos (Google Open Buildings and Microsoft, through Overture Maps, which already leaves out what OpenStreetMap has).
- **Build:** `tools/buildings/build_buildings.py` in `.github/workflows/buildings.yml` (manual, and when due, §4.2). The country is cut into zoom-8 squares (about 145 km); each becomes one PMTiles file with a single zoom-14 vector layer, `building`, outlines only. No building is dropped to save size.
- **Hosting:** the `buildings` pre-release (never "latest"): one `.pmtiles` per square and `buildings.json` (schema 1): `{schema, areas: [{id, name, version (yyyymmdd), cells: [{x, y, file, size, sha256, count}]}]}`. Files carry the version in their name and are uploaded before the catalog; older ones are deleted after.
- **Drawing:** the styles ask for `https://buildings.waypoint.invalid/{z}/{x}/{y}.pbf`, which `TileServer` answers from the downloaded square, else with a piece of the release file (a few KB per tile). They take each world's own building colour and sit directly above its own building layers: flat from zoom 14, blocks from zoom 15. Their height is unknown, so all are 5 m, like base-map buildings without one. Same on the browsing map, during navigation and in the car.
- **Offline:** Settings → Offline maps → Buildings: around you (the squares within reach of where you are) or the whole country. Square by square, checked by size and SHA-256; an interrupted download carries on where it stopped. Downloading a map area also downloads the building squares it touches.

### 5.4 Downloadable packs (themes and voices)

Packs that are not built into the APK are downloaded from the repo's **`packs` release** (a pre-release, so it is never the "latest" release the update checker reads).

- **Sources:** `packs/themes/<id>/` and `packs/voices/<id>/` in the repo, same layout as built-in packs (§5, §6.2). `tools/packs/build_packs.py` zips each folder reproducibly (files at the zip root, sorted, fixed timestamps) and writes `packs.json`. CI publishes them on every push to `main` (job `packs`, before the app release, so a released app never expects a pack the catalog lacks). Zips are uploaded before the catalog.
- **Catalog** (`packs.json`, schema 1): `{schema, packs: [{kind: theme|voice, id, name, description, theme?, version, minApp, size, sha256, file}]}`. `version` is the number of commits that touched the pack folder (grows with every change). `file` is relative to `packs.json`. The app reads it from `BuildConfig.PACKS_URL` and ignores entries with unsafe ids or file names.
- **Install** (`:core:packs`): download with size cap and SHA-256 check → unzip into `files/packs/<themes|voices>/.<id>.partial` (entries that leave the folder, too many files or too many bytes are refused) → the same validation as built-in packs (voice packs also need `SOURCE.md`) → swap into place; the old version is replaced only after the new one is complete. A built-in pack with the same id always wins.
- **In the app:** Voices screen ("More voices") and world picker ("More worlds") list packs not on the phone, with size, progress and errors; downloaded voices can be removed. Picking a world downloads its voice in the background when it is missing (the built-in voice speaks until then, §6.7). The list is fetched with the lists of the other downloads (§4.2), and when one of those screens or the quick menu opens. Packs already on the phone get new versions by themselves on Wi-Fi when the app starts (same switch as app updates).
- **What ships where:** the default world's voice (Sergeant) is built in so a first run works offline; other character voices are downloadable packs. Built-in themes stay in the APK.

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
- Event keys: `depart`, `continue`, `turn_left`, `turn_right`, `slight_left`, `slight_right`, `sharp_left`, `sharp_right`, `uturn`, `keep_left`, `keep_right`, `ramp_left`, `ramp_right`, `exit_left`, `exit_right`, `merge`, `roundabout`, `roundabout_exit` (inner keys `1`–`6`: the exit number, spoken inside the roundabout), `ferry`, `arrive_soon`, `arrive`, `arrive_stop`, `reroute`, `back_on_route`. Valhalla maneuver types map onto these (`VoiceEvents`).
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
**ElevenLabs** (since 2026-12-22, owner's paid Starter plan, which includes a commercial licence). Each character's voice is *designed from a written description* (Voice Design), the way the character should sound in its world; nothing is cloned. The description is in the character's `character.yaml` and `SOURCE.md`. Sage uses a stock library voice. Lines are spoken by `eleven_v4` (Sergeant, Sage) or `eleven_v4_turbo` (half the credits), directed with style tags. The key is read from the `ELEVENLABS_API_KEY` environment variable and never stored in the repo. The app still only plays finished clips.
- Each line gets up to 3 takes; Whisper must hear the exact words, otherwise the best take is kept and reported. Radio, bit-crush and similar effects are applied afterwards.
- A line can be written in two parts, `"{Dist}. | Turn left."`: each distance and each instruction is recorded once and they are joined with a short breath. A full pack in metric and imperial (364 lines) needs 64 recordings, 600–1,300 credits; metric only (about 199 lines) needs 53. Netrunner, Builder, Arcade, Captain and Sage are metric only.
- Whisper checks each recording by itself and only the bad ones are made again, so one stutter does not spoil the 22 lines that share it. `tempo` in `character.yaml` speaks a slow voice faster at the same pitch, without new recordings.
- Every line is brought to −16 LUFS after its effect, with a limiter for single peaks. Every direction contains the plain word (left, right, exit, roundabout), whatever the character adds.
- Every world has its own light room effect (radio with a click, car, chorus for the AI, arcade hall, temple hall, ship, wind). Directions must stay clear over road noise.
- Local open models (Qwen3-TTS, Chatterbox, Kokoro) remain as adapters, for lines without credits.

### 6.5 Launch characters (original)
| Voice id | Character | Default theme |
|---|---|---|
| hustler | Laid-back, cocky street hustler | Street City |
| outlaw | Gravelly old outlaw | Frontier |
| netrunner | Cool AI that has seen every camera in the city | Neon Grid |
| builder | Tiny, squeaky, very excited builder | Blockworld |
| arcade | Big-stage arcade announcer | Retro 8-bit |
| sergeant | Gravel-voiced commander on the radio | Tactical Ops |
| sage | Dramatic wizard narrator | Fantasy Realm |
| scavenger | Hoarse survivor who trusts no road | Ashlands |
| swordmaster | Calm old master of the sword | Ink Blade |
| shipmind | Impeccably polite starship computer | Deep Orbit |
| captain | Roaring old pirate captain | Black Tide |
| neutral | Plain clear guide | any |

### 6.6 Themed words in voice lines
- Each character speaks the vocabulary of its **home theme** (`theme` in `voice.json`). The Outlaw says "Back at the homestead"; the Sergeant says "Waypoint reached".
- Scripts write themed terms as placeholders, e.g. `Welcome back to the {lex:home}`. `voicegen` fills them from the home theme's lexicon before generating, so if a theme's wording changes, the affected lines are regenerated.
- The script check fails if a line uses a default term ("saved place", "destination") where the home theme defines its own word.
- Saved-place events (`arrive_home`, `arrive_work`, `arrive_saved`, `depart_home`) use the themed generic term, never the owner's custom name.
- **Voice follows theme** (setting, on by default) keeps screen words and spoken words matched. If the owner picks a voice from another theme, the screen follows the theme and the voice keeps its own character's words.

### 6.7 Speaking on the phone (agreed 2026-12-23)
One spoken line may never silence the ones after it.
- **One queue** (`SpeechQueue`): lines are spoken one after another, at most four wait (the oldest gives way). Every line has a time limit; a player or a speech service that hangs or dies ends that line only. Guidance older than 8 seconds is dropped instead of being read late. Other apps' sound is turned down only while a line is spoken, and always given back.
- **Order of voices for a line:** the chosen voice's recording, else the phone's own voice, else the built-in voice's recording. The phone's voice is always asked to speak English, the language of the lines.
- **Which voice:** "World's own" (the default) or one chosen by hand, stored as one setting. A voice that is not on the phone yet, or was removed, is replaced by the built-in one until it is there.
- **Mute** is one switch. It is shown wherever the voice is chosen, and the map's World button says "Muted". Choosing a voice turns the sound on again; a sample is always heard.
- **One place to choose:** the World button on the map (with or without a trip) and Settings use the same rows for world and voice, so they always agree.

## 7. Navigation engine (`:core:nav`)

**Who computes what.** Route geometry, distances, travel times and turn instructions come from **Valhalla**, an open-source routing engine (public FOSSGIS server now, self-hostable later). Place search comes from **Photon**. Our own code does everything on the phone: decoding the route line (polyline6), tracking progress along it (distance left, ETA, off-route detection), heading fusion, and deciding when to announce what.

**Multi-stop routes.** One Valhalla request carries the ordered list of locations: start, stops, destination. Stops are `type: "break"` (arrive there, a leg ends) or `"through"` (pass via, no leg). The response has one leg per break; the app shows per-leg and total distance/time, and during navigation announces each stop as it is reached (`arrive_stop` voice event, themed: "Waypoint reached", "Checkpoint"...). Limit: 8 stops (keeps requests fast and within public-server fair use). Alternatives are only requested for routes without stops (Valhalla limitation).
- Requests routes from Valhalla with costing per mode, returns alternatives and maneuvers (lanes and speed limits need trace attributes: deferred).
- Map-matches the GPS position to the route (snap within tolerance).
- Announces each maneuver at bucketed distances scaled by speed (e.g. highway: 2 km, 500 m, now; city: 300 m, 100 m, now).
- Off route: see §7.1; then plays `reroute` and requests a new route from the current position and heading.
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
- **Matching (`RoadLine`):** the place on the route is chosen by distance, driving direction and the last place, so a road driven both ways, a loop or a flyover does not confuse it.
- **Off route** means the driver has really left, not that one fix is off. All of: outside the limit without a break for at least 3 fixes, at least 20 m travelled meanwhile, and long enough:

  | Situation | Limit | After |
  |---|---|---|
  | Clearly turned away (direction differs by 50° or more) | 25 m or 1.5 x accuracy | 2 s |
  | Otherwise | 40 m or 1.5 x accuracy | 4 s |
  | Driving the same way beside the route (service lane) | at least 65 m | 5 s |
  | Driving the route backwards | any | 5 s |
  | Going back the way one came, too slow for a GPS direction | 30 m or 1.5 x accuracy back from the farthest point | 3 fixes |

  Not before the route has been reached (a car park), except when getting farther from it, and never after arrival. Then: `REROUTING` event and a new route from the current position with the heading (none on foot or below 3 m/s, where it is noise), at most every 6 s, announced once. Back within 25 m cancels it.
- **Known roads come first (agreed 2026-12-24):** when `RoadKeeper` (§4.1) knows the road, it decides instead of the table: on another road, also one right beside the route, a new route is asked for at once; on the route, never.
- **Wrong side of the road:** the new route is the legal way on from there, worked out once and not over and over. A note on phone and car says so ("Turn round when it is safe").
- **Fast rerouting:** the first answer is one route without live traffic or alternatives, on the phone when roads are downloaded. Traffic and other ways follow with the next position. More than 60 m driven while it is worked out: it starts again from the new place.
- **Labels on the routes (agreed 2026-12-24):** two lines, time and distance ("22 min", "+4 min · 18 km"). While following they stand where the ways part; when all ways are shown they are spread so that they do not cover each other.
- Clock and fixes are injected, so tests replay whole drives in milliseconds.

### 7.2 Offline routing (Phase 3)

Valhalla runs on the phone (`io.github.rallista:valhalla-mobile`, MIT, embeds Valhalla 3.9.2) over a region's tile extract. No server is needed: tiles are built and hosted on GitHub.

- **Regions:** `tools/routing/regions.json` (id, name, Geofabrik extract URL, bbox, two test points). Launch regions: India, plus Monaco as a tiny test region for the pipeline.
- **Build:** `.github/workflows/routing-tiles.yml` (manual per region, and when due, §4.2) runs `tools/routing/build_region.py`: download the extract → build admins, timezones and tiles with the official `ghcr.io/valhalla/valhalla:3.9.2` image (same version as the engine in the app; a test asserts they match) → `valhalla_build_extract` → a test route must succeed → gzip and split into parts under GitHub's 2 GB file limit.
- **Real speeds (agreed 2026-12-24):** India's roads are built with the speeds of §7.5 (`tools/routing/speeds.json`; a test keeps both equal), so the engine looks for the way that is quickest in real traffic, not on empty roads. The build fails when the test route in Delhi is driven at more than 45 km/h, which means the speeds are missing. They are switched on per region (`realSpeeds` in `regions.json`), not by country: the extract of India lacks its complete border, so its roads carry no country.
  - On 200 random trips in Delhi, judged by the times of §7.5, the way found was 2.1% slower than the best one known before (one in ten by more than 6%, the worst by 77%) and is 0.3% with the real speeds (0.4%, 6%). In the countryside around Indore nothing was wrong before (0.3%), and little changes (0.1%).
- **Hosting:** the `routing` pre-release (never "latest"). `routing.json` (schema 1): `{schema, areas: [{id, name, bbox, version (yyyymmdd), valhalla, tarSize, tarSha256, parts: [{file, size, sha256}]}]}`. Parts are uploaded before the catalog; a region's older parts are deleted after. Regions are built one at a time so catalog updates never race.
- **Install** (`:core:routing`): Settings → Offline maps → Offline routing lists regions with size and state. The phone streams the parts one after another, checks each part's size and SHA-256 while downloading, unpacks the gzip on the fly, checks the unpacked `tiles.tar` size and SHA-256, then swaps it in (`files/routing/<id>/tiles.tar` + `area.json`). Free space for the unpacked tiles plus 200 MB is required first. With more room the compressed parts are kept until the end, so an interrupted download carries on (§4.2). Areas built for another Valhalla version are ignored.
- **Routing:** `HybridRouter` routes on the phone when a downloaded region's bbox contains every stop, else with the online server; if the phone's engine fails it falls back online. The engine stays open between routes and reopens when regions change. Same request and response JSON as the server, so `ValhallaClient.parse` and the guidance engine are unchanged.
- **Size:** the stripped arm64 engine is 7.6 MB (release APK about 26 MB); stripping needs the NDK (`ndkVersion` pinned, installed in CI).

### 7.3 Places database and search
- **Build:** `tools/places/build_places.py <region>` in `.github/workflows/places.yml` (manual, and when due, §4.2). Overture Maps places (CDLA-Permissive-2.0) give businesses, phones and websites; OpenStreetMap (ODbL) gives streets, localities and exact positions; Foursquare OS Places (Apache-2.0, release 2025-02-06) adds what the others lack. The same place in several becomes one. Duplicates are dropped. Regions come from `tools/routing/regions.json`; a build with fewer than `minPlaces` is not published.
- **File:** SQLite, opened with the bundled driver (`androidx.sqlite`), schema 1. A row's id starts with the quadkey of its zoom-16 tile, so "in this part of the map" and "nearest first" are id ranges. `search` is an FTS5 index (with word beginnings of 2–4 letters, so half-typed words are as quick as whole ones) over names (also Hindi, short and old names), brand, category words and area; `top` is the same over well-known places only, best first, so a famous place is found from anywhere.
- **Everything the sources have** (owner, 2026-12-23): being unsure is a reason to come last, not to be left out.
  - Overture entries count from confidence 0.1. Below 0.35 they rank under everything else, are never a landmark, and are left out only when the same name is already within about a kilometre, or when they know neither what nor where they are.
  - Foursquare's places come after those (`foursquare.py`). Most were last looked at before 2018, so shops count only when seen since then; temples, schools, hospitals and the like from any year.
  - Petrol pumps, ATMs, toilets, clinics, temples and the like that OpenStreetMap has without a name are called what they are ("Petrol pump"), or by their brand.
  - Many unrelated names on one exact point mean a made-up position. Such a business goes to the building, society or chowk its address names when exactly one of that name is within 30 km; without one it is left out. A wrong pin is worse than none.
  - PIN codes can be searched: the middle of the businesses that have them. They are not drawn on the map.
  - **Not possible:** a complete list of registered societies and shops. No download of the official registers (co-operative societies, shops and establishments) with positions was found, and Google's data may not be copied.
- **Parts of town:** areas, chowks (junctions), housing societies and buildings are places too, from every tag OpenStreetMap uses for them. Many Indian cities have few of them mapped, so the builder also works them out from business addresses (`localities.py`): when several businesses close together name the same thing ("near Yogi Chowk"), it is there, in their middle. A name whose mentions are spread out is left out. Checked against places that are mapped: half are within about 70 m (junctions), 60–130 m (societies), 25 m (buildings) and 200–340 m (areas).
- **Housing societies filed as something else** (`homes.py`, agreed 2026-12-23): people pin the place they live in as a "historic site", "lodging" or "real estate service". Going by the name, these become housing societies, buildings or chowks; hotels, hostels, estate agents and real sights stay what they are, and private homes are left out. Because the names are clear, entries down to confidence 0.1 rank like the others: in Ahmedabad the unsure ones are as well placed as the sure ones. A society known from OpenStreetMap or from a surer entry within 400 m is not added again. A society that only one address mentions is still left out: half of those are more than 1.5 km off.
- **Where it is:** every row knows its locality, city and state, so "vijay nagar indore" and "pharmacy vijay nagar" work. The city comes from the nearest town relative to its size, the state from the businesses there.
- **Forgiving search** (`Spelling.kt`): other spellings (chowk/chouk, soc/society, laxmi/lakshmi), words written together or apart, one typo per four letters, and, only when nothing fits, fewer words. What is called that comes before what merely stands in it.
- **On the map:** areas and chowks only the database knows are drawn as plain names, societies and buildings with a badge.
- **Text folding:** the builder (`fold`) and the app (`PlacesDb.normalize`) must treat text the same way: lower case, no accents or nonspacing marks, no apostrophe before a final s.
- **Hosting:** the `places` pre-release (never "latest"): `places.json` + parts, installed like routing tiles (§7.2).
- **Ranking:** how well the name fits, then how well known, then how near; distance counts less for famous places.
- **Online on top:** Photon results are merged by the same ranking. A request that fails is repeated; one without an answer for 5 seconds gets a second one beside it, and the first answer counts (2026-12-24). Without a database, category search uses Photon's tag filter. Opening hours, cuisine and access come from Nominatim, on demand.

- **Everyday words:** `PlaceCategory` knows 23 kinds of places by what people call them ("fuel station", "petrol bunk", "mandir", "puncture shop"), with or without "near me", "nearest" or "show me". With an area ("atm in palasia", "palasia petrol pump") they are looked for there. A name wins over a kind: "Apollo Hospital" and "Bank of Baroda" stay names. The grid shows twelve kinds, the rest unfold.
- **Results list:** each row has its distance, whether it is open, and one-tap directions. "Open now" filters the list and the pins; a place whose hours are not known is never called open. Hours come in one Nominatim request for up to 50 places.
- **On the way:** adding a stop by kind, in the planner, on a trip or in the car, lists what lies within 1 km of the route ahead, in driving order, with how far ahead and how far off it is (straight-line to the route). Up to 300 km ahead; a long way is looked at in ten pieces so the list reaches the end. The stop goes where it costs the least extra way.
- **Shared places** (`SharedPlace.kt`): text shared to the app, opened links and pasted searches are understood as Google Maps, Apple Maps and OpenStreetMap links, coordinates and Plus Codes. Short links (`maps.app.goo.gl`) are followed only on the known hosts, only to read the address they lead to. On a trip the place becomes a stop.
- **Speak to search** uses the phone's own speech service.

### 7.4 Live traffic (optional, the owner's own TomTom key)
The key is entered in Settings and stays on the phone. Without it nothing is shown or guessed.
- **ETAs:** each route is sent as it is and comes back with its time now, delay and jams. Routes are ordered by live time. If one route cannot be checked, live and normal times are never compared. An answer whose length differs by more than 15% is a different road and is ignored.
- **During a trip:** every 2 minutes the running route's times, jams and the alternatives are refreshed.
- **On the map:** without a route, flow in the world's traffic colours and accidents, closures and roadworks as signs that can be tapped. With a route or a choice of routes (agreed 2026-12-24) only these carry traffic: jams on the way driven in full colour, on the others muted like their grey line, and only signs within 60 m of a way shown. Satellite photos use the same key.
- **Within the free plan:** TomTom's free plan counts per month (2026-12: 20,000 routes, 200,000 traffic tiles, 200,000 satellite tiles, 2,500 incident lookups). Accidents are therefore asked for at most every 5 minutes and for one area, traffic tiles only to zoom 15. Two hours of driving a day stay well inside it. A refused answer never disturbs the trip.


### 7.5 Travel times (agreed 2026-12-22)
Valhalla's times for cars are not usable in India. The phone's data drives through cities at the empty-road speed (43–57 km/h on average); the online server takes 8 km/h in side streets, 19 km/h on main roads and 45 km/h on highways. Measured averages are 20–25 km/h in cities (TomTom Traffic Index 2025).
- **`RoadTimes`** replaces them for cars and motorbikes in India: on the phone from every piece of road (its class, and city or country by Valhalla's road density), online from the server's own speed over each step. City / country in km/h: motorway 60/85, trunk 36/62, primary 26/48, secondary 23/42, tertiary 21/35, other 18/30, residential 16/22. The time for turning stays. Both sources must agree within 18% (tests with recorded answers).
- **Limits and dirt roads (agreed 2026-12-24):** never quicker than the speed limit; dirt and gravel at 0.6 of the speed.
- **Hour of the day (`UsualTraffic`, agreed 2026-12-24):** cities are slowest around six in the evening and nearly twice as quick at night, Saturdays and Sundays are different, and a long trip gets the traffic of the hour in which it is at each place. The daily course is the mean of ten Indian cities (TomTom Traffic Index 2025). It counts fully in the largest cities, 0.4 in small towns, 0.5 outside towns, and 0.6 of that for motorbikes.
  - *How slow a city is:* measured for those ten; other cities of 700,000 people or more are estimated by their size (up to 17% slower).
  - *Checked* against the measured average speed of each city in each hour of the week: off by 21% on average before, 4% now, and 10% for a city left out of the numbers. This compares averages of cities, not single trips.
- **Own trips (`OwnPace`, agreed 2026-12-24):** after each trip by car or motorbike the app compares the time taken with the plan and corrects later ones, for each city and for the country separately. One trip counts little. Only a rough place (about 10 km) and a factor are kept, on the phone; Settings shows it and can forget it. Not from trips with live traffic.
- **Motorbike:** 10% quicker where cars are slow, at most 55 km/h on highways.
- **Walking** (5 km/h) and **cycling** (17 km/h) are Valhalla's own times. Other countries are unchanged.
- **During a trip (`TripPace`)** the time left follows how the trip really goes, between 0.6 and 1.8 times the plan: the next 15 minutes fully, the rest half. A red light hardly counts, a break over 90 s not at all.
- With a TomTom key, live times replace all this (§7.4).

## 8. Auto-update
- Each push to `main` publishes a GitHub Release `vX.Y.Z` with `app-release.apk` and `update.json`:
  `{ "versionCode": 42, "versionName": "0.1.42", "sha256": "...", "notes": "...", "minSupportedVersionCode": 1 }`
- The app checks the latest release on launch and every 6 hours (WorkManager, network required).
- If `versionCode` is newer: show an in-app banner and a notification. Optional setting: auto-download on Wi-Fi.
- Download to app cache, verify SHA-256, install with `PackageInstaller`. Android shows its own confirm dialog; silent installs are not possible for sideloaded apps.
- Needs `REQUEST_INSTALL_PACKAGES` and a one-time "Install unknown apps" permission for this app.
- Never interrupts active navigation; it waits until the trip ends.
- Release APKs are always signed with the **same keystore** (stored in GitHub Secrets). A different key means Android refuses the update. The keystore must be backed up outside GitHub.
- **Google Play edition** (agreed 2026-12-23): the same release built with `-Pplay=true`, attached to each release as `waypoint-play.aab` for the owner to upload. It has no updater of its own and no `REQUEST_INSTALL_PACKAGES`: an update from GitHub would make it a sideloaded app again, which Android Auto may hide, and Google Play does not allow it. Same `applicationId`; Google signs it with another key, so the two editions replace each other only by uninstalling. Worlds and voices still download from GitHub.
- The update source (`owner/repo`, currently `jeelnadaa/waypoint`) is a build config value. The repo is public, so the app reads releases without a token.

## 9. Versioning and CI/CD
- `version.properties` holds `VERSION_MAJOR` and `VERSION_MINOR`, changed by hand for big milestones.
- CI sets the patch number and `versionCode` automatically from the workflow run number:
  `versionName = MAJOR.MINOR.<run>`, `versionCode = <run>`. Nobody edits versionCode by hand.
  The workflow file must not be renamed (that resets the run counter).
- Local builds get `versionCode 1` and `versionName MAJOR.MINOR.0-local`.
- **Every push, any branch** (except pushes that change only `site/` or the top `wrangler.jsonc`, the web page: they must not send phones an update): lint, unit tests, assemble debug + release APK, upload as workflow artifact.
- **Run by hand on a branch** (`workflow_dispatch`): also the emulator tests, to review the screenshots before a release.
- **Push to `main`**: also emulator instrumented tests, then publish the GitHub Release that phones auto-update to.
- **Caching**: `gradle/actions/setup-gradle` (dependency + build cache), Gradle build cache and configuration cache enabled in `gradle.properties`, AVD snapshot cache for the emulator job.
- Signing secrets (set in the repo): `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
- The Gradle signing config reads `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` from the environment. If they are missing (local builds), the release build is left unsigned instead of failing.
- Release key: alias `waypoint-release`, PKCS12, RSA 4096. Cert SHA-256 `D2:BB:3B:7E:7A:76:6A:3D:88:3A:AF:36:69:BF:DA:27:8A:B3:74:68:DF:F1:10:14:8F:19:96:0C:6F:93:3A:BB`. Offline copies are kept by the owner outside the repo; never commit or regenerate it.

## 10. Testing strategy
"Done" means tested. CI must be green before anything reaches `main`.

| Layer | Tools | What |
|---|---|---|
| Unit (JVM) | JUnit4, Truth, coroutines-test | Guidance engine against GPX traces, off-route/reroute, distance bucketing, route parsing from fixtures, ETA |
| Packs | JUnit | Every built-in theme and voice pack loads and validates |
| Network clients | MockWebServer | Search, routing, update checker (newer / same / older / corrupt download / bad hash) |
| Data | Room in-memory | Saved places, fog of war, XP |
| UI | Compose UI tests + Robolectric | Search flow, theme picker, place sheet, nav banner |
| Screenshots | Roborazzi | Each theme's HUD and key screens; diffs reviewed on change |
| Heading | JUnit + fake sensor/GPS streams | Compass heading while stationary, switch to GPS course above 10 km/h and back below 7, smoothing across 359°→0°, accuracy → cone width |
| Offline | Instrumented | Region download state machine, app works with network off (map, saved places, theme switch) |
| Instrumented | Emulator in CI and on the owner's PC (`tools/ci/local_tests.ps1`), with internet through `tools/ci/proxy.py` | First run; every world by day and night on the real engine; a tour of the real app (search, place page, plan, simulated drive, world change on the way); an offline area downloads completely; the routing engine. Screenshots are kept as the artifact `emulator-screenshots-*` |
| Performance | Macrobenchmark (Phase 1.5) | Cold start, frame timing while panning; budgets in §13 |
| Android Auto | `androidx.car.app:app-testing` | Screens/templates unit tests; manual check on the Desktop Head Unit (DHU) before Phase 3 sign-off |
| Voicegen | pytest | Script covers all events × buckets, packager output matches schema |
| Manual | Checklist in PROGRESS.md | Real drive with each new voice/theme before marking a phase done |

## 11. Permissions and privacy
- Location (fine, background only while navigating via foreground service), notifications, `REQUEST_INSTALL_PACKAGES`, internet, foreground service.
- All personal data (saved places, history, fog of war, stats) stays on the device. No analytics.
- Search, routing and place-detail requests go to the configured servers; with a TomTom key, routes and the visible area go to TomTom. Nothing else leaves the phone.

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
- Baseline profile and startup profile: the `:baselineprofile` module starts the app, opens the map and searches; `.github/workflows/baseline-profile.yml` runs it on the CI emulator by hand. The result is committed in `app/src/release/generated/baselineProfiles/`, so a normal build needs no emulator. Record it again when the start or the map screen changes a lot.
- OkHttp with a 50 MB disk cache and HTTP/2; requests cancelled when the screen that asked for them goes away.
- Compose: stable/immutable UI models, `derivedStateOf` for scroll-driven state, no work in composition, lazy lists with keys.
- StrictMode in debug builds; any disk or network on the main thread fails the debug build's tests.
- Macrobenchmark startup and frame-timing tests run in CI on the emulator when Phase 1.5 adds them; regressions over 10% fail the build.

## 14. Web page and film
- `site/` holds a landing page, a download page and a film. Cloudflare builds and publishes it from `main`.
- **Idea:** scrolling drives the arrow along one real route in New Delhi (Connaught Place to India Gate) through a 3D city made from open map data. Choosing a world changes the whole page: city, colours, font, corners, words and voice. The film drives the same road.
- **One source:** worlds, words and voices are copied from the app's packs by `site/tools/assets.py`, never written by hand. The download button always leads to the newest GitHub Release.
- **Honest:** no invented numbers, ratings or quotes. Phone and car screens are the app's own drawing; the page says which pictures are drawn for the page.
- **Rules:** no sound before the visitor asks for it, "reduce motion" is respected, everything works by keyboard and without 3D graphics, no tracking, no cookies. The content rules in AGENTS.md §7 apply here too. Satoshi is fetched at build time.
- Every file stays under 25 MiB (Cloudflare's limit).
