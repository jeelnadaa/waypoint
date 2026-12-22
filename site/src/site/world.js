// Drives the 3D city on the page: scroll is the accelerator.
import { LinearSRGBColorSpace, Plane, Raycaster, Vector2, Vector3, WebGLRenderer } from 'three';
import { City, loadCity } from '../engine/city.js';
import { clamp, mix, rig, shoot, smooth, RIG } from '../engine/track.js';

const M0 = 4408; // where Janpath meets Kartavya Path: the turn that can be missed

// Where the drive is, and how it is filmed, at every stop of the page.
// sx, sy: how far the picture moves aside for the text (-x: the city goes right, +y: the city goes up).
const STOPS = {
  start: { m: 2930, r: { back: 74, up: 34, look: 60, lookUp: 9, fov: 46 }, sx: -0.21, sy: 0.08 },
  worlds: { m: 3120, r: { back: 90, up: 58, look: 60, fov: 46, yaw: 0.5 }, sx: -0.20 },
  voices: { m: 4366, r: { back: 84, up: 44, look: 40, lookUp: 0, fov: 48, yaw: 0.12 }, sx: 0.20 },
  app: { m: 4560, r: { back: 60, up: 20, look: 70, lookUp: 10, fov: 50, yaw: -0.3 }, sx: 0 },
  words: { m: 4660, r: { back: 62, up: 34, look: 50, lookUp: 0, fov: 50, yaw: 0.35 }, sx: 0.20 },
  offline: { m: 4760, r: { back: 420, up: 760, look: 160, lookUp: 0, fov: 46 }, sx: -0.18 },
  car: { m: 4860, r: { back: 50, up: 14, look: 80, lookUp: 10, fov: 56 }, sx: 0 },
  film: { m: 4930, r: { back: 90, up: 60, look: 40, fov: 46, yaw: -0.4 }, sx: 0 },
  questions: { m: 4985, r: { back: 64, up: 26, look: 60, lookUp: 12, fov: 48, yaw: 0.2 }, sx: -0.20 },
  gate: { m: 5016, r: { back: 96, up: 9, look: 60, lookUp: 26, fov: 50 }, sx: 0, sy: 0.16 },
};
// On a phone the text sits below, so the city is filmed from higher up and moves to the top.
const TALL = {
  start: { r: { back: 76, up: 58, look: 60, lookUp: 0, fov: 52 }, sy: 0.35 },
  voices: { r: { back: 84, up: 70, look: 30, lookUp: 0, fov: 50, yaw: 0.12 }, sy: 0.25 },
  words: { sy: 0.24 }, gate: { sy: 0.24 }, questions: { sy: 0.24 },
};
const AWAY = { r: { back: 90, up: 30, look: 70, lookUp: 20, fov: 48, yaw: -0.25 } };
const front = (x) => 6 + 300 * x + 520 * x * x * x;

export class World {
  static async create(canvas, o) {
    const gl = new WebGLRenderer({ canvas, antialias: false, powerPreference: 'high-performance', failIfMajorPerformanceCaveat: true });
    gl.outputColorSpace = LinearSRGBColorSpace;
    const img = new Image();
    img.src = '/data/icons.png';
    const [data] = await Promise.all([loadCity('/'), img.decode(), document.fonts.load('700 60px Satoshi').catch(() => {})]);
    const w = new World(), weak = o.small || (navigator.hardwareConcurrency ?? 8) <= 4;
    Object.assign(w, o, {
      gl, canvas, city: new City(gl, { worlds: o.worlds, city: data, icons: img, quality: weak ? 0 : 1 }), list: [], base: o.id, t: 0, last: 0, m: null, r: null,
      scale: weak ? 0.8 : 1, slow: 0, stop: false, beat: 0, next: 5.5, up: 0, upTo: 0, act: -1, crawl: 0, dirty: true, raf: 0,
    });
    w.city.gateGroup.scale.setScalar(2.1); // a landmark seen from a page, not from its foot
    addEventListener('resize', () => { w.dirty = true; w.kick(); });
    addEventListener('scroll', () => w.kick(), { passive: true });
    document.addEventListener('visibilitychange', () => w.kick());
    canvas.addEventListener('webglcontextlost', (e) => { e.preventDefault(); w.giveUp(); });
    let down = null;
    canvas.addEventListener('pointerdown', (e) => { down = [e.clientX, e.clientY]; });
    canvas.addEventListener('pointerup', (e) => { if (down && Math.hypot(e.clientX - down[0], e.clientY - down[1]) < 8) o.tap(w.ground(e.clientX, e.clientY)); });
    w.last = performance.now();
    w.frame(w.last);
    return w;
  }

