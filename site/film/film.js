// The launch film, frame by frame: window.render(t) draws the moment t (seconds). Everything follows timeline.json, so sound and picture share one grid.
import { WebGLRenderer, LinearSRGBColorSpace, Color } from 'three';
import { City, loadCity } from '../src/engine/city.js';
import { Sign } from '../src/engine/sign.js';
import { Stage, picture } from '../src/engine/device.js';
import { shoot, rig, clamp, mix, smooth, RIG } from '../src/engine/track.js';
import worlds from '../src/data/worlds.json';
import TL from './timeline.json';

const q = new URLSearchParams(location.search), W = innerWidth, H = innerHeight, TALL = H > W, SQ = W === H, SHUTTER = +(q.get('shutter') ?? 0.5), N = +(q.get('n') ?? 10), FPS = 60;
document.documentElement.style.setProperty('--u', `${(TALL || SQ ? W / 1080 * 1.0 : H / 1080)}px`);
const $ = (s) => document.querySelector(s);
const world = Object.fromEntries(worlds.map((w) => [w.id, w]));
const css = (id) => `$ wp-${id}`;
await Promise.all([...worlds.map(async (w) => { const f = new FontFace(`wp-${w.id}`, `url(../static/fonts/${w.id}.woff2)`); document.fonts.add(await f.load()); }),
  ...[500, 700, 900].map((w) => document.fonts.load(`${w} 40px Satoshi`))]);

const canvas = $('canvas');
const gl = new WebGLRenderer({ canvas, antialias: false, powerPreference: 'high-performance', preserveDrawingBuffer: true });
gl.outputColorSpace = LinearSRGBColorSpace; gl.setPixelRatio(1); gl.setSize(W, H, false);
const load = (src) => new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => no(new Error(src)); i.src = src; });
const city = new City(gl, { worlds, city: await loadCity('../static/'), icons: await load('../static/data/icons.png'), quality: 2 });
city.setSize(W, H, Math.min(W, H) / 1080);
const stage = new Stage(city), T = city.track;

// ---- easing
const out = (x) => 1 - (1 - clamp(x)) ** 4, inout = (x) => { x = clamp(x); return x < 0.5 ? 8 * x ** 4 : 1 - (-2 * x + 2) ** 4 / 2; }, inn = (x) => clamp(x) ** 3;
const pop = (x) => { x = clamp(x, 0, 9); return 1 - Math.exp(-7 * x) * Math.cos(9 * x); };
const seg = (t, a, b) => clamp((t - a) / (b - a));
const keys = (t, list, e = inout) => { let i = 0; while (i < list.length - 2 && t >= list[i + 1][0]) i++; const [a, b] = [list[i], list[i + 1]]; return rig(a[1], b[1], (b[2] ?? e)(seg(t, a[0], b[0]))); };

// ---- the player's drive, in metres along the way. Pieces are continuous inside a shot.
const drive = (t) => {
  if (t < 2) return 2885 + 14 * t;
  if (t < 9.6) { const x = t - 2; return 2913 + 14 * x + 66 * (x - (1 - Math.exp(-2.2 * x)) / 2.2) * 0.98; }
  if (t < 22) return 1650 + (t - 9.6) * 26;
  if (t < 38) return 4480 - 56 * (24 - Math.min(t, 24)) + Math.max(0, t - 24) * 10;
  const x = clamp((t - 38) / 6.0); // the last run: fast, then braking in front of the gate
  return 4505 + 545 * (x < 0.75 ? x * 1.17 : 1 - (1 - x) ** 2 * 1.96);
};
const lane = (m, d) => { const p = T.at(m), h = T.heading(m, 9); return { x: p.x + Math.cos(h) * d, z: p.z + Math.sin(h) * d }; };

