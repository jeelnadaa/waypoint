// What the pages say. Every claim here is something the app does today (README.md, PROGRESS.md).
import qr from 'qrcode-generator';

export const REPO = 'https://github.com/jeelnadaa/waypoint';
export const APK = `${REPO}/releases/latest/download/app-release.apk`;
const FIRST = 'tactical';

const stroke = (d, extra = '') => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"${extra}>${d}</svg>`;
const I = {
  up: stroke('<path d="M12 20V5M5.5 11.5 12 5l6.5 6.5"/>'),
  down: stroke('<path d="M12 4v11M6.5 10.5 12 16l5.5-5.5M5 20h14"/>'),
  play: '<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M7 4.5v15l12.5-7.5z"/></svg>',
  pause: '<path d="M7 5h3.6v14H7zM13.4 5H17v14h-3.6z"/>',
  sound: stroke('<path d="M4 9.5v5h3.5L12 18.5v-13L7.5 9.5zM15.5 9a4.2 4.2 0 0 1 0 6M18.2 6.5a8 8 0 0 1 0 11"/>'),
  turn: stroke('<path d="M17 20v-7a4 4 0 0 0-4-4H5M9.5 4.5 5 9l4.5 4.5"/>'),
  find: stroke('<circle cx="10.5" cy="10.5" r="6"/><path d="m15 15 5 5"/>'),
  stops: stroke('<circle cx="6" cy="18" r="2.4"/><circle cx="18" cy="6" r="2.4"/><path d="M8.4 18H15a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h6.6" transform="translate(0 1)"/>'),
  clock: stroke('<circle cx="12" cy="12" r="8.2"/><path d="M12 7.5V12l3.2 2"/>'),
  plus: stroke('<path d="M12 5v14M5 12h14"/>'),
};

/** A world's map as a stamp: its own land, water, park, roads, route and arrow. */
const stamp = (w) => { const m = w.map; return `<svg class="map" viewBox="0 0 44 44" aria-hidden="true"><path fill="${m.land}" d="M0 0h44v44H0z"/><path fill="${m.park}" d="M26 0h18v15H26z"/><path fill="${m.water}" d="M0 32c9-4 14 3 18 12H0z"/><path stroke="${m.roadMinor}" stroke-width="2.6" d="M0 13h44M12 0v44" fill="none"/><path stroke="${m.highway}" stroke-width="4" d="M44 27H22" fill="none"/><path stroke="${m.routeCasing}" stroke-width="7" d="M22 44V24q0-6 6-10L42 3" fill="none"/><path stroke="${m.route}" stroke-width="4.4" d="M22 44V24q0-6 6-10L42 3" fill="none"/><path fill="${m.player}" stroke="${m.playerStroke}" stroke-width="1.8" stroke-linejoin="round" d="m22 17 7 15-7-3.6L15 32z"/></svg>`; };

const dial = (worlds) => `<div class="dial sheet" role="region" aria-label="World">
<output aria-live="polite">${worlds[0].name}</output>
<fieldset><legend class="vh">Choose a world for the page</legend>${worlds.map((w) => `<label><input type="radio" name="world" value="${w.id}" aria-label="${w.name}"${w.id === FIRST ? ' checked' : ''}>${stamp(w)}</label>`).join('')}</fieldset>
<button class="icon" id="motion" type="button" aria-pressed="false" aria-label="Pause the motion"><svg class="a" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">${I.pause}</svg><svg class="b" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" hidden><path d="M7 4.5v15l12.5-7.5z"/></svg></button>
</div>
<div class="said sheet" role="status"><i aria-hidden="true">S</i><p><b>Sergeant</b><span></span></p></div>`;

const film = () => `<video class="movie" controls playsinline preload="none" loading="lazy" width="1920" height="1080" poster="/media/film-16x9.webp" aria-label="The Waypoint film, 51 seconds">
<source media="(max-width:760px) and (orientation:portrait)" src="/media/film-9x16.mp4" type="video/mp4">
<source src="/media/film-16x9.mp4" type="video/mp4">
<track kind="captions" src="/media/film.vtt" srclang="en" label="English">
</video>`;

