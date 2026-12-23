import * as T from './vendor/three.module.js';

/** Feel of each weapon. Damage and the real speed limit live in Room.kt. */
export const WEAPONS = {
  rifle: { name: 'רובה', mag: 30, every: 112, auto: true, reload: 1.9, kick: 0.35, zoom: 1.7, about: 'אוטומטי, 30 כדורים' },
  pistol: { name: 'אקדח', mag: 12, every: 230, auto: false, reload: 1.3, kick: 0.8, zoom: 1.5, about: 'מדויק ומהיר לטעינה' },
  sniper: { name: 'צלף', mag: 5, every: 1250, auto: false, reload: 2.6, kick: 1.8, zoom: 3, about: 'פגיעה חזקה, קצב איטי' },
};

const mat = (color, rough = 0.55, metal = 0.35) => new T.MeshStandardMaterial({ color, roughness: rough, metalness: metal });
const DARK = mat(0x24262a), MID = mat(0x3b3f45), LIGHT = mat(0x6d737b, 0.35, 0.7), GRIP = mat(0x17181a, 0.9, 0.05);
const ACCENT = mat(0xff4a1c, 0.5, 0.1), GLOVE = mat(0x2b2d30, 0.95, 0), SLEEVE = mat(0x4a5a66, 0.95, 0), BRASS = mat(0xd9a441, 0.3, 0.8);
const DOT = new T.MeshBasicMaterial({ color: 0xff3322 });

/** A box with softened edges: an extruded outline, so light catches the bevels. */
function block(w, h, d, m, x = 0, y = 0, z = 0) {
  const b = Math.min(w, h) * 0.14, s = new T.Shape(), a = w / 2 - b, c = h / 2 - b;
  s.moveTo(-a, -c); s.lineTo(a, -c); s.lineTo(a, c); s.lineTo(-a, c);
  const g = new T.ExtrudeGeometry(s, { depth: d - 2 * b, bevelSize: b, bevelThickness: b, bevelSegments: 2 });
  g.translate(0, 0, -(d - 2 * b) / 2);
  const o = new T.Mesh(g, m);
  o.position.set(x, y, z);
  return o;
}
function tube(r, len, m, x, y, z, r2 = r) {
  const o = new T.Mesh(new T.CylinderGeometry(r2, r, len, 18), m);
  o.rotation.x = -Math.PI / 2; o.position.set(x, y, z);
  return o;
}
function arm(from, to, r) {
  const a = new T.Vector3(...from), b = new T.Vector3(...to), o = new T.Mesh(new T.CapsuleGeometry(r, a.distanceTo(b), 6, 14), SLEEVE);
  o.position.copy(a).lerp(b, 0.5);
  o.quaternion.setFromUnitVectors(new T.Vector3(0, 1, 0), b.clone().sub(a).normalize());
  return o;
}
function hand(x, y, z, tilt = 0) {
  const g = new T.Group();
  g.add(block(0.052, 0.062, 0.075, GLOVE));
  for (let i = 0; i < 4; i++) { const f = new T.Mesh(new T.CapsuleGeometry(0.0095, 0.034, 4, 8), GLOVE); f.position.set(-0.026, 0.02 - i * 0.017, -0.026); f.rotation.z = Math.PI / 2; g.add(f); }
  g.position.set(x, y, z); g.rotation.x = tilt;
  return g;
}

