# Where everything on the site and in the film comes from

| What | Source | License |
|---|---|---|
| Streets, water, parks, trees along roads, place names (`static/data/delhi.*`) | © OpenStreetMap contributors | ODbL 1.0 |
| Building outlines and heights | Overture Maps Foundation (OpenStreetMap, Google Open Buildings, Microsoft) | ODbL 1.0 |
| Place badges (`static/data/icons.png`) | Maki by Mapbox | CC0 |
| Map in the phone clips | The app's own map styles; tiles OpenFreeMap, schema OpenMapTiles; data © OpenStreetMap contributors | ODbL 1.0, BSD/CC-BY |
| Display fonts (`static/fonts/`) | The app's world fonts, subsets of Google Fonts; see the font notes in each world's pack | SIL OFL 1.1 |
| Satoshi | Indian Type Foundry through Fontshare, fetched at build time | ITF Free Font License (not in the repository) |
| Voices | The app's own characters; see `SOURCE.md` in each voice pack. None is a clone of anyone | Own recordings, made with ElevenLabs |
| Music and sound effects | Synthesised by `film/score.py`, no samples | Own work |
| 3D city, phone and car models, India Gate, signs, icons | Written for this site | Own work |
| three.js | three.js authors | MIT |
| QR code | qrcode-generator, used at build time | MIT |

What is real and what is drawn:

- **Phone screens:** the app's real screens, taken from its tests, over the app's real map styles moved along a route in a browser. They are not filmed from a phone.
- **Car screen:** the app itself, drawing at 1280 × 720 on an Android emulator. The turn card that Android Auto adds is not in the picture.
- **3D city:** drawn for the site and the film. The app does not look like this; its map is in the phone and car pictures.
- Building heights that no source knows are estimated.
