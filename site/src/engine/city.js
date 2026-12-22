// Central New Delhi in 3D, from the same open map data the app uses. Draws up to four spreading worlds at once.
// Used by the landing page (live) and by the film (frame by frame), so nothing in here may depend on real time.
import {
  BufferAttribute, BufferGeometry, CanvasTexture, Color, DataTexture, DepthTexture, DoubleSide, ExtrudeGeometry, FloatType, Group, HalfFloatType,
  InstancedBufferAttribute, InstancedBufferGeometry, IcosahedronGeometry, LinearFilter, Matrix4, Mesh, NearestFilter, NoBlending, NormalBlending, AdditiveBlending,
  OrthographicCamera, PerspectiveCamera, PlaneGeometry, RawShaderMaterial, RGBAFormat, Scene, Shape, ShapeUtils, GLSL3, UnsignedIntType, Vector2, Vector3, Vector4,
  WebGLRenderTarget, AlwaysDepth, Path as ShapePath, NoColorSpace, BoxGeometry,
} from 'three';
import * as G from './glsl.js';
import { LOOK, PLAIN } from './look.js';
import { Track } from './track.js';

const ARROWS = ['dart', 'chevron', 'needle', 'pixel', 'blade'];
const BADGES = { circle: 0, hex: 1, diamond: 2, square: 3, pixel: 4 };
// Half widths in metres: service, residential, tertiary, secondary, primary, trunk.
const WIDTH = [0, 1.7, 3.1, 4.4, 5.6, 6.4, 7.4];
const lin = (hex) => { const c = new Color(hex); return [c.r, c.g, c.b]; };

/** The app's own arrow outlines (core/map MarkerBitmaps), on a 48 unit grid. */
const OUTLINE = {
  dart: [[24, 7], [37, 38], [24, 31], [11, 38]],
  chevron: [[24, 7], [38, 37], [24, 28], [10, 37]],
  needle: [[24, 3], [30.5, 25], [28.5, 27], [24, 41], [19.5, 27], [17.5, 25]],
  blade: [[24, 3], [29, 24], [40, 38], [26.5, 33], [24, 44], [21.5, 33], [8, 38], [19, 24]],
};
const PIXELS = ['...XX...', '..XXXX..', '.XXXXXX.', 'XXXXXXXX', 'XX.XX.XX', 'X..XX..X', '...XX...', '...XX...'];

export async function loadCity(base = '') {
  const [meta, bin] = await Promise.all([
    fetch(`${base}data/delhi.json`).then((r) => r.json()),
    fetch(`${base}data/delhi.bin`).then((r) => r.arrayBuffer()),
  ]);
  return { meta, bin };
}

export class City {
  /** opts: worlds, city {meta, bin}, icons (image), quality 0 low, 1 normal, 2 film. */
  constructor(renderer, { worlds, city, icons, quality = 1 }) {
    this.gl = renderer;
    this.gl.autoClear = false;
    this.q = quality;
    this.worlds = [...worlds, { ...PLAIN }];
    this.index = Object.fromEntries(this.worlds.map((w, i) => [w.id, i]));
    this.track = new Track(city.meta.route);
    this.gate = new Vector2(...city.meta.gate);
    this.scene = new Scene();
    this.floor = new Scene(); // ground, streets and route: painted flat, one over the other, before anything stands on it
    this.camera = new PerspectiveCamera(42, 1, 1.2, 9000);
    this.waves = [new Vector4(), new Vector4(), new Vector4(), new Vector4()];
    this.clear = [new Vector4(), new Vector4()];
    this.u = {
      uClear: { value: this.clear },
      uPal: { value: this.palette() }, uBase: { value: this.index.plain }, uWave: { value: this.waves }, uTime: { value: 0 }, uCam: { value: new Vector3() },
      uPlayer: { value: new Vector2() }, uHead: { value: 0 }, uGateAt: { value: this.gate }, uRight: { value: new Vector2(1, 0) }, uBadge: { value: 1 },
      uDraw: { value: 1e5 }, uWide: { value: 5.2 }, uIcons: { value: null }, uTex: { value: null },
    };
    this.disposables = [];
    this.soft = { amt: 0, dim: 0, tint: [0, 0, 0] };
    this.over = []; // painters on top of the finished city (device.js)
    this.build(city, icons);
    this.post();
    this.size = new Vector2(2, 2);
  }

