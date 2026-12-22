// Words that stand in the city. Built from thin slices of one drawn text, so any font becomes solid letters.
// A sign can belong to one world: then it only exists where that world has spread to, and the front turns one word into another.
import { BufferAttribute, CanvasTexture, InstancedBufferAttribute, InstancedBufferGeometry, Mesh, NoColorSpace, LinearMipmapLinearFilter, Vector2 } from 'three';
import { SIGN_V, SIGN_F } from './glsl.js';

export function drawText(text, { font, size = 300, spacing = 0, line = 1 }) {
  const rows = text.split('\n'), c = document.createElement('canvas'), x = c.getContext('2d');
  const set = () => { x.font = font.replace('$', `${size}px`); x.letterSpacing = `${spacing * size}px`; x.textBaseline = 'alphabetic'; };
  set();
  const m = rows.map((r) => x.measureText(r)), up = Math.max(...m.map((k) => k.actualBoundingBoxAscent)), low = Math.max(...m.map((k) => k.actualBoundingBoxDescent));
  const pad = Math.ceil(size * 0.06), wide = Math.max(...m.map((k) => k.actualBoundingBoxLeft + k.actualBoundingBoxRight));
  c.width = Math.ceil(wide + pad * 2); c.height = Math.ceil(up + low + pad * 2 + (rows.length - 1) * size * line);
  set();
  x.fillStyle = '#000'; x.fillRect(0, 0, c.width, c.height); x.fillStyle = '#fff';
  rows.forEach((r, i) => x.fillText(r, pad + m[i].actualBoundingBoxLeft, pad + up + i * size * line));
  return { canvas: c, cap: up, pad };
}

export class Sign {
  /** size: height of the capitals in metres. world: id it belongs to, or null for every world. */
  constructor(city, text, { font, size = 20, depth = 0.24, spacing = 0, world = null, slices = 20, color = null, line = 1.14 }) {
    const t = drawText(text, { font, spacing, line, size: 300 }), tex = new CanvasTexture(t.canvas);
    tex.colorSpace = NoColorSpace; tex.minFilter = LinearMipmapLinearFilter; tex.anisotropy = 8;
    const k = size / t.cap, w = t.canvas.width * k, h = t.canvas.height * k, y0 = -t.pad * k;
    const g = new InstancedBufferGeometry();
    g.setAttribute('position', new BufferAttribute(new Float32Array([-w / 2, y0, 0, w / 2, y0, 0, w / 2, y0 + h, 0, -w / 2, y0 + h, 0]), 3));
    g.setAttribute('uv', new BufferAttribute(new Float32Array([0, 0, 1, 0, 1, 1, 0, 1]), 2));
    g.setIndex([0, 1, 2, 0, 2, 3]);
    g.setAttribute('aL', new InstancedBufferAttribute(new Float32Array(Array.from({ length: slices }, (_, i) => i / (slices - 1))), 1));
    g.instanceCount = slices;
    this.width = w; this.size = size;
    this.mat = city.mat(SIGN_V, SIGN_F, {
      uTex: { value: tex }, uDeep: { value: size * depth }, uWorld: { value: world === null ? -1 : city.index[world] }, uShow: { value: 1 }, uTexel: { value: new Vector2(1 / t.canvas.width, 1 / t.canvas.height) },
      uTint: { value: color ?? [0, 0, 0, 0] }, uTall: { value: h }, uFog: { value: 1 },
    });
    this.mat.alphaToCoverage = true;
    this.mesh = new Mesh(g, this.mat);
    this.mesh.frustumCulled = false;
    this.mesh.renderOrder = 25;
    this.city = city;
    city.scene.add(this.mesh);
    city.disposables.push(g, tex);
  }

  /** Stands it `m` metres along the way, facing the driver. off: sideways, turn: extra rotation, flat: 1 lies on the ground. */
  put(m, { off = 0, y = 0, turn = 0, flat = 0, show = 1, scale = 1 } = {}) {
    const p = this.city.track.at(m), h = this.city.track.calm(m, 40);
    this.at(p.x + Math.cos(h) * off, p.z + Math.sin(h) * off, -h + turn, { y, flat, show, scale });
    return this;
  }

  at(x, z, yaw, { y = 0, flat = 0, show = 1, scale = 1 } = {}) {
    this.mesh.visible = show > 0;
    this.mat.uniforms.uShow.value = show;
    this.mesh.position.set(x, y, z);
    this.mesh.rotation.set(0, 0, 0);
    this.mesh.rotation.order = 'YXZ';
    this.mesh.rotation.y = yaw;
    this.mesh.rotation.x = -flat * Math.PI / 2;
    this.mesh.scale.setScalar(scale);
    return this;
  }
}