  /** The still picture takes over. */
  giveUp() { this.stop = true; document.documentElement.classList.remove('live'); this.failed(); }

  /** The point of the city under a finger. */
  ground(x, y) {
    const r = new Raycaster(), p = new Vector3();
    r.setFromCamera(new Vector2((x / this.canvas.clientWidth) * 2 - 1, 1 - (y / this.canvas.clientHeight) * 2), this.city.camera);
    return r.ray.intersectPlane(new Plane(new Vector3(0, 1, 0), 0), p) && p.length() < 6000 ? { x: p.x, z: p.z } : null;
  }

  wave(id, from) {
    const p = from ?? this.city.track.at(this.m ?? STOPS.start.m);
    if (this.calm || this.held) { this.base = id; this.list = []; } else {
      if (this.list.length === 4) this.base = this.list.shift().id;
      this.list.push({ id, x: p.x, z: p.z, t: this.t });
      this.beat = 1;
    }
    this.kick();
  }

  pause(p) {
    if (p && this.list.length) { this.base = this.list.at(-1).id; this.list = []; }
    this.held = p;
    this.kick();
  }

  air(on) { this.upTo = on ? 1 : 0; this.kick(); }
  miss(speak) {
    if (this.act >= 0) return;
    if (this.calm || this.held) { speak(); return; }
    this.act = 0; this.speak = speak; this.kick();
  }

  kick() { if (!this.raf && !this.stop) { this.last = performance.now(); this.raf = requestAnimationFrame((n) => this.frame(n)); } }

  /** Between two stops of the page, by where the middle of the screen is. */
  where() {
    if (!this.landing) {
      const k = clamp(scrollY / Math.max(1, document.documentElement.scrollHeight - innerHeight));
      return { m: mix(4960, 5016, k), r: rig(AWAY.r, STOPS.gate.r, k), sx: mix(-0.14, 0, k), sy: 0 };
    }
    const y = scrollY + innerHeight / 2, c = this.legs.map((l) => l.offsetTop + l.offsetHeight / 2), S = this.legs.map((l) => (this.small ? { ...STOPS[l.id], sy: 0.18, ...TALL[l.id] } : STOPS[l.id]));
    let i = 0;
    while (i < c.length - 2 && y > c[i + 1]) i++;
    const x = clamp((y - c[i]) / (c[i + 1] - c[i])), e = smooth(0.12, 0.88, x), a = S[i], b = S[i + 1];
    return { m: mix(a.m, b.m, mix(x, e, 0.7)), r: rig(a.r, b.r, e), sx: mix(a.sx ?? 0, b.sx ?? 0, e), sy: mix(a.sy ?? 0, b.sy ?? 0, e) };
  }

  frame(now) {
    this.raf = 0;
    if (this.stop) return;
    const took = Math.max(0, now - this.last) / 1000, dt = Math.min(0.05, took), still = this.held || this.calm;
    this.last = now;
    if (!still) this.t += dt;
    if (this.dirty) {
      this.dirty = false;
      const w = this.canvas.clientWidth, h = this.canvas.clientHeight, d = Math.min(devicePixelRatio, 1.5) * this.scale;
      this.gl.setPixelRatio(1);
      this.gl.setSize(Math.round(w * d), Math.round(h * d), false);
      this.city.setSize(w * d, h * d, Math.min((h * d) / 1080, 1.4));
      this.small = innerWidth <= 760 || (innerWidth < 1000 && innerHeight > innerWidth);
    }
    const go = this.where(), first = this.m === null, k = first || this.calm ? 1 : 1 - Math.exp(-dt * 6);
    this.m = first ? go.m : mix(this.m, go.m, k);
    this.r = first ? { ...RIG, ...go.r } : rig(this.r, go.r, k);
    this.sx = mix(first ? 0 : this.sx, this.small ? 0 : go.sx, k);
    this.sy = mix(first ? 0 : this.sy, go.sy, k);
    this.up = mix(this.up, this.upTo, still ? 1 : 1 - Math.exp(-dt * 2.5));
    this.draw(dt, still);
    this.card?.((l) => Math.max(0, STOPS[l.id].m - this.m));
    // until somebody chooses, the worlds take turns
    if (!still && this.t > this.next) {
      this.next = this.t + 4.2;
      if (this.canTour()) { const L = this.worlds, i = L.findIndex((w) => w.id === (this.list.at(-1)?.id ?? this.base)); this.tour(L[(i + 1) % L.length].id); }
    }
    // keep it fluid: fewer pixels before fewer frames, and a still picture before a slide show
    this.crawl = took > 0.12 && took < 2 ? this.crawl + took : Math.max(0, this.crawl - took);
    if (this.crawl > 4) { this.giveUp(); return; }
    if (dt > 0.026) { if (++this.slow > 40 && this.scale > 0.45) { this.scale *= 0.8; this.slow = 0; this.dirty = true; } } else this.slow = Math.max(0, this.slow - 1);
    const moving = Math.abs(this.m - go.m) > 0.05 || Math.abs(this.r.up - go.r.up) > 0.05;
    if (!document.hidden && (!still || moving)) this.raf = requestAnimationFrame((n) => this.frame(n));
  }