  palette() {
    const keys = ['land', 'water', 'park', 'building', 'roadMinor', 'roadMajor', 'highway', 'highwayCasing', 'route', 'routeCasing', 'player', 'label'];
    const W = 20, H = 16, d = new Float32Array(W * H * 4);
    const put = (i, w, c, a = 0) => d.set([...c, a], (w * W + i) * 4);
    this.worlds.forEach((w, y) => {
      const k = LOOK[w.id];
      keys.forEach((key, i) => put(i, y, lin(w.map[key])));
      put(12, y, lin(k.top), k.edge);
      put(13, y, lin(k.fog), k.glow);
      put(14, y, lin(w.ui.accent));
      put(15, y, lin(k.spark));
      put(16, y, lin(k.sun));
      put(17, y, [k.tall, k.eave, k.ridge], k.wall);
      put(18, y, [k.night, k.haze, BADGES[w.map.poiShape] ?? 0], 0);
    });
    const t = new DataTexture(d, W, H, RGBAFormat, FloatType);
    t.minFilter = t.magFilter = NearestFilter;
    t.needsUpdate = true;
    return t;
  }

  mat(v, f, extra = {}, opt = {}) {
    const m = new RawShaderMaterial({ glslVersion: GLSL3, vertexShader: v, fragmentShader: f, uniforms: { ...this.u, ...extra }, side: DoubleSide, ...opt });
    this.disposables.push(m);
    return m;
  }

  add(geo, mat, order) {
    const m = new Mesh(geo, mat);
    m.frustumCulled = false;
    m.renderOrder = order;
    m.matrixAutoUpdate = false;
    (order < 10 ? this.floor : this.scene).add(m);
    this.disposables.push(geo);
    return m;
  }

