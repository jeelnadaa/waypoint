// The page is the drive: scrolling moves the arrow from Connaught Place to India Gate, and a world is a wave that starts where you tap.
import worlds from '../data/worlds.json';

const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const root = document.documentElement, byId = Object.fromEntries(worlds.map((w) => [w.id, w]));
const calm = matchMedia('(prefers-reduced-motion: reduce)'), small = matchMedia('(max-width: 760px)');
const landing = document.body.dataset.page === 'home';
let id = root.dataset.world, city = null, toured = false, paused = calm.matches;

// ---- one world for everything on the page
const fonts = {};
const font = (w) => (fonts[w] ??= document.fonts.load(`40px wp-${w}`).catch(() => {}));
async function choose(next, { from = null, user = true } = {}) {
  if (user) toured = true;
  if (!byId[next] || next === id) return;
  id = next;
  await font(next);
  if (id !== next) return;
  dress(next);
  if (city) city.wave(next, from); else $('#still').src = `/media/still-${next}.webp`;
  if (user) { try { localStorage.world = next; } catch { /* private window */ } }
}

/** Everything on the page that belongs to a world. */
function dress(next) {
  const w = byId[next];
  root.dataset.world = next; root.dataset.corners = w.ui.corners; root.toggleAttribute('data-light', !w.ui.dark);
  $('meta[name=theme-color]').content = w.ui.surface;
  const r = $(`.dial input[value=${next}]`);
  r.checked = true;
  const f = r.closest('fieldset'), l = r.parentElement;
  if (f.scrollWidth > f.clientWidth) f.scrollTo({ left: l.offsetLeft - f.offsetLeft - f.clientWidth / 2 + 22, behavior: calm.matches ? 'auto' : 'smooth' });
  $('.dial output').textContent = w.name;
  $$('[data-word]').forEach((e) => spell(e, w.words[e.dataset.word]));
  $$('[data-line]').forEach((e) => { e.textContent = w.voice.lines[e.dataset.line]; });
  $$('[data-voice]').forEach((e) => { e.textContent = w.voice.name; });
  $$('[data-about]').forEach((e) => { e.textContent = w.line; });
  screen(next);
}

/** Letters settle into the new word, left to right. */
function spell(el, to) {
  clearInterval(el.timer);
  const box = el.getBoundingClientRect();
  if (calm.matches || box.bottom < 0 || box.top > innerHeight) { el.textContent = to; return; }
  let k = 0;
  const pool = 'ABCDEFGHJKLMNOPRSTUVWXYZ';
  el.timer = setInterval(() => {
    k += 1;
    el.textContent = to.slice(0, k) + [...to.slice(k, k + 3)].map((c) => (c === ' ' ? ' ' : pool[(Math.random() * 24) | 0])).join('');
    if (k >= to.length) { clearInterval(el.timer); el.textContent = to; }
  }, 28);
}
$$('.dial input').forEach((i) => { i.addEventListener('change', () => choose(i.value)); i.addEventListener('click', () => { toured = true; }); });
$('.dial').addEventListener('pointerover', (e) => { const i = e.target.closest('label')?.querySelector('input'); if (i) font(i.value); });

// ---- the phone: the app's real map, filmed, under the app's real screen
const phone = $('.phone figure');
function screen(w) {
  if (!phone?.dataset.on) return;
  const v = document.createElement('video'), i = new Image();
  Object.assign(v, { muted: true, loop: true, playsInline: true, src: `/media/map-${w}.mp4`, poster: `/media/map-${w}.webp` });
  v.setAttribute('aria-hidden', 'true');
  i.src = `/media/app-${w}.webp`;
  i.alt = `Waypoint in the world ${byId[w].name}. The next turn is in 500 metres, left into Kartavya Path; India Gate is 3 minutes away.`;
  i.decode().catch(() => {}).then(() => {
    if (id !== w) return;
    const old = [...phone.children];
    v.className = i.className = 'new';
    phone.append(v, i);
    if (!paused) v.play().catch(() => {});
    setTimeout(() => old.forEach((o) => o.remove()), calm.matches ? 0 : 800);
  });
}
if (phone) {
  new IntersectionObserver(([e], o) => { if (e.isIntersecting) { o.disconnect(); phone.dataset.on = 1; screen(id); } }, { rootMargin: '600px' }).observe(phone);
  new IntersectionObserver(([e]) => { const v = $('video', phone); if (!v) return; if (e.isIntersecting && !paused) v.play().catch(() => {}); else v.pause(); }).observe(phone);
  if (matchMedia('(hover:hover)').matches) addEventListener('pointermove', (e) => { phone.style.setProperty('--px', (e.clientX / innerWidth - 0.5) * 2); phone.style.setProperty('--py', (e.clientY / innerHeight - 0.5) * 2); }, { passive: true });
}

// ---- voices: only when asked for
let sound = null, hide = 0;
function say(line, button) {
  const w = byId[id], box = $('.said');
  sound?.pause();
  $$('.lines .on').forEach((b) => b.classList.remove('on'));
  sound = new Audio(`/voices/${w.voice.id}-${line}.mp3`);
  $('i', box).textContent = w.voice.name[0]; $('b', box).textContent = w.voice.name; $('span', box).textContent = w.voice.lines[line];
  box.classList.add('on'); button?.classList.add('on');
  clearTimeout(hide);
  const done = () => { button?.classList.remove('on'); hide = setTimeout(() => box.classList.remove('on'), 900); };
  sound.addEventListener('ended', done);
  sound.play().catch(() => { hide = setTimeout(done, 2600); });
}
$$('[data-say]').forEach((b) => b.addEventListener('click', () => { toured = true; say(b.dataset.say, b); }));
$('#miss')?.addEventListener('click', () => { toured = true; if (city) city.miss(() => say('reroute')); else say('reroute'); });
$('#air')?.addEventListener('change', (e) => {
  $('#air-note').textContent = e.target.checked ? 'No signal. Map, search, route and voice carry on, because they are already on the phone.' : 'Signal is back. Nothing changes on the map.';
  city?.air(e.target.checked);
});