const foot = `<footer>
<div><h2 class="vh">About this page</h2><p>Waypoint is a personal project, open on <a href="${REPO}">GitHub</a>. It is not made by or connected to any game studio or map company.</p></div>
<ul><li><a href="/download/">Download and install</a></li><li><a href="${REPO}/releases">All versions</a></li><li><a href="${REPO}/issues">Report a problem</a></li></ul>
<p class="dim">Map data © <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a> (ODbL). Buildings and places also from the <a href="https://overturemaps.org">Overture Maps Foundation</a>, Google Open Buildings and Microsoft. Place badges: Maki (CC0). The 3D city on this page is drawn for the page from that same data; the phone shows the app's own screens over its own maps, moved along a route in a browser, and the car picture is the app on an Android emulator.</p>
</footer>`;

export function page({ worlds, css, main, early, kind, title, about, body, top, path }) {
  const w = worlds.find((x) => x.id === FIRST);
  return `<!doctype html>
<html lang="en" data-world="${FIRST}" data-corners="${w.ui.corners}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>${title}</title>
<meta name="description" content="${about}">
<meta name="theme-color" content="${w.ui.surface}">
<script>${early}</script>
<link rel="icon" href="/icon.svg" type="image/svg+xml"><link rel="icon" href="/favicon.ico" sizes="32x32"><link rel="apple-touch-icon" href="/icon-180.png"><link rel="manifest" href="/site.webmanifest">
<meta property="og:type" content="website"><meta property="og:title" content="${title}"><meta property="og:description" content="${about}"><meta property="og:image" content="${process.env.SITE_URL?.replace(/\/$/, '') ?? ''}/og.jpg"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630"><meta property="og:image:alt" content="WAYPOINT in large glowing letters across a road through a 3D city"><meta name="twitter:card" content="summary_large_image">
<link rel="preload" href="/fonts/satoshi-500.woff2" as="font" type="font/woff2" crossorigin>
<style>${css}</style>
<script type="module" src="/js/${main}"></script>
</head>
<body data-page="${kind}">
<a class="skip" href="#main">Skip to the content</a>
<img id="still" src="/media/still-${FIRST}.webp" alt="" width="1600" height="900" fetchpriority="high">
<canvas id="city" aria-hidden="true"></canvas>
<header class="top">${top}</header>
<main id="main" tabindex="-1">${body}</main>
${kind === 'lost' ? '' : foot}
${dial(worlds)}
</body>
</html>`;
}

const turn = (href, big, small, icon = I.up) => `<a class="turn sheet" href="${href}"><i>${icon}</i><div><b>${big}</b><span>${small}</span></div></a>`;

