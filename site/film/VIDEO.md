# The film: "Same road. New world."

51 seconds, 1920 × 1080 and 1080 × 1920, 60 frames per second, sound on or off.

**One message:** a real navigation app that turns the way you already drive into the world you choose. **Call to action:** Free for Android, github.com/jeelnadaa/waypoint.

## Bible (chosen by default, no directions were offered: the owner asked for no questions)

- **World:** one real road in New Delhi, one arrow, one take of mind. The city never changes, only what it is made of.
- **Signature device:** the wave. A world begins at the arrow and rolls outwards over streets, sky, letters and even the edge of the phone.
- **Type:** words stand in the city as solid letters, in the font of the world that is passing through. No captions floating over pictures, except what a character says.
- **Camera:** always the driver's intent: behind the arrow, up when the name is told, low at the gate.
- **Sound:** four notes (D A G C), played by whatever instrument the world would own. Everything is synthesised; the characters are the app's own voices.
- **Never:** slide transitions, stock footage, invented numbers or praise, anything from an existing game.

## Timeline (120 beats per minute; `timeline.json`)

| Time | Picture | Said |
|---|---|---|
| 0–2 | A grey city. "Same road." | |
| 2–5 | The first wave: "New world." | Sergeant: Move out. Eyes open. |
| 5–7 | Dusk, close to the arrow: "New rules." | Hustler: Let's roll, homie. |
| 7–9 | Neon: "New voice." | Netrunner: Jack in. I'm in. |
| 9–12 | Straight up: the streets become a map, the name gets letters from four worlds | |
| 12–14 | The app: "Real navigation." | |
| 14–22 | Eight worlds, one second each, each with its word for *destination* | |
| 22–24 | The arrow drives past its turn: "Miss a turn?" | |
| 24–32 | Four characters react | Four rerouting lines |
| 32–34 | "All of India. Offline." | |
| 34–36.5 | "Android Auto." | |
| 36.5–38 | "Free. No ads. No account." | |
| 38–44 | The last straight, a world every second or less, to India Gate | |
| 44–51 | WAYPOINT, where to get it, map credits | Sergeant: Objective complete. |

## Make it again

The scenes are code (`film.js` on top of `../src/engine`), every frame is a pure function of time. Material that is too big for the repository goes into one work folder: `foot/` and `miss/` (`../tools/footage/shoot.py`), `cut/` (`SiteLayers.kt` in the app's tests, then `../tools/layers.py`), `car/` (pictures `tour_15_car_720p` and `tour_16_car_zoomed_out` of the app's emulator run).

```powershell
python film/score.py <work>/audio
python film/render.py <work> <work>/f169 --n 10
python film/render.py <work> <work>/f916 --size 1080x1920 --n 8
python film/encode.py <work>
```

`--n` is the number of moments blended into one frame (motion blur). Frames that were changed later can be rendered with `--from` and `--to` into `c169/` and `c916/`; the encoder prefers those.

Sound: −14 LUFS, true peak below −1 dBTP, voices about 8 dB above the music around them.
