// A phone (and a car screen) in front of the city: real app pictures on glass, in the same light and the same shutter.
import {
  BoxGeometry, CanvasTexture, Color, CustomBlending, CylinderGeometry, DataTexture, DoubleSide, ExtrudeGeometry, GLSL3, Group, HalfFloatType, LinearFilter, LinearMipmapLinearFilter, Mesh, NoColorSpace,
  OneFactor, OneMinusSrcAlphaFactor, AddEquation, PerspectiveCamera, PlaneGeometry, RawShaderMaterial, RGBAFormat, Scene, Shape, Texture, Vector2, WebGLRenderTarget,
} from 'three';
import * as G from './glsl.js';
import { drawText } from './sign.js';

const PRE = { blending: CustomBlending, blendEquation: AddEquation, blendSrc: OneFactor, blendDst: OneMinusSrcAlphaFactor, blendSrcAlpha: OneFactor, blendDstAlpha: OneMinusSrcAlphaFactor, transparent: true };
const clear = () => { const t = new DataTexture(new Uint8Array(4), 1, 1, RGBAFormat); t.needsUpdate = true; return t; };
const round = (w, h, r) => { const s = new Shape(), x = w / 2, y = h / 2; s.moveTo(-x + r, -y); s.lineTo(x - r, -y); s.absarc(x - r, -y + r, r, -Math.PI / 2, 0); s.lineTo(x, y - r); s.absarc(x - r, y - r, r, 0, Math.PI / 2); s.lineTo(-x + r, y); s.absarc(-x + r, y - r, r, Math.PI / 2, Math.PI); s.lineTo(-x, -y + r); s.absarc(-x + r, -y + r, r, Math.PI, Math.PI * 1.5); return s; };

export function picture(img, mips = true) {
  const t = new Texture(img);
  t.colorSpace = NoColorSpace; t.generateMipmaps = mips; t.minFilter = mips ? LinearMipmapLinearFilter : LinearFilter; t.anisotropy = 8; t.premultiplyAlpha = false; t.needsUpdate = true;
  return t;
}

export class Stage {
  constructor(city) {
    this.city = city;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(26, 1, 0.1, 60);
    this.camera.position.z = 8;
    this.on = false;
    this.layer = this.mat(G.FULL_V, G.LAYER_F, { uTex: { value: null } }, { depthTest: false, depthWrite: false, ...PRE });
    this.words = [];
    city.over.push((target) => this.draw(target));
  }

  mat(v, f, u, o = {}) { const m = new RawShaderMaterial({ glslVersion: GLSL3, vertexShader: v, fragmentShader: f, uniforms: u, ...o }); this.city.disposables.push(m); return m; }

  draw(target) {
    if (!this.on) return;
    const { x, y } = this.city.size, gl = this.city.gl;
    if (!this.rt || this.rt.width !== x || this.rt.height !== y) { this.rt?.dispose(); this.rt = new WebGLRenderTarget(x, y, { type: HalfFloatType, samples: 4 }); }
    this.camera.aspect = x / y;
    this.camera.updateProjectionMatrix();
    gl.setRenderTarget(this.rt); gl.setClearColor(0x000000, 0); gl.clear(true, true, false);
    gl.render(this.scene, this.camera);
    this.layer.uniforms.uTex.value = this.rt.texture;
    this.city.pass(this.layer, target);
  }

  device(o) { const d = new Device(this, o); this.scene.add(d.group); return d; }

  /** Flat words behind or beside the devices. size: height of the capitals in stage units (the picture is about 3.7 high at z 0). */
  word(text, { font, size, spacing = 0, line = 1.05, color = '#fff' }) {
    const t = drawText(text, { font, spacing, line, size: 260 }), tex = new CanvasTexture(t.canvas), k = size / t.cap;
    tex.colorSpace = NoColorSpace; tex.anisotropy = 8;
    const m = this.mat(G.DEV_V, G.WORD_F, { uTex: { value: tex }, uCol: { value: new Color(color) }, uAmt: { value: 1 }, uWipe: { value: 1 } }, { depthTest: true, depthWrite: false, side: DoubleSide, ...PRE });
    const me = new Mesh(new PlaneGeometry(t.canvas.width * k, t.canvas.height * k), m);
    me.renderOrder = -1;
    me.w = t.canvas.width * k; me.h = t.canvas.height * k;
    me.visible = false;
    this.scene.add(me);
    this.words.push(me);
    return me;
  }
}

