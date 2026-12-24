import * as T from './vendor/three.module.js';
import { GLTFLoader } from './vendor/GLTFLoader.js';
import { load, forget } from './files.js';

/** Feel of each weapon. Damage and the real speed limit live in Room.kt. */
export const WEAPONS = {
  rifle: { name: 'רובה', mag: 30, every: 112, auto: true, reload: 2.5, kick: 0.42, zoom: 1.7, about: 'אוטומטי, 30 כדורים' },
  pistol: { name: 'אקדח', mag: 12, every: 230, auto: false, reload: 1.9, kick: 0.9, zoom: 1.5, about: 'מדויק ומהיר לטעינה' },
  sniper: { name: 'צלף', mag: 5, every: 1450, auto: false, reload: 3, kick: 2, zoom: 3, about: 'פגיעה חזקה, קצב איטי' },
};

const v = (x, y, z) => new T.Vector3(x, y, z);
const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
const smooth = x => { x = clamp(x); return x * x * (3 - 2 * x); };
/** Value on a timeline of [time, value] points, eased between them. */
function track(t, keys) {
  if (t <= keys[0][0]) return keys[0][1];
  for (let i = 1; i < keys.length; i++) if (t < keys[i][0]) {
    const [a, x] = keys[i - 1], [b, y] = keys[i];
    return x + (y - x) * smooth((t - a) / (b - a));
  }
  return keys.at(-1)[1];
}

// How each weapon is held, in its own space (metres, muzzle towards -z). A grip is: where the middle of the palm is,
// which way the fingers point, which way the palm faces, and how far each finger is closed (index, middle, ring, pinky, thumb).
const HOLD = {
  rifle: {
    eye: v(-0.0008, 0.1, 0.03), hip: v(0.082, -0.108, -0.2), aimZ: -0.115, muzzle: v(0, 0.012, -0.55), port: v(0.03, 0.02, -0.04), case: [0.0048, 0.044],
    right: { at: v(0.021, -0.066, 0.1), f: v(-0.1, -0.42, -1), p: v(-1, 0, 0.12), curl: [0.35, 1.15, 1.2, 1.2, 0.55] },
    left: { at: v(-0.008, -0.03, -0.25), f: v(0.62, 0.12, -0.78), p: v(0.05, 1, 0.1), curl: [0.62, 0.7, 0.75, 0.8, 0.3] },
    grab: { at: v(-0.034, -0.12, -0.055), f: v(0.05, 0.25, -1), p: v(1, 0, 0), curl: [0.75, 0.8, 0.85, 0.9, 0.5] },
  },
  pistol: {
    eye: v(0, 0.0795, 0.03), hip: v(0.062, -0.108, -0.25), aimZ: -0.3, muzzle: v(0, 0.061, -0.18), port: v(0.015, 0.075, -0.03), case: [0.0048, 0.019], magAt: v(0, 0, -0.093),
    right: { at: v(0.02, -0.008, 0.026), f: v(-0.12, -0.2, -1), p: v(-1, 0, -0.05), curl: [0.4, 0.98, 1.0, 1.0, 0.25] },
    left: { at: v(-0.036, -0.03, -0.004), f: v(0.18, -0.42, -1), p: v(1, 0.05, 0.12), curl: [0.95, 1.0, 1.02, 1.05, 0.45] },
    grab: { at: v(-0.01, -0.075, 0.02), f: v(0.3, 0.25, -1), p: v(0.35, 1, 0), curl: [0.55, 0.6, 0.65, 0.7, 0.3] },
  },
  sniper: {
    eye: v(0, 0.083, 0.27), hip: v(0.088, -0.118, -0.4), aimZ: -0.1, muzzle: v(0, 0.045, -0.61), port: v(0.02, 0.05, 0.16), case: [0.006, 0.054],
    right: { at: v(0.028, -0.03, 0.36), f: v(-0.15, -0.35, -1), p: v(-1, -0.12, 0.1), curl: [0.4, 1.05, 1.1, 1.15, 0.6] },
    left: { at: v(0.002, -0.008, -0.13), f: v(0.62, 0.12, -0.78), p: v(0.05, 1, 0.1), curl: [0.6, 0.68, 0.72, 0.78, 0.3] },
    grab: { at: v(-0.02, -0.11, 0.14), f: v(0.3, 0.3, -1), p: v(0.3, 1, 0), curl: [0.6, 0.65, 0.7, 0.75, 0.4] },
    bolt: { at: v(0.062, 0.035, 0.2), f: v(-0.55, -0.15, -0.8), p: v(-0.5, -0.75, 0.2), curl: [0.9, 1.05, 1.1, 1.1, 0.5] },
  },
};

// ---- pictures made in code ----

function paint(size, draw) {
  const c = document.createElement('canvas'); c.width = c.height = size;
  draw(c.getContext('2d'), size);
  const t = new T.CanvasTexture(c); t.colorSpace = T.SRGBColorSpace;
  return t;
}
const radial = (g, x, y, r, stops) => { const f = g.createRadialGradient(x, y, 0, x, y, r); stops.forEach(([o, c]) => f.addColorStop(o, c)); g.fillStyle = f; g.fillRect(0, 0, g.canvas.width, g.canvas.height); };

