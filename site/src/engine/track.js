// The way from Connaught Place to India Gate as a smooth line measured in metres, plus the cameras that follow it.
import { Vector3 } from 'three';

const wrap = (a) => Math.atan2(Math.sin(a), Math.cos(a));
export const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
export const mix = (a, b, t) => a + (b - a) * t;
export const smooth = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };

export class Track {
  constructor(pts, step = 2) {
    // Even steps, then rounded corners: a car does not turn on the spot.
    const even = [];
    let carry = 0;
    for (let i = 1; i < pts.length; i++) {
      const [ax, az] = pts[i - 1], [bx, bz] = pts[i], d = Math.hypot(bx - ax, bz - az);
      for (let s = carry; s < d; s += step) even.push([ax + ((bx - ax) * s) / d, az + ((bz - az) * s) / d]);
      carry = (Math.ceil((d - carry) / step) * step + carry) - d;
    }
    even.push(pts[pts.length - 1]);
    let p = even;
    for (let k = 0; k < 14; k++) p = p.map((q, i) => (i === 0 || i === p.length - 1 ? q : [(p[i - 1][0] + 2 * q[0] + p[i + 1][0]) / 4, (p[i - 1][1] + 2 * q[1] + p[i + 1][1]) / 4]));
    this.p = p;
    this.s = [0];
    for (let i = 1; i < p.length; i++) this.s.push(this.s[i - 1] + Math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]));
    this.length = this.s[this.s.length - 1];
  }

  at(m) {
    m = clamp(m, 0, this.length);
    let lo = 0, hi = this.s.length - 1;
    while (hi - lo > 1) { const c = (lo + hi) >> 1; if (this.s[c] <= m) lo = c; else hi = c; }
    const t = (m - this.s[lo]) / (this.s[hi] - this.s[lo] || 1);
    return { x: mix(this.p[lo][0], this.p[hi][0], t), z: mix(this.p[lo][1], this.p[hi][1], t) };
  }

  /** Compass heading in radians: 0 is north (-z), clockwise. Looked up over `span` metres each way. */
  heading(m, span = 12) {
    const a = this.at(m - span), b = this.at(m + span);
    return Math.atan2(b.x - a.x, -(b.z - a.z));
  }

  /** Slow heading for cameras: the average of several looks around `m`. */
  calm(m, span = 60) {
    let x = 0, y = 0;
    for (let i = -4; i <= 5; i++) { const h = this.heading(clamp(m + (i * span) / 4, 2, this.length - 2), 14); x += Math.cos(h); y += Math.sin(h); }
    return Math.atan2(y, x);
  }

  turn(m, span = 30) { return wrap(this.heading(m + span * 0.6) - this.heading(m - span * 0.6)); }

  points(step) { const r = []; for (let s = 0; s < this.length; s += step) { const p = this.at(s); r.push([p.x, p.z]); } const e = this.at(this.length); r.push([e.x, e.z]); return r; }
}

/** A camera described the way a film crew would: where it hangs around the player and what it looks at. */
export const RIG = { back: 62, up: 30, yaw: 0, look: 46, lookUp: 4, fov: 42, roll: 0, span: 60, x: 0, z: 0, free: 0 };

export function rig(a, b, t) {
  const r = {};
  for (const k in RIG) r[k] = mix(a[k] ?? RIG[k], b[k] ?? RIG[k], t);
  return r;
}

const eye = new Vector3(), aim = new Vector3();
export function shoot(camera, track, m, r) {
  r = { ...RIG, ...r };
  const p = track.at(m), h = track.calm(m, r.span) + r.yaw;
  const fx = Math.sin(h), fz = -Math.cos(h);
  eye.set(p.x - fx * r.back + r.x, r.up, p.z - fz * r.back + r.z);
  aim.set(p.x + fx * r.look + r.x * (1 - r.free), r.lookUp, p.z + fz * r.look + r.z * (1 - r.free));
  camera.position.copy(eye);
  camera.up.set(0, 1, 0);
  if (r.up > 40 * Math.hypot(r.back + r.look, 0.01)) camera.up.set(fx, 0, fz);
  camera.lookAt(aim);
  camera.rotateZ(r.roll);
  camera.fov = r.fov;
}