// ---- words in the city
const sign = (text, id, o) => new Sign(city, TALL && text !== 'WAYPOINT' ? text.replace(text === 'MISS A TURN?' ? 'A ' : ' ', text === 'MISS A TURN?' ? 'A\n' : '\n') : text, { slices: 20, line: 1.14, font: id === 'plain' ? '900 $ Satoshi' : css(id), world: id, ...o });
const S1 = sign('SAME ROAD.', 'plain', { size: 17, spacing: -0.03 }), S2 = sign('NEW WORLD.', 'tactical', { size: 17 });
const S3 = sign('NEW RULES.', 'street', { size: 17 }), S4 = sign('NEW VOICE.', 'neon', { size: 13 });
const LETTERS = [['W', 'tactical'], ['A', 'tactical'], ['Y', 'neon'], ['P', 'neon'], ['O', 'blockworld'], ['I', 'blockworld'], ['N', 'inkblade'], ['T', 'inkblade']];
const NAME = LETTERS.map(([c, id]) => new Sign(city, c, { font: css(id), size: 190, depth: 0.10, slices: 24 }));
const NM = 1700, GAP = 34, total = NAME.reduce((a, s) => a + s.width, 0) + GAP * 7 - 0;
let run = -total / 2;
NAME.forEach((s) => { s.off = run + s.width / 2; run += s.width + GAP; });
const TURN = sign('MISS A TURN?', 'tactical', { size: TALL ? 7.6 : 11 });
const GATE = worlds.map((w) => sign('WAYPOINT', w.id, { size: 12.4, depth: 0.3 }));
GATE.forEach((s, i) => { const k = Math.min(1.25, 112 / s.width); s.k = k; });
const ALL = [S1, S2, S3, S4, ...NAME, TURN, ...GATE];

// ---- devices and their pictures
const phone = stage.device({}), car = stage.device({ w: 3.2, h: 1.8, radius: 0.05, bezel: 0.06, depth: 0.12, kind: 'car' });
const cache = new Map();
const pic = async (src) => {
  if (cache.has(src)) { const t = cache.get(src); cache.delete(src); cache.set(src, t); return t; }
  const t = picture(await load(src));
  cache.set(src, t);
  if (cache.size > 26) { const [k, old] = cache.entries().next().value; old.dispose(); old.image = null; cache.delete(k); }
  return t;
};
const f3 = (n) => String(n).padStart(3, '0');
const shot = async (id, sec, layer = 'drive') => ({ map: await pic(`/foot/${id}/${f3(Math.floor(clamp(sec * 30, 0, 119)))}.jpg`), layer: await pic(`/cut/${id}-${layer}.webp`) });
const missed = async (id, sec) => ({ map: await pic(`/miss/${id}/${f3(Math.floor(clamp(sec * 30, 0, 77)))}.jpg`), layer: await pic(`/cut/${id}-voice.webp`) });
const screen = async (name) => { const p = await pic(`/shots/${name}.png`); return { map: p, layer: null }; };

