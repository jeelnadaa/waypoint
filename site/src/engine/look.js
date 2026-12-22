// Art direction of the 3D city, one entry per world. Map colours are NOT here: they come from the app's own packs
// (worlds.json). This file only says how light, sky, roofs and lines behave.
// tall: building height factor. eave: roof edge overhang. ridge: how far the roof closes. wall: where the roof starts.
// edge: strength of drawn lines, glow: lines emit light instead of ink. night: how dark the shadow side gets.
export const LOOK = {
  tactical: { top: '#07110d', fog: '#12241b', sun: '#9fe8bd', tall: 1.25, eave: 1, ridge: 1, wall: 1, edge: 0.9, glow: 1, night: 0.55, haze: 1.0, spark: '#8affc0' },
  street: { top: '#1a1733', fog: '#e07a4a', sun: '#ffb070', tall: 1.35, eave: 1, ridge: 1, wall: 1, edge: 0, glow: 0, night: 0.35, haze: 0.75, spark: '#ffb35c' },
  frontier: { top: '#e9d3a2', fog: '#f0ddb2', sun: '#fff1cf', tall: 0.8, eave: 1.1, ridge: 0.3, wall: 0.62, edge: 0.9, glow: 0, night: 0.72, haze: 1.1, spark: '#a2321f' },
  neon: { top: '#04050e', fog: '#2a1050', sun: '#5a7cff', tall: 2.3, eave: 1, ridge: 1, wall: 1, edge: 0.55, glow: 1, night: 0.3, haze: 0.95, spark: '#ff2bd6' },
  blockworld: { top: '#4b9fe8', fog: '#bfe3f7', sun: '#fff6d8', tall: 1.2, eave: 1, ridge: 1, wall: 1, edge: 0, glow: 0, night: 0.62, haze: 0.7, spark: '#ffe14d' },
  retro: { top: '#14122b', fog: '#5a2a78', sun: '#ff9fb0', tall: 1.8, eave: 1, ridge: 1, wall: 1, edge: 0, glow: 0, night: 0.4, haze: 0.85, spark: '#ffcc00' },
  fantasy: { top: '#cdb6d9', fog: '#f2e4c4', sun: '#fff0cc', tall: 1.45, eave: 1.12, ridge: 0.06, wall: 0.55, edge: 0.8, glow: 0, night: 0.7, haze: 1.05, spark: '#e2b857' },
  ashlands: { top: '#5b4a35', fog: '#a9804f', sun: '#ffc27a', tall: 1.15, eave: 1, ridge: 1, wall: 0.7, edge: 0.12, glow: 0, night: 0.42, haze: 1.9, spark: '#f2c230' },
  inkblade: { top: '#f4efe4', fog: '#f3eee2', sun: '#ffffff', tall: 1.0, eave: 1.22, ridge: 0.42, wall: 0.7, edge: 1, glow: 0, night: 0.55, haze: 1.7, spark: '#c22b20' },
  deeporbit: { top: '#03040b', fog: '#1b1740', sun: '#b9c2ff', tall: 1.7, eave: 0.94, ridge: 0.8, wall: 0.82, edge: 0.75, glow: 1, night: 0.4, haze: 0.8, spark: '#ff8a5c' },
  blacktide: { top: '#7fb0ac', fog: '#e8d6a8', sun: '#fff0c8', tall: 0.85, eave: 1.08, ridge: 0.25, wall: 0.6, edge: 0.85, glow: 0, night: 0.7, haze: 1.0, spark: '#f0b84b' },
  // The map everybody already has: shown before the first world arrives. Not a pack, not in the app.
  plain: { top: '#d9dcdf', fog: '#d9dcdf', sun: '#ffffff', tall: 1, eave: 1, ridge: 1, wall: 1, edge: 0, glow: 0, night: 0.78, haze: 1.2, spark: '#ffffff' },
};

export const PLAIN = {
  id: 'plain',
  ui: { accent: '#8c9196' },
  map: {
    land: '#d3d6d9', water: '#c3c9ce', park: '#cdd1d3', building: '#dfe1e3', roadMinor: '#e6e8ea', roadMajor: '#eceeef', highway: '#f3f4f5', highwayCasing: '#bfc4c8',
    label: '#6d7378', labelHalo: '#ffffff', route: '#8c9196', routeCasing: '#777c80', player: '#7a7f84', playerStroke: '#ffffff', arrow: 'dart', poiShape: 'circle',
  },
};
