import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { openDb, setSettings, getSettings, DEFAULT_SETTINGS } from '../server/db.js';
import { createApp } from '../server/app.js';
import { createUser } from '../server/auth.js';
import { availability, isOpenAt } from '../server/time.js';
import { checkDelivery, createOrder, orderDetail, phone, setStatus, whatsappUrl } from '../server/orders.js';

const dirs = [];
const fresh = () => { const d = mkdtempSync(join(tmpdir(), 'cs-')); dirs.push(d); return { dir: d, db: openDb(join(d, 't.db')) }; };
test.after(() => dirs.forEach((d) => rmSync(d, { recursive: true, force: true })));

const allDay = Array(7).fill([['00:00', '23:59'], ['23:59', '00:00']]);
function configured() {
  const x = fresh();
  x.db.exec("UPDATE products SET price = 5000 WHERE kind='main'; UPDATE products SET price = 1500 WHERE kind='side'; UPDATE products SET price = 1000 WHERE kind='drink'; UPDATE products SET price = 7000 WHERE kind='combo'; UPDATE zones SET fee = 1200;");
  setSettings(x.db, { hours: allDay, address: 'כתובת בדיקה' });
  x.id = Object.fromEntries(x.db.prepare('SELECT id, name FROM products').all().map((p) => [p.name, p.id]));
  x.opt = Object.fromEntries(x.db.prepare('SELECT id, name FROM options').all().map((p) => [p.name, p.id]));
  return x;
}
const body = (items, total, extra = {}) => ({ idempotencyKey: randomUUID(), name: 'בודק', phone: '050-1234567', fulfillment: 'pickup', items, expectedTotal: total, ...extra });
const code = (c) => (e) => e.code === c;

test('a fresh install takes no orders until prices, hours and address exist', () => {
  const { db } = fresh();
  assert.equal(availability(getSettings(db)).reason, 'no_hours');
  assert.throws(() => createOrder(db, body([{ productId: 1, qty: 1, optionIds: [] }], 0)), code('closed'));
  setSettings(db, { hours: allDay });
  assert.throws(() => createOrder(db, body([{ productId: 1, qty: 1, optionIds: [] }], 0)), code('unavailable'));
  assert.equal(checkDelivery(db, 'רמות א׳').ok, false);
});

test('opening hours: Jerusalem time, past midnight, closed dates, DST', () => {
  const s = structuredClone(DEFAULT_SETTINGS);
  s.hours[4] = [['18:00', '01:00']]; // Thursday
  assert.equal(isOpenAt(s, new Date('2026-12-24T15:59:00Z')), false); // 17:59
  assert.equal(isOpenAt(s, new Date('2026-12-24T16:00:00Z')), true);  // 18:00 winter
  assert.equal(isOpenAt(s, new Date('2026-12-24T22:59:00Z')), true);  // Fri 00:59
  assert.equal(isOpenAt(s, new Date('2026-12-24T23:00:00Z')), false); // Fri 01:00
  assert.equal(isOpenAt(s, new Date('2026-07-02T15:00:00Z')), true);  // 18:00 summer
  s.closedDates = [{ date: '2026-12-24' }];
  assert.equal(isOpenAt(s, new Date('2026-12-24T22:30:00Z')), false);
});

test('slots stay inside opening hours; preorders only when allowed', () => {
  const s = structuredClone(DEFAULT_SETTINGS);
  s.hours[4] = [['18:00', '20:00']];
  const morning = new Date('2026-12-24T08:00:00Z');
  assert.deepEqual(availability(s, morning).slots, []);
  s.preorderDays = 1;
  const a = availability(s, morning);
  assert.equal(a.asap, false);
  assert.equal(a.slots.length, 8);
  assert.equal(a.slots[0], '2026-12-24T16:00:00.000Z');
  s.ordersPaused = true;
  assert.deepEqual(availability(s, morning).slots, []);
});

test('server prices the cart and snapshots what was added and removed', () => {
  const { db, id, opt } = configured();
  const all = ['שום קונפי', 'חצילים', 'מטבוחה', 'טחינה'].map((n) => opt[n]);
  const items = [{ productId: id['חלת שניצל'], qty: 2, optionIds: all }, { productId: id['צ׳יפס'], qty: 1 }];
  assert.throws(() => createOrder(db, body(items, 1)), code('price_changed'));
  const o = createOrder(db, body(items, 11500));
  const row = db.prepare('SELECT * FROM orders WHERE id=?').get(o.id);
  assert.equal(row.total, 11500);
  assert.deepEqual(JSON.parse(db.prepare('SELECT removed FROM order_items WHERE order_id=?').get(o.id).removed), ['פלפל חריף']);
});