// Each model points down -z. `eye` is the point that sits on the crosshair when aiming.
function rifle() {
  const g = new T.Group(), slide = new T.Group(), mag = new T.Group();
  g.add(block(0.052, 0.075, 0.3, DARK), block(0.046, 0.052, 0.22, MID, 0, 0.008, -0.25), tube(0.011, 0.16, LIGHT, 0, 0.012, -0.43), tube(0.017, 0.05, DARK, 0, 0.012, -0.51));
  for (let i = 0; i < 9; i++) g.add(block(0.026, 0.01, 0.013, GRIP, 0, 0.044, 0.1 - i * 0.05));
  g.add(block(0.054, 0.012, 0.13, ACCENT, 0, -0.02, -0.25));
  const grip = block(0.036, 0.1, 0.045, GRIP, 0, -0.082, 0.09); grip.rotation.x = 0.3;
  g.add(grip, block(0.03, 0.05, 0.16, MID, 0, -0.005, 0.22), block(0.036, 0.095, 0.03, GRIP, 0, -0.02, 0.31));
  // Red-dot sight: an open frame, so the target stays visible through it.
  g.add(block(0.04, 0.012, 0.07, DARK, 0, 0.055, -0.03), block(0.005, 0.05, 0.03, DARK, -0.024, 0.083, -0.04), block(0.005, 0.05, 0.03, DARK, 0.024, 0.083, -0.04), block(0.053, 0.005, 0.03, DARK, 0, 0.109, -0.04));
  const dot = new T.Mesh(new T.CircleGeometry(0.0022, 18), DOT); dot.position.set(0, 0.085, -0.04); g.add(dot);
  const m = block(0.028, 0.13, 0.055, MID, 0, -0.095, -0.05); m.rotation.x = -0.18; mag.add(m);
  slide.add(block(0.012, 0.012, 0.03, LIGHT, 0.03, 0.02, 0.03));
  g.add(hand(0.008, -0.075, 0.095, 0.3), arm([0.02, -0.12, 0.14], [0.14, -0.3, 0.48], 0.042));
  const left = new T.Group(); left.add(hand(0, -0.045, -0.24), arm([-0.01, -0.08, -0.21], [-0.24, -0.34, 0.22], 0.042));
  g.add(slide, mag, left);
  return { g, slide, mag, left, eye: [0, 0.085], muzzle: [0, 0.012, -0.56], port: [0.035, 0.02, -0.02], hip: [0.17, -0.17, -0.4], aimZ: -0.3 };
}
function pistol() {
  const g = new T.Group(), slide = new T.Group(), mag = new T.Group();
  g.add(block(0.032, 0.03, 0.17, MID, 0, -0.008, -0.05));
  slide.add(block(0.034, 0.036, 0.2, DARK, 0, 0.024, -0.05), tube(0.008, 0.02, LIGHT, 0, 0.022, -0.155));
  for (let i = 0; i < 5; i++) slide.add(block(0.036, 0.024, 0.004, GRIP, 0, 0.024, 0.036 - i * 0.008));
  slide.add(block(0.006, 0.012, 0.01, DARK, -0.0095, 0.047, 0.036), block(0.006, 0.012, 0.01, DARK, 0.0095, 0.047, 0.036), block(0.005, 0.012, 0.008, ACCENT, 0, 0.047, -0.14));
  const grip = block(0.03, 0.105, 0.05, GRIP, 0, -0.065, 0.03); grip.rotation.x = 0.22; g.add(grip);
  const m = block(0.024, 0.1, 0.036, LIGHT, 0, -0.075, 0.032); m.rotation.x = 0.22; mag.add(m);
  g.add(block(0.006, 0.022, 0.05, DARK, 0, -0.036, -0.03));
  g.add(hand(0.006, -0.062, 0.035, 0.22), arm([0.02, -0.11, 0.08], [0.13, -0.3, 0.42], 0.044));
  const left = new T.Group(); left.add(hand(-0.016, -0.075, 0.03, 0.22), arm([-0.03, -0.12, 0.08], [-0.17, -0.3, 0.4], 0.044));
  g.add(slide, mag, left);
  return { g, slide, mag, left, eye: [0, 0.054], muzzle: [0, 0.022, -0.17], port: [0.02, 0.04, -0.02], hip: [0.11, -0.13, -0.38], aimZ: -0.4 };
}
function sniper() {
  const g = new T.Group(), slide = new T.Group(), mag = new T.Group();
  g.add(block(0.05, 0.06, 0.36, SLEEVE, 0, -0.01, 0), block(0.04, 0.04, 0.24, SLEEVE, 0, -0.008, -0.28), tube(0.012, 0.42, DARK, 0, 0.02, -0.5), tube(0.02, 0.07, DARK, 0, 0.02, -0.73));
  g.add(block(0.036, 0.034, 0.26, DARK, 0, 0.026, -0.03));
  g.add(tube(0.02, 0.16, DARK, 0, 0.085, -0.02), tube(0.02, 0.06, DARK, 0, 0.085, -0.12, 0.03), tube(0.026, 0.05, DARK, 0, 0.085, 0.08, 0.02), block(0.02, 0.035, 0.02, MID, 0, 0.055, -0.06), block(0.02, 0.035, 0.02, MID, 0, 0.055, 0.03));
  const glass = new T.Mesh(new T.CircleGeometry(0.024, 24), mat(0x7fd4e8, 0.1, 0.9)); glass.position.set(0, 0.085, 0.106); g.add(glass);
  const grip = block(0.034, 0.09, 0.045, GRIP, 0, -0.075, 0.13); grip.rotation.x = 0.35;
  g.add(grip, block(0.04, 0.09, 0.2, SLEEVE, 0, -0.03, 0.27), block(0.042, 0.1, 0.02, ACCENT, 0, -0.03, 0.38));
  const bolt = tube(0.006, 0.05, LIGHT, 0.045, 0.02, 0.07); bolt.rotation.set(0, 0, -1.2);
  const knob = new T.Mesh(new T.SphereGeometry(0.012, 14, 10), LIGHT); knob.position.set(0.07, 0.01, 0.07); slide.add(bolt, knob);
  mag.add(block(0.03, 0.05, 0.08, MID, 0, -0.06, 0.01));
  g.add(hand(0.008, -0.07, 0.135, 0.35), arm([0.02, -0.12, 0.18], [0.14, -0.3, 0.5], 0.042));
  const left = new T.Group(); left.add(hand(0, -0.05, -0.22), arm([-0.01, -0.08, -0.19], [-0.24, -0.34, 0.24], 0.042));
  g.add(slide, mag, left);
  return { g, slide, mag, left, eye: [0, 0.085], muzzle: [0, 0.02, -0.78], port: [0.03, 0.03, 0.02], hip: [0.17, -0.18, -0.42], aimZ: -0.22, scope: true };
}