  build({ meta, bin }, icons) {
    const v = new DataView(bin);
    let at = 0;
    const u16 = () => { const r = v.getUint16(at, true); at += 2; return r; };
    const m = () => { const r = v.getInt16(at, true) / 10; at += 2; return r; };
    const ring = () => { const n = u16(), p = new Array(n); for (let i = 0; i < n; i++) p[i] = [m(), m()]; return p; };
    const flat = { depthTest: false, depthWrite: false };

    // ---- ground
    const g = new PlaneGeometry(26000, 26000);
    g.rotateX(-Math.PI / 2);
    this.add(g, this.mat(G.GROUND_V, G.GROUND_F, { uKind: { value: 0 } }, { depthFunc: AlwaysDepth }), 0);

    // ---- buildings: a wall ring, a roof slope ring and the roof itself
    at = meta.sec.buildings[0];
    let total = meta.sec.buildings[1];
    const keep = this.q === 0 ? Math.floor(total * 0.62) : total; // nearest to the route first
    const P = [], C = [], I = [];
    let nv = 0;
    for (let b = 0; b < total; b++) {
      const h = u16() / 10, r = ring();
      if (b >= keep) continue;
      if (ShapeUtils.area(r.map((p) => new Vector2(p[0], p[1]))) < 0) r.reverse();
      let cx = 0, cz = 0;
      for (const p of r) { cx += p[0]; cz += p[1]; }
      cx /= r.length; cz /= r.length;
      const seed = Math.abs(Math.sin(b * 12.9898 + cx * 0.37) * 43758.5453) % 1;
      const push = (x, t, z, u) => { P.push(x, t, z, u); C.push(cx, cz, h, seed); return nv++; };
      let along = 0;
      for (let i = 0; i < r.length; i++) {
        const a = r[i], c = r[(i + 1) % r.length], l = Math.hypot(c[0] - a[0], c[1] - a[1]);
        const a0 = push(a[0], 0, a[1], along), c0 = push(c[0], 0, c[1], along + l), a1 = push(a[0], 1, a[1], along), c1 = push(c[0], 1, c[1], along + l);
        const a2 = push(a[0], 2, a[1], along), c2 = push(c[0], 2, c[1], along + l);
        I.push(a0, c0, a1, c0, c1, a1, a1, c1, a2, c1, c2, a2);
        along += l;
      }
      const first = nv;
      for (const p of r) push(p[0], 2, p[1], 0);
      for (const t of ShapeUtils.triangulateShape(r.map((p) => new Vector2(p[0], p[1])), [])) I.push(first + t[0], first + t[1], first + t[2]);
    }
    const bg = new BufferGeometry();
    bg.setAttribute('aP', new BufferAttribute(new Float32Array(P), 4));
    bg.setAttribute('aC', new BufferAttribute(new Float32Array(C), 4));
    bg.setIndex(new BufferAttribute(new Uint32Array(I), 1));
    this.buildings = this.add(bg, this.mat(G.BLD_V, G.BLD_F), 20);

    // ---- roads
    at = meta.sec.roads[0];
    total = meta.sec.roads[1];
    const R = { p: [], n: [], i: [] };
    let rn = 0;
    const strip = (pts, half, k, out) => {
      let s = 0;
      for (let i = 0; i < pts.length; i++) {
        const a = pts[Math.max(0, i - 1)], b = pts[i], c = pts[Math.min(pts.length - 1, i + 1)];
        let d1 = [b[0] - a[0], b[1] - a[1]], d2 = [c[0] - b[0], c[1] - b[1]];
        const l1 = Math.hypot(...d1) || 1, l2 = Math.hypot(...d2) || 1;
        d1 = i ? [d1[0] / l1, d1[1] / l1] : [d2[0] / l2, d2[1] / l2];
        d2 = i < pts.length - 1 ? [d2[0] / l2, d2[1] / l2] : d1;
        let nx = -(d1[1] + d2[1]), nz = d1[0] + d2[0];
        const nl = Math.hypot(nx, nz) || 1;
        nx /= nl; nz /= nl;
        const mit = Math.min(1.6, 1 / Math.max(0.3, nx * -d1[1] + nz * d1[0]));
        if (i) s += Math.hypot(b[0] - a[0], b[1] - a[1]);
        for (const side of [-1, 1]) { out.p.push(b[0], b[1], side, s); out.n.push(nx * mit * side, nz * mit * side, half, k); }
        if (i) { const q = rn + i * 2; out.i.push(q - 2, q - 1, q, q - 1, q + 1, q); }
      }
      rn += pts.length * 2;
      // round ends, so crossings close
      if (half > 1.6) for (const [e, o] of [[pts[0], pts[1]], [pts[pts.length - 1], pts[pts.length - 2]]]) {
        const dir = Math.atan2(e[1] - o[1], e[0] - o[0]);
        out.p.push(e[0], e[1], 0, 4.6); out.n.push(0, 0, half, k);
        for (let j = 0; j <= 6; j++) { const t = dir - Math.PI / 2 + (Math.PI * j) / 6; out.p.push(e[0], e[1], 1, 4.6); out.n.push(Math.cos(t), Math.sin(t), half, k); }
        for (let j = 1; j <= 6; j++) out.i.push(rn, rn + j, rn + j + 1);
        rn += 8;
      }
    };
    for (let i = 0; i < total; i++) { const k = u16(); strip(ring(), WIDTH[k], k, R); }
    const rg = new BufferGeometry();
    rg.setAttribute('aP', new BufferAttribute(new Float32Array(R.p), 4));
    rg.setAttribute('aN', new BufferAttribute(new Float32Array(R.n), 4));
    rg.setIndex(new BufferAttribute(new Uint32Array(R.i), 1));
    this.add(rg, this.mat(G.ROAD_V, G.ROAD_F, { uGrow: { value: 1.3 } }, { ...flat, transparent: true }), 4);
    this.add(rg, this.mat(G.ROAD_V, G.ROAD_F, { uGrow: { value: 0 } }, { ...flat, transparent: true }), 5);

    // ---- parks and water
    at = meta.sec.areas[0];
    total = meta.sec.areas[1];
    const A = [{ p: [], i: [] }, { p: [], i: [] }];
    for (let i = 0; i < total; i++) {
      const kind = u16(), n = u16(), rings = [];
      for (let j = 0; j < n; j++) rings.push(ring().map((p) => new Vector2(p[0], p[1])));
      const o = A[kind], first = o.p.length / 3;
      for (const r of rings) for (const p of r) o.p.push(p.x, 0, p.y);
      for (const t of ShapeUtils.triangulateShape(rings[0], rings.slice(1))) o.i.push(first + t[0], first + t[1], first + t[2]);
    }
    A.forEach((o, kind) => {
      const ag = new BufferGeometry();
      ag.setAttribute('position', new BufferAttribute(new Float32Array(o.p), 3));
      ag.setIndex(new BufferAttribute(new Uint32Array(o.i), 1));
      this.add(ag, this.mat(G.GROUND_V, G.GROUND_F, { uKind: { value: kind + 1 } }, flat), 1 + kind);
    });

    // ---- trees
    at = meta.sec.trees[0];
    total = this.q === 0 ? Math.floor(meta.sec.trees[1] * 0.35) : meta.sec.trees[1];
    const T = new Float32Array(total * 3);
    for (let i = 0; i < total; i++) { T[i * 3] = m(); T[i * 3 + 1] = m(); T[i * 3 + 2] = u16() / 1000; }
    const ball = new IcosahedronGeometry(1, this.q === 2 ? 2 : 1);
    const tg = new InstancedBufferGeometry();
    tg.setAttribute('position', ball.getAttribute('position'));
    tg.setAttribute('aT', new InstancedBufferAttribute(T, 3));
    tg.instanceCount = total;
    this.add(tg, this.mat(G.TREE_V, G.TREE_F), 21);

    // ---- the route
    const o = { p: [], n: [], i: [] };
    rn = 0;
    const smooth = this.track.points(2.5);
    strip(smooth, 0, 0, o);
    const N = new Float32Array((o.n.length / 4) * 2);
    for (let i = 0; i < N.length / 2; i++) { N[i * 2] = o.n[i * 4]; N[i * 2 + 1] = o.n[i * 4 + 1]; }
    const wg = new BufferGeometry();
    wg.setAttribute('aP', new BufferAttribute(new Float32Array(o.p), 4));
    wg.setAttribute('aN', new BufferAttribute(N, 2));
    wg.setIndex(new BufferAttribute(new Uint32Array(o.i), 1));
    this.route = this.add(wg, this.mat(G.ROUTE_V, G.ROUTE_F, {}, { ...flat, transparent: true }), 7);

    this.names(meta.streets);
    this.badges(meta.places, icons);
    this.buildGate();
    this.buildArrow();
  }

