# Waypoint: landing page, download page and film

The page is a drive. Scrolling moves an arrow along a real route in New Delhi, from Connaught Place to India Gate, through a 3D city built from open map data. Choosing a world sends a wave through the city, starting where you tap.

## Put it online (Cloudflare)

```powershell
cd site
npm install
npx wrangler login
npx wrangler deploy
```

`wrangler deploy` builds the site by itself (`node build.mjs`) and prints the address. The name (`waypoint`) is in `wrangler.jsonc`; add your own domain in the Cloudflare dashboard under the worker's *Domains & Routes*.

Once the address is known, set it before building so that shared links show their picture everywhere (some apps ignore relative picture addresses):

```powershell
$env:SITE_URL = "https://your-address"; npx wrangler deploy
```

### Or let Cloudflare deploy from GitHub

In the worker's *Settings → Build*:

| Setting | Value |
|---|---|
| Root directory | empty or `site`, both work |
| Build command | empty |
| Deploy command | `npx wrangler deploy` |
| Build variable `SITE_URL` | the site's address, once known |

The worker's name there must be the `name` in `wrangler.jsonc` (`waypoint`).

The `wrangler.jsonc` in the top folder of the repository is for deploys that start there; keep it in step with the one here.

To look at it first: `npx wrangler dev`.

Changing only `site/` does not build or release the Android app.

## What is where

| Path | What |
|---|---|
| `pages.mjs` | All text on the landing page, the download page and the 404 page |
| `build.mjs` | Builds `dist/`: worlds as CSS, readable colours, scripts, security headers |
| `src/site/` | Styles, page behaviour, the drive |
| `src/engine/` | The 3D city, signs, phone and car models; shared with the film |
| `src/data/worlds.json` | Names, colours, corners, words and spoken lines of the eleven worlds, copied from the app's packs by `tools/assets.py` |
| `static/` | City data, fonts, voices, films, pictures |
| `worker/index.js` | Lets the films be played from any point (byte ranges) |
| `film/` | The film: timeline, scenes, score, renderer, encoder ([VIDEO.md](film/VIDEO.md)) |
| `tools/` | Scripts that made the material |

Satoshi is downloaded during the build and never committed (its license forbids it).

## Good to know

- The download button always points at the newest release; the download page asks GitHub which version that is.
- The film files must stay under 25 MiB each, Cloudflare's limit for one file.
- Without a graphics card, with "reduce motion", or with little power, the page shows a still picture or stands still instead of animating. Everything stays readable and usable.
- After a new world or voice in the app: `python tools/assets.py`, then `python tools/stills.py <address>`.
- Sources and licenses: [ATTRIBUTION.md](ATTRIBUTION.md).