// ---- words on the glass plane, next to the devices
const X = TALL ? 0 : 1.62, word = (t, id, size, line) => { const w = stage.word(t, { font: id === 'plain' ? '900 $ Satoshi' : css(id), size, spacing: id === 'plain' ? -0.02 : 0, line, color: hue(id) }); const room = TALL ? 1.9 : 3.75; w.k = Math.min(1, room / w.w, TALL ? 0.92 / w.h : 9); return w; };
const LIGHT = ['frontier', 'fantasy', 'inkblade', 'blacktide', 'blockworld'];
function hue(id) { return id === 'plain' ? '#ffffff' : LIGHT.includes(id) ? (id === 'blockworld' ? '#ffffff' : world[id].map.route) : world[id].map.route; }
const RUN = [[14, 'street'], [15, 'frontier'], [16, 'neon'], [17, 'blockworld'], [18, 'retro'], [19, 'fantasy'], [20, 'inkblade'], [21, 'blacktide']];
const SPLIT = { 'The Drop': 'THE\nDROP', 'Final gate': 'FINAL\nGATE', 'Safe zone': 'SAFE\nZONE' };
const WORDS = RUN.map(([t, id]) => { const d = id === 'retro' ? 'Press\nStart' : world[id].words.destination; return { t, id, w: word(SPLIT[d] ?? d.toUpperCase(), id, 0.62, 1.12) }; });
const REAL = word('REAL\nNAVIGATION.', 'tactical', 0.42, 1.25), ELEVEN = word('ELEVEN\nWORLDS.', 'tactical', 0.42, 1.25);
const SAID = [[24, 'neon', 'YOU\nIGNORED\nME.'], [25.5, 'deeporbit', 'THAT\nWAS NOT\nTHE PLAN.'], [27.5, 'blacktide', 'BLAST!\nWRONG\nWAY!'], [30, 'retro', 'MISSED\nIT!\nCONTINUE?']].map(([t, id, s]) => ({ t, id, w: word(s, id, 0.5, 1.18) }));
const OFF = word('ALL OF\nINDIA.\nOFFLINE.', 'frontier', 0.44, 1.18), AUTO = word('ANDROID AUTO.', 'neon', 0.24), FREE = word('FREE.\nNO ADS.\nNO ACCOUNT.', 'tactical', 0.42, 1.2);
const FLAT = [...WORDS.map((x) => x.w), REAL, ELEVEN, ...SAID.map((x) => x.w), OFF, AUTO, FREE];

/** Slides a word in and out next to the phone. */
function say(w, t, a, b, { y = 0, from = -1 } = {}) {
  if (t < a - 0.02 || t > b + 0.12) return;
  const i = pop((t - a) * 1.6), o = inn((t - b + 0.12) / 0.24), left = TALL ? 0 : -3.05 + (w.w * w.k) / 2;
  w.visible = true;
  w.scale.setScalar(w.k * mix(0.86, 1, i));
  w.position.set(left + (1 - i) * from * 1.1 - o * 0.9 * from, (TALL ? 1.27 : 0) + y, TALL ? 0.05 : -0.5 + 0.0);
  w.material.uniforms.uAmt.value = clamp((t - a) * 14) * (1 - o);
}

// ---- which world is where. Fronts start on the beat; r in metres.
const grow = (t, t0, v = 330) => { const x = t - t0; return x <= 0 ? 0 : 6 + v * x + v * 3.4 * x * x * x; };
function zones(t) {
  let base = 'plain'; const list = [];
  const c = TL.worlds; let i = 0; while (i < c.length - 1 && t >= c[i + 1][0]) i++;
  const from = (k) => { const n = Math.min(3, k); for (let j = k - n + 1; j <= k; j++) if (j > 0 && c[j][1] !== 'name') list.push({ id: c[j][1], t: c[j][0] }); const b = c[Math.max(0, k - n)][1]; base = b === 'name' ? 'neon' : b; };
  if (t >= 9 && t < 12.9) {
    base = 'neon';
    const p = (x) => { const a = T.at(NM), h = T.calm(NM, 40); return { x: a.x + Math.cos(h) * x, z: a.z + Math.sin(h) * x }; }, e = (a) => pop((t - a) * 1.1);
    const mid = (a, b) => (NAME[a].off + NAME[b].off) / 2, half = (a, b) => (NAME[b].off + NAME[b].width / 2 - NAME[a].off + NAME[a].width / 2) / 2 + GAP / 2;
    if (t > 10) list.push({ id: 'tactical', ...p(mid(0, 1)), r: half(0, 1) * e(10) });
    if (t > 10.5) list.push({ id: 'blockworld', ...p(mid(4, 5)), r: half(4, 5) * e(10.5) });
    if (t > 11) list.push({ id: 'inkblade', ...p(mid(6, 7)), r: half(6, 7) * e(11) });
    if (t > 12) list.push({ id: 'tactical', ...p(0), r: grow(t, 12, 1500) });
    return { base, list };
  }
  from(i);
  return { base, list: list.map((l) => { const m = drive(l.t), p = t > 24 && t < 38 ? off(l.t) : T.at(m); return { id: l.id, x: p.x, z: p.z, r: grow(t, l.t, t < 9 ? 300 : t < 38 ? 620 : 1100) }; }).filter((l) => l.r > 0) };
}
// After the missed turn the arrow keeps going straight.
const M0 = 4408, H0 = T.heading(M0 - 14, 8);
const off = (t) => { const m = drive(t), p = T.at(Math.min(m, M0)), d = Math.max(0, m - M0); return { x: p.x + Math.sin(H0) * d, z: p.z - Math.cos(H0) * d, lost: d > 0 }; };