test('the same submit twice creates one order', () => {
  const { db, id } = configured();
  const b = body([{ productId: id['צ׳יפס'], qty: 1 }], 1500);
  const a = createOrder(db, b), c = createOrder(db, b);
  assert.equal(a.token, c.token);
  assert.equal(db.prepare('SELECT COUNT(*) n FROM orders').get().n, 1);
});

test('combo needs a drink, and uses the stock of what is inside it', () => {
  const { db, id, opt } = configured();
  const cid = id['חלה, צ׳יפס ושתייה'], zero = db.prepare("SELECT id FROM options WHERE name='קוקה קולה זירו'").get().id;
  assert.throws(() => createOrder(db, body([{ productId: cid, qty: 1, optionIds: [] }], 7000)), code('bad_options'));
  assert.throws(() => createOrder(db, body([{ productId: cid, qty: 1, optionIds: [zero, 9999] }], 7000)), code('unavailable'));
  db.prepare('UPDATE products SET stock = 2 WHERE id = ?').run(id['קוקה קולה זירו']);
  db.prepare('UPDATE products SET stock = 2 WHERE id = ?').run(id['צ׳יפס']);
  assert.throws(() => createOrder(db, body([{ productId: cid, qty: 2, optionIds: [zero] }, { productId: id['צ׳יפס'], qty: 1 }], 15500)), code('out_of_stock'));
  const o = createOrder(db, body([{ productId: cid, qty: 2, optionIds: [zero] }], 14000));
  const stock = (n) => db.prepare('SELECT stock FROM products WHERE id=?').get(id[n]).stock;
  assert.equal(stock('קוקה קולה זירו'), 0); assert.equal(stock('צ׳יפס'), 0);
  setStatus(db, o.id, 'cancelled', null);
  assert.equal(stock('קוקה קולה זירו'), 2); assert.equal(stock('צ׳יפס'), 2);
  void opt;
});

test('delivery only inside configured zones', () => {
  const { db, id } = configured();
  const items = [{ productId: id['צ׳יפס'], qty: 1 }];
  const d = { fulfillment: 'delivery', neighborhood: 'רמות א׳', street: 'רחוב הדוגמה', house: '1' };
  assert.throws(() => createOrder(db, body(items, 2700, { ...d, neighborhood: 'תל אביב' })), code('out_of_area'));
  assert.ok(createOrder(db, body(items, 2700, d)).id);
  db.prepare('UPDATE zones SET streets = ?, min_order = 2000').run('["הדוגמה"]');
  assert.throws(() => createOrder(db, body(items, 2700, { ...d, street: 'אחר' })), code('out_of_area'));
  assert.throws(() => createOrder(db, body(items, 2700, d)), code('min_order'));
});

test('status moves only along the allowed path', () => {
  const { db, id } = configured();
  const o = createOrder(db, body([{ productId: id['צ׳יפס'], qty: 1 }], 1500));
  assert.throws(() => setStatus(db, o.id, 'completed', null), code('bad_transition'));
  for (const s of ['confirmed', 'preparing', 'ready']) setStatus(db, o.id, s, null);
  assert.throws(() => setStatus(db, o.id, 'delivering', null), code('bad_transition'));
  setStatus(db, o.id, 'completed', null);
  assert.throws(() => setStatus(db, o.id, 'cancelled', null), code('bad_transition'));
});

test('phone numbers', () => {
  assert.equal(phone('+972 50-123-4567'), '0501234567');
  assert.equal(phone('02-5861234'), '025861234');
  assert.equal(phone('12345'), null);
});