// ---- pause, film
const motion = $('#motion');
function setPaused(p) {
  paused = p;
  motion.setAttribute('aria-pressed', p);
  $('.a', motion).toggleAttribute('hidden', p); $('.b', motion).toggleAttribute('hidden', !p);
  const v = phone && $('video', phone);
  if (v) { if (p) v.pause(); else v.play().catch(() => {}); }
  city?.pause(p);
}
motion.addEventListener('click', () => { toured = true; setPaused(!paused); });
const movie = $('video.movie');
if (movie && matchMedia('(max-width:760px) and (orientation:portrait)').matches) movie.poster = '/media/film-9x16.webp';
movie?.addEventListener('play', () => { sound?.pause(); toured = true; city?.pause(true); });
movie?.addEventListener('pause', () => city?.pause(paused));
$$('[data-play]').forEach((a) => a.addEventListener('click', () => { movie.play().catch(() => {}); }));

// ---- links inside the page: stop where the panel is fully in view, not where its section begins
$$('a[href^="#"]:not(.skip)').forEach((a) => a.addEventListener('click', (e) => {
  const to = $(a.getAttribute('href'));
  if (!to?.dataset.leg) return;
  e.preventDefault();
  const parts = [...to.children].filter((c) => !c.matches('.phone')).map((c) => c.getBoundingClientRect()), top = $('.top').offsetHeight + 12;
  const r = { top: parts[0].top, height: parts.at(-1).bottom - parts[0].top };
  const room = $('.dial').offsetTop - 12 - top;
  scrollTo({ top: to.id === 'start' ? 0 : scrollY + r.top - top - Math.max(0, (room - r.height) / 2), behavior: calm.matches ? 'auto' : 'smooth' });
  history.pushState(null, '', a.getAttribute('href'));
  to.tabIndex = -1;
  to.focus({ preventScroll: true });
}));

// ---- download page: which version is out right now
if ($('#version')) fetch('https://api.github.com/repos/jeelnadaa/waypoint/releases/latest').then((r) => (r.ok ? r.json() : null)).then((j) => {
  const a = j?.assets?.find((x) => x.name === 'app-release.apk');
  if (a) $('#version').textContent = `Version ${j.tag_name.replace(/^v/, '')} from ${new Date(j.published_at).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })}, ${Math.round(a.size / 1e6)} MB. `;
}).catch(() => {});

// ---- the turn card: how far it is to the next part of the page, in metres of the real route
const legs = $$('[data-leg]'), turn = $('.turn'), links = $$('.nav a[href^="#"]').map((a) => [a, $(a.getAttribute('href'))]);
const ARROW = { left: -90, right: 90, slight: 45 };
function card(distance) {
  const last = legs[legs.length - 1], next = legs.find((l) => l.offsetTop > scrollY + innerHeight * 0.45) ?? last;
  const m = distance(next), b = $('b', turn), s = $('span', turn);
  const text = next === last && last.offsetTop < scrollY + innerHeight * 0.45 ? byId[id].words.arrived : m >= 1000 ? `${(m / 1000).toFixed(1)} km` : `${Math.max(10, Math.round(m / 10) * 10)} m`;
  if (b.textContent !== text) b.textContent = text;
  if (s.textContent !== next.dataset.leg) { s.textContent = next.dataset.leg; turn.href = `#${next.id}`; $('svg', turn).style.rotate = `${ARROW[next.dataset.turn] ?? 0}deg`; }
  for (const [a, t] of links) { const r = t.getBoundingClientRect(); a.toggleAttribute('aria-current', r.top < innerHeight * 0.5 && r.bottom > innerHeight * 0.5); }
}

// ---- the city: loaded once the page can be read
async function start() {
  if (id !== worlds[0].id) { dress(id); if (!city) $('#still').src = `/media/still-${id}.webp`; }
  setPaused(paused);
  try {
    const { World } = await import('./world.js');
    city = await World.create($('#city'), {
      worlds, id, landing, legs, small: small.matches, calm: calm.matches, card: landing ? card : null,
      failed: () => { city = null; $('#still').src = `/media/still-${id}.webp`; plain(); },
      canTour: () => landing && !toured && scrollY < innerHeight * 0.6 && !document.hidden,
      tour: (n) => choose(n, { user: false }),
      tap: (p) => choose(worlds[(worlds.findIndex((w) => w.id === id) + 1) % worlds.length].id, { from: p }),
    });
    city.pause(paused);
    root.classList.add('live');
    window.city = city;
  } catch (e) {
    console.info('The 3D city needs WebGL 2, so a picture stands in for it.', e?.message ?? e);
    plain();
  }
}

/** The turn card without a drive: distances follow the page. */
function plain() {
  if (!landing) return;
  const f = () => card((l) => Math.max(0, (l.offsetTop - scrollY) * 0.4));
  addEventListener('scroll', f, { passive: true });
  f();
}
if ('requestIdleCallback' in window) requestIdleCallback(start, { timeout: 1200 }); else setTimeout(start, 300);
