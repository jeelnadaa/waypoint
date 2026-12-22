import { WebGLRenderer, LinearSRGBColorSpace } from 'three';
import { City, loadCity } from '../src/engine/city.js';
import { shoot } from '../src/engine/track.js';
import worlds from '../src/data/worlds.json';
const c = document.querySelector('canvas');
const gl = new WebGLRenderer({ canvas: c, antialias: false, powerPreference: 'high-performance', preserveDrawingBuffer: true });
gl.outputColorSpace = LinearSRGBColorSpace;
gl.setPixelRatio(1); gl.setSize(innerWidth, innerHeight, false);
const img = new Image(); img.src = '../static/data/icons.png'; await img.decode();
await document.fonts.load('700 60px Satoshi');
const city = new City(gl, { worlds, city: await loadCity('../static/'), icons: img, quality: 2 });
city.setSize(innerWidth, innerHeight, innerHeight / 1080);
window.city = city; window.shoot = shoot;
window.pose = ({ base = 'plain', waves = [], m = 300, t = 1, rig = {}, badge = 1 }) => {
  city.u.uTime.value = t; city.u.uBadge.value = badge;
  city.setWaves(base, waves.map((w) => ({ ...city.track.at(w.m ?? m), ...w })));
  city.place(m); shoot(city.camera, city.track, m, rig); city.render();
};
window.READY = true;
