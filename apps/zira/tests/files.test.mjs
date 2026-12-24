import test from 'node:test';
import assert from 'node:assert/strict';
import { statSync } from 'node:fs';
globalThis.window = globalThis;
const www = new URL('../app/src/main/assets/www/', import.meta.url);
const { NEEDED, load } = await import(new URL('files.js', www));
test('the download bar knows the real sizes', () => { for (const [p, n] of Object.entries(NEEDED)) assert.equal(n, statSync(new URL(p, www)).size, p); });
test('a dropped download is tried again, and asked for once', async () => {
  let calls = 0;
  globalThis.fetch = async () => { if (++calls < 3) throw new TypeError('network'); return new Response('abc'); };
  const [a, b] = await Promise.all([load('x'), load('x')]);
  assert.equal(a, b); assert.equal(a.byteLength, 3); assert.equal(calls, 3);
});