// ---- cameras
function camera(t) {
  const m = drive(t), a = (r) => shoot(city.camera, T, m, r);
  if (t < 5) return a(keys(t, [
    [0, { back: 58, up: 19, look: 90, lookUp: 9, fov: 40 }], [2, { back: 50, up: 16, look: 90, lookUp: 10, fov: 42 }, (x) => x],
    [3.4, { back: 46, up: 13, look: 70, lookUp: 10, fov: 56, yaw: 0.10 }, out], [5.0, { back: 40, up: 12, look: 30, lookUp: 6, fov: 52, yaw: -0.35 }]]));
  if (t < 7) return a(keys(t, [[5, { back: 34, up: 15, look: 0, lookUp: 4, fov: 50, yaw: 2.5 }], [6.1, { back: 36, up: 17, look: 0, lookUp: 6, fov: 52, yaw: 1.35 }, (x) => x], [7, { back: 52, up: 11, look: 70, lookUp: 13, fov: 56, yaw: 0.05 }]]));
  if (t < 9) return a(keys(t, [[7, { back: 52, up: 11, look: 70, lookUp: 13, fov: 56, yaw: 0.05 }], [8.4, { back: 40, up: 7, look: 80, lookUp: 12, fov: 66, yaw: -0.08, roll: 0.06 }, out], [9.0, { back: 60, up: 30, look: 30, lookUp: 4, fov: 58 }, inn]]));
  if (t < 14.2) {
    // straight up, until the city is a page with the name on it
    const k = out(seg(t, 9, 10.7)), up = mix(420, TALL ? 4350 : 1760, k) + Math.max(0, t - 10.7) * 22 + inn(seg(t, 12.2, 14.2)) * -900, cm = T.at(NM), h = T.calm(NM, 40) + mix(0.5, 0, out(seg(t, 9, 11.4)));
    const c = city.camera; c.fov = 44; c.position.set(cm.x, up, cm.z); c.up.set(Math.sin(h), 0, -Math.cos(h)); c.lookAt(cm.x, 0, cm.z); return;
  }
  if (t < 22) { // behind the phone: slow flight, a small push on every beat
    const b = (t - 14) % 1, s = Math.floor(t - 14);
    return a({ back: 120 - 26 * out(b * 1.3), up: 46 + 10 * Math.sin(s * 2.1), look: 60, lookUp: 14, yaw: (s % 2 ? 1 : -1) * (0.55 - 0.18 * out(b)) + s * 0.4, fov: 46 });
  }
  if (t < 24) { const p = off(t), k = out(seg(t, 22, 23.1)), h = H0 + mix(0.5, 0.06, k) + 0.29 * inout(seg(t, 23.3, 24)), b = mix(90, 62, k) + 12 * seg(t, 23.3, 24), c = city.camera; c.fov = 50; c.up.set(0, 1, 0); c.position.set(p.x - Math.sin(h) * b, mix(40, 24, k) + 10 * inout(seg(t, 23.3, 24)), p.z + Math.cos(h) * b); c.lookAt(p.x + Math.sin(h) * 40, 9, p.z - Math.cos(h) * 40); return; }
  if (t < 32) { const p = off(t), h = H0 + 0.35 + (t - 24) * 0.11, c = city.camera; c.fov = 48; c.up.set(0, 1, 0); c.position.set(p.x - Math.sin(h) * 74, 34, p.z + Math.cos(h) * 74); c.lookAt(p.x + Math.sin(h) * 20, 8, p.z - Math.cos(h) * 20); return; }
  if (t < 38) { // over the city, from the side, for the facts
    const p = T.at(2600 + (t - 32) * 60), h = 0.4 + (t - 32) * 0.10, c = city.camera; c.fov = 40; c.up.set(0, 1, 0); c.position.set(p.x - Math.sin(h) * 420, 260, p.z + Math.cos(h) * 420); c.lookAt(p.x, 20, p.z); return;
  }
  if (t < 44) return a(keys(t, [[38, { back: 70, up: 26, look: 70, lookUp: 16, fov: 50 }], [39.5, { back: 42, up: 13, look: 90, lookUp: 15, fov: 60, roll: 0.03 }, out], [41, { back: 44, up: 12, look: 90, lookUp: 16, fov: 58, yaw: 0.22, roll: -0.05 }], [42.5, { back: 40, up: 7, look: 80, lookUp: 18, fov: 62, yaw: -0.14, roll: 0.04 }], [44, { back: 64, up: 6, look: 50, lookUp: TALL ? 20 : 17, fov: 50 }, out]]));
  const x = t - 44;
  return a(rig({ back: 64, up: 6, look: 50, lookUp: TALL ? 20 : 17, fov: 50 }, TALL ? { back: 190, up: 16, look: 50, lookUp: 30, fov: 46, yaw: 0.10 } : { back: 84, up: 7, look: 50, lookUp: 17.5, fov: 47, yaw: 0.10 }, out(x / 2.4) * 0.92 + 0.08 * clamp(x / 7)));
}