  /** Street names painted on the road, one texture for all of them. */
  names(list) {
    const c = document.createElement('canvas');
    c.width = c.height = 2048;
    const x = c.getContext('2d');
    x.fillStyle = '#000';
    x.fillRect(0, 0, 2048, 2048);
    x.font = '700 60px Satoshi, system-ui, sans-serif';
    x.textBaseline = 'middle';
    x.lineJoin = 'round';
    const seen = new Map();
    let px = 0, py = 0;
    for (const s of list) {
      if (seen.has(s.n) || /rotary/i.test(s.n)) continue;
      const w = Math.min(1000, x.measureText(s.n).width + 40);
      if (px + w > 2048) { px = 0; py += 86; }
      if (py + 86 > 2048) break;
      x.strokeStyle = '#0f0'; x.lineWidth = 16; x.strokeText(s.n, px + 20, py + 44);
      x.fillStyle = '#ff0'; x.fillText(s.n, px + 20, py + 44);
      seen.set(s.n, [px, py, w]);
      px += w;
    }
    const tex = new CanvasTexture(c);
    tex.colorSpace = NoColorSpace;
    tex.anisotropy = Math.min(8, this.gl.capabilities.getMaxAnisotropy());
    const P = [], Q = [], U = [], I = [];
    let n = 0;
    for (const s of list) {
      const b = seen.get(s.n);
      if (!b) continue;
      const h = 11, w = (h * b[2]) / 86, d = [Math.cos(s.a), Math.sin(s.a)];
      for (const [sx, sy] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) {
        P.push(s.p[0], s.p[1], (sx * w) / 2, (sy * h) / 2);
        Q.push(...d);
        U.push((b[0] + (sx > 0 ? b[2] : 0)) / 2048, 1 - (b[1] + (sy > 0 ? 86 : 0)) / 2048);
      }
      I.push(n, n + 1, n + 2, n, n + 2, n + 3);
      n += 4;
    }
    const g = new BufferGeometry();
    g.setAttribute('aP', new BufferAttribute(new Float32Array(P), 4));
    g.setAttribute('aQ', new BufferAttribute(new Float32Array(Q), 2));
    g.setAttribute('aUv', new BufferAttribute(new Float32Array(U), 2));
    g.setIndex(I);
    this.labels = this.add(g, this.mat(G.LABEL_V, G.LABEL_F, { uTex: { value: tex } }, { depthTest: false, depthWrite: false, transparent: true }), 6);
    this.disposables.push(tex);
  }

