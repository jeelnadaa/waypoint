# What's left

Short list of open work as of 2026-12-22. [PROGRESS.md](PROGRESS.md) is the running log. Update both when an item is done.

## Needs the owner

1. **TomTom key** (free, no card): create one at <https://developer.tomtom.com>, paste it in Settings → Traffic and satellite key. Until then there is no live traffic and no satellite view.
2. **Download on Wi-Fi:** Settings → Offline maps → Places (India) and Offline routing (India).
3. **Try it on a real phone and in the car.** The emulator in CI covers the main path; these need the real thing:
   - [ ] A drive at speed: the arrow glides, and it reroutes only when you really leave the route
   - [ ] Traffic with a key: colours, jams on the route, ETA, incidents, satellite
   - [ ] The seven new voices, through the phone and the car speakers
   - [ ] India search and routing in airplane mode
   - [ ] Android Auto in the car (enable **Unknown sources** in its developer settings first)
   - [ ] Share a place from Google Maps or WhatsApp to Waypoint, the microphone in search, and the parked car after a drive
   - [ ] Compass arrow while standing still; battery use on a long drive
   - [ ] Updating from one release to the next
4. **Optional: Oracle instance access.** Only useful for an online routing server of our own.

## Engineering, when wanted

| Item | Notes |
|------|-------|
| Places for more countries | Add a region to `tools/routing/regions.json`, run `places.yml` and `routing-tiles.yml` |
| Speed-camera warnings | OpenStreetMap has few in India; needs a decision on the data source |
| Satellite and layers in the car | The car follows the phone's world; it has no layers button of its own |
| Imperial voice lines | Packs are metric only; imperial is read by the phone's voice (about 4,000 credits per character) |
| Baseline profile and macrobenchmark | SPEC.md §13; can run on CI's emulator |
| Deprecation cleanup | `MapLibreMap.setPadding`, `MessageTemplate.Builder.setHeaderAction` |

## Later
- **iOS and CarPlay:** needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement.
- **Public transport directions:** no open timetable source for Indian cities is good enough today.

## Known limits
- Reviews, photos of places, live busyness and Street View do not exist as open data. The place page links to the website instead.
- Place data is only as good as Overture and OpenStreetMap: some shops are missing, closed or a little off.
- The drawn map is offline only for areas you downloaded or have looked at.
- The driving side is taken from the mobile network's country, not from the map position.