function place(t) {
  if (t >= 22 && t < 32) {
    const p = off(t); city.place(Math.min(drive(t), M0));
    if (p.lost) { city.arrow.position.set(p.x, 0, p.z); city.arrow.rotation.y = -H0 + 0.3 * Math.sin((t - 22.72) * 9) * Math.exp(-(t - 22.72) * 2.4); }
  } else city.place(drive(t), { hop: t > 44 ? 2.2 * Math.abs(Math.sin((t - 44) * 6)) * Math.exp(-(t - 44) * 2.6) : 0, scale: t > 9 && t < 14 ? 3 : 1 });
}

function letters(t) {
  for (const s of ALL) s.mesh.visible = false;
  const bow = (i, m, r, k) => { const p = T.at(m); city.clear[i].set(p.x, p.z, r, k); };
  city.clear.forEach((c) => c.set(0, 0, 1, 0));
  if (t < 5.6) bow(0, 3030, 175, 1 - inout(seg(t, 4.3, 5.4)));
  if (t >= 5.2 && t < 8) bow(1, 3325, 130, out(seg(t, 5.2, 5.7)) * (1 - inout(seg(t, 7.2, 7.9))));
  if (t >= 6.9 && t < 9.4) bow(0, 3458, 120, out(seg(t, 6.9, 7.4)));
  if (t >= 21.9 && t < 24.6) { const p = T.at(M0); city.clear[0].set(p.x + Math.sin(H0) * 95, p.z - Math.cos(H0) * 95, 150, 1); }
  if (t >= 13.4 && t < 22) { const p = city.camera.position; city.clear[0].set(p.x, p.z, 150, 1); }
  if (t >= 38) bow(0, 5094, 130, 1);
  if (t >= 43 && TALL) { const p = city.camera.position; city.clear[1].set(p.x, p.z, 150, 1); }
  if (t >= 5 && t < 5.75) { const p = city.camera.position; city.clear[0].set(p.x, p.z, 40, 1); }
  if (t < 5) { const up = 1 - inn(seg(t, 4.0, 4.35)); for (const s of [S1, S2]) s.put(3030, { show: up }); }
  if (t >= 5 && t < 7.4) S3.put(3325, { show: out(seg(t, 5.6, 6.1)) * (1 - inn(seg(t, 7.1, 7.4))) + 1e-4 });
  if (t >= 7 && t < 9) S4.put(3458, { show: out(seg(t, 7.1, 7.6)) * (1 - inn(seg(t, 8.65, 8.95))) + 1e-4 });
  if (t >= 9 && t < 14) NAME.forEach((s, i) => { const k = pop((t - 9.5 - i * 0.0625) * 1.5), o = inn(seg(t, 12.0 + i * 0.02, 12.45 + i * 0.02)); s.mat.uniforms.uFog.value = 0; s.put(NM, { off: s.off, flat: 1, y: 170 + 60 * (1 - k), show: 1, scale: Math.max(0.001, k * (1 - o)) }); s.mat.uniforms.uShow.value = 1; const h = T.calm(NM, 40); s.mesh.position.x -= Math.sin(h) * 95; s.mesh.position.z += Math.cos(h) * 95; });
  if (t >= 22 && t < 24.4) { const p = T.at(M0), d = 95; TURN.at(p.x + Math.sin(H0) * d, p.z - Math.cos(H0) * d, -H0, { show: out(seg(t, 22.05, 22.5)) * (1 - inn(seg(t, 24, 24.3))) + 1e-4 }); }
  if (t >= 44) GATE.forEach((s) => s.put(5112, { y: 2.5, show: out(seg(t, 44.5, 45.2)) + 1e-4, scale: s.k * (TALL ? 0.72 : 1) }));
}