export function home({ worlds }) {
  const w = worlds.find((x) => x.id === FIRST), v = w.voice.lines;
  const word = (k, label) => `<div><dt>${label}</dt><dd data-word="${k}">${w.words[k]}</dd></div>`;
  const line = (k, label) => `<li><button type="button" data-say="${k}">${I.sound}<span><b>${label}</b><br><span class="dim" data-line="${k}">${v[k]}</span></span></button></li>`;
  const ask = (q, a) => `<details name="ask"><summary>${q}${I.plus}</summary><p>${a}</p></details>`;
  return {
    kind: 'home', path: '/', title: 'Waypoint: maps and navigation in eleven worlds',
    about: 'A free Android navigation app that draws the real map as an open world. Eleven worlds, each with its own map, words and voice. All of India works offline.',
    top: `${turn('#worlds', '190 m', 'Eleven worlds')}
<nav class="nav sheet" aria-label="Page"><a href="#worlds">Worlds</a><a href="#offline">Offline</a><a href="#car">Car</a><a href="#film">Film</a><a class="btn" href="/download/">Download</a></nav>`,
    body: `
<section class="leg hero" id="start" data-leg="Start"><div>
<h1><span>Same road.</span><span>Pick your world.</span></h1>
<div class="lead sheet"><p>Waypoint is a free navigation app for Android. It takes you there for real, and draws the way as an open world: eleven of them, each with its own map, words and voice.</p>
<div class="row"><a class="btn" href="/download/">Download for Android${I.down}</a><a class="btn alt" href="#film" data-play>Watch the film${I.play}</a></div></div>
</div></section>

<section class="leg" id="worlds" data-leg="Eleven worlds"><div class="sheet">
<h2>Tap the city. It becomes another world.</h2>
<p>Roads, houses, route and arrow are drawn again for each one, by day and by night. In the app you can do the same in the middle of a trip: the route stays, the world changes.</p>
<p><strong data-about>${w.line}</strong></p>
</div></section>

<section class="leg right" id="voices" data-leg="Eleven voices" data-turn="slight"><div class="sheet">
<h2>Now miss the turn.</h2>
<p>Each world has a character who rides along and has opinions. <b data-voice>${w.voice.name}</b> is with you now.</p>
<button class="btn" id="miss" type="button">Drive past the turn${I.turn}</button>
<ul class="lines">${line('depart', 'You set off')}${line('speeding', 'You drive too fast')}${line('chatter', 'Nothing happens for a while')}${line('arrive', 'You arrive')}</ul>
<p class="dim">The voices are made for these characters. None is a copy of a real person.</p>
</div></section>

<section class="leg app" id="app" data-leg="The app itself" data-turn="left"><div class="sheet">
<h2>Under the paint, a serious map.</h2>
<dl class="facts">
<div>${I.turn}<dt>Every turn, early enough</dt><dd>Lanes, roundabout exits, speed limits, and the next turn in a small window when you open another app.</dd></div>
<div>${I.find}<dt>Search the way you say it</dt><dd>“Fuel station near me” shows them all, with distance and what is open now.</dd></div>
<div>${I.stops}<dt>Plans that can change</dt><dd>Add a stop on the way, move it, leave it out, or take the other route while you drive.</dd></div>
<div>${I.clock}<dt>Times for Indian roads</dt><dd>For car, motorbike, bicycle and on foot, and they follow the pace you really keep.</dd></div>
</dl>
<p class="dim">Live traffic works with your own free TomTom key.</p>
</div><div class="phone"><figure></figure></div></section>

<section class="leg right" id="words" data-leg="Its own words" data-turn="slight"><div class="sheet">
<h2>Nobody drives to a “destination” here.</h2>
<p>The app speaks the language of the world you picked, on every screen.</p>
<dl class="words">${word('destination', 'Destination')}${word('saved_places', 'Saved places')}${word('home', 'Home')}${word('work', 'Work')}${word('stop', 'Stop')}${word('start_navigation', 'Start')}${word('arrived', 'You arrived')}</dl>
</div></section>

<section class="leg" id="offline" data-leg="All of India, offline" data-turn="right"><div class="sheet">
<h2>All of India fits in your pocket.</h2>
<p>Download the country once over Wi-Fi. Then map, search and routes work with no signal at all.</p>
<div class="bar"><div style="--w:49%"><span></span><p><b>2.1 GB</b>Map</p></div><div style="--w:100%"><span></span><p><b>4.3 GB</b>Buildings</p></div><div style="--w:42%"><span></span><p><b>1.8 GB</b>Roads for routes</p></div><div style="--w:12%"><span></span><p><b>0.5 GB</b>Places</p></div></div>
<label class="switch"><input type="checkbox" id="air" role="switch">Flight mode</label>
<p id="air-note" class="dim" role="status">Each part can also be downloaded on its own.</p>
</div></section>

<section class="leg car" id="car" data-leg="In your car"><div>
<div class="dash"><img src="/media/car.webp" width="1280" height="720" loading="lazy" alt="Waypoint's map on a car screen in the world Neon Grid: a magenta route curves around Connaught Place, speed 40 km/h"></div>
<div class="sheet"><h2>Same trip, bigger screen.</h2><div><p>Start on the phone and carry on with Android Auto. World, voice, stops and other routes can be changed from the car's own menu, and the map fits small and wide screens.</p><p class="dim" style="margin-top:.8rem">This is the map as Waypoint draws it. Android Auto adds the turn card on top, and shows Waypoint only when Google Play installed it: <a href="${REPO}/blob/main/docs/ANDROID-AUTO.md">how that works</a>.</p></div></div>
</div></section>

<section class="leg film" id="film" data-leg="The film"><h2>Eleven worlds in 51 seconds.</h2><div class="sheet">${film()}</div></section>

<section class="leg" id="questions" data-leg="Questions" data-turn="slight"><div class="sheet">
<h2>Before you set off</h2>
<div class="ask">
${ask('What does it cost?', 'Nothing. There are no ads and there is no account.')}
${ask('Why is it not on Google Play?', 'It is a personal project. You install the file yourself once; after that the app tells you when there is a new version and updates itself.')}
${ask('Does it work outside India?', 'With internet, yes: map, search and routes cover the world. The complete offline download is for India.')}
${ask('Is there an iPhone version?', 'No. It needs Android 8 or newer.')}
${ask('What is missing?', 'Reviews, photos of places, Street View and public-transport times. There is no open data for them.')}
</div></div></section>

<section class="leg end" id="gate" data-leg="India Gate"><div class="sheet">
<h2 data-word="arrived">${w.words.arrived}</h2>
<p>You just drove two kilometres through Delhi, down to India Gate.</p>
<div class="row"><a class="btn" href="/download/">Download for Android${I.down}</a><a class="btn alt" href="#start">Drive it again${I.up}</a></div>
</div></section>`,
  };
}

