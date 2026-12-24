# Waypoint

A personal Android GPS app that makes the real world look and sound like an open-world video game map: eleven worlds, each with its own map, shapes, words and voice, on top of a complete everyday navigation app.

Current state: [PROGRESS.md](PROGRESS.md). What is left: [REMAINING.md](REMAINING.md).

## Features

**The map**
- Eleven original worlds, by day and by night. Built in: **Tactical Ops**, **Street City**, **Frontier**. Downloadable: **Neon Grid**, **Blockworld**, **Retro 8-bit**, **Fantasy Realm**, **Ashlands** (after the end), **Ink Blade** (brush and paper), **Deep Orbit** (starship chart), **Black Tide** (pirate sea chart).
- Nearly every building in India, including the ones OpenStreetMap does not have, also while navigating and offline.
- Names are readable in every world, day and night: automatic tests check the contrast of all of them.
- Shops, restaurants, stations, temples, ATMs and about 80 other kinds of place, each with its own badge; 3D buildings, terrain shading, land use, metro lines, one-way arrows, house numbers.
- Every world has its own badge shape, player arrow, panel corners, route line and wording ("Saved places" are Hideouts in Frontier, Waypoints in Tactical Ops).
- Tap anything on the map to open its page: opening hours, call, website, directions, save, share.

**Search**
- Download a region (India) and every shop, street and locality is searchable instantly, also offline, in English or Hindi. PIN codes too. Online search adds the rest of the world.
- Search by kind the way you say it ("fuel station near me", "atm in Palasia", "puncture shop") or tap a category. Results appear as pins and a list with distance, open or closed, and one-tap directions; filter by "Open now".
- Add a stop by kind and see only what lies ahead on your route, in driving order.
- Share a place from WhatsApp or Google Maps to Waypoint, or paste a map link, coordinates or a Plus Code. To open map links directly, allow them under Android's app info → Open by default.
- Speak instead of typing. Your parked car is remembered after a drive.

**Navigation**
- By car, motorbike, bicycle or on foot, each with realistic times for Indian roads. By car and motorbike they know the usual traffic of the hour and learn from your own trips (on the phone only); all follow your pace on the way. Up to 8 stops (drag to reorder), avoid tolls, highways or ferries. Start anywhere, not only where you are.
- "Distance" on any place page: by road and in a straight line to any other place.
- Change a running trip: tap the destination to move, remove or add stops. A trip that was cut short can be continued.
- The next turn stays on screen in a small window when you open another app. Long-press the app icon for home, work, the parked car or fuel.
- Alternatives on the map with the time they save or cost from where you are; tap one to take it, also while driving.
- Drives on the road you are really on: with downloaded roads the app tells the two sides of a divided road and a service lane apart, notices the wrong side, and has a new route within seconds.
- Guidance goes on in tunnels and where the GPS drops out for a moment.
- In a vehicle the arrow points the way you drive, however the phone lies; on foot it turns with the phone.
- Lane guidance, speed limits, roundabout exits, an arrow painted on the road at the next turn, a camera that adapts to speed.
- Position off or arrow pointing the wrong way? **Recalibrate position** (World button or Settings) starts GPS and compass again; most of the time the app corrects itself.
- Offline routing on the phone for downloaded regions.
- **World button, with or without a trip:** change world, voice, day/night, traffic or satellite without interrupting guidance. Settings has the same choices, and both always agree. Worlds and voices you do not have yet are downloaded from there with one tap.
- **Live traffic** (optional): ETAs and routes with real traffic, jams on your routes only, not on every street around them, accidents, closures and roadworks, satellite photos. Needs your own free TomTom key: create one at <https://developer.tomtom.com>, then Settings → Traffic and satellite key. It stays on the phone. The free plan is enough for hours of driving every day.

**Voices**
- Eleven original characters, one per world: Sergeant, Hustler, Outlaw, Netrunner, Builder, Arcade, Sage, Scavenger, Sword Master, Shipmind, Captain. Ten are designed from a written description with ElevenLabs, Sage uses one of its stock voices; none is a clone of anyone. The voice follows the world unless you pick one.

**Android Auto**
- The same themed map, search, saved places, route choice with traffic delays, lanes, turn cards and voice in the car. Phone and car share one trip.
- Change world, voice, day or night, the stops ahead or the way in the middle of a trip, from the car's own menu. One button shows every way with its time and distance. The pictures on the buttons and the main button take the colours of your world; their shape is Android Auto's own. The map fits small and wide car screens. One-tap searches for fuel, food, cash and parking while driving. Speed and speed limit on the map. An interrupted trip can be continued.

**Game layer** (optional): fog of war, XP and ranks, achievements, mission checklist, heat meter.

Not included, because no open data exists for it: reviews, photos of places, live busyness, Street View, public-transport times.

