// Pure geometry and colour: who is under the crosshair, and what do they look like. No camera, no DOM.
// Points are pixels of the camera frame. A pose is MediaPipe's 33 landmarks as {x, y, v} (v = visibility 0..1).

const SEEN = 0.5;
const dist = (a, b) => Math.hypot(a.x - b.x, a.y - b.y);
const mid = (a, b) => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 });

/** Sizes everything from whatever is visible, because often only a head shows above the sofa. */
export function body(p) {
  const head = [0, 7, 8].map(i => p[i]);
  const c = { x: (head[0].x + head[1].x + head[2].x) / 3, y: (head[0].y + head[1].y + head[2].y) / 3 };
  const shoulders = dist(p[11], p[12]);
  const face = Math.max(dist(p[7], p[8]) * 0.75, dist(p[0], p[7]), dist(p[0], p[8]));
  const r = Math.max(face, shoulders * 0.28);
  return { p, c, r, unit: Math.max(shoulders, r * 2.2) };
}

/** Someone the pose model missed (blurred, turned away) but the detector is sure about. Only a box is known. */
export function boxed(d) {
  const c = { x: d.x + d.w / 2, y: d.y + d.h * 0.2 }, r = Math.min(d.w, d.h) * 0.2;
  return { p: null, box: d, c, r, unit: Math.min(d.w, d.h) * 0.7 };
}

function toSegment(q, a, b) {
  const dx = b.x - a.x, dy = b.y - a.y, l = dx * dx + dy * dy;
  const t = l ? Math.max(0, Math.min(1, ((q.x - a.x) * dx + (q.y - a.y) * dy) / l)) : 0;
  return Math.hypot(q.x - a.x - t * dx, q.y - a.y - t * dy);
}

const LIMBS = [[11, 13], [13, 15], [12, 14], [14, 16], [23, 25], [25, 27], [24, 26], [26, 28]];

/** Which part of this person is at point q: 'head', 'body', 'limb' or null. `slack` is a little help for shaky hands. */
export function partAt(b, q, slack = 0) {
  const { p, c, r, unit } = b;
  if (b.box) { // people do not fill the corners of their box
    const x = (q.x - b.box.x) / b.box.w, y = (q.y - b.box.y) / b.box.h;
    return x > 0.2 && x < 0.8 && y > 0.08 && y < 0.95 ? 'body' : null;
  }
  if (dist(q, c) < r * 1.25 + slack) return 'head';
  const ok = i => p[i].v > SEEN;
  if (ok(11) || ok(12)) {
    const top = mid(p[11], p[12]);
    // Hidden hips are a guess behind the furniture, so only the visible upper chest counts then.
    const low = ok(23) || ok(24) ? mid(p[23], p[24]) : { x: top.x + (top.x - c.x) * 0.5, y: top.y + (top.y - c.y) * 0.5 };
    if (toSegment(q, top, low) < unit * 0.48 + slack) return 'body';
  }
  for (const [i, j] of LIMBS) if (ok(i) && ok(j) && toSegment(q, p[i], p[j]) < unit * 0.16 + slack) return 'limb';
  return null;
}

/** The patch of shirt to look at, or null when no shirt is showing. */
export function shirtBox(b) {
  const { p, c, unit } = b;
  if (b.box) return { x: b.box.x + b.box.w * 0.3, y: b.box.y + b.box.h * 0.4, w: b.box.w * 0.4, h: b.box.h * 0.25 };
  if (p[11].v < 0.6 && p[12].v < 0.6) return null;
  const top = mid(p[11], p[12]);
  const hips = p[23].v > SEEN && p[24].v > SEEN;
  const low = hips ? mid(p[23], p[24]) : { x: top.x + (top.x - c.x) * 0.6, y: top.y + (top.y - c.y) * 0.6 };
  const m = { x: top.x + (low.x - top.x) * 0.45, y: top.y + (low.y - top.y) * 0.45 };
  const h = Math.max(dist(top, low) * 0.6, unit * 0.35), w = unit * 0.5;
  return { x: m.x - w / 2, y: m.y - h / 2, w, h };
}

const overlapsHead = (b, box, grow) => {
  const gx = box.w * grow, gy = box.h * grow;
  return b.c.x > box.x - gx && b.c.x < box.x + box.w + gx && b.c.y > box.y - gy && b.c.y < box.y + box.h + gy;
};

/** The pose model sometimes sees people in cushions and rugs. A second opinion weeds those out. */
export function confirmed(b, faces, people) {
  if (faces.some(f => overlapsHead(b, f, 0.25) && f.w < b.r * 7 && f.w > b.r * 0.7)) return true;
  return people.some(d => d.score >= 0.4 && overlapsHead(b, d, 0.05));
}

export const SIG = 28;

/** Colour fingerprint of RGBA pixels: 12 hues in 2 strengths, then 4 greys from black to white. */
export function colours(px) {
  const out = new Array(SIG).fill(0);
  for (let i = 0; i < px.length; i += 4) {
    const r = px[i] / 255, g = px[i + 1] / 255, b = px[i + 2] / 255;
    const max = Math.max(r, g, b), d = max - Math.min(r, g, b), s = max ? d / max : 0;
    // How colourful this pixel is, faded in gently so a small change of light does not flip it.
    const colour = Math.min(1, Math.max(0, (s - 0.14) / 0.14)) * Math.min(1, Math.max(0, (max - 0.1) / 0.12));
    if (colour > 0) {
      let h = max === r ? (g - b) / d : max === g ? 2 + (b - r) / d : 4 + (r - g) / d;
      h = ((h + 6) % 6) * 2;
      const i0 = Math.floor(h) % 12, f = h - Math.floor(h), strong = Math.min(1, Math.max(0, (s - 0.35) / 0.3));
      for (const [k, w] of [[i0, 1 - f], [(i0 + 1) % 12, f]]) {
        out[k * 2] += colour * w * (1 - strong);
        out[k * 2 + 1] += colour * w * strong;
      }
    }
    if (colour < 1) {
      const v = Math.min(2.999, max * 3), k = Math.floor(v), f = v - k;
      out[24 + k] += (1 - colour) * (1 - f);
      out[25 + k] += (1 - colour) * f;
    }
  }
  const sum = out.reduce((a, b) => a + b, 0) || 1;
  return out.map(v => +(v / sum).toFixed(4));
}
