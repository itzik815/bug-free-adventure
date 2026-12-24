import test from 'node:test';
import assert from 'node:assert/strict';

// The pulse check must not declare a game dead before its first answer had a chance to arrive.
test('hosting long after the app was opened survives a pulse check', async () => {
  let clock = 60000, pulse;
  const store = {};
  globalThis.localStorage = store;
  globalThis.window = globalThis;
  Object.defineProperty(globalThis, 'performance', { value: { now: () => clock }, configurable: true });
  const realInterval = globalThis.setInterval; globalThis.setInterval = f => { pulse = f; return 0; };
  globalThis.ZiraApp = { host: () => '{"ip":"1.1.1.1"}', send() {}, leave() {} };
  const net = await import('../app/src/main/assets/www/net.js');
  globalThis.setInterval = realInterval;
  const seen = []; net.setup(() => {}, s => seen.push(s));
  net.host(false, 'a');
  clock += 40; pulse();
  assert.deepEqual(seen, []);
  window.ziraEvent('line', { t: 'welcome' });
  clock += 9500; pulse();
  assert.deepEqual(seen, ['live', 'gone'], 'a host that really went silent is still noticed');
});