  draw(dt, still) {
    const c = this.city, T = c.track, cam = c.camera, r = { ...this.r };
    while (this.list.length > 1 && front(this.t - this.list[0].t) > 9000) this.base = this.list.shift().id;
    if (this.list.length === 1 && front(this.t - this.list[0].t) > 14000) this.base = this.list.shift().id;
    c.u.uTime.value = this.t;
    c.setWaves(this.base, this.list.map((l) => ({ ...l, r: front(this.t - l.t) })));
    c.place(this.m, { hop: 0.35 * Math.sin(this.t * 2.2) + 0.35 });
    if (this.up > 0.001) { const u = smooth(0, 1, this.up); r.back = mix(r.back, 150, u); r.up = mix(r.up, 60, u); r.look = mix(r.look, 90, u); r.lookUp = mix(r.lookUp, 14, u); }
    if (!still) { r.yaw += 0.035 * Math.sin(this.t * 0.23); r.up *= 1 + 0.03 * Math.sin(this.t * 0.31); }
    shoot(cam, T, this.m, r);
    if (this.act >= 0) this.detour(dt, cam);
    this.beat *= Math.exp(-dt * 5);
    cam.position.y += Math.sin(this.t * 61) * 0.3 * this.beat;
    c.comp.uniforms.uShock.value = this.beat * 1.2;
    const { x: w, y: h } = c.size;
    cam.setViewOffset(w, h, this.sx * w, this.sy * h, w, h);
    c.clear[0].set(cam.position.x, cam.position.z, 46, r.up < 70 ? 1 : 0);
    const g = T.at(5112);
    c.clear[1].set(g.x, g.z, 90, 1);
    c.render();
  }

  /** The missed turn: straight on where the way bends, a word from the voice, and back. */
  detour(dt, cam) {
    const T = this.city.track, a = (this.act += dt), H = T.heading(M0 - 14, 8), from = Math.min(this.m, M0), run = M0 - from + 62;
    const e = (x) => { x = clamp(x); return x * x * (3 - 2 * x); };
    if (this.speak && a > 1.35) { this.speak(); this.speak = null; }
    const d = a < 2.2 ? run * e(a / 2.2) : a < 3.2 ? run : run * (1 - e((a - 3.2) / 2.2));
    const turn = a < 2.5 ? 0 : a < 3.2 ? Math.PI * e((a - 2.5) / 0.7) : a < 5.4 ? Math.PI : Math.PI * (1 - e((a - 5.4) / 0.6));
    const m = from + d, p = T.at(Math.min(m, M0)), over = Math.max(0, m - M0), h = over > 0 ? H : T.heading(Math.min(m, M0 - 9), 9), q = this.city.arrow.position, s = T.at(from);
    q.set(p.x + Math.sin(H) * over, 0, p.z - Math.cos(H) * over);
    this.city.arrow.rotation.y = -h - turn;
    const k = 0.55 * e(a / 1.2) * (1 - e((a - 4.6) / 1.4));
    cam.position.x += (q.x - s.x) * k; cam.position.z += (q.z - s.z) * k;
    if (a > 6.1) this.act = -1;
  }
}