const flashes = () => Array.from({ length: 4 }, () => paint(256, (g, n) => {
  g.globalCompositeOperation = 'lighter'; g.translate(n / 2, n / 2);
  for (let i = 0; i < 26; i++) { // ragged tongues of burning gas
    const a = Math.random() * 7, l = n * (0.13 + Math.random() ** 2 * 0.36), w = n * (0.02 + Math.random() * 0.035);
    g.save(); g.rotate(a);
    const f = g.createLinearGradient(0, 0, l, 0); f.addColorStop(0, 'rgba(255,236,190,.55)'); f.addColorStop(0.4, 'rgba(255,160,60,.3)'); f.addColorStop(1, 'rgba(255,80,10,0)');
    g.fillStyle = f; g.beginPath(); g.moveTo(0, -w); g.quadraticCurveTo(l * 0.6, -w * (0.4 + Math.random()), l, 0); g.quadraticCurveTo(l * 0.6, w * (0.4 + Math.random()), 0, w); g.fill(); g.restore();
  }
  g.translate(-n / 2, -n / 2);
  radial(g, n / 2, n / 2, n * 0.5, [[0, 'rgba(255,250,235,1)'], [0.1, 'rgba(255,225,160,.85)'], [0.3, 'rgba(255,140,50,.22)'], [1, 'rgba(255,90,20,0)']]);
}));
const puff = () => paint(128, (g, n) => {
  for (let i = 0; i < 34; i++) {
    const a = Math.random() * 7, d = Math.random() * n * 0.24, r = n * (0.08 + Math.random() * 0.15);
    const x = n / 2 + Math.cos(a) * d, y = n / 2 + Math.sin(a) * d;
    radial(g, x, y, r, [[0, 'rgba(255,255,255,.12)'], [1, 'rgba(255,255,255,0)']]);
  }
});
/** Chipped plaster: a dark hole, a pale broken rim, fine cracks. */
const holes = () => Array.from({ length: 3 }, () => paint(128, (g, n) => {
  const c = n / 2; g.translate(c, c);
  const blob = (r, rough) => { g.beginPath(); for (let i = 0; i <= 26; i++) { const a = i / 26 * Math.PI * 2, q = r * (1 + (Math.random() - 0.5) * rough); g.lineTo(Math.cos(a) * q, Math.sin(a) * q); } g.fill(); };
  g.shadowBlur = n * 0.08; g.shadowColor = 'rgba(0,0,0,.5)'; g.fillStyle = 'rgba(120,112,104,.5)'; blob(n * 0.2, 0.5);
  g.shadowBlur = 0; g.fillStyle = 'rgba(214,206,196,.95)'; blob(n * 0.17, 0.55); g.fillStyle = 'rgba(150,140,130,.9)'; blob(n * 0.115, 0.4);
  g.fillStyle = '#14100e'; blob(n * 0.075, 0.25);
  g.strokeStyle = 'rgba(40,34,30,.55)';
  for (let i = 0; i < 7; i++) { let a = Math.random() * 7, r = n * 0.12; g.lineWidth = 1.4; g.beginPath(); g.moveTo(Math.cos(a) * r, Math.sin(a) * r); const end = n * (0.2 + Math.random() * 0.22); while (r < end) { r += n * 0.04; a += (Math.random() - 0.5) * 0.3; g.lineTo(Math.cos(a) * r, Math.sin(a) * r); } g.stroke(); }
}));

/** Lights the weapon with the room: the camera picture becomes what the metal reflects. */
function roomLight(renderer, scene) {
  const W = 64, H = 32, small = document.createElement('canvas'); small.width = W; small.height = H;
  const g = small.getContext('2d', { willReadFrequently: true });
  const data = new Float32Array(W * H * 4), tex = new T.DataTexture(data, W, H, T.RGBAFormat, T.FloatType);
  tex.mapping = T.EquirectangularReflectionMapping; tex.colorSpace = T.LinearSRGBColorSpace; tex.minFilter = tex.magFilter = T.LinearFilter;
  const pmrem = new T.PMREMGenerator(renderer);
  const key = new T.DirectionalLight(0xffffff, 2); key.position.set(-0.5, 1.2, 0.5); key.castShadow = true;
  key.shadow.mapSize.set(1024, 1024); Object.assign(key.shadow.camera, { left: -0.6, right: 0.6, top: 0.6, bottom: -0.6, near: 0.1, far: 3 }); key.shadow.bias = -0.0006; key.shadow.normalBias = 0.002; key.shadow.radius = 4;
  key.target.position.set(0, -0.1, -0.4); scene.add(key, key.target);
  const want = { c: new T.Color(1, 1, 1), i: 2, x: -0.5 };
  let env = null;
  function apply(stiff) {
    const px = g.getImageData(0, 0, W, H).data, sum = [0, 0, 0]; let left = 0, right = 0;
    for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
      const i = (y * W + x) * 4, o = ((H - 1 - y) * W + x) * 4;
      const rgb = [0, 1, 2].map(k => (px[i + k] / 255) ** 2.2), l = rgb[0] * 0.3 + rgb[1] * 0.6 + rgb[2] * 0.1;
      // A photo clips lamps and windows to white; give them back some of their real strength.
      const boost = 1 + 7 * smooth((l - 0.55) / 0.4), up = 1 - y / H;
      for (let k = 0; k < 3; k++) { data[o + k] = rgb[k] * boost * (0.45 + up * 1.1); sum[k] += rgb[k]; }
      data[o + 3] = 1;
      if (x < W / 2) left += l * boost; else right += l * boost;
    }
    tex.needsUpdate = true;
    const next = pmrem.fromEquirectangular(tex, env); env = next; scene.environment = env.texture;
    const m = Math.max(...sum, 1e-3), mean = (sum[0] + sum[1] + sum[2]) / 3 / W / H;
    want.c.setRGB(sum[0] / m, sum[1] / m, sum[2] / m).lerp(new T.Color(1, 1, 1), 0.35); want.i = clamp(mean * 7, 0.25, 3.2); want.x = (right - left) / (right + left + 1e-3) * 2.2;
    if (stiff) follow(1);
  }
  function follow(k) { key.color.lerp(want.c, k); key.intensity += (want.i - key.intensity) * k; key.position.x += (want.x - key.position.x) * k; }
  return {
    follow,
    shadows(on) { key.castShadow = on; },
    studio() {
      g.fillStyle = '#4a4643'; g.fillRect(0, 0, W, H); const s = g.createLinearGradient(0, 0, 0, H); s.addColorStop(0, '#cfc9c4'); s.addColorStop(1, '#3a2620'); g.fillStyle = s; g.fillRect(0, 0, W, H);
      g.fillStyle = '#fff'; g.fillRect(6, 4, 12, 7); g.fillRect(40, 3, 16, 5); g.fillStyle = '#ffd7c4'; g.fillRect(26, 12, 5, 9); apply(true);
    },
    see(video) {
      if (!video.videoWidth) return;
      // The camera only sees ahead. Mirror it around so the picture closes on itself with no seam.
      g.filter = 'blur(1px)'; g.drawImage(video, W / 4, 0, W / 2, H);
      g.save(); g.translate(W / 4, 0); g.scale(-1, 1); g.drawImage(video, 0, 0, video.videoWidth / 2, video.videoHeight, 0, 0, W / 4, H); g.restore();
      g.save(); g.translate(W, 0); g.scale(-1, 1); g.drawImage(video, video.videoWidth / 2, 0, video.videoWidth / 2, video.videoHeight, 0, 0, W / 4, H); g.restore();
      g.filter = 'none'; apply(false);
    },
  };
}

