# What's left

Snapshot of open work as of 2026-12-21 (`feat/remaining-features-and-fixes` has all buildable items complete; latest release on `main` is v0.1.17). PROGRESS.md stays the running log; this file is the short list. Update both when an item is done.

## Needs the owner

These need a real phone, a car, GitHub Actions, or the owner's accounts.

1. **Merge & publish on GitHub** (when ready)
   - [ ] Review and merge `feat/remaining-features-and-fixes` to `main` (triggers CI emulator tests, pack publishing for 4 new themes + 6 Qwen3-TTS voices, and the new release APK)
   - [ ] Run `.github/workflows/search-index.yml` on GitHub to build and publish the India `WPSI1` offline search index to the `search` pre-release
2. **Try it on a real phone and in the car** (nothing below has been checked outside JVM/Robolectric tests yet)
   - [ ] Multi-stop trips: drag handles to reorder stops, check next-stop (solid line + hero ETA) vs overall (dashed continuation + overall summary) metrics, and mid-trip reroute after stop 1
   - [ ] Shops & buildings: minimal shop names at z15+, house numbers at z16+, tap a shop/POI on the map to open `PlaceSheet` / add a stop
   - [ ] Live traffic: paste a free TomTom API key in Settings → Traffic API key, toggle Live traffic on the map, verify colors match each of the 7 worlds and contrast stays readable
   - [ ] India offline routing + offline search in airplane mode
   - [ ] Surrounding map labels across zoom levels and Auto / Day / Night appearance switching
   - [ ] Live route switching (tapping an alternative route line / callout pill on the map, or the faster-route `Switch` banner)
   - [ ] Speed limits, lane guidance, heat meter, chatter on long straights, and Clean record achievement
   - [ ] Downloadable worlds (Neon Grid, Blockworld, Retro 8-bit, Fantasy Realm) and all 7 Qwen3-TTS voices (Sergeant, Hustler, Outlaw, Netrunner, Builder, Arcade, Sage)
   - [ ] `geo:` and `google.navigation:` links on the phone and voice "navigate to" intents on Android Auto
   - [ ] New launcher logo and monochrome notification/themed icon
   - [ ] Player arrow turns with the phone while standing still
   - [ ] Android Auto in the car: enable **Unknown sources** in Android Auto's developer settings (tap the version number about 10 times), then map, search, add stop, route switching, turn card with lanes, voice through car speakers, End
   - [ ] Update from one release to the next installs cleanly
3. **Optional: Oracle instance access.** Restore SSH if an online Valhalla server is wanted as well. Offline routing does not need it.
4. **Optional: blind listening review.** Listen to all 7 Qwen3-TTS voices (and compare with the previous Kokoro packs if desired). The 11 soft QA flags (5 clips 0.1–0.3 s over 4.5 s; 6 Whisper homophone/compound splits) are listed in the report.

## Optional engineering follow-ups

| Item | Notes |
|------|-------|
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
