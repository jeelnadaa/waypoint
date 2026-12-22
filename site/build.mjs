// Builds the site into dist/. `npx wrangler deploy` runs this by itself.
import { build } from 'esbuild';
import { createHash } from 'node:crypto';
import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { page, home, download, lost, REPO } from './pages.mjs';

const at = (p) => fileURLToPath(new URL(p, import.meta.url));
const worlds = JSON.parse(readFileSync(at('src/data/worlds.json'), 'utf8'));
const dist = at('dist');
rmSync(dist, { recursive: true, force: true });
mkdirSync(dist, { recursive: true });

// ---- Satoshi: its license lets a site use it but not a repository hold it, so every build fetches it.
let satoshi = '';
for (const weight of [500, 700]) {
  const file = at(`static/fonts/satoshi-${weight}.woff2`);
  if (!existsSync(file)) {
    try {
      const css = await (await fetch(`https://api.fontshare.com/v2/css?f[]=satoshi@${weight}&display=swap`, { headers: { 'user-agent': 'Mozilla/5.0 Chrome/140' } })).text();
      const url = css.match(/url\(['"]?([^'")]+\.woff2)/)[1];
      writeFileSync(file, Buffer.from(await (await fetch(url.startsWith('//') ? `https:${url}` : url)).arrayBuffer()));
    } catch (e) { console.warn(`Satoshi ${weight} could not be fetched (${e.message}); the page falls back to the system font.`); continue; }
  }
  satoshi += `@font-face{font-family:Satoshi;font-weight:${weight};font-display:swap;src:url(/fonts/satoshi-${weight}.woff2) format("woff2")}\n`;
}
cpSync(at('static'), dist, { recursive: true });
writeFileSync(at('worker/sizes.json'), JSON.stringify(Object.fromEntries(readdirSync(at('static/media')).filter((f) => f.startsWith('film-')).map((f) => [`/media/${f}`, statSync(at(`static/media/${f}`)).size]))));

// ---- the worlds as CSS: the same colours the app uses, with readable variants worked out here
const rgb = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
const lum = (h) => rgb(h).map((v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }).reduce((s, v, i) => s + v * [0.2126, 0.7152, 0.0722][i], 0);
const contrast = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
const blend = (a, b, k) => `#${rgb(a).map((v, i) => Math.round(v + (rgb(b)[i] - v) * k).toString(16).padStart(2, '0')).join('')}`;
const readable = (c, on, toward, min) => { let k = 0, r = c; while (contrast(r, on) < min && k < 1) r = blend(c, toward, (k += 0.05)); return r; };
let vars = satoshi;
for (const w of worlds) {
  const u = w.ui, land = w.map.land.slice(0, 7), ink = lum(land) > 0.3 ? '#14110d' : '#ffffff';
  vars += `@font-face{font-family:"wp-${w.id}";font-display:swap;src:url(/fonts/${w.id}.woff2) format("woff2")}\n`;
  const v = {
    display: `"wp-${w.id}"`, fs: w.displayScale ?? 1, em: w.line_em, r: u.radius, land, surface: u.surface, surface2: u.surface2, on: u.onSurface,
    'on-dim': readable(u.onSurfaceDim, u.surface, u.onSurface, 4.6), accent: u.accent,
    'on-accent': contrast(u.onAccent, u.accent) >= 4.5 ? u.onAccent : contrast('#111111', u.accent) > contrast('#ffffff', u.accent) ? '#111111' : '#ffffff',
    'accent-text': readable(u.accent, u.surface, u.onSurface, 4.6), line: u.line, border: u.border, title: readable(w.map.route.slice(0, 7), land, ink, 5.2),
  };
  vars += `[data-world=${w.id}]{${Object.entries(v).map(([k, x]) => `--${k}:${x}`).join(';')}}\n`;
}
const css = (await build({ stdin: { contents: vars + readFileSync(at('src/site/style.css'), 'utf8'), loader: 'css' }, minify: true, write: false, external: ['/fonts/*'], bundle: true })).outputFiles[0].text;

// ---- scripts: a small one for the page, a big one for the city that loads afterwards
const js = await build({ entryPoints: { page: at('src/site/main.js') }, bundle: true, splitting: true, format: 'esm', minify: true, outdir: at('dist/js'), entryNames: '[name]-[hash]', chunkNames: '[name]-[hash]', target: 'es2022', metafile: true });
const main = Object.entries(js.metafile.outputs).find(([, o]) => o.entryPoint?.endsWith('main.js'))[0].split('/').pop();

// Before the first paint: the world from the link or the last visit.
const early = `(()=>{const W=${JSON.stringify(Object.fromEntries(worlds.map((w) => [w.id, [w.ui.corners, w.ui.dark ? 1 : 0]])))},d=document.documentElement;let w=new URLSearchParams(location.search).get('world');try{w??=localStorage.world}catch{}if(W[w]){d.dataset.world=w;d.dataset.corners=W[w][0];d.toggleAttribute('data-light',!W[w][1])}})()`;
const hash = (s) => `'sha256-${createHash('sha256').update(s).digest('base64')}'`;
const o = { worlds, css, main, early };
mkdirSync(at('dist/download'), { recursive: true });
writeFileSync(at('dist/index.html'), page({ ...o, ...home(o) }));
writeFileSync(at('dist/download/index.html'), page({ ...o, ...await download(o) }));
writeFileSync(at('dist/404.html'), page({ ...o, ...lost(o) }));

const csp = `default-src 'none'; script-src 'self' ${hash(early)}; style-src 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self'; font-src 'self'; connect-src 'self' https://api.github.com; manifest-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`;
writeFileSync(at('dist/_headers'), `/*
  Content-Security-Policy: ${csp}
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
  Permissions-Policy: camera=(), microphone=(), geolocation=()
/js/*
  Cache-Control: public, max-age=31536000, immutable
/fonts/*
  Cache-Control: public, max-age=2592000
/media/*
  Cache-Control: public, max-age=86400
/voices/*
  Cache-Control: public, max-age=604800
/data/*
  Cache-Control: public, max-age=86400
`);
writeFileSync(at('dist/robots.txt'), 'User-agent: *\nAllow: /\n');
const big = readdirSync(at('dist/js')).map((f) => `${f} ${Math.round(readFileSync(at(`dist/js/${f}`)).length / 1024)} KB`);
console.log(`Built dist/ for ${REPO}: index.html ${Math.round(readFileSync(at('dist/index.html')).length / 1024)} KB, ${big.join(', ')}`);
