# What's left

Snapshot of open work as of 2026-12-22 (`feat/remaining-features-and-fixes` pushed to GitHub with all buildable features and full-repo audit fixes complete; latest release on `main` is v0.1.17). PROGRESS.md stays the running log; this file is the short list. Update both when an item is done.

## Needs the owner

These need a real phone, a car, GitHub Actions, or the owner's accounts.

1. **Review CI & merge on GitHub** (when ready)
   - [ ] Confirm `.github/workflows/android.yml` passes on `feat/remaining-features-and-fixes`
   - [ ] Review and merge `feat/remaining-features-and-fixes` to `main` (triggers CI emulator tests, pack publishing for 4 new themes + 6 Qwen3-TTS voices, and the new release APK)
   - [ ] Run `.github/workflows/search-index.yml` on GitHub to build and publish the India `WPSI1` offline search index to the `search` pre-release (watch runner RAM with `way()` extraction; consider `idx="sparse_file_array"` if it OOMs)
2. **Try it on a real phone and in the car** (nothing below has been checked outside JVM/Robolectric tests yet)
   - [ ] Multi-stop trips: drag handles to reorder stops, check next-stop (solid line + hero ETA) vs overall (dashed continuation + overall summary) metrics, mid-trip `+` Add stop button, phone ↔ car stop sync, multi-stop notification text, and mid-trip reroute after stop 1
   - [ ] Shops & buildings: minimal shop names at z15+ (disjoint from `poi-minor`), house numbers at z16+, tap a shop/POI on the map to open `PlaceSheet` / add a stop
   - [ ] Live traffic: paste a free TomTom API key in Settings → Traffic API key, toggle Live traffic on the map, verify theme-matched colors, dark `wp-traffic-casing` contrast on green maps (Tactical Ops, Blockworld), and the 4-swatch legend pill
   - [ ] India offline routing + offline search (incl. quick category buttons: Fuel, Cafe, Restaurant, Pharmacy, ATM, Parking) in airplane mode
   - [ ] Surrounding map labels across zoom levels and Auto / Day / Night appearance switching (including GPS-fix `SunTimes` re-evaluation)
   - [ ] Live route switching (tapping an alternative route line / callout pill on the map, or the faster-route `Switch` banner)
   - [ ] Speed limits, lane guidance, heat meter, chatter on long straights, and Clean record achievement
   - [ ] Downloadable worlds (Neon Grid, Blockworld, Retro 8-bit, Fantasy Realm) and all 7 Qwen3-TTS voices (Sergeant, Hustler, Outlaw, Netrunner, Builder, Arcade, Sage)
   - [ ] `geo:` and `google.navigation:` links on the phone and voice "navigate to" intents on Android Auto
   - [ ] New launcher logo and monochrome notification/themed icon
   - [ ] Player arrow turns with the phone while standing still
   - [ ] Android Auto in the car: enable **Unknown sources** in Android Auto's developer settings (tap the version number about 10 times), then map with live traffic, multi-stop leg split + next-stop `TravelEstimate`, search, add stop, preview-to-trip alternatives + route switching, turn card with lanes, voice through car speakers, End
   - [ ] Update from one release to the next installs cleanly
3. **Optional: Oracle instance access.** Restore SSH if an online Valhalla server is wanted as well. Offline routing does not need it.
4. **Optional: blind listening review.** Listen to all 7 Qwen3-TTS voices (and compare with the previous Kokoro packs if desired). The 11 soft QA flags (5 clips 0.1–0.3 s over 4.5 s; 6 Whisper homophone/compound splits) are listed in `IMPLEMENTATION_REPORT.md`.

## Optional engineering follow-ups

| Item | Notes |
|------|-------|
| Cross-bucket offline category search (`WPSI2`) | `OfflinePlaceIndex` now matches `category` within the 2-char prefix bucket (`MAX_SCAN_LINES = 8_000`), so `"pharmacy"` finds `"PharmaCare"` but not `"Apollo Medical"`. Full category lookup needs a `WPSI2` category index. |
| Global `AppUiState.message` consumer | `MainViewModel.setTrafficEnabled` sets `state.message`, while `BrowseOverlay` already displays a persistent `WpBanner`; adding a global snackbar/banner consumer in `WaypointRoot` ensures messages on other screens are never dropped. |
| Dynamic drag row heights & edge auto-scroll | `PlannerOverlay` uses a fixed `48.dp` `rowPitchPx` estimate (`PlannerOverlay.kt:96`); measuring real row heights via `onGloballyPositioned` + drag-edge auto-scroll prevents drift at large font scales. |
| Stop optimization & route avoid options | One-tap `"Optimize stop order"` for 3+ stops and avoid toggles (tolls / highways / ferries) in `PlannerOverlay`. |
| Traffic incidents & traffic-aware ETAs | TomTom vector flow tiles are integrated; closures/accidents and traffic-weighted routing ETAs require additional TomTom/commercial API endpoints/keys. |
| Arrival wall-clock ticker | `TripOverlay` arrival times (`arriveNext`, `arriveFinal`) currently refresh on guidance updates rather than on a 1-min ticker when stopped. |
| Full-India `build_index.py` RAM benchmark | Verify GitHub Actions runner RAM with `locations=True` on India `.osm.pbf`; switch to `idx="sparse_file_array"` if needed. |
| Deprecation cleanup | Non-blocking warnings: `MapLibreMap.setPadding`, `MessageTemplate.Builder.setHeaderAction`, `createComposeRule`, and `NavigationSessionTest` `ExperimentalCoroutinesApi` opt-in. |
| Baseline profile + Macrobenchmark | Could not run locally because no Android AVD emulator is installed on Windows. Can be added as a CI job on the `pixel_8` profile (SPEC.md §13). |
| Speed-camera warnings | Speed limits, lane guidance, heat meter, and Clean record are built; speed-camera POIs still need a data source decision. |
| Emulator verification | Run `./gradlew connectedDebugAndroidTest` on CI (or after creating a local AVD) for the new features. |

## Later

- **iOS + CarPlay:** needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement.
- **Public transit directions:** none of the current free map, search and routing services provide it.

## Known limits today

- The map picture works offline only for areas downloaded in Settings → Offline maps (the visible area). India routing and search downloads cover routes and place names, not map tiles.
- Android Auto has only been tested with unit tests (`car-app-testing`), not on the Desktop Head Unit or in a car.
- Live map rendering (MapLibre tile labels, route callout tapping, camera follow, day/night switch) cannot be exercised in JVM tests; check on a real phone.
