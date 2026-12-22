# Waypoint — Design

The full visual design lives on the design canvas: **[Waypoint app design](https://claude.ai/artifact/XhwSmmqaoJMiNBsz5HtZwa)** (private to the owner until shared).
This file is the short version for anyone building the app. When the canvas and this file disagree, the canvas wins; update this file.

## What is on the canvas
| Page | Artboards |
|---|---|
| Foundations | Cover, Design system (tokens, type, shape, components, icons), The seven worlds, Themed map component |
| Phone flows | Explore: Choose your world, Home map, Search, Place sheet, Route preview · Navigate: Navigation, Rerouting, Driving HUD, Objective complete, World map · You: Waypoints, Voice picker, Rank, Settings and updates |
| Themes in action | Home and Navigation screens in all seven worlds |
| Android Auto | Navigating, Waypoints list |

Phone flows are drawn in the flagship **Tactical Ops** world. Key flows are clickable in the canvas's Play mode (Home → Search → Place → Route preview → Navigation → Objective complete).

## Principles
1. **Theme the world, not the reading.** Themes own the map, colours, display font, corner style, sounds and words. Body text, numbers and controls stay in Satoshi and stay legible.
2. **A two-second glance.** While driving, one arrow and one number carry the screen. Everything else is smaller and further from the centre.
3. **Every word can change.** UI terms come from the theme lexicon (SPEC.md §5.1); the voice says the same words.
4. **Packs, not code.** Components read tokens only, never a theme id.
5. **No decorative pills or chips.** Use list rows, segmented controls and full-size buttons instead.

## Tokens every theme fills in
`surface`, `surface-2`, `on-surface`, `on-surface-dim`, `accent`, `on-accent`, `line`, `border`, `radius`, `display-font`, plus map colours (`land`, `road-minor`, `road-major`, `highway`, `water`, `park`, `route`, `player`, `fog`) and map flags (grid overlay, scanlines, glow, pixel player, crisp edges).

Flagship (Tactical Ops) values: surface `#0B120E`, surface-2 `#16241C`, on-surface `#E3F5E9`, on-surface-dim `#93B5A0`, accent `#FFB020`, on-accent `#1A1000`, line `#24392C`, radius 8. All seven worlds' values are on the "Design system" and "The seven worlds" boards.

Each world also has its own shapes: panel corners (`ui.corners`), place badges (`map.poiShape`) and player arrow (`map.arrow`), SPEC.md §5. Use `wpShape(...)` for every panel and button, never a fixed rounded corner.

## Type
- Reading layer: **Satoshi** (street names 20/700, body 16/400, labels 14/500, overline 12/700 +8%). Satoshi has no 600 weight: use 500 or 700.
- Satoshi comes from Fontshare under the ITF Free Font License: it may be embedded in the app, but its files must never be committed to this public repo. The build downloads it (`./gradlew fetchFonts`).
- Display layer, per world: Tactical Ops **Chakra Petch** (+ Share Tech Mono for readouts), Street City **Anton**, Frontier **Rye**, Neon Grid **Orbitron**, Blockworld **Silkscreen**, Retro 8-bit **Press Start 2P**, Fantasy Realm **Cinzel**.
- The display fonts are SIL Open Font License fonts. In the app they ship inside each theme pack (`themes/<id>/glyphs` for the map, `res/font` for the UI); never load them from the network at runtime.
- Android Auto cards and lists use the host's font; only the map surface uses theme fonts.

## Player arrow
The arrow points where the phone faces, also when standing still, with a soft heading cone in the theme's player colour; the cone widens when the compass is unsure. Above about 10 km/h it follows the GPS course instead. Details: SPEC.md §4.1.

## Sizes and touch
- 4 dp spacing grid. Touch targets at least 48 dp, at least 56 dp for anything used while driving.
- Floating controls sit 12 dp from screen edges; sheets use 20 dp side padding.
- Maneuver distance uses the display font at 46 sp (Tactical); the street name never uses the display font.

## Android Auto
Only the map surface is drawn by the app (fully themed). Maneuver card, trip estimate, action strips and lists are Car App Library templates: the app controls their text (lexicon), icons and accent colour, not their layout or font, so those use the car's own font rather than Satoshi.