export function createView(canvas) {
  const renderer = new T.WebGLRenderer({ canvas, alpha: true, antialias: true, powerPreference: 'high-performance' });
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  const scene = new T.Scene(), camera = new T.PerspectiveCamera(50, 2, 0.01, 10);
  scene.add(new T.HemisphereLight(0xffffff, 0x554a44, 2.6));
  const sun = new T.DirectionalLight(0xffffff, 3); sun.position.set(-1, 2, 1.2); scene.add(sun);
  const rim = new T.DirectionalLight(0xffc9a8, 1.6); rim.position.set(2, 0.6, -1); scene.add(rim);

  const models = { rifle: rifle(), pistol: pistol(), sniper: sniper() };
  const holder = new T.Group(); scene.add(holder);
  for (const m of Object.values(models)) { m.g.visible = false; holder.add(m.g); }

  const flash = new T.Group();
  const star = new T.Shape();
  for (let i = 0; i < 16; i++) { const a = i / 16 * Math.PI * 2, r = i % 2 ? 0.018 : 0.05 + (i % 4) * 0.012; star[i ? 'lineTo' : 'moveTo'](Math.cos(a) * r, Math.sin(a) * r); }
  const glow = (color, s) => { const m = new T.Mesh(new T.ShapeGeometry(star), new T.MeshBasicMaterial({ color, transparent: true, blending: T.AdditiveBlending, depthWrite: false })); m.scale.setScalar(s); return m; };
  flash.add(glow(0xff8a2a, 1.2), glow(0xffe9b0, 0.6)); flash.visible = false;
  const shells = Array.from({ length: 10 }, () => { const m = new T.Mesh(new T.CylinderGeometry(0.0035, 0.0035, 0.016, 8), BRASS); m.visible = false; scene.add(m); return { m, v: new T.Vector3(), until: 0 }; });

  let name = 'rifle', cur = models.rifle, aiming = false, aim = 0, kick = 0, bolt = 0, flashUntil = 0, reloadAt = -9, reloadLen = 1, swap = 1, time = 0, show = false;
  let nextShell = 0, down = 0, isDown = false;
  const smooth = x => x * x * (3 - 2 * x);

  function resize() {
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || !h) return;
    renderer.setSize(w, h, false);
    camera.aspect = w / h; camera.updateProjectionMatrix();
  }
  new ResizeObserver(resize).observe(canvas);

  function use(n) { cur.g.visible = false; name = n; cur = models[n]; cur.g.visible = true; cur.g.add(flash); flash.position.set(...cur.muzzle); swap = 0; reloadAt = -9; }
  use('rifle');

  let before = performance.now();
  function frame(t) {
    const dt = Math.min(0.05, (t - before) / 1000); before = t; time += dt;
    if (show) {
      aim += ((aiming ? 1 : 0) - aim) * Math.min(1, dt * 14);
      kick *= Math.exp(-dt * 11); bolt *= Math.exp(-dt * (name === 'sniper' ? 3.5 : 22));
      swap = Math.min(1, swap + dt * 3); down += ((isDown ? 1 : 0) - down) * Math.min(1, dt * 7);
      const a = smooth(aim), h = cur.hip, sway = (1 - a) * 0.004;
      const r = (time - reloadAt) / reloadLen, on = r >= 0 && r < 1;
      const tip = on ? smooth(Math.min(1, Math.min(r, 1 - r) * 5)) : 0;
      holder.position.set(
        h[0] * (1 - a) - cur.eye[0] * a + Math.sin(time * 1.3) * sway,
        h[1] * (1 - a) - cur.eye[1] * a + Math.sin(time * 2.1) * sway - tip * 0.03 - (1 - smooth(swap)) * 0.35 - down * 0.45 + kick * 0.008 * (1 - a),
        h[2] * (1 - a) + cur.aimZ * a + kick * 0.05);
      holder.rotation.set(kick * 0.09 * (1 - a * 0.7) + tip * 0.35 - (1 - swap) * 0.6, (1 - a) * 0.05 + tip * 0.25, tip * -0.35 + (1 - a) * 0.02);
      // Reload: the old magazine drops, the left hand brings a new one up, then the slide snaps home.
      const out = on ? smooth(Math.min(1, Math.max(0, r < 0.45 ? (r - 0.12) / 0.2 : (0.72 - r) / 0.2))) : 0;
      cur.mag.position.set(0, -out * 0.26, out * 0.03); cur.left.position.set(out * -0.05, -out * 0.22, out * 0.1);
      cur.slide.position.z = (Math.max(bolt, on && r > 0.78 && r < 0.9 ? 1 : 0)) * (name === 'pistol' ? 0.045 : 0.05);
      flash.visible = t < flashUntil;
      // Through a scope you see the target, not the rifle.
      holder.visible = !(cur.scope && a > 0.85);
      for (const s of shells) if (s.m.visible) { s.v.y -= dt * 3.2; s.m.position.addScaledVector(s.v, dt); s.m.rotation.x += dt * 17; s.m.rotation.z += dt * 11; if (t > s.until) s.m.visible = false; }
      renderer.render(scene, camera);
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  return {
    use,
    show(v) { show = v; if (!v) renderer.clear(); else resize(); },
    aim(v) { aiming = v; },
    down(v) { isDown = v; },
    scoped: () => !!cur.scope && aim > 0.8,
    fire() {
      kick = Math.min(2.4, kick + WEAPONS[name].kick); bolt = 1;
      flash.rotation.z = Math.random() * 6; flash.scale.setScalar(0.8 + Math.random() * 0.6);
      flashUntil = performance.now() + 45;
      const s = shells[nextShell++ % shells.length];
      holder.updateMatrixWorld();
      s.m.position.set(...cur.port).applyMatrix4(holder.matrixWorld);
      s.v.set(0.5 + Math.random() * 0.3, 0.7 + Math.random() * 0.4, 0.1); s.m.visible = true; s.until = performance.now() + 700;
    },
    reload(sec) { reloadAt = time; reloadLen = sec; },
    /** A still of a weapon from the side, for menus. */
    portrait(n, w, h) {
      const keep = new T.Vector2(), ratio = renderer.getPixelRatio(); renderer.getSize(keep);
      const m = models[n], arms = [], vis = holder.visible;
      m.g.traverse(o => { if (o.isMesh && (o.material === GLOVE || (o.material === SLEEVE && o.geometry.type === 'CapsuleGeometry'))) { arms.push(o); o.visible = false; } });
      const was = Object.entries(models).map(([, x]) => x.g.visible);
      Object.values(models).forEach(x => { x.g.visible = x === m; });
      const fl = flash.visible; flash.visible = false; holder.visible = true;
      const pos = holder.position.clone(), rot = holder.rotation.clone();
      const span = { rifle: 1.0, pistol: 0.36, sniper: 1.28 }[n], mid = { rifle: 0.1, pistol: 0.05, sniper: 0.19 }[n];
      const cam = new T.PerspectiveCamera(20, w / h, 0.01, 20), far = span / 2 / Math.tan(Math.PI / 18) / (w / h) * 1.08;
      holder.rotation.set(0, Math.PI / 2 - 0.32, 0); holder.position.set(mid, 0, 0); cam.position.set(0, 0.12 * span, far); cam.lookAt(0, 0, 0);
      renderer.setPixelRatio(1); renderer.setSize(w, h, false); renderer.render(scene, cam);
      const url = canvas.toDataURL();
      holder.position.copy(pos); holder.rotation.copy(rot); holder.visible = vis; flash.visible = fl;
      Object.values(models).forEach((x, i) => { x.g.visible = was[i]; }); arms.forEach(o => { o.visible = true; });
      renderer.setPixelRatio(ratio); if (keep.x) renderer.setSize(keep.x, keep.y, false);
      return url;
    },
  };
}