// ---- arms ----

const FINGERS = ['index', 'middle', 'ring', 'pinky'];

/** Two arms on a skeleton. Hands go where the weapon needs them; elbows and fingers follow. */
function rig(root) {
  root.updateMatrixWorld(true);
  const bones = {}; root.traverse(o => { if (o.isBone) bones[o.name] = o; if (o.isMesh) { o.frustumCulled = false; o.castShadow = o.receiveShadow = true; } });
  const mats = []; root.traverse(o => { if (o.isMesh) mats.push(o.material); });
  for (const m of mats) { if (m.name === 'glove') { m.color.set(0x5b5854); m.roughness = 0.6; } else { m.color.set(0x4a4b3d); } m.side = T.DoubleSide; }
  const P = (n) => bones[n].getWorldPosition(v(0, 0, 0));
  const sides = {};
  for (const s of ['R', 'L']) {
    const wrist = P('hand' + s), knuckle = P('f_middle01' + s), across = P('f_pinky01' + s).sub(P('f_index01' + s)).normalize();
    const f = knuckle.clone().sub(wrist).normalize();
    // Palm side is where the thumb is, off the plane of the hand.
    let p = new T.Vector3().crossVectors(across, f).normalize(); if (p.dot(P('thumb03' + s).sub(wrist)) < 0) p.negate();
    const hinge = new T.Vector3().crossVectors(f, p).normalize(); // turning around this closes a finger
    const joint = (name, axis) => { const b = bones[name], q = b.getWorldQuaternion(new T.Quaternion()); return { b, rest: b.quaternion.clone(), axis: axis.clone().applyQuaternion(q.invert()) }; };
    sides[s] = {
      wrist, f, p, palm: wrist.clone().lerp(knuckle, 0.72).addScaledVector(p, 0.016),
      frame: new T.Matrix4().makeBasis(hinge, f, p).transpose(),
      elbow: P('forearm' + s), shoulder: P('upper_arm' + s),
      fingers: FINGERS.map(n => [1, 2, 3].map(i => joint(`f_${n}0${i}${s}`, hinge))),
      thumb: [1, 2, 3].map(i => joint(`thumb0${i}${s}`, new T.Vector3().crossVectors(P('thumb03' + s).sub(P('thumb01' + s)).normalize(), p).add(f.clone().multiplyScalar(s === 'R' ? 0.4 : -0.4)).normalize())),
      control: bones['handcontrol' + s] || bones['hand' + s + 'control'] || bones['hand' + s].parent, upper: bones['upper_arm' + s], fore: bones['forearm' + s],
      rest: {}, up: s === 'R' ? v(0.34, -0.42, 0.12) : v(-0.3, -0.42, 0.06),
    };
    for (const n of ['control', 'upper', 'fore']) { sides[s].rest[n] = sides[s][n].matrixWorld.clone(); }
  }
  const M = new T.Matrix4(), B = new T.Matrix4(), q = new T.Quaternion(), q2 = new T.Quaternion(), one = v(1, 1, 1);
  /** Moves a bone as if its rest pose were turned by `turn` around `from` and carried to `to`. */
  function put(bone, rest, turn, from, to) {
    M.makeTranslation(to).multiply(B.makeRotationFromQuaternion(turn)).multiply(B.makeTranslation(-from.x, -from.y, -from.z)).multiply(rest);
    bone.parent.updateWorldMatrix(true, false);
    M.premultiply(B.copy(root.matrixWorld)); // rest poses are in the root's space
    M.premultiply(B.copy(bone.parent.matrixWorld).invert());
    M.decompose(bone.position, bone.quaternion, bone.scale);
    bone.updateMatrixWorld(true);
  }
  const F = v(0, 0, 0), Pn = v(0, 0, 0), H = v(0, 0, 0), wrist = v(0, 0, 0), dir = v(0, 0, 0), elbow = v(0, 0, 0), t1 = v(0, 0, 0);
  return {
    root,
    /** grip in the space of `model`, whose place relative to the camera is `at` (a matrix). */
    hold(s, grip, at) {
      const a = sides[s];
      F.copy(grip.f).normalize().transformDirection(at); Pn.copy(grip.p).transformDirection(at);
      H.crossVectors(F, Pn).normalize(); Pn.crossVectors(H, F).normalize();
      q.setFromRotationMatrix(M.makeBasis(H, F, Pn).multiply(a.frame));
      wrist.copy(a.palm).sub(a.wrist).applyQuaternion(q).negate().add(t1.copy(grip.at).applyMatrix4(at));
      put(a.control, a.rest.control, q, a.wrist, wrist);
      // The elbow: two bones of known length between shoulder and wrist, bending down and out.
      const L1 = a.shoulder.distanceTo(a.elbow), L2 = a.elbow.distanceTo(a.wrist);
      dir.copy(wrist).sub(a.up); const d = clamp(dir.length(), 0.05, (L1 + L2) * 0.995); dir.normalize();
      const along = (L1 * L1 - L2 * L2 + d * d) / (2 * d), off = Math.sqrt(Math.max(0, L1 * L1 - along * along));
      t1.set(s === 'R' ? 0.6 : -0.6, -1, 0.35); t1.addScaledVector(dir, -t1.dot(dir)).normalize();
      elbow.copy(a.up).addScaledVector(dir, along).addScaledVector(t1, off);
      // Too far to reach: let the shoulder come along rather than stretch the wrist.
      t1.copy(wrist).sub(elbow); if (Math.abs(t1.length() - L2) > 0.002) elbow.copy(wrist).addScaledVector(t1.normalize(), -L2);
      dir.copy(a.wrist).sub(a.elbow).normalize().applyQuaternion(q);
      q2.setFromUnitVectors(dir, t1.copy(wrist).sub(elbow).normalize()).multiply(q);
      put(a.fore.parent === a.upper ? a.upper : a.fore, a.rest.upper, q2, a.elbow, elbow);
      put(a.fore, a.rest.fore, q2, a.elbow, elbow);
      grip.curl.slice(0, 4).forEach((c, i) => a.fingers[i].forEach((j, k) => j.b.quaternion.copy(j.rest).multiply(q2.setFromAxisAngle(j.axis, c * [0.85, 1.15, 0.75][k]))));
      a.thumb.forEach((j, k) => j.b.quaternion.copy(j.rest).multiply(q2.setFromAxisAngle(j.axis, grip.curl[4] * [0.5, 0.7, 0.6][k])));
    },
    finger(s, i, c) { sides[s].fingers[i].forEach((j, k) => j.b.quaternion.copy(j.rest).multiply(q2.setFromAxisAngle(j.axis, c * [0.85, 1.15, 0.75][k]))); },
  };
}
const mix = (a, b, k) => k <= 0 ? a : k >= 1 ? b : { at: a.at.clone().lerp(b.at, k), f: a.f.clone().normalize().lerp(b.f.clone().normalize(), k), p: a.p.clone().normalize().lerp(b.p.clone().normalize(), k), curl: a.curl.map((c, i) => c + (b.curl[i] - c) * k) };
const shifted = (g, x, y, z) => ({ ...g, at: g.at.clone().add(v(x, y, z)) });