/** The devices at t. `pics` holds this frame's pictures. */
function hardware(t, pics) {
  phone.group.visible = car.group.visible = false;
  for (const w of FLAT) w.visible = false;
  stage.on = t >= 12 && t < 38.4 && !(t >= 22.3 && t < 23.9);
  if (!stage.on) return;
  stage.camera.position.z = 8;
  const s0 = TALL ? 1.18 : 1.6, y0 = TALL ? -0.42 : 0, px = X;
  const tint = (id) => { const d = !LIGHT.includes(id); phone.bodyU.uGlow.value.set(world[id].map.route).multiplyScalar(d ? 0.7 : 0.35); phone.shadeU.uAmt.value = car.shadeU.uAmt.value = d ? 0.7 : 0.2; };
  if (pics.phone) phone.screen(pics.phone.a, pics.phone.b, pics.phone.k);
  if (pics.phone?.b) phone.su.uFront.value.set(world[pics.phone.id].map.route);
  if (t < 14) {
    const k = out(seg(t, 12.0, 13.2)); tint('tactical');
    phone.show({ x: mix(px + 2.2, px, k), y: mix(-4.6, y0, k), z: mix(2.5, 0, k), ry: mix(-6.6, -0.34, k) + 0.05 * (t - 13), rx: mix(-0.9, 0.05, k), rz: mix(0.7, 0.03, k), scale: s0 });
    say(REAL, t, 12.75, 14);
  } else if (t < 22.3) {
    const b = Math.min(7, Math.floor(t - 14)), f = t - 14 - b, side = b % 2 ? 1 : -1, prev = -side, e = pop(f * 1.35), o = inn(seg(t, 21.8, 22.3)); tint(WORDS[b].id);
    phone.show({ x: px + o * 3.6, y: y0 + 0.05 * Math.sin(t * 2) - 0.10 * Math.exp(-f * 9) * Math.sin(f * 30), z: 0.35 * Math.exp(-f * 5), ry: mix(prev * 0.30, side * 0.30, e) + o * 1.6, rx: 0.05 * side, rz: mix(prev, side, e) * 0.035, scale: s0 });
    for (const w of WORDS) say(w.w, t, w.t + 0.02, w.t + 1, { from: w.t % 2 ? 1 : -1 });
  } else if (t < 32.4) {
    const cur = SAID.reduce((a, x) => (t >= x.t ? x : a), SAID[0]), f = t - cur.t, i = SAID.indexOf(cur), k = out(seg(t, 23.9, 24.5)), side = i % 2 ? 1 : -1; tint(cur.id);
    const shake = Math.exp(-f * 5) * Math.sin(f * 48) * 0.07;
    phone.show({ x: mix(px + 3.8, px, k) + shake * 0.6, y: y0, z: 0.25 * Math.exp(-f * 4), ry: mix(1.4, side * 0.26 + f * 0.05 * -side, k), rx: 0.04, rz: shake * 0.7, scale: s0 });
    SAID.forEach((x, j) => say(x.w, t, x.t + 0.10, (SAID[j + 1]?.t ?? 32.1), { from: j % 2 ? 1 : -1 }));
  }
  if (t >= 32 && t < 34.3) {
    const f = t - 32, o = inout(seg(t, 33.8, 34.3)); tint('frontier');
    phone.show({ x: px - o * (TALL ? 2.6 : 6.4), y: y0, z: 0.2 * Math.exp(-f * 4), ry: mix(0.26, -0.26, out(f * 1.2)) - o * 1.5, rx: 0.04, rz: 0.02, scale: s0 });
    say(OFF, t, 32.1, 34);
  }
  if (t >= 33.9 && t < 36.8) {
    const k = out(seg(t, 33.9, 34.8)), o = inout(seg(t, 36.3, 36.8)); tint('neon'); car.bodyU.uGlow.value.set('#ff2bd6').multiplyScalar(0.5);
    car.screen(pics.car.a, pics.car.b, pics.car.k); car.su.uFront.value.set('#ffb020');
    car.show({ x: mix(5.5, 0, k) - o * 6, y: TALL ? -0.1 : 0.22, z: 0, ry: mix(1.3, -0.12, k) + (t - 35) * 0.06 - o, rx: 0.03, scale: TALL ? 0.62 : 0.98 });
    say(AUTO, t, 34.5, 36.45, { y: TALL ? -0.35 : -1.52 }); if (AUTO.visible && !TALL) AUTO.position.x = 0 + (AUTO.position.x + 3.05 - (AUTO.w * AUTO.k) / 2);
  }
  if (t >= 36.4 && t < 38.4) {
    const k = out(seg(t, 36.4, 37.1)), o = inn(seg(t, 37.9, 38.4)); tint('tactical');
    phone.show({ x: mix(px + 4, px, k) , y: y0 - o * 4.2, z: 0, ry: mix(2.4, -0.3, k) + o * 1.2, rx: 0.04 + o * 0.5, scale: s0 });
    say(FREE, t, 36.6, 38.05);
  }
}