  badges(places, icons) {
    if (!icons) return;
    const kinds = ['food', 'cafe', 'bank', 'hotel', 'metro', 'temple', 'hospital', 'cinema', 'museum', 'fuel', 'shop', 'bar', 'monument', 'pharmacy', 'parking', 'star'];
    const t = new CanvasTexture(icons);
    t.colorSpace = NoColorSpace;
    this.u.uIcons.value = t;
    const d = new Float32Array(places.length * 4);
    places.forEach((p, i) => d.set([p.p[0], p.p[1], Math.max(0, kinds.indexOf(p.k)), ((i * 0.618) % 1)], i * 4));
    const q = new PlaneGeometry(2, 2), g = new InstancedBufferGeometry();
    g.setAttribute('position', q.getAttribute('position'));
    g.setIndex(q.getIndex());
    g.setAttribute('aB', new InstancedBufferAttribute(d, 4));
    g.instanceCount = places.length;
    this.badge = this.add(g, this.mat(G.BADGE_V, G.BADGE_F), 22);
    this.disposables.push(t);
  }

  /** India Gate, 42 m: built from plain shapes, facing along Kartavya Path. */
  buildGate() {
    const group = new Group();
    const mat = this.mat(G.SOLID_V, G.GATE_F);
    const box = (w, h, d, x, y, z) => { const b = new BoxGeometry(w, h, d); b.translate(x, y + h / 2, z); const me = new Mesh(b, mat); me.frustumCulled = false; me.renderOrder = 20; group.add(me); this.disposables.push(b); };
    const s = new Shape([new Vector2(-14, 0), new Vector2(14, 0), new Vector2(14, 31), new Vector2(-14, 31)]);
    const hole = new ShapePath();
    hole.moveTo(-4.6, 0); hole.lineTo(-4.6, 18); hole.absarc(0, 18, 4.6, Math.PI, 0, true); hole.lineTo(4.6, 0); hole.closePath();
    s.holes.push(hole);
    const body = new ExtrudeGeometry(s, { depth: 12, bevelEnabled: false, curveSegments: 20 });
    body.translate(0, 0, -6);
    const main = new Mesh(body, mat);
    main.frustumCulled = false; main.renderOrder = 20;
    group.add(main);
    this.disposables.push(body);
    box(31, 2.4, 15, -0, 0, 0);
    box(30, 1.3, 14, 0, 26.5, 0);
    box(29.6, 1.1, 13.6, 0, 31, 0);
    box(26, 3.2, 11, 0, 32.1, 0);
    box(22, 2, 9, 0, 35.3, 0);
    box(17, 1.6, 7.4, 0, 37.3, 0);
    box(12, 1.4, 6, 0, 38.9, 0);
    for (const x of [-9.4, 9.4]) { box(5.6, 14, 12.7, x, 4, 0); box(6.4, 0.9, 13.2, x, 18, 0); }
    const e = this.track.at(this.track.length), a = Math.atan2(this.gate.y - e.z, this.gate.x - e.x);
    group.position.set(this.gate.x, 0, this.gate.y);
    group.rotation.y = -a + Math.PI / 2;
    this.gateGroup = group;
    this.scene.add(group);
  }