/** A red-dot sight: a short open tube, so what you aim at stays in plain view. */
function redDot() {
  const g = new T.Group(), metal = new T.MeshStandardMaterial({ color: 0x1b1c1e, roughness: 0.48, metalness: 0.75 }), rough = new T.MeshStandardMaterial({ color: 0x232426, roughness: 0.8, metalness: 0.4 });
  const add = (geo, m, x = 0, y = 0, z = 0, rx = 0, rz = 0) => { const o = new T.Mesh(geo, m); o.position.set(x, y, z); o.rotation.set(rx, 0, rz); o.castShadow = o.receiveShadow = true; g.add(o); return o; };
  const R = 0.0165, tube = [[R - 0.0022, -0.026], [R + 0.0012, -0.026], [R + 0.0016, -0.0245], [R + 0.0016, -0.017], [R, -0.0155], [R, 0.0155], [R + 0.0016, 0.017], [R + 0.0016, 0.0245], [R + 0.0012, 0.026], [R - 0.0022, 0.026], [R - 0.0022, -0.026]];
  metal.side = T.DoubleSide;
  add(new T.LatheGeometry(tube.map(([x, y]) => new T.Vector2(x, y)), 48), metal, 0, 0, 0, Math.PI / 2);
  add(new T.CylinderGeometry(0.0062, 0.0066, 0.009, 24), rough, 0.0195, 0, 0, 0, Math.PI / 2); add(new T.CylinderGeometry(0.0058, 0.0062, 0.007, 24), rough, 0, 0.0185, 0);
  add(new T.BoxGeometry(0.013, 0.036, 0.03), metal, 0, -0.032, 0); add(new T.BoxGeometry(0.026, 0.008, 0.036), rough, 0, -0.051, 0); add(new T.CylinderGeometry(0.004, 0.004, 0.034, 6), metal, 0, -0.0515, 0.006, 0, Math.PI / 2);
  const glass = add(new T.CircleGeometry(R - 0.002, 40), new T.MeshPhysicalMaterial({ color: 0x9fd0ff, roughness: 0.02, metalness: 0, transparent: true, opacity: 0.1, side: T.DoubleSide, depthWrite: false }), 0, 0, -0.018); glass.castShadow = false;
  const glow = paint(64, (c, n) => radial(c, n / 2, n / 2, n / 2, [[0, 'rgba(255,120,100,1)'], [0.22, 'rgba(255,30,15,1)'], [0.4, 'rgba(255,10,0,.35)'], [1, 'rgba(255,0,0,0)']]));
  const dot = new T.Sprite(new T.SpriteMaterial({ map: glow, transparent: true, depthWrite: false, toneMapped: false })); dot.scale.setScalar(0.0042); dot.position.z = -0.017; g.add(dot);
  g.position.set(-0.0008, 0.1, 0.0); return g;
}

