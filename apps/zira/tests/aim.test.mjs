// node --test apps/zira/tests/aim.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import { body, boxed, partAt, shirtBox, confirmed, colours, SIG } from '../app/src/main/assets/www/aim.js';

function person({ hidden = [] } = {}) {
  const p = Array.from({ length: 33 }, () => ({ x: 300, y: 200, v: 0 }));
  const put = (i, x, y) => { p[i] = { x, y, v: hidden.includes(i) ? 0.1 : 0.95 }; };
  put(0, 300, 100); put(7, 315, 95); put(8, 285, 95);
  put(11, 340, 150); put(12, 260, 150); put(13, 380, 200); put(14, 220, 200); put(15, 400, 250); put(16, 200, 250);
  put(23, 325, 290); put(24, 275, 290); put(25, 325, 380); put(26, 275, 380); put(27, 325, 460); put(28, 275, 460);
  return body(p);
}
const at = (b, x, y) => partAt(b, { x, y });

test('head, body, limb and miss', () => {
  const b = person();
  assert.equal(at(b, 300, 98), 'head'); assert.equal(at(b, 300, 220), 'body');
  assert.equal(at(b, 325, 420), 'limb'); assert.equal(at(b, 392, 230), 'limb'); assert.equal(at(b, 500, 220), null);
});
test('what the sofa hides cannot be hit', () => {
  const b = person({ hidden: [11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28] });
  assert.equal(at(b, 300, 98), 'head'); assert.equal(at(b, 300, 250), null); assert.equal(at(b, 325, 420), null);
  assert.equal(shirtBox(b), null);
});
test('a lone skeleton needs a second opinion', () => {
  const b = person();
  assert.equal(confirmed(b, [], []), false);
  assert.equal(confirmed(b, [{ x: 270, y: 70, w: 60, h: 60, score: 0.5 }], []), true);
  assert.equal(confirmed(b, [], [{ x: 200, y: 60, w: 200, h: 420, score: 0.6 }]), true);
  assert.equal(confirmed(b, [{ x: 600, y: 70, w: 60, h: 60, score: 0.9 }], []), false);
});
test('a box alone counts as body, not its corners', () => {
  const b = boxed({ x: 100, y: 100, w: 100, h: 200 });
  assert.equal(at(b, 150, 200), 'body'); assert.equal(at(b, 105, 105), null);
});
test('shirt colours tell people apart, dim light does not', () => {
  const px = (r, g, b) => Uint8ClampedArray.from({ length: 400 }, (_, i) => [r, g, b, 255][i % 4]);
  const d = (a, b) => { const x = colours(a), y = colours(b); assert.equal(x.length, SIG); return Math.sqrt(Math.max(0, 1 - x.reduce((s, v, i) => s + Math.sqrt(v * y[i]), 0))); };
  assert.ok(d(px(190, 30, 35), px(120, 22, 24)) < 0.32); // Room.SIMILAR
  assert.ok(d(px(190, 30, 35), px(40, 70, 170)) > 0.75); // Room.STRANGER
  assert.ok(d(px(230, 228, 222), px(28, 27, 29)) > 0.75);
});