  buildArrow() {
    const mk = (pts) => {
      const s = new Shape(pts.map(([x, y]) => new Vector2((x - 24) / 17, (24 - y) / 17)));
      const g = new ExtrudeGeometry(s, { depth: 0.24, bevelEnabled: true, bevelSize: 0.07, bevelThickness: 0.07, bevelSegments: 1 });
      g.rotateX(-Math.PI / 2);
      return g;
    };
    this.arrowMat = this.mat(G.SOLID_V, G.ARROW_F, { uCol: { value: new Color('#fff') }, uRim: { value: new Color('#fff') }, uLit: { value: 1.1 } });
    this.rimMat = this.mat(G.SOLID_V, G.ARROW_F, { uCol: { value: new Color('#fff') }, uRim: { value: new Color('#fff') }, uLit: { value: 1 } });
    this.coneMat = this.mat(G.SOLID_V, G.CONE_F, { uCol: { value: new Color('#fff') }, uAmt: { value: 1 } }, { depthTest: true, depthWrite: false, transparent: true, blending: NormalBlending });
    this.arrow = new Group();
    this.body = new Group();
    this.shapes = {};
    for (const k of ARROWS) {
      const g = new Group();
      if (k === 'pixel') {
        PIXELS.forEach((row, y) => [...row].forEach((ch, x) => {
          if (ch !== 'X') return;
          const b = new BoxGeometry(0.235, 0.34, 0.235);
          b.translate((x - 3.5) * 0.235, 0.17, (y - 3.5) * 0.235);
          const me = new Mesh(b, this.arrowMat);
          me.frustumCulled = false; me.renderOrder = 30;
          g.add(me);
          this.disposables.push(b);
        }));
      } else {
        const geo = mk(OUTLINE[k]);
        const me = new Mesh(geo, this.arrowMat), rim = new Mesh(geo, this.rimMat);
        rim.scale.set(1.13, 0.35, 1.13);
        rim.position.y = -0.02;
        for (const x of [me, rim]) { x.frustumCulled = false; x.renderOrder = 30; g.add(x); }
        this.disposables.push(geo);
      }
      this.shapes[k] = g;
      this.body.add(g);
    }
    const cone = new Mesh(new PlaneGeometry(2, 2).rotateX(-Math.PI / 2), this.coneMat);
    cone.frustumCulled = false; cone.renderOrder = 8; cone.scale.setScalar(46);
    this.cone = cone;
    this.arrow.add(this.body, cone);
    this.scene.add(this.arrow);
  }

  post() {
    this.quadScene = new Scene();
    this.quadCam = new OrthographicCamera(-1, 1, 1, -1, 0, 1);
    this.quad = new Mesh(new PlaneGeometry(2, 2));
    this.quad.frustumCulled = false;
    this.quadScene.add(this.quad);
    const o = { depthTest: false, depthWrite: false, blending: NoBlending };
    this.down = this.mat(G.FULL_V, G.DOWN_F, { uTex: { value: null }, uPx: { value: new Vector2() }, uKnee: { value: 0 } }, o);
    this.up = this.mat(G.FULL_V, G.UP_F, { uTex: { value: null }, uPx: { value: new Vector2() }, uAmt: { value: 1 } }, { ...o, blending: AdditiveBlending, transparent: true });
    this.comp = this.mat(G.FULL_V, G.POST_F, {
      uTex: { value: null }, uDepth: { value: null }, uBloom: { value: null }, uInvVP: { value: new Matrix4() }, uRes: { value: new Vector2() }, uNF: { value: new Vector2() },
      uScale: { value: 1 }, uShock: { value: 0 }, uFade: { value: 1 },
    }, o);
    this.out = this.mat(G.FULL_V, G.OUT_F, { uTex: { value: null }, uGrain: { value: 0.028 }, uGain: { value: 1 } }, o);
    this.softMat = this.mat(G.FULL_V, G.SOFT_F, { uTex: { value: null }, uPx: { value: new Vector2() }, uAmt: { value: 0 }, uDim: { value: 0 }, uTint: { value: new Vector3() } }, { ...o, blending: NormalBlending, transparent: true });
    this.copy = this.mat(G.FULL_V, G.COPY_F, { uTex: { value: null }, uAmt: { value: 1 } }, { ...o, blending: AdditiveBlending, transparent: true });
  }

