# What's left

Snapshot of open work as of 2026-12-21 (latest release v0.1.17). PROGRESS.md stays the running log; this file
is the short list. Update both when an item is done.

## Needs the owner

These need a real phone, a car or the owner's accounts.

1. **Try it on a real phone and in the car** (nothing below has been checked outside tests and the emulator yet)
   - [ ] India offline routing: Settings → Offline maps → Offline routing → India (1.75 GB download, 4.5 GB on the phone, ~4.7 GB free needed), then plan a route in airplane mode
   - [ ] Voice downloads: Outlaw and Hustler from Settings → Voice → More voices, or by picking their world
   - [ ] Guidance timing, rerouting and arrival on a real drive
   - [ ] Player arrow turns with the phone while standing still
   - [ ] Android Auto in the car: enable **Unknown sources** in Android Auto's developer settings (tap the version number about 10 times), then map, search, route, turn card, voice through the car speakers, End
   - [ ] Update from one release to the next installs cleanly
2. **Optional: Oracle instance access.** Restore SSH (serial console, see the steps in the chat) if an online Valhalla server is wanted as well. Offline routing does not need it.
3. **Optional: voice choice.** Blind-listen to more expressive voice models against Kokoro and pick one (SPEC.md §6.4).

## Build work

| # | Item | Notes |
|---|------|-------|
| 1 | **Speed limits + lane guidance** | The routing engine on the phone can look these up offline from the downloaded India data, so no server is needed. Unlocks the deferred game features: heat meter, speed-camera warnings, "Clean record" achievement (SPEC.md Phase 2b). |
| 2 | **Offline search for India** | Last Phase 3 item. Search by name offline today only finds saved and recent places. Needs a place index per region, downloaded like the routing tiles. |
| 3 | **Four more worlds** | Neon Grid, Blockworld, Retro 8-bit, Fantasy Realm (promised in README) as downloadable theme packs, each with its own original character voice. |
| 4 | Day/night map styles | A second generated style per world, switched at sunset. |
| 5 | Character chatter | Short lines on long straights; needs new `chatter` lines in every voice pack. |
| 6 | Android Auto extras | "Navigate to" from Google Assistant and other apps (also `geo:` map links on the phone); adding stops in the car. |
| 7 | Performance pass | Baseline profile and macrobenchmark startup/frame tests (SPEC.md §13). |
| 8 | Better voices | Try expressive open-source models (Chatterbox and newer) against Kokoro; regenerate packs if they win. |

Suggested order: 1 → 2 → 3, then the rest.

## Later

- **iOS + CarPlay:** needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement.
- **Public transit directions:** none of the current free map, search and routing services provide it.

## Known limits today

- The map picture works offline only for areas downloaded in Settings → Offline maps (the visible area). The India routing download covers routes, not map tiles.
- Lane guidance and speed limits are not shown yet (item 1).
- Android Auto has only been tested with unit tests, not on the Desktop Head Unit or in a car.