class Device {
  constructor(stage, { w = 0.9, h = 2, depth = 0.085, radius = 0.13, bezel = 0.026, kind = 'phone' }) {
    this.group = new Group();
    this.asp = w / h;
    const c = stage.city;
    this.bodyU = { uGlow: { value: new Color('#fff') }, uBase: { value: new Color(kind === 'phone' ? '#0c0e11' : '#08090b') }, uShine: { value: 1 } };
    const body = stage.mat(G.DEV_V, G.BODY_F, this.bodyU, { side: DoubleSide });
    const add = (g, m, order, x = 0, y = 0, z = 0) => { const me = new Mesh(g, m); me.position.set(x, y, z); me.renderOrder = order; this.group.add(me); c.disposables.push(g); return me; };
    const e = new ExtrudeGeometry(round(w + bezel * 2 - 0.03, h + bezel * 2 - 0.03, radius + bezel - 0.015), { depth: depth - 0.03, bevelEnabled: true, bevelSize: 0.015, bevelThickness: 0.015, bevelSegments: 5, curveSegments: 20 });
    e.translate(0, 0, -depth + 0.015);
    add(e, body, 1);
    this.su = {
      uMapA: { value: clear() }, uLayA: { value: clear() }, uMapB: { value: clear() }, uLayB: { value: clear() }, uMix: { value: 0 }, uAsp: { value: this.asp }, uRad: { value: radius / h }, uOn: { value: 1 }, uGlare: { value: 0.10 },
      uFrom: { value: new Vector2(0.5, 0.36) }, uFront: { value: new Color('#fff') },
    };
    add(new PlaneGeometry(w, h), stage.mat(G.DEV_V, G.SCREEN_F, this.su, { ...PRE }), 2, 0, 0, 0.0165);
    if (kind === 'phone') {
      const side = new BoxGeometry(0.014, 0.26, 0.03), s2 = new BoxGeometry(0.014, 0.13, 0.03);
      add(side, body, 1, w / 2 + bezel + 0.004, h * 0.13, -depth / 2 + 0.015); add(s2, body, 1, w / 2 + bezel + 0.004, h * 0.27, -depth / 2 + 0.015);
      const isl = new ExtrudeGeometry(round(w * 0.86, 0.23, 0.115), { depth: 0.022, bevelEnabled: true, bevelSize: 0.008, bevelThickness: 0.008, bevelSegments: 3 });
      add(isl, body, 1, 0, h * 0.36, -depth - 0.024);
      const lens = new CylinderGeometry(0.075, 0.075, 0.02, 40); lens.rotateX(Math.PI / 2);
      for (const x of [-0.24, -0.04]) add(lens, body, 1, x, h * 0.36, -depth - 0.04);
    }
    this.shadeU = { uAmt: { value: 0.5 }, uAsp: { value: this.asp }, uCol: { value: new Color(0, 0, 0) } };
    this.shade = add(new PlaneGeometry(w * 2.3 + 0.4, h * 1.55), stage.mat(G.DEV_V, G.SHADE_F, this.shadeU, { depthWrite: false, side: DoubleSide, ...PRE }), 0, 0.05, -0.1, -0.22);
  }

  show({ x = 0, y = 0, z = 0, rx = 0, ry = 0, rz = 0, scale = 1 }) { this.group.visible = true; this.group.position.set(x, y, z); this.group.rotation.set(rx, ry, rz); this.group.scale.setScalar(scale); }

  screen(a, b, k = 0) { const u = this.su; u.uMapA.value = a.map; u.uLayA.value = a.layer ?? NONE; if (b) { u.uMapB.value = b.map; u.uLayB.value = b.layer ?? NONE; } u.uMix.value = b ? k : 0; }
}
const NONE = clear();