  setSize(w, h, scale = 1) {
    w = Math.max(2, Math.round(w)); h = Math.max(2, Math.round(h));
    if (this.size.x === w && this.size.y === h) return;
    this.size.set(w, h);
    this.scale = scale;
    this.free();
    const depth = new DepthTexture(w, h, UnsignedIntType);
    this.main = new WebGLRenderTarget(w, h, { type: HalfFloatType, samples: this.q === 0 ? 0 : 4, depthTexture: depth, minFilter: LinearFilter, magFilter: LinearFilter });
    this.mid = new WebGLRenderTarget(w, h, { type: HalfFloatType, depthBuffer: false });
    this.accum = this.q === 2 ? new WebGLRenderTarget(w, h, { type: FloatType, depthBuffer: false }) : null;
    this.mips = [];
    for (let i = 1; i <= (this.q === 0 ? 4 : 6); i++) this.mips.push(new WebGLRenderTarget(Math.max(2, w >> i), Math.max(2, h >> i), { type: HalfFloatType, depthBuffer: false }));
    this.camera.aspect = w / h;
  }

  pass(mat, target) {
    this.quad.material = mat;
    this.gl.setRenderTarget(target);
    this.gl.render(this.quadScene, this.quadCam);
  }

  /** Which world is around a point right now (same rule as the shader, without the ragged front). */
  worldAt(x, z) {
    let id = this.u.uBase.value;
    for (const w of this.waves) if (w.z > 0 && Math.hypot(x - w.x, z - w.y) < w.z) id = Math.round(w.w);
    return this.worlds[id];
  }

  setWaves(base, list) {
    this.u.uBase.value = this.index[base];
    this.waves.forEach((w, i) => { const l = list[i]; if (l) w.set(l.x, l.z, l.r, this.index[l.id]); else w.set(0, 0, 0, 0); });
  }

  /** Places the player: metres along the route; `off` moves it sideways. `s` scales it, `spin` turns it around itself. */
  place(m, { scale = 1, spin = 0, hop = 0, show = 1 } = {}) {
    const p = this.track.at(m), h = this.track.heading(m, 9);
    this.arrow.position.set(p.x, 0, p.z);
    this.arrow.rotation.y = -h;
    this.body.position.y = 1.4 + hop;
    this.body.rotation.y = spin;
    const lean = this.track.turn(m, 26);
    this.body.rotation.z = -lean * 0.35;
    this.body.scale.setScalar(5.2 * scale);
    this.arrow.visible = show > 0;
    const w = this.worldAt(p.x, p.z);
    for (const k of ARROWS) this.shapes[k].visible = k === w.map.arrow;
    this.arrowMat.uniforms.uCol.value.set(w.map.player);
    this.arrowMat.uniforms.uRim.value.set(w.map.player).multiplyScalar(0.55);
    this.rimMat.uniforms.uCol.value.set(w.map.playerStroke);
    this.rimMat.uniforms.uRim.value.set(w.map.playerStroke);
    this.coneMat.uniforms.uCol.value.set(w.map.player);
    this.u.uPlayer.value.set(p.x, p.z);
    this.u.uHead.value = m;
    return { ...p, heading: h, world: w };
  }