test('admin API: login, roles, origin check, uploads, reports, backup', async () => {
  const { db, dir, id } = configured();
  createUser(db, 'owner', 'long-password-1', 'owner');
  createUser(db, 'staff', 'long-password-2', 'staff');
  const srv = createApp({ db, dataDir: dir }).listen(0);
  await new Promise((r) => srv.once('listening', r));
  const base = `http://127.0.0.1:${srv.address().port}`;
  const call = (method, path, data, cookie, headers = {}) => fetch(base + path, { method, headers: { 'Content-Type': 'application/json', ...(cookie && { cookie }), ...headers }, body: data === undefined ? undefined : data instanceof Uint8Array ? data : JSON.stringify(data) });
  const signIn = async (u, p) => (await call('POST', '/api/admin/login', { username: u, password: p })).headers.get('set-cookie')?.split(';')[0];
  try {
    for (const p of ['orders', 'products', 'settings', 'reports', 'customers', 'users', 'backup', 'zones']) assert.equal((await call('GET', '/api/admin/' + p)).status, 401, p);
    assert.equal((await call('POST', '/api/admin/login', { username: 'owner', password: 'nope' })).status, 401);
    const own = await signIn('owner', 'long-password-1'), staff = await signIn('staff', 'long-password-2');
    assert.ok(own && staff);
    assert.equal((await call('GET', '/api/admin/orders?view=active', undefined, staff)).status, 200);
    for (const p of ['settings', 'customers', 'users', 'backup', 'zones', 'reports?from=2026-01-01&to=2026-01-02']) assert.equal((await call('GET', '/api/admin/' + p, undefined, staff)).status, 403, p);
    assert.equal((await call('POST', '/api/admin/pause', { paused: true }, own, { origin: 'https://evil.example' })).status, 403);
    assert.equal((await call('PATCH', '/api/admin/settings', { phone: 'x' }, own)).status, 400);
    assert.equal((await call('PATCH', '/api/admin/settings', { nope: 1 }, own)).status, 400);
    assert.equal((await call('POST', '/api/admin/upload/image', new TextEncoder().encode('<svg onload=alert(1)>'), own, { 'Content-Type': 'image/png' })).status, 400);
    assert.equal((await call('POST', '/api/admin/upload/video', new TextEncoder().encode('not a video at all'), own, { 'Content-Type': 'video/mp4' })).status, 400);

    const made = await (await call('POST', '/api/orders', body([{ productId: id['צ׳יפס'], qty: 2 }], 3000))).json();
    const list = await (await call('GET', '/api/admin/orders?view=active', undefined, own)).json();
    assert.equal(list.orders.length, 1);
    for (const status of ['confirmed', 'preparing', 'ready', 'completed']) assert.equal((await call('POST', `/api/admin/orders/${list.orders[0].id}/status`, { status }, staff)).status, 200);
    const pub = await (await call('GET', '/api/orders/' + made.token)).json();
    assert.equal(pub.status, 'completed');
    assert.ok(pub.events.every((e) => !('by' in e)));
    const rep = await (await call('GET', '/api/admin/reports?from=2000-01-01&to=2999-01-01', undefined, own)).json();
    assert.equal(rep.totals.revenue, 3000);

    const products = await (await call('GET', '/api/admin/products', undefined, own)).json();
    const main = products.find((p) => p.kind === 'main');
    assert.equal((await call('PUT', '/api/admin/products/' + main.id, { ...main, price: 6100 }, own)).status, 200);
    const again = (await (await call('GET', '/api/admin/products', undefined, own)).json()).find((p) => p.id === main.id);
    assert.equal(again.price, 6100);
    assert.deepEqual(again.groups[0].options.map((o) => o.id), main.groups[0].options.map((o) => o.id));
    assert.equal((await call('DELETE', '/api/admin/products/' + main.id, undefined, own)).status, 409);

    const site = await (await call('GET', '/api/site')).json();
    assert.equal(site.kosher, null);
    await call('PATCH', '/api/admin/settings', { kosherAuthority: 'בדיקה', kosherCertificate: '/media/a.webp', kosherValidUntil: '2020-01-01' }, own);
    assert.equal((await (await call('GET', '/api/site')).json()).kosher, null, 'expired certificate is not shown');
    const bk = await call('GET', '/api/admin/backup', undefined, own);
    assert.equal(Buffer.from(await bk.arrayBuffer()).toString('latin1', 0, 15), 'SQLite format 3');
    for (let i = 0; i < 8; i++) await call('POST', '/api/admin/login', { username: 'owner', password: 'bad' });
    assert.equal((await call('POST', '/api/admin/login', { username: 'owner', password: 'long-password-1' })).status, 429);
  } finally { srv.closeAllConnections(); srv.close(); }
});

