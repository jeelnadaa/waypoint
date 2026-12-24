# What's left

Short list of open work as of 2026-12-24. [PROGRESS.md](PROGRESS.md) is the running log. Update both when an item is done.

## Needs the owner

1. **TomTom key** (free, no card): create one at <https://developer.tomtom.com>, paste it in Settings → Traffic and satellite key. Until then there is no live traffic and no satellite view.
2. **Download on Wi-Fi:** Settings → Offline maps → All of India → Download everything. Later versions come by themselves on Wi-Fi while the phone charges, or with "Update everything" on the same screen. Keep about 10 GB free: the old version stays until the new one is complete.
3. **Try it on a real phone and in the car.** The emulator in CI covers the main path; these need the real thing:
   - [ ] A drive at speed: the arrow glides, and it reroutes only when you really leave the route
   - [ ] The fixes of 2026-12-24 (needs India's roads on the phone): driving on the wrong side or on a service lane is noticed, a missed turn gets a new route within a few seconds, the arrow stays on the road and points the way you drive, the ways button in the car, no wrong "Wrong side of the road?"
   - [ ] Walk up a street and back: the arrow comes back with you and points the way you go; Recalibrate position; are the times for car, bike and walking right?
   - [ ] Traffic with a key: colours, jams on the route, ETA, incidents, satellite
   - [ ] Change the voice in the middle of a trip, also to one that is not the world's own: does the sound stay on?
   - [ ] The voices, through the phone and the car speakers: do they fit their worlds? They were chosen by measurement, not by ear
   - [ ] The small window: start a trip, go to the home screen
   - [ ] Continue a trip after closing the app; shortcuts on the app icon; backup to a file and back
   - [ ] India's map, buildings, search and routing in airplane mode
   - [ ] Android Auto in the car. The app list shows Waypoint (seen by the owner on 2026-12-23). If another car hides it, use [the Google Play way](docs/ANDROID-AUTO.md). Open: does it take Google Maps' place in the split layout, how the cards and lists look there, voice through the speakers, taps on the map. The map is tested at three landscape car screen sizes on the emulator; the cards are drawn by Android Auto itself and were only tested by their content
   - [ ] Share a place from Google Maps or WhatsApp to Waypoint, the microphone in search, and the parked car after a drive
   - [ ] Compass arrow while standing still; battery use on a long drive
   - [ ] Updating from one release to the next
   - [ ] Data that updates by itself overnight: on Wi-Fi, charging, with a newer version out. Some phones stop background work; then allow Waypoint in the battery settings
4. **Web page:** Cloudflare builds it from `main`. Set the build variable `SITE_URL` to its address ([site/README.md](site/README.md)). Watch the film with sound once, and open the page on a real phone.
5. **Optional: Oracle instance access.** Only useful for an online routing server of our own.

## Engineering, when wanted

| Item | Notes |
|------|-------|
| Places for more countries | Add a region to `tools/routing/regions.json`, run `places.yml` and `routing-tiles.yml` |
| Speed-camera warnings | OpenStreetMap has few in India; needs a decision on the data source |
| Layers button in the car | Traffic and satellite follow the phone's switches; world, voice and day/night can be changed in the car |
| Imperial lines for Netrunner, Builder, Arcade, Captain and Sage | They read miles with the phone's voice; about 80 credits each (Sage more), possible from 2027-01-22 |
| The map loads twice when it opens | Streets and houses vanish when the app's own layers are added, then load again (seen on the car's map on the emulator; the phone's map uses the same code). A short blank on a real screen, and lost time |
| Baseline profile and macrobenchmark | SPEC.md §13; can run on CI's emulator |
| Deprecation cleanup | `MapLibreMap.setPadding`, `MessageTemplate.Builder.setHeaderAction` |
| Android Auto for everyone on Google Play | Google's review needs a simulated drive (`onAutoDriveEnabled`), a privacy policy and store pictures |

## Later
- **iOS and CarPlay:** needs a Mac, a paid Apple developer account and Apple's CarPlay navigation entitlement.
- **Public transport directions:** no open timetable source for Indian cities is good enough today.

## Known limits
- Reviews, photos of places, live busyness and Street View do not exist as open data. The place page links to the website instead.
- Place data is only as good as Overture, OpenStreetMap and Foursquare: some shops are missing, closed or a little off, and the ones the sources are unsure of come last in the results. No open list of every registered society or shop was found.
- Areas drawn by hand do not update by themselves: they have a button to download them again.
- Outside India the drawn map is offline only for areas you downloaded or have looked at.
- Heights of the extra buildings are unknown: all are drawn 5 m high.
- Single houses with their numbers are mostly not in open data: long-press and save as Home.
- The driving side is taken from the mobile network's country, not from the map position.