  draw() {
    const cam = this.camera;
    cam.updateProjectionMatrix();
    cam.updateMatrixWorld();
    this.u.uCam.value.copy(cam.position);
    const e = cam.matrixWorld.elements;
    this.u.uRight.value.set(e[0], e[2]);
    this.gl.setRenderTarget(this.main);
    this.gl.setClearColor(0x000000, 1);
    this.gl.clear(true, true, false);
    this.gl.render(this.floor, cam);
    this.gl.render(this.scene, cam);
    const M = this.mips;
    let src = this.main;
    M.forEach((t, i) => {
      this.down.uniforms.uTex.value = src.texture;
      this.down.uniforms.uPx.value.set(1 / src.width, 1 / src.height);
      this.down.uniforms.uKnee.value = i ? 0 : 0.72;
      this.pass(this.down, t);
      src = t;
    });
    for (let i = M.length - 1; i > 0; i--) {
      this.up.uniforms.uTex.value = M[i].texture;
      this.up.uniforms.uPx.value.set(1 / M[i].width, 1 / M[i].height);
      this.up.uniforms.uAmt.value = 0.72;
      this.pass(this.up, M[i - 1]);
    }
    const c = this.comp.uniforms;
    c.uTex.value = this.main.texture;
    c.uDepth.value = this.main.depthTexture;
    c.uBloom.value = M[0].texture;
    c.uRes.value.copy(this.size);
    c.uNF.value.set(cam.near, cam.far);
    c.uScale.value = this.scale;
    c.uInvVP.value.multiplyMatrices(cam.matrixWorld, cam.projectionMatrixInverse);
  }

  /** Everything after the 3D pass: the finish, the soft focus, the devices. Leaves the picture in `mid`. */
  finish() {
    this.pass(this.comp, this.mid);
    if (this.soft.amt > 0) {
      const S = this.softs ??= [1, 2, 3].map((i) => new WebGLRenderTarget(Math.max(2, this.size.x >> i), Math.max(2, this.size.y >> i), { type: HalfFloatType, depthBuffer: false }));
      let src = this.mid;
      this.down.uniforms.uKnee.value = 0;
      for (const t of S) { this.down.uniforms.uTex.value = src.texture; this.down.uniforms.uPx.value.set(1 / src.width, 1 / src.height); this.pass(this.down, t); src = t; }
      const u = this.softMat.uniforms;
      u.uTex.value = src.texture; u.uPx.value.set(1 / src.width, 1 / src.height); u.uAmt.value = this.soft.amt; u.uDim.value = this.soft.dim; u.uTint.value.set(...this.soft.tint);
      this.pass(this.softMat, this.mid);
    }
    for (const f of this.over) f(this.mid);
  }

  /** Draws one picture. target null: the canvas. */
  render(target = null) {
    this.draw();
    this.finish();
    this.out.uniforms.uTex.value = this.mid.texture;
    this.out.uniforms.uGain.value = 1;
    this.pass(this.out, target);
  }

  /** Film: averages several moments into one frame (a real shutter). `pose(i)` sets the scene for moment i. */
  expose(n, pose, target = null) {
    this.gl.setRenderTarget(this.accum);
    this.gl.setClearColor(0x000000, 0);
    this.gl.clear(true, false, false);
    for (let i = 0; i < n; i++) {
      pose(i);
      this.draw();
      this.finish();
      this.copy.uniforms.uTex.value = this.mid.texture;
      this.copy.uniforms.uAmt.value = 1 / n;
      this.pass(this.copy, this.accum);
    }
    this.out.uniforms.uTex.value = this.accum.texture;
    this.pass(this.out, target);
  }

  free() {
    for (const t of [this.main, this.mid, this.accum, ...(this.mips ?? []), ...(this.softs ?? [])]) { t?.depthTexture?.dispose(); t?.dispose(); }
    this.softs = null;
  }

  dispose() {
    this.free();
    for (const d of this.disposables) d.dispose();
    this.u.uPal.value.dispose();
  }
}