## Install
1. On your phone, open the repo's **Releases** page and download `app-release.apk` from the latest release.
2. Open it and allow "Install unknown apps" when Android asks.
3. After that the app updates itself: it shows a banner when a new release appears, and you confirm the install.
4. For full offline use: Settings → Offline maps → **All of India** → Download everything: map, buildings, roads and places (several GB, use Wi-Fi). Each part can also be downloaded on its own. GitHub rebuilds the data by itself (map, roads and places about every two weeks, buildings every three months), and the app installs newer data by itself on Wi-Fi while the phone charges. The switch is in Settings; who does not want to wait uses the **Update** buttons on the same screen.
5. Backup: the saved places screen can save them to a file, and bring in "Saved Places.json" from Google Takeout.

**Android Auto:** Google asks that navigation apps are installed by Google Play. Some car screens show the normal app anyway, so try that first. [docs/ANDROID-AUTO.md](docs/ANDROID-AUTO.md) explains both ways step by step (the second with the `waypoint-play.aab` of each release), how to get Waypoint into the split layout, and how to try it on a PC without a car.

## Build and test
Requirements: JDK 21, Android SDK with platform 37.1, NDK `30.0.16248370`, Python 3.

```powershell
./gradlew assembleDebug                       # debug APK
./gradlew lint testDebugUnitTest assembleRelease   # what CI runs, every module
./gradlew :app:recordRoborazziDebug           # re-record screenshots (app/src/test/screenshots)
./gradlew :app:connectedDebugAndroidTest      # device tests
tools\ci\local_tests.ps1                     # the same on this PC's emulator, with internet (-Tests CarMapOpensTest for one)
python tools/themegen/generate.py             # regenerate map styles and badges (--check to verify; needs resvg-py, pillow)
python tools/packs/build_packs.py             # pack zips + packs.json
pytest tools/places/tests tools/refresh/tests tools/packs/tests tools/routing/tests tools/voicegen/tests
```

On Windows, run Gradle from PowerShell. The first build downloads the Satoshi font from Fontshare (license: never commit it).

CI builds every push. Pushes to `main` publish a release that installed apps update to. To see the app on the emulator before a release, run **Android CI** by hand on a branch and open its `emulator-screenshots` artifact.

**Testing on this PC:** `tools\ci\local_tests.ps1` starts a Pixel 8 emulator, gives it internet, runs the emulator tests and stops it again. It needs the SDK packages `emulator` and `system-images/android-35/google_apis/x86_64` and an emulator made once with `avdmanager create avd -n waypoint_pixel_8 -k "system-images;android-35;google_apis;x86_64" -d pixel_8`.

The start-up profile in `app/src/release/generated/baselineProfiles` tells phones which code to prepare. Record it again with the workflow **Baseline profile** when the start or the map screen changes a lot, and commit its artifact.

To run the search tests against a real places file, set `WAYPOINT_PLACES_DB` to its path (Delhi), or `WAYPOINT_TOWN_DB` and `WAYPOINT_PLACES_CASES` for any other town (see `RealPlacesTest`).

## Voices
```powershell
cd tools/voicegen
# ELEVENLABS_API_KEY must be set as a user environment variable; 600 to 1,300 credits per character
$env:ELEVENLABS_MODEL = "eleven_v4_turbo"   # half the credits
python -m voicegen build outlaw --model elevenlabs --takes 2 --batch-size 64
python -m voicegen build outlaw --model elevenlabs --only "arrive/now#0"   # redo one line
```

## Repo layout
```
SPEC.md          product and technical spec (source of truth)
DESIGN.md        visual design summary
app/             Android app: screens, view models, built-in worlds, Sergeant voice
core/            model, designsystem, themes, map, location, search, nav, routing, data, update, voice, packs
feature/game     explored ground, XP, heat meter, achievements
car/             Android Auto
packs/           downloadable worlds and voices
tools/themegen   map styles and badge sheets for every world
tools/places     places database per region (places.yml)
tools/refresh    starts the data builds that are due, every day (data-refresh.yml)
tools/basemap    base map of a whole country (basemap.yml)
tools/buildings  buildings OpenStreetMap does not have (buildings.yml)
tools/routing    offline routing tiles per region (routing-tiles.yml)
tools/packs      pack zips
tools/voicegen   character voices
tools/ci         emulator test run with internet access, on GitHub and on this PC
baselineprofile  records the start-up profile (baseline-profile.yml)
site/            landing page, download page and film (Cloudflare; see site/README.md)
version.properties   major/minor version; the patch number comes from CI
```

## Credits
Map data © OpenStreetMap contributors (ODbL). Places also from the Overture Maps Foundation (CDLA-Permissive-2.0) and Foursquare OS Places (Apache-2.0). Extra buildings: Google Open Buildings and Microsoft, through Overture Maps (ODbL). Tiles by OpenFreeMap, schema by OpenMapTiles. Terrain: Mapzen / AWS Open Data. Badges from Maki and Temaki (CC0). Routing by Valhalla (FOSSGIS). Search by Photon, place details by Nominatim. Traffic and satellite by TomTom; usual traffic by hour after averages from the TomTom Traffic Index. City positions and sizes from Natural Earth (public domain). Satoshi by Indian Type Foundry. Display fonts under the SIL Open Font License. Voices made with ElevenLabs.
