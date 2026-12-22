# Waypoint — Full Feature & Google-Maps-Parity Audit Prompt

> Written before the rebuild of 2026-12-22. The `WPSI1` search index, `tools/search`, `search-index.yml` and the Qwen3-TTS packs it mentions no longer exist; SPEC.md is current.

Copy and paste the prompt below into a fresh AI agent session (with access to `d:\Working-Projects\maps`) to run a deep, honest, end-to-end audit covering **every** feature implemented so far — from Phase 1 core map through the latest multi-stop drag-and-drop, leg metrics, shop POIs, theme-matched traffic, and 2026-12-22 parity fixes — complete with suggested additions and concrete fixes for every feature.

> **Status note (2026-12-22):** Items marked **[FIXED on `feat/remaining-features-and-fixes`]** below were resolved and verified (185 Gradle tests, 32 Python pytest tests, `themegen --check`, lint, release APK 26.60 MB). Re-verify them rather than re-reporting them as open.

---

```markdown
You are performing a thorough engineering, UX, performance, security, and Google-Maps-parity audit of the **Waypoint** Android navigation app (`d:\Working-Projects\maps`, `io.github.jeelnadaa.waypoint`).

Before starting:
1. Read `AGENTS.md`, `SPEC.md`, `DESIGN.md`, `PROGRESS.md`, `REMAINING.md`, and `README.md`.
2. Enforce all hard rules from `AGENTS.md`: original themes/voices only, `SOURCE.md` with `"not cloned"` in every voice pack, zero theme/voice `if/when` branches in Kotlin, all user-facing strings in `strings.xml` + `lexicon`, Gradle build/configuration caching stays on, never commit secrets/keystores/Satoshi fonts, never change `applicationId` / signing key / `version.properties` / `android.yml`, never push to `main`.
3. Do NOT mark anything passing or fixed without running real verification commands (PowerShell on Windows). Be explicit about what cannot be verified without a real phone, emulator AVD, or Android Auto head unit.

Your job is to audit **every feature listed below**, inspect the actual code & tests (not just docs), check every listed **risk / bug fix**, evaluate the **suggested additions**, and produce a prioritized audit report (`P0` broken/crash/security, `P1` real bug or Google-Maps gap, `P2` UX/polish/perf, `P3` nice-to-have) with exact file paths, line numbers, root causes, and concrete fix plans.

---

## Feature-by-Feature Audit Scope, Known Fix Checks & Suggested Additions

### 1. Core Map, Camera, Heading Fusion & Compass (`:core:map`, `:core:location`, `HomeScreen`, `BrowseOverlay`)
- **Audit checks:**
  - Verify `WaypointMap` preserves `appliedFollow` across theme & day/night style reloads without re-flying the camera.
  - Check `PlayerTracker` / `CompassSensor` display-rotation remapping, `GeomagneticField` declination, 7/10 km/h GPS-course hysteresis, circular smoothing across `359° → 0°`, deadband (`PlayerDeadband`), and lifecycle sensor unregistering when backgrounded.
  - Check `MapLibreMap.setPadding` deprecation and attribution margins on gesture-nav vs 3-button-nav phones.
- **Suggested fixes to verify:**
  - **[FIXED on `feat/remaining-features-and-fixes`]** Ensure first GPS fix triggers `SunTimes` re-evaluation when `MapAppearance.AUTO` is active (rounded to 0.5° on both phone `MainViewModel` and car `AppCarHost`).
  - Verify `mapView.onLowMemory()` / `onSaveInstanceState()` handling and prevent any leak when switching between `HomeScreen` and `WorldMapScreen`.
  - Audit `queryRenderedFeatures` hit-box scaling across high-DPI displays and tilted 45° heading-up cameras.
- **Suggested additions:**
  - Compass button tap to snap back to north-up with a subtle angle indicator pill when rotated.
  - Pinch/double-tap-drag one-handed zoom verification and configurable map text scale / 3D building extrusion (`fill-extrusion` at zoom 15.5+ in city cores).
  - Quick scale bar matching theme tokens.

### 2. Detailed Zoom-Tiered Map Styles, Shops, Minimal Shop Names & Buildings (`tools/themegen/generate.py`, `themes/*`, `packs/themes/*`, `WaypointMap`)
- **Audit checks:**
  - Verify all 21 style JSONs (7 worlds × default/day/night) pass `python tools/themegen/generate.py --check` and `ThemePacksTest`.
  - Check `poi-shop`, `poi-shop-dot`, `poi-minor`, `poi-mid`, `poi-major`, and `housenumber` zoom thresholds (`14.5`/`15`/`16`), `coalesce(name:en, name)` fallback, halo contrast on both day and night variants, and label collision density in dense urban areas (e.g., Bengaluru / Mumbai / Manhattan).
  - Verify `TAPPABLE_LAYERS` in `WaypointMap` matches the exact generated layer IDs in `generate.py` (no silent ID drift!).
  - Check `onFeatureClick` behavior in `Browse`, `PlaceSelected`, `Planning`, and `Trip` modes.
- **Suggested fixes to verify:**
  - **[FIXED on `feat/remaining-features-and-fixes`]** Add a unit test ensuring `TAPPABLE_LAYERS` IDs are a subset of the generated style layer IDs (`TrafficConfig.TAPPABLE_LAYERS` checked in `ThemePacksTest`).
  - **[FIXED on `feat/remaining-features-and-fixes`]** Check duplicate labels when a shop matches BOTH `poi-mid` (`rank 11..25`) and `poi-shop` (`class == shop/cafe/...`); `poi-shop`/`poi-shop-dot` now require `rank > 25` and `poi-minor` excludes those classes so layers are disjoint.
  - In `Planning` mode, verify whether tapping a shop directly should open a lightweight confirmation / `Add stop` sheet instead of immediately adding a stop on accidental mis-tap.
  - Check `PlaceSheet` reverse-geocoding: preserve the tapped shop's `name` and `category` while filling in the street address subtitle.
- **Suggested additions:**
  - Category-tinted minimal micro-dots (food/cafe, retail/shop, medical/pharmacy, fuel/EV, transit) derived algorithmically from the active theme palette via `mix()` so shops are scannable at a glance without sprites or external icon sheets.
  - Tap-a-building footprint support (reverse geocode exact building/street address when tapping a blank building polygon where no POI label exists).
  - Transit stop / metro station labels (`railway=station`, `subway_entrance`, bus stops) and small one-way arrows at zoom 16+ for Google-Maps-grade street clarity.
  - Optional map language selector (local script vs English `name:en` vs bilingual).

### 3. Live Traffic Layer with Theme-Matched Colors (`TrafficConfig`, `MapOverlays`, `ThemeManifest`, `ThemeValidator`, `SettingsRepository`, `SettingsScreen`, `BrowseOverlay`)
- **Audit checks:**
  - Verify `TrafficConfig.tileUrl` matches TomTom Traffic Vector Flow Tiles v4 (`relative`, `source-layer: "Traffic flow"`, `traffic_level` 0.0..1.0).
  - Verify NO API key is hard-coded or committed in git; confirm `local.properties` / env var / user Settings storage stays local only.
  - Verify `ThemeValidator` validates `map.traffic.{free,moderate,heavy,severe}` colors when present and remains backward-compatible for older theme packs without `traffic`.
  - Verify switching worlds or day/night variants re-colors live traffic immediately (check `activeTrafficKey` reset when `MapOverlays` is recreated on style reload!).
  - Verify zero fake/simulated traffic data is shown when no API key is configured.
- **Suggested fixes to verify:**
  - **[FIXED on `feat/remaining-features-and-fixes`]** Check contrast of `traffic.free` against `roadMajor`/`highway` on **every** theme and variant (added dark `wp-traffic-casing` layer beneath `wp-traffic-flow`, opacity bumped to `0.88`).
  - Confirm TomTom `relative` flow tiles return `traffic_level` in `0.0..1.0` AND check `road_closure` / incident tiles support; handle HTTP 401/403/429 gracefully with a user-visible banner instead of silent blank overlays.
  - **[FIXED on `feat/remaining-features-and-fixes`]** Add a **traffic legend** (4 tiny color swatches matching the active world: Clear / Slow / Heavy / Jam) when traffic is toggled ON with a key configured (`TrafficLegendPill` in `BrowseOverlay`).
  - **[FIXED on `feat/remaining-features-and-fixes`]** Check Android Auto (`CarMapSurface`): `trafficApiKey` is now exposed on `CarWorld` and passed into `WaypointMap`.
  - Consider masking/hiding traffic lines below the primary route line cleanly (or rendering traffic *along* the primary route line with a subtle casing so congestion along your path stands out like Google Maps).
- **Suggested additions:**
  - Optional TomTom **Traffic Incidents** vector tile layer (closures, accidents, roadworks markers in theme colors).
  - Optional traffic-aware ETA / rerouting when a commercial routing key (TomTom / HERE / Valhalla with traffic tiles) is configured, while keeping free offline/FOSSGIS routing as the default.
  - Cache/throttle interval for traffic tiles (TomTom updates every ~1–2 min; avoid burning free-tier quota while panning rapidly).

### 4. Search (Online Photon + Offline `WPSI1` Index + Hybrid Search) (`:core:search`, `tools/search/build_index.py`, `SearchScreen`, `SearchAreasSection`)
- **Audit checks:**
  - Audit `build_index.py`: check `way()` centroid extraction with `pyosmium` (memory/speed on India `.osm.pbf` in GitHub Actions! Large PBFs can OOM if `locations=True` caches all nodes without `idx="flex_mem"` or dense/sparse file — verify CI runner RAM!).
  - Check `SearchAreaInstaller`: single-byte `read()` + array `read(b, off, len)` SHA-256 verification, zip/gzip-bomb cap, atomic swap, partial cleanup on cancel/error, free-space check.
  - Audit `OfflinePlaceIndex`: multi-token prefix search performance when a 2-char prefix bucket (e.g. `"sa"`, `"ma"`, `"sh"`, `"co"`) contains tens of thousands of Indian shops/buildings; verify `RandomAccessFile` lifecycle (close on removal/update) and bounded result scanning / UI responsiveness on main vs IO dispatcher.
  - Verify `SearchScreen` cancels stale search coroutines on rapid typing, debounces online Photon calls, and handles offline fallback seamlessly.
- **Suggested fixes to verify:**
  - Measure India index size after adding `shop=*`, `amenity=*`, and named `building=*` ways (watch download size and disk footprint; add `--max-rank` or tier pruning / category filter if index blows past ~150 MB).
  - Add category pills / subtitle badges (Shop, Cafe, Hospital, Fuel, Mall, Building, Street) in search results and support searching `"near me"` categories (e.g. `"petrol"`, `"pharmacy"`, `"cafe"`, `"atm"`) offline across buckets (**[PARTIAL]** single-word category matching within the 2-char prefix bucket + `MAX_SCAN_LINES = 8_000` cap are implemented; full cross-bucket lookup needs `WPSI2`).
  - **[FIXED on `feat/remaining-features-and-fixes`]** Fix `build_index.py` to skip junk names (`yes`, `no`, `building`, `house`, `shop`, `unknown`) and tighten dedup grid from `lat * 200` (~550 m) to `lat * 2000` (~55 m).
  - Ensure `OfflinePlaceIndex` supports fuzzy / typo tolerance (edit distance 1 on short queries) and substring matching on second word (e.g., `"Apollo"` matching `"Dr. Reddy's Apollo Clinic"`).
- **Suggested additions:**
  - **[FIXED on `feat/remaining-features-and-fixes`]** Quick category shortcut buttons on `SearchScreen` (`Fuel`, `Cafe`, `Restaurant`, `Pharmacy`, `ATM`, `Parking`).
  - Search-along-route ("Add a shop/fuel stop on my way") during active navigation and planning.
  - `WPSI2` binary/indexed format with category index if `WPSI1` text scanning grows slow with shops + buildings.

### 5. Multi-Stop Planning & Drag-and-Drop Reordering (`PlannerOverlay`, `MainViewModel`)
- **Audit checks:**
  - Test dragging **start**, **intermediate stops**, and **destination** up and down (both 2-stop and 4–8-stop trips).
  - Check interaction between `verticalScroll(rememberScrollState())` and `detectVerticalDragGestures` on the drag handle inside `PlannerOverlay` (does dragging near the edge of the 220 dp scroll container stall, jump, or miss auto-scroll?).
  - Check `rowPitchPx` (`48.dp`) vs actual rendered row height + `spacedBy(4.dp)` spacing (when font scaling is 1.3× or a row wraps, does `targetShift` / `steps` drift from the true visual slot?).
  - Verify `moveStopTo` clears `passThrough` on index `0` and `lastIndex`, recalculates routes **once on drag end** (not per pixel), and cancels stale in-flight route jobs.
  - Check TalkBack `CustomAccessibilityAction` (`Move up` / `Move down`) works properly for every row.
- **Suggested fixes to verify:**
  - Measure real row heights via `onGloballyPositioned` instead of assuming fixed `48.dp` pitch (prevents misalignment at large system font sizes).
  - Add auto-scroll when dragging a stop near the top or bottom of a 5–8 stop scrollable list.
  - Guard against dragging `"Your position"` (`place == null`) onto a middle stop accidentally creating weird wording, or ensure `ValhallaClient` handles `Your position` at any leg index seamlessly.
  - Keep a crisp visual drop-slot divider/placeholder while dragging and add `androidTest` / Compose gesture drag test (actually dragging pointer down by `rowPitchPx`, not only calling `vm.moveStopTo`).
- **Suggested additions:**
  - "Optimize stop order" (TSP nearest-neighbor / Valhalla `optimized_route`) one-tap button for 3+ stops.
  - Save multi-stop routes as reusable presets/missions.
  - Per-leg duration/distance preview badges right between stop rows in `PlannerOverlay`.

### 6. Next-Stop vs Overall Route, Time & Distance (`GuidanceEngine`, `TripOverlay`, `HomeScreen`, `MapOverlays`)
- **Audit checks:**
  - Verify `GuidanceEngine.update` reports accurate `currentLegIndex`, `nextStopDistanceRemaining`, `nextStopSecondsRemaining`, `distanceRemaining`, and `secondsRemaining` across 2, 3, and 8 legs — including when passing a stop while briefly off-route, after a reroute, and after switching alternatives.
  - Check `HomeScreen.routesFor` splitting `nav.route.points` at `splitIdx`: confirm there is no off-by-one gap or duplicate vertex, and confirm `splitIdx` works identically when `legs` share endpoints (`Route.points` drops leg `i > 0`'s first point).
  - Check `MapOverlays` `LYR_ROUTE_FUTURE` styling (dashed/faded theme color) and confirm `WaypointMap` ignores taps on `futureLeg == true` (`index == -1`).
  - Verify `TripOverlay` displays both **next stop** (hero ETA/distance/time) AND **overall destination** (`Overall · time · dist · ETA · dest`) when `remainingStops.size > 1`, and stays single-row when only 1 destination remains.
  - Check `remainingStops` synchronization in `NavigationSession` when a reroute happens mid-trip after stop 1 is already reached, AND confirm `GuidanceEngine.replaceRoute` clears `stopsReached` (fixed in this branch; keep verifying with regression tests!).
- **Suggested fixes to verify:**
  - Confirm `stopsReached.clear()` in `GuidanceEngine.replaceRoute(...)` prevents skipping stops after a mid-trip reroute (regression test added in `GuidanceEngineTest`).
  - Use a wall-clock `clock` or live-updating ticker for arrival wall-clock time (`arriveNext`, `arriveFinal`) when stopped at a red light (currently recomputes only on state change).
  - **[FIXED on `feat/remaining-features-and-fixes`]** Pass `nextStop` vs `overall` metrics to the **navigation notification** (`NavigationService` `nav_notif_multistop`) and **Android Auto** (`CarHomeScreen` next-stop `TravelEstimate` + `CarMapSurface` future-leg split).
- **Suggested additions:**
  - Show a clickable ETA pill right on each intermediate stop pin on the map (e.g., `"Stop 1 · 6 min"`).
  - Support skipping/removing the next stop mid-trip and (**[FIXED]**) adding a stop mid-trip from the phone `TripOverlay` (`+` button, synced with Android Auto via `tripSync`).
  - Optional ETA share ("Share live ETA / route").

### 7. Live Google-Maps-Style Route Switching (`RouteAlternatives`, `MapOverlays`, `MarkerBitmaps`, `NavigationSession`, `PlannerOverlay`, `TripOverlay`)
- **Audit checks:**
  - Check `RouteAlternatives.calloutPoint` avoids overlapping the primary route, markers, and screen edges.
  - Check `NavigationSession.maybeRefreshAlternatives` cancels properly on trip end/arrival, skips multi-stop trips safely, avoids flooding FOSSGIS Valhalla demo server (rate limit & offline handling), and doesn't lose `RouteAttributes` or reset `heatLevel`.
  - Check `MarkerBitmaps.routeCallout` bitmap recycling/removal (`calloutImages` cache cleanup on route updates) and legibility on light themes (Frontier parchment) vs dark themes (Tactical, Neon, Retro).
  - Check `onRouteClick` vs `onFeatureClick` tap priority in `WaypointMap` (alternative route tap wins when directly on an alt line/pill).
- **Suggested fixes to verify:**
  - Audit `NavigationSession.switchRoute(index)` when switching to an alternative whose `points` start behind the driver — ensure `GuidanceEngine` snaps cleanly without announcing `DEPART` or false `OFF_ROUTE`.
  - Guard `valhalla.route` calls in background refresh against running over metered/roaming or when offline (`isOnline`).
  - Surface "Avoid tolls / highways / ferries" routing options in `PlannerOverlay`.
- **Suggested additions:**
  - Animated route transition highlight on switch + brief voice confirmation clip (optional `"Switching route."`).
  - Show route comparison tags (`Fastest`, `Shortest`, `Least traffic` when traffic data is active, `No tolls`).

### 8. Turn-by-Turn Navigation, Speed Limits, Lane Guidance, Heat Meter, Chatter & Clean Record (`GuidanceEngine`, `ValhallaClient`, `HybridRouter`, `OnDeviceRouter`, `HeatMeter`, `TripTracker`, `VoiceDirector`)
- **Audit checks:**
  - Audit `ValhallaClient.traceAttributesRequestJson` and `parseTraceAttributes` against real `valhalla-mobile` 0.6.6 `traceAttributesRaw` JSON output on a real route (especially `turn_lanes`, `max_speed`, `speed_limit`, and shape index alignment!).
  - Check `GuidanceEngine.resolveLanes` active-lane heuristic when Valhalla omits `active` flags on complex multi-exit roundabouts or highway forks.
  - Audit `SpeedLimitSign` unit conversion (`km/h` ↔ `mph`, rounded to nearest 5 mph for US/UK imperial signs if desired) and visual prominence on both standard trip and HUD.
  - Audit `HeatMeter` cooling/rising edge cases (GPS jumps, tunnels with `speedLimitKmh == null`, paused at traffic lights, trip end/restart).
  - Audit `Achievement.CLEAN_RECORD` (cannot unlock falsely when zero speed-limit edges were seen, or when trip < 500 m).
- **Suggested fixes to verify:**
  - Handle missing `speed_limit` by falling back gently (hide sign rather than showing `0` or stale limit from previous road!).
  - Keep `RouteAttributes` refreshed cleanly when `switchRoute` swaps routes or reroutes.
  - Add GPX-trace tests covering real multi-lane turns, speeding → cooling → Clean record denied/granted, and chatter cooldowns.
- **Suggested additions:**
  - Speed-camera / hazard warning support once a reliable open data source is chosen (e.g., OSM `highway=speed_camera` in offline index or region pack!).
  - Optional gentle chime before spoken voice line (matching theme audio style).
  - Voice volume / speech rate / "chatter on/off" / "speeding alerts on/off" toggles in Settings.

### 9. Themes, Day/Night Variants & 7 Original Qwen3-TTS Voice Packs (`core/themes`, `core/voice`, `core/packs`, `packs/*`, `tools/voicegen`, `tools/packs`)
- **Audit checks:**
  - Verify all 7 themes (`tactical`, `street`, `frontier`, `neon`, `blockworld`, `retro`, `fantasy`) load cleanly with SIL OFL fonts + licenses, pass WCAG 4.5:1 UI contrast in `ThemeValidator`, and contain all 10 lexicon keys.
  - Verify all 7 voice packs (`sergeant` built-in + 6 downloadable) validate via `VoicePacksTest`, have `SOURCE.md` containing `"not cloned"`, and have clean Opus 48 kHz mono 32 kbps encoding.
  - Audit the **11 soft QA flags** reported in `IMPLEMENTATION_REPORT.md` (5 clips 0.1–0.3 s over 4.5 s, 6 Whisper homophone/compound splits: `into`, `off-ram`, `straight away`, 3× `Right word`).
  - Check `tools/packs/build_packs.py` reproducibility, version monotonicity (`git rev-list --count`), and SHA-256 verification in `:core:packs`.
- **Suggested fixes to verify:**
  - Run a human blind-listen check of `sergeant`, `hustler`, `outlaw`, `netrunner`, `builder`, `arcade`, `sage` (and re-run `--only` for any line that sounds clipped/slow, especially `sage` `"Rightward"` and `outlaw` 4.6–4.8 s clips).
  - Add explicit `preview.ogg` / voice sample clip selection in `VoicesScreen` (confirm tapping play plays a crisp representative line, not an arbitrary distance clip).
  - **[FIXED on `feat/remaining-features-and-fixes`]** Verify `VoicePacksTest` also checks no stray non-`.ogg` files or `.partial` dirs exist inside `assets/voices` or `packs/voices` (`packsContainOnlyCleanOggClips`).
- **Suggested additions:**
  - Theme-specific subtle UI sound effects (`ui_click.ogg`, `objective_complete.ogg`, `reroute.ogg`, `stop_reached.ogg`).
  - Custom player arrow shapes per theme (e.g., voxel cube arrow for Blockworld, pixel ship for Retro, brass compass arrow for Frontier/Fantasy).
  - Theme preview thumbnails (`preview.png`) in `WorldPickerScreen` / `More worlds`.

### 10. Offline Routing & Offline Maps (`:core:routing`, `:core:map`, `OfflineMapsScreen`, `tools/routing`)
- **Audit checks:**
  - Verify `RoutingAreaInstaller` closes `VerifiedParts` in `finally`, verifies per-part and unpacked-tar SHA-256, checks free space, and swaps atomically.
  - **[FIXED on `feat/remaining-features-and-fixes`]** Check `HybridRouter` bounding-box matching (now checks first, midpoint, and last points in `attributes(route)`), on-device error fallback to online, and Valhalla version check test (`tools/routing/tests`).
  - Check MapLibre ambient cache size cap (250 MB) and offline tile download UX (estimate, progress, cancel, delete, error states).
- **Suggested fixes to verify:**
  - Add explicit "Offline-only mode" toggle so users on metered connections can guarantee zero mobile-data map/route/traffic calls.
  - Warn clearly in `OfflineMapsScreen` when a user downloads India routing or search data that map tiles are downloaded separately.
- **Suggested additions:**
  - Regional map-tile pack support (PMTiles / MBTiles) so entire states/countries work visually offline without manually panning/downloading small bounding boxes.
  - Background download via `WorkManager` (survives app kill / screen off for the 1.75 GB India routing download!).

### 11. Android Auto & Deep Links (`:car`, `AppCarHost`, `GeoUriParser`, `MainActivity`, `AndroidManifest.xml`)
- **Audit checks:**
  - Verify Car App Library template row limits, action-strip limits (≤ 4 actions, icon-only rules), and driver-distraction constraints on every screen.
  - Verify `WaypointCarSession` handles `ACTION_NAVIGATE` / `ACTION_VIEW` in both `onCreateScreen` and `onNewIntent` (and handles malformed URIs without crashing).
  - Verify `GeoUriParser` covers `geo:lat,lon`, `geo:lat,lon?q=...`, `geo:0,0?q=...`, `google.navigation:q=...`, URL-encoded labels, negative coordinates, and rejects invalid/out-of-range coordinates.
  - Verify `AppCarHost` shares trip, mute, world, day/night state, offline search, and traffic cleanly with the phone app.
- **Suggested fixes to verify:**
  - **[FIXED on `feat/remaining-features-and-fixes`]** Pass `nextStop` vs `overall` metrics to `CarHomeScreen` (next-stop `TravelEstimate` + future-leg split in `CarMapSurface`) and forward preview `alternatives` into `startTrip`!
  - **[FIXED on `feat/remaining-features-and-fixes`]** Pass `trafficApiKey` to `CarMapSurface` when live traffic is enabled!
  - Verify `CarMapSurface` handles `onFeatureClick` safely (or intentionally disables it while driving).
  - Test on the Android Auto Desktop Head Unit (DHU) — document real visual checks (map padding, font scale, day/night contrast, rotary/touchpad pan, lane icons).
- **Suggested additions:**
  - Voice search / "Add fuel stop" shortcut button on `CarHomeScreen`.
  - Instrument cluster / secondary display verification.

### 12. Performance, Reliability, Security, Privacy & Auto-Update (`:core:update`, `:app`, CI workflows)
- **Audit checks:**
  - Verify release APK stays `< 30 MB` (currently **26.57 MB** arm64-v8a; watch `sergeant` + `libvalhalla` growth).
  - Audit `StrictMode` warnings, main-thread disk/network calls, `MutableStateFlow.update` re-entrancy anywhere else in the codebase, and coroutine cancellation hygiene.
  - Verify `:core:update` ignores pre-releases (`packs`, `routing`, `search`), verifies SHA-256, preserves asset names (`app-release.apk`, `update.json`), and never interrupts active navigation.
  - Check all `.github/workflows/*.yml` files (`android.yml`, `routing-tiles.yml`, `packs`, `search-index.yml`) for permissions, caching, secrets handling, and version monotonicity.
- **Suggested fixes to verify:**
  - Confirm `search-index.yml` runs cleanly on `monaco` first, then `india`, checking runner RAM/disk with the new `way()` shop/building extractor!
  - Add `:baselineprofile` + Macrobenchmark startup/frame tests on CI (`pixel_8` emulator profile) to satisfy `SPEC.md` §13.
  - Audit privacy: confirm GPS history/explored cells stay strictly on-device, `USER_AGENT` identifies app cleanly, and optional TomTom key is excluded from logs/crash output and never sent anywhere except `api.tomtom.com`.
- **Suggested additions:**
  - Export/import backup (ZIP/JSON) of saved places, custom names, explored fog-of-war cells, XP, and achievements — zero cloud account needed!
  - Diagnostic debug screen (hidden in Settings → tap Version 7×) showing active router (on-device vs online), loaded packs, traffic tile status/HTTP error code, GPS accuracy, compass state, and Valhalla attributes hit rate.
  - Crash-safe local log ring buffer for field-drive debugging without `adb`.

---

## Required Audit Output Format

1. **Executive Summary** — overall readiness for replacing Google Maps (by category: Navigation, Map Detail & Search, Multi-Stop, Live Traffic, Themes & Voices, Offline, Android Auto, Reliability/Perf).
2. **Findings Table** — Severity (`P0`–`P3`), Feature Area, File:Line, Issue/Gap, Evidence (code/test/log), Concrete Fix.
3. **Top 10 Quick Wins** — highest-impact fixes & additions ranked by value / effort.
4. **Google-Maps-Replacement Gap Matrix** — Done / Partial / Missing / Needs External Key or Service.
5. **Verification Executed vs Not Executed** — exact commands, pass/fail/skip counts, and honest list of device/car/CI checks still needed.
```