async function pictures(t) {
  const r = {};
  const pairs = async (list, t, get) => { let i = 0; while (i < list.length - 1 && t >= list[i + 1][0]) i++; const [t0, id] = list[i], x = t - t0, k = seg(x, 0, 0.42); const b = await get(id, x, i); if (k < 1 && i > 0) { const a = await get(list[i - 1][1], list[i][0] - list[i - 1][0] + x, i - 1); return { a, b, k: k * k * (3 - 2 * k), id }; } return { a: b, id }; };
  if (t >= 12 && t < 22.4) r.phone = await pairs([[12, 'tactical'], ...RUN], t, (id, x) => shot(id, x + 0.3));
  else if (t >= 23.8 && t < 32) r.phone = await pairs(SAID.map((s) => [s.t, s.id]), t, (id, x) => missed(id, x * 0.8));
  else if (t >= 32 && t < 34.4) { const k = seg(t, 32, 32.45); r.phone = { a: await missed('retro', 2), b: await screen('search_frontier'), k, id: 'frontier' }; if (k >= 1) r.phone = { a: r.phone.b, id: 'frontier' }; }
  else if (t >= 36.3 && t < 38.5) r.phone = { a: await shot('tactical', t - 36), id: 'tactical' };
  if (t >= 33.8 && t < 36.9) { const k = seg(t, 35.3, 35.8); r.car = { a: { map: await pic('/car/a.png') }, b: { map: await pic('/car/b.png') }, k: k * k * (3 - 2 * k) }; }
  return r;
}