test('installable: both manifests, their icons, the worker and the offline page are served', async () => {
  const { db, dir } = fresh();
  const server = createApp({ db, dataDir: dir }).listen(0);
  try {
    await new Promise((r) => server.once('listening', r));
    const at = (p) => fetch(`http://127.0.0.1:${server.address().port}${p}`);
    for (const [page, file] of [['/', '/app.webmanifest'], ['/admin', '/admin.webmanifest']]) {
      assert.match(await (await at(page)).text(), new RegExp(`rel="manifest" href="${file}"`));
      const res = await at(file), m = await res.json();
      assert.match(res.headers.get('content-type'), /manifest\+json/);
      assert.equal(m.start_url, page);
      for (const i of m.icons) assert.equal((await at(i.src)).status, 200, i.src);
    }
    assert.match((await at('/sw.js')).headers.get('content-type'), /javascript/);
    const home = await (await at('/')).text();
    assert.match(home, /og:image" content="http:\/\/[^"%]+\/img\/share\.jpg"/);
    assert.ok(!home.includes('%ORIGIN%'));
    for (const p of ['/offline', '/video/hero-tall.mp4', '/video/hero-wide.mp4', '/video/still-tall.webp', '/video/still-wide.webp', '/img/onion-rings.webp', '/img/share.jpg']) assert.equal((await at(p)).status, 200, p);
    assert.ok((await (await at('/api/site')).json()).products.some((p) => p.name === 'טבעות בצל' && p.price === null));
  } finally { server.close(); }
});

test('WhatsApp message: full order with server prices, only when a number is set and the order is new', () => {
  const { db, id, opt } = configured();
  const items = [{ productId: id['חלת שניצל'], qty: 2, optionIds: ['שום קונפי', 'חצילים', 'מטבוחה', 'טחינה'].map((n) => opt[n]), note: 'חתוך & עטוף #1' }, { productId: id['טבעות בצל'], qty: 1 }];
  const { id: oid } = createOrder(db, body(items, 12700, { fulfillment: 'delivery', neighborhood: 'רמות א׳', street: 'הרחוב', house: '3', addressExtra: 'קומה 2' }));
  const get = () => orderDetail(db, db.prepare('SELECT * FROM orders WHERE id = ?').get(oid));
  assert.equal(whatsappUrl(db, get()), null);
  setSettings(db, { whatsapp: '0501234567' });
  const u = new URL(whatsappUrl(db, get()));
  assert.equal(u.origin + u.pathname, 'https://wa.me/972501234567');
  assert.equal(u.searchParams.get('text'), [`*הזמנה חדשה מהאתר, מספר ${oid}*`, '', '*2 × חלת שניצל* - ₪100', 'בלי: פלפל חריף', 'הערה: חתוך & עטוף #1', '*1 × טבעות בצל* - ₪15', '',
    'סכום ביניים: ₪115', 'משלוח: ₪12', '*סה״כ לתשלום: ₪127*', '', 'משלוח להרחוב 3, רמות א׳, קומה 2', 'מתי: כמה שיותר מהר', 'שם: בודק', 'טלפון: 0501234567'].join('\n'));
  setStatus(db, oid, 'confirmed', null);
  assert.equal(whatsappUrl(db, get()), null);
});

test('admin board: open orders, plus only what was finished today', async () => {
  const { db, dir, id } = configured();
  createUser(db, 'staff', 'long-password-2', 'staff');
  const mk = (...path) => { const { id: o } = createOrder(db, body([{ productId: id['צ׳יפס'], qty: 1 }], 1500)); path.forEach((s) => setStatus(db, o, s, null)); return o; };
  const waiting = mk(), out = mk('confirmed', 'preparing', 'ready', 'completed'), old = mk('confirmed', 'preparing', 'ready', 'completed');
  mk('cancelled');
  db.prepare("UPDATE orders SET updated_at = ?, local_date = '2020-01-01' WHERE id = ?").run('2020-01-01T10:00:00.000Z', old);
  const srv = createApp({ db, dataDir: dir }).listen(0);
  try {
    await new Promise((r) => srv.once('listening', r));
    const base = `http://127.0.0.1:${srv.address().port}/api/admin/`;
    const cookie = (await fetch(base + 'login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: 'staff', password: 'long-password-2' }) })).headers.get('set-cookie').split(';')[0];
    const r = await (await fetch(base + 'orders?view=active', { headers: { cookie } })).json();
    assert.deepEqual([r.orders.map((o) => o.id), r.done.map((o) => o.id), r.today], [[waiting], [out], 2]);
  } finally { srv.close(); }
});