// ---- the view ----

export function createView(canvas, video) {
  const renderer = new T.WebGLRenderer({ canvas, alpha: true, antialias: true, powerPreference: 'high-performance' });
  const sharp = Math.min(devicePixelRatio, 2); renderer.setPixelRatio(sharp);
  renderer.toneMapping = T.ACESFilmicToneMapping; renderer.toneMappingExposure = 1.35;
  renderer.shadowMap.enabled = true; renderer.shadowMap.type = T.PCFShadowMap; renderer.autoClear = false;
  const scene = new T.Scene(), camera = new T.PerspectiveCamera(50, 2, 0.01, 10);
  const world = new T.Scene(), lens = new T.PerspectiveCamera(42, 2, 0.05, 20); // things that stay put in the room
  const light = roomLight(renderer, scene);
  const fire = new T.PointLight(0xffa450, 0, 1.6, 1.6); scene.add(fire);
  const holder = new T.Group(); scene.add(holder);
  const models = {}; let arms = null;

  const loader = new GLTFLoader(), get = async n => { const path = `models/${n}.glb`, g = await loader.parseAsync(await load(path), ''); forget(path); return g; };
  let ready = null;
  const start = () => Promise.all(['rifle', 'pistol', 'sniper', 'arms'].map(get)).then(([r, p, s, a]) => {
    for (const [n, g] of Object.entries({ rifle: r, pistol: p, sniper: s })) {
      const m = { g: new T.Group(), hold: HOLD[n] };
      for (const o of [...g.scene.children]) { m[o.name] = o; o.userData.home = o.position.clone(); m.g.add(o); }
      m.g.traverse(o => { if (o.isMesh) { o.castShadow = o.receiveShadow = true; o.material.envMapIntensity = n === 'rifle' ? 1.7 : 1.3; if (n === 'rifle') o.material.color.setScalar(1.15); if (o.material.map) o.material.map.anisotropy = 4; } });
      m.shell?.removeFromParent(); m.rear?.removeFromParent();
      if (n === 'rifle') m.g.add(redDot());
      if (m.hold.magAt) m.mag.userData.home.copy(m.hold.magAt);
      m.g.visible = false; holder.add(m.g); models[n] = m;
    }
    arms = rig(a.scene); scene.add(a.scene);
    use(name);
  });

  // Particles are drawn from fixed pools, so a long fight never piles up memory.
  const flashTex = flashes(), smokeTex = puff(), holeTex = holes();
  const flash = new T.Sprite(new T.SpriteMaterial({ map: flashTex[0], blending: T.AdditiveBlending, depthWrite: false, toneMapped: false })); flash.visible = false; scene.add(flash);
  const pool = (n, make, home) => Array.from({ length: n }, () => { const m = make(); m.visible = false; home.add(m); return { m, v: v(0, 0, 0), born: 0, life: 1 }; });
  const next = p => { const x = p.shift(); p.push(x); return x; };
  const smoke = pool(26, () => new T.Sprite(new T.SpriteMaterial({ map: smokeTex, transparent: true, depthWrite: false, opacity: 0 })), scene);
  const dust = pool(22, () => new T.Sprite(new T.SpriteMaterial({ map: smokeTex, transparent: true, depthWrite: false, opacity: 0, color: 0xcfc6ba })), world);
  const chips = pool(60, () => new T.Mesh(new T.TetrahedronGeometry(0.006), new T.MeshBasicMaterial({ color: 0xb9afa3, transparent: true })), world);
  const marks = pool(24, () => new T.Mesh(new T.PlaneGeometry(0.11, 0.11), new T.MeshBasicMaterial({ map: holeTex[0], transparent: true, depthWrite: false })), world);
  const sparks = pool(40, () => new T.Mesh(new T.BoxGeometry(0.0035, 0.0035, 0.03), new T.MeshBasicMaterial({ color: 0xffd890, transparent: true, blending: T.AdditiveBlending, depthWrite: false, toneMapped: false })), world);
  const brass = new T.MeshStandardMaterial({ color: 0xd8a24a, metalness: 1, roughness: 0.28 });
  const shells = pool(12, () => { const m = new T.Mesh(new T.LatheGeometry([[0, 0], [1, 0], [1, 0.05], [0.85, 0.07], [0.85, 0.1], [1, 0.13], [0.98, 0.78], [0.72, 0.86], [0.72, 1], [0.62, 1], [0.62, 0.3], [0, 0.3]].map(([r, y]) => new T.Vector2(r, y)), 14), brass); m.castShadow = true; return m; }, scene);

  let name = 'rifle', cur = null, aiming = false, aim = 0, kick = 0, side = 0, bolt = 0, flashUntil = 0, reloadAt = -9, reloadLen = 1, empty = false, swap = 1, time = 0, show = false, isDown = false, down = 0, heat = 0, zoom = 1, shotAt = -9, trigger = 0, fresh = false;
  let lagX = 0, lagY = 0, turnX = 0, turnY = 0, step = 0, walk = 0, stride = 0, looked = 0;
  const pose = new T.Quaternion(); let posed = false;

  function resize() {
    const w = canvas.clientWidth, h = canvas.clientHeight; if (!w || !h) return;
    renderer.setSize(w, h, false);
    for (const c of [camera, lens]) { c.aspect = w / h; c.updateProjectionMatrix(); }
  }
  new ResizeObserver(resize).observe(canvas);

  function use(n) { if (cur) cur.g.visible = false; name = n; cur = models[n] || null; if (cur) cur.g.visible = true; swap = 0; reloadAt = -9; bolt = 0; empty = false; shotAt = -9; }

  const at = new T.Matrix4(), tmp = v(0, 0, 0), tq = new T.Quaternion(), te = new T.Euler();

  function animate(dt) {
    const h = cur.hold, a = smooth(aim), r = (time - reloadAt) / reloadLen, on = r >= 0 && r < 1, since = time - shotAt;
    aim += ((aiming && !on ? 1 : 0) - aim) * Math.min(1, dt * 12);
    kick *= Math.exp(-dt * (name === 'rifle' ? 13 : 9)); side *= Math.exp(-dt * 10); bolt *= Math.exp(-dt * 26);
    swap = Math.min(1, swap + dt * 2.6); down += ((isDown ? 1 : 0) - down) * Math.min(1, dt * 6); trigger = Math.max(0, trigger - dt * 7);
    // The weapon has weight: it trails behind when you turn, and rocks with your steps.
    lagX += (clamp(turnX, -4, 4) - lagX) * Math.min(1, dt * 9); lagY += (clamp(turnY, -4, 4) - lagY) * Math.min(1, dt * 9);
    stride += (clamp(walk) - stride) * Math.min(1, dt * 3); step += dt * (5 + stride * 5);
    const loose = 1 - a * 0.85, bob = stride * 0.013 * loose, sway = 0.0028 * loose;
    const tip = on ? track(r, [[0, 0], [0.12, 1], [0.82, 1], [1, 0]]) : 0;
    const shove = on ? track(r, [[0.55, 0], [0.6, 1], [0.7, 0], [0.8, 0], [0.84, 0.7], [0.92, 0]]) : 0;
    const work = name === 'sniper' && since < 1.35 ? track(since, [[0.3, 0], [0.45, 1], [1.05, 1], [1.3, 0]]) : 0;
    holder.position.set(
      h.hip.x * (1 - a) - h.eye.x * a + Math.sin(time * 1.1) * sway + Math.sin(step) * bob + lagX * 0.007 * loose + side * 0.004,
      h.hip.y * (1 - a) - h.eye.y * a + Math.sin(time * 1.9) * sway - Math.abs(Math.cos(step)) * bob + lagY * 0.006 * loose - (1 - smooth(swap)) * 0.32 - down * 0.5 + tip * (name === 'sniper' ? 0.035 : name === 'pistol' ? 0.075 : 0.085) + shove * 0.008 + kick * 0.004 * (1 - a),
      (h.hip.z - tip * (name === 'rifle' ? 0.1 : 0.04)) * (1 - a) + (h.aimZ - h.eye.z) * a + kick * 0.03);
    holder.rotation.set(
      kick * 0.055 * (1 - a * 0.75) + lagY * 0.02 * loose + tip * 0.24 + shove * 0.03 - (1 - smooth(swap)) * 0.7 - down * 0.5 + Math.sin(time * 1.9 + 1) * sway,
      side * 0.02 + lagX * 0.028 * loose + tip * 0.22 + (1 - a) * 0.035,
      lagX * -0.03 * loose - tip * (name === 'rifle' ? 0.75 : 0.4) + work * -0.16 + side * 0.03 + Math.sin(step) * bob * 1.4);
    holder.updateMatrixWorld(); at.copy(holder.matrixWorld);

    // Moving parts.
    const slide = cur.slide, home = slide.userData.home;
    let left = h.left, right = h.right;
    if (name === 'sniper') {
      const lift = on ? track(r, [[0.08, 0], [0.16, 1], [0.8, 1], [0.88, 0]]) : track(since, [[0.42, 0], [0.55, 1], [0.95, 1], [1.08, 0]]);
      const pull = on ? track(r, [[0.16, 0], [0.26, 1], [0.7, 1], [0.8, 0]]) : track(since, [[0.55, 0], [0.7, 1], [0.8, 1], [0.95, 0]]);
      slide.position.set(home.x, home.y, home.z + pull * 0.085); slide.rotation.z = 0;
      // The bolt turns around its own axis, which is above the model's origin.
      const ax = 0.0525, tz = lift * 0.95; slide.rotation.z = tz; slide.position.x += Math.sin(tz) * ax; slide.position.y += ax - Math.cos(tz) * ax;
      const reach = on ? track(r, [[0, 0], [0.08, 1], [0.27, 1], [0.36, 0], [0.62, 0], [0.7, 1], [0.88, 1], [1, 0]]) : work;
      right = mix(h.right, shifted(h.bolt, -lift * 0.012, lift * 0.03, pull * 0.085), reach);
      if (on) left = mix(h.left, shifted(h.grab, 0, -track(r, [[0.36, 0.2], [0.5, 0], [0.62, 0.2]]), 0), track(r, [[0.26, 0], [0.36, 1], [0.6, 1], [0.74, 0]]));
    } else {
      const travel = name === 'pistol' ? 0.034 : 0, locked = name === 'pistol' && (empty || (on && empty)) ? 1 : 0;
      slide.position.set(home.x, home.y, home.z + travel * Math.max(bolt, locked));
      if (cur.bolt) cur.bolt.position.z = cur.bolt.userData.home.z + bolt * 0.05;
      if (cur.hammer) { cur.hammer.rotation.x = 0; }
      const m = cur.mag, mh = m.userData.home;
      if (on) {
        // Hand to the magazine, pull it out and away, bring a full one, push it home, release the bolt.
        const out = track(r, [[0.2, 0], [0.36, 1], [0.44, 1], [0.6, 0]]), reach = track(r, [[0.04, 0], [0.18, 1], [0.64, 1], [0.76, 0]]);
        m.position.set(mh.x - out * 0.05, mh.y - out * 0.3, mh.z + out * (name === 'pistol' ? 0.1 : 0.04)); m.rotation.x = out * 0.35; m.rotation.z = out * 0.3;
        left = mix(h.left, shifted(h.grab, -out * 0.05, -out * 0.3, out * (name === 'pistol' ? 0.1 : 0.04)), reach);
        if (name === 'rifle' && empty) { const c = track(r, [[0.78, 0], [0.84, 1], [0.87, 0]]); slide.position.z += c * 0.05; }
        if (r > 0.82) empty = false;
      } else { m.position.copy(mh); m.rotation.set(0, 0, 0); }
    }
    arms.root.visible = true;
    arms.hold('R', right, at); arms.hold('L', left, at);
    if (right === h.right) arms.finger('R', 0, h.right.curl[0] + trigger * 0.28);
    if (cur.trigger) cur.trigger.position.z = cur.trigger.userData.home.z + trigger * 0.004;
    return !(name === 'sniper' && a > 0.85);
  }

  function particles(dt, t) {
    heat = Math.max(0, heat - dt * 0.35);
    if (heat > 0.5 && Math.random() < dt * 14) breathe(0.12, 0.02, 1.1); // a hot barrel keeps smoking
    for (const s of smoke) if (s.m.visible) { const k = (time - s.born) / s.life; if (k >= 1) { s.m.visible = false; continue; } s.v.y += dt * 0.12; s.v.multiplyScalar(Math.exp(-dt * 2.2)); s.m.position.addScaledVector(s.v, dt); s.m.scale.setScalar(s.size * (0.4 + k * 2.2)); s.m.material.opacity = s.o * (1 - k) * Math.min(1, k * 9); s.m.material.rotation += dt * s.spin; }
    for (const s of dust) if (s.m.visible) { const k = (time - s.born) / s.life; if (k >= 1) { s.m.visible = false; continue; } s.v.multiplyScalar(Math.exp(-dt * 4)); s.m.position.addScaledVector(s.v, dt); s.m.scale.setScalar(0.07 + k * 0.3); s.m.material.opacity = 0.75 * (1 - k) ** 1.5; }
    for (const s of chips) if (s.m.visible) { const k = (time - s.born) / s.life; if (k >= 1) { s.m.visible = false; continue; } s.v.y -= dt * 5; s.m.position.addScaledVector(s.v, dt); s.m.rotation.x += dt * 14; s.m.rotation.y += dt * 9; s.m.material.opacity = 1 - k * k; }
    for (const s of sparks) if (s.m.visible) { const k = (time - s.born) / s.life; if (k >= 1) { s.m.visible = false; continue; } s.v.y -= dt * 4; s.m.position.addScaledVector(s.v, dt); s.m.lookAt(tmp.copy(s.m.position).add(s.v)); s.m.material.opacity = 1 - k; }
    for (const s of marks) if (s.m.visible) { const k = (time - s.born) / s.life; if (k >= 1) s.m.visible = false; else s.m.material.opacity = clamp((1 - k) * 4); }
    for (const s of shells) if (s.m.visible) { s.v.y -= dt * 4.2; s.m.position.addScaledVector(s.v, dt); s.m.rotation.x += dt * s.spin; s.m.rotation.z += dt * s.spin * 0.6; if (time - s.born > s.life) s.m.visible = false; }
    flash.visible = t < flashUntil || fresh; fresh = false; // at least one frame, even on a slow phone fire.intensity = flash.visible ? 1.6 : fire.intensity * Math.exp(-dt * 45);
  }

  function breathe(o, size, life) {
    const s = next(smoke); holder.updateMatrixWorld();
    s.m.position.copy(cur.hold.muzzle).applyMatrix4(holder.matrixWorld); s.v.set((Math.random() - 0.5) * 0.12, 0.05 + Math.random() * 0.06, -0.25 * Math.random());
    Object.assign(s, { born: time, life: life * (0.7 + Math.random() * 0.6), size, o, spin: (Math.random() - 0.5) * 1.5 }); s.m.material.rotation = Math.random() * 6; s.m.visible = true;
  }

  // A smooth game beats a pretty one: when frames come late, give up sharpness first, then shadows, then every other frame.
  const LEVELS = [sharp, Math.min(sharp, 1.25), Math.min(sharp, 0.85), Math.min(sharp, 0.6)];
  let level = 0, late = 16, calm = 0, odd = false;
  function ease(gap, t) {
    if (gap > 1500) return; // the page was asleep
    late += (Math.min(gap, 300) - late) * 0.08;
    if (late < 30 || t < calm || level === 3) return;
    level++; late = 16; calm = t + 1500;
    renderer.setPixelRatio(LEVELS[level]); light.shadows(level < 2); resize();
  }

  let before = performance.now();
  function frame(t) {
    if (show && cur && arms) ease(t - before, t); else calm = t + 1500;
    if (level === 3 && (odd = !odd)) { requestAnimationFrame(frame); return; }
    const dt = Math.min(level === 3 ? 0.15 : 0.05, (t - before) / 1000); before = t; time += dt;
    if (show && cur && arms) {
      if (t - looked > 900) { looked = t; try { light.see(video); } catch { /* no picture yet */ } }
      light.follow(Math.min(1, dt * 3));
      const seen = animate(dt);
      particles(dt, t);
      lens.fov = 2 * Math.atan(Math.tan(21 * Math.PI / 180) / zoom) * 180 / Math.PI; lens.updateProjectionMatrix(); lens.quaternion.copy(pose);
      renderer.clear(); renderer.render(world, lens);
      if (seen) { renderer.clearDepth(); renderer.render(scene, camera); }
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  return {
    /** Resolves when the models are in. Reading it again after a failure starts over. */
    get loaded() { return ready ||= start().catch(e => { ready = null; throw e; }); }, use,
    show(x) { show = x; looked = 0; if (!x) renderer.clear(); else resize(); },
    aim(x) { aiming = x; }, down(x) { isDown = x; }, zoom(z) { zoom = z; },
    scoped: () => name === 'sniper' && smooth(aim) > 0.85,
    /** How fast the phone turns (radians a second) and how hard it is being carried around (0..1). */
    move(x, y, w) { turnX = x; turnY = y; walk = w; },
    /** Which way the phone points, so marks stay on the wall when you look away. */
    look(q) { pose.copy(q); posed = true; },
    /** `target` is true when a person was hit. Sparks for people, a hole for walls. */
    fire(last, target) {
      if (!cur || !arms) return;
      const w = WEAPONS[name], now = performance.now();
      kick = Math.min(2.6, kick + w.kick); side += (Math.random() - 0.5) * w.kick; bolt = 1; trigger = 1; shotAt = time; empty = last; heat = Math.min(2.2, heat + (name === 'rifle' ? 0.13 : 0.25));
      holder.updateMatrixWorld();
      flash.position.copy(cur.hold.muzzle).applyMatrix4(holder.matrixWorld); fire.position.copy(flash.position).add(tmp.set(0, 0.04, 0.05));
      flash.material.map = flashTex[Math.random() * flashTex.length | 0]; flash.material.rotation = Math.random() * 6; flash.scale.setScalar((name === 'sniper' ? 0.42 : name === 'pistol' ? 0.2 : 0.26) * (0.75 + Math.random() * 0.5)); flashUntil = now + 38; fresh = true;
      for (let i = 0; i < (name === 'sniper' ? 5 : 2); i++) breathe(0.3, name === 'sniper' ? 0.09 : 0.05, 0.7);
      const eject = () => {
        const s = next(shells), [r, l] = cur.hold.case; holder.updateMatrixWorld();
        s.m.scale.set(r, l, r); s.m.position.copy(cur.hold.port).applyMatrix4(holder.matrixWorld); s.m.rotation.set(1.4, 0, 0.2);
        s.v.set(0.75 + Math.random() * 0.5, 0.85 + Math.random() * 0.45, 0.12 + Math.random() * 0.25); s.spin = 14 + Math.random() * 16; s.born = time; s.life = 0.9; s.m.visible = true;
      };
      if (name === 'sniper') setTimeout(eject, 640); else eject();
      const dir = v((Math.random() - 0.5) * 0.02, (Math.random() - 0.5) * 0.02, -1).applyQuaternion(pose).normalize(), spot = dir.clone().multiplyScalar(2.6), back = dir.clone().negate();
      const spray = (list, n, speed, life) => { for (let i = 0; i < n; i++) { const s = next(list); s.m.position.copy(spot); s.v.set(Math.random() - 0.5, Math.random() - 0.3, Math.random() - 0.5).multiplyScalar(speed).addScaledVector(back, speed * 0.6 * Math.random()); s.born = time; s.life = life * (0.6 + Math.random() * 0.7); s.m.visible = true; } };
      if (target) { spray(sparks, 9, 2.4, 0.28); return; }
      const m = next(marks); m.m.material.map = holeTex[Math.random() * holeTex.length | 0]; m.m.position.copy(spot); m.m.quaternion.copy(pose); m.m.rotateZ(Math.random() * 6); m.m.scale.setScalar((name === 'sniper' ? 1.7 : 0.9) * (0.8 + Math.random() * 0.4)); m.born = time; m.life = posed ? 9 : 0.45; m.m.visible = true;
      spray(dust, name === 'sniper' ? 4 : 2, 0.7, 0.8); spray(chips, name === 'sniper' ? 12 : 5, 1.7, 0.6); spray(sparks, 2, 2, 0.16);
    },
    reload(sec) { reloadAt = time; reloadLen = sec; },
    /** Sideways still for menus, under studio lights. */
    portrait(n, w, h) {
      const m = models[n], keep = renderer.getSize(new T.Vector2()), vis = Object.values(models).map(x => x.g.visible), p = holder.position.clone(), r = holder.rotation.clone();
      light.studio(); arms.root.visible = false; flash.visible = false; smoke.forEach(s => { s.m.visible = false; });
      Object.values(models).forEach(x => { x.g.visible = x === m; }); m.mag?.position.copy(m.mag.userData.home);
      holder.position.set(0, 0, 0); holder.rotation.set(0, 0, 0); holder.updateMatrixWorld(true);
      const box = new T.Box3().setFromObject(m.g), c = box.getCenter(v(0, 0, 0)), s = box.getSize(v(0, 0, 0)), cam = new T.PerspectiveCamera(16, w / h, 0.01, 20);
      const far = Math.max(s.z / (w / h), s.y * 1.1) / 2 / Math.tan(8 * Math.PI / 180) * 1.1;
      cam.position.set(c.x - far * 0.93, c.y + far * 0.16, c.z - far * 0.34); cam.lookAt(c);
      renderer.setPixelRatio(1); renderer.setSize(w, h, false); renderer.clear(); renderer.render(scene, cam);
      const url = canvas.toDataURL();
      Object.values(models).forEach((x, i) => { x.g.visible = vis[i]; }); holder.position.copy(p); holder.rotation.copy(r); arms.root.visible = true;
      renderer.setPixelRatio(LEVELS[level]); if (keep.x) renderer.setSize(keep.x, keep.y, false); renderer.clear(); looked = 0;
      return url;
    },
    debug: { get level() { return level; }, scene, camera, holder, models, HOLD, light, get arms() { return arms; }, renderer, at(t0) { reloadAt = time - t0 * reloadLen; } },
  };
}