const beat = (t) => TL.worlds.reduce((a, [x]) => (t >= x && x > 0 ? Math.max(a, Math.exp(-(t - x) * 7)) : a), 0);
function pose(t, pics) {
  city.u.uTime.value = t;
  city.u.uBadge.value = t > 9 && t < 14 ? 0 : 1;
  const z = zones(t); city.setWaves(z.base, z.list);
  place(t); camera(t); letters(t);
  { const k = smooth(12.5, 13.3, t) * (1 - smooth(22, 22.4, t)) + smooth(23.9, 24.4, t) * (1 - smooth(37.9, 38.3, t)), id = z.list.length ? z.list[z.list.length - 1].id : z.base, g = new Color(world[id]?.map.land ?? '#000'); city.soft.amt = k * 0.86; city.soft.dim = LIGHT.includes(id) ? 0.42 : 0.5; city.soft.tint = [g.r, g.g, g.b]; }
  city.gateGroup.scale.setScalar(t >= 38 ? 2.3 : 1);
  const b = beat(t) * (t < 9 || t > 38 ? 1 : 0.4), c = city.camera;
  c.position.y += Math.sin(t * 61) * 0.35 * b; c.rotateZ(Math.sin(t * 53) * 0.006 * b);
  city.comp.uniforms.uShock.value = b * 1.3;
  city.comp.uniforms.uFade.value = clamp(t / 0.15) * (1 - inn(seg(t, 50.3, 51)));
  hardware(t, pics);
}

function captions(t) {
  const v = TL.voices.find((x) => t >= x.t && t < x.t + (x.hold ?? 1.9)), el = $('#cap');
  if (v && !(t >= 24 && t < 33)) {
    const w = world[v.id], a = t - v.t, k = out(a / 0.25) * (1 - inn((a - 1.7) / 0.2));
    el.style.cssText = `opacity:${k};transform:translate(-50%,${(1 - out(a / 0.3)) * 40}px);background:${w.ui.surface};color:${w.ui.onSurface};border-color:${w.ui.border};border-radius:${w.ui.radius * (TALL ? W : H) / 1080}px;${TALL ? 'bottom:17vh;' : ''}`;
    const b = el.firstElementChild; b.style.cssText = `background:${w.ui.accent};color:${w.ui.onAccent};border-radius:${w.ui.radius * 0.6}px;font-family:wp-${v.id}`; b.textContent = w.voice.name[0]; el.lastElementChild.textContent = v.text;
  } else el.style.opacity = 0;
  const e = out(seg(t, 45.6, 46.3)) * (1 - inn(seg(t, 50.3, 51)));
  { const c = TL.worlds.filter(([x]) => t >= x + 0.12).pop()?.[1], w = world[c] ?? world.tactical; $('#end').style.cssText = `opacity:${e};transform:translate(-50%,${(1 - e) * 30}px);background:${w.ui.surface};color:${w.ui.onSurface};border-color:${w.ui.border};border-radius:${w.ui.radius}px;${TALL ? 'bottom:18vh' : ''}`; }
  $('#src').style.opacity = 0.8 * out(seg(t, 46, 46.6)) * (1 - seg(t, 50.3, 51));
}

window.DURATION = TL.duration;
window.render = async (t) => {
  const pics = await pictures(t);
  if (SHUTTER > 0) city.expose(N, (i) => pose(t + ((i / N) * SHUTTER) / FPS, pics)); else { pose(t, pics); city.render(); }
  captions(t);
  gl.getContext().finish();
};
window.READY = true;