export async function download() {
  const code = qr(0, 'M');
  code.addData(APK); code.make();
  const n = code.getModuleCount();
  let d = '';
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (code.isDark(y, x)) d += `M${x} ${y}h1v1h-1z`;
  return {
    kind: 'get', path: '/download/', title: 'Download Waypoint for Android',
    about: 'Get the Waypoint app file, install it in four steps, and put all of India on your phone for driving without signal.',
    top: `${turn('/', 'Waypoint', 'Back to the drive', I.turn)}<nav class="nav sheet" aria-label="Page"><a href="/#film">Film</a><a class="btn" href="${APK}">Download</a></nav>`,
    body: `<div class="get">
<div class="start"><div><h1>Get Waypoint</h1><div class="lead sheet"><p><span id="version">The newest version, about 30 MB. </span>Free, for Android 8 and newer on 64-bit ARM phones, which is nearly every phone since 2017.</p>
<div class="row"><a class="btn" href="${APK}">Download the app${I.down}</a><a class="btn alt" href="${REPO}/releases/latest">What is new</a></div></div></div>
<div class="qr sheet"><svg viewBox="-1 -1 ${n + 2} ${n + 2}" role="img" aria-label="QR code with the download link"><path fill="currentColor" d="${d}"/></svg><p>On a computer? Scan with your phone.</p></div></div>
<section aria-labelledby="how"><h2 id="how">Install it</h2><ol class="steps">
<li class="sheet"><h3>Open the file</h3><p>Tap <code>app-release.apk</code> in your browser's downloads.</p></li>
<li class="sheet"><h3>Allow it once</h3><p>Android asks before it installs something from outside Google Play. Allow “Install unknown apps” for your browser, then go back and tap Install.</p></li>
<li class="sheet"><h3>Put India on your phone</h3><p>In Waypoint, open Settings, Offline maps, All of India, and choose Download everything. It is about 8.7 GB, so use Wi-Fi. You can drive with internet before it is done.</p></li>
<li class="sheet"><h3>Only for Android Auto</h3><p>Android Auto shows navigation apps only when Google Play installed them, so this file works on the phone but not in the car. <a href="${REPO}/blob/main/docs/ANDROID-AUTO.md">How to get it into the car</a> with your own Google Play test track.</p></li>
</ol></section>
<section aria-labelledby="seen"><h2 id="seen">While it downloads</h2><div class="film-box sheet">${film()}</div></section>
</div>`,
  };
}

export const lost = () => ({
  kind: 'lost', path: '/404', title: 'Off the map: Waypoint', about: 'This page does not exist.',
  top: turn('/', 'Waypoint', 'Back to the road', I.turn),
  body: '<div class="lost"><div class="sheet"><h1>You drove off the map.</h1><p>There is no page at this address.</p><a class="btn" href="/">Back to the road</a></div></div>',
});
