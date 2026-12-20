# Waypoint

A personal Android GPS app that makes the real world look and sound like an open-world video game map:
game-style map themes, a player arrow, waypoint routes, character voices for turn-by-turn guidance,
fog of war, XP and achievements, and Android Auto support.

**Status:** pre-development. See [PROGRESS.md](PROGRESS.md) for where things stand, [SPEC.md](SPEC.md) for the product and technical spec, and [DESIGN.md](DESIGN.md) for the visual design.

## Planned features
- Real map (OpenStreetMap data) with switchable original themes: Street City, Frontier, Neon Grid, Blockworld, Retro 8-bit, Tactical Ops, Fantasy Realm
- Search, routes for driving / walking / cycling, saved places
- Wording follows the theme: saved places become Waypoints, Hideouts or Save Points; "You have arrived" becomes "Objective complete" or "Bounty claimed". Character voices use the same words.
- Turn-by-turn navigation with performed character voices (pre-rendered, not robotic)
- Game layer: objective-complete arrivals, fog of war, XP, achievements, heat meter, missions
- Android Auto
- Auto-update from GitHub Releases
- New themes and voices are drop-in packs

## Install (once the first release exists)
1. On your phone, open the repo's **Releases** page and download `app-release.apk` from the latest release.
2. Open it and allow "Install unknown apps" for your browser or file manager when Android asks.
3. After that the app updates itself: when a new release appears it shows an update banner, and you confirm the install.

For Android Auto with a sideloaded app: in the Android Auto app settings, tap the version number repeatedly to unlock developer settings, then enable **Unknown sources**.

## Build
CI builds every push (see `.github/workflows/android.yml`). Local build instructions will be added when the Android project is scaffolded.

## Repo layout
```
SPEC.md        product and technical spec (source of truth)
DESIGN.md      visual design summary and link to the design canvas
PROGRESS.md    current status, next steps, decisions
AGENTS.md      rules for AI agents and contributors (CLAUDE.md points here)
version.properties   major/minor version; patch comes from CI
.github/workflows/android.yml   build, test, release
```

## Credits
Map data © OpenStreetMap contributors. Tiles by OpenFreeMap.
