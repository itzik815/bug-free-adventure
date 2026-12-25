import { DatabaseSync } from 'node:sqlite';
import { mkdirSync, readdirSync, rmSync } from 'node:fs';
import { join } from 'node:path';

const MIGRATIONS = [
  `
  CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
  CREATE TABLE products (
    id INTEGER PRIMARY KEY,
    kind TEXT NOT NULL CHECK (kind IN ('main','side','drink','combo')),
    name TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    price INTEGER CHECK (price IS NULL OR price >= 0),      -- agorot; NULL = not set yet, cannot be ordered
    image TEXT,
    image_fit TEXT NOT NULL DEFAULT 'cover' CHECK (image_fit IN ('cover','contain')),
    active INTEGER NOT NULL DEFAULT 1,
    stock INTEGER CHECK (stock IS NULL OR stock >= 0),      -- NULL = not tracked
    sort INTEGER NOT NULL DEFAULT 0,
    deleted_at TEXT
  );
  CREATE TABLE option_groups (
    id INTEGER PRIMARY KEY,
    product_id INTEGER NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    min INTEGER NOT NULL DEFAULT 0,
    max INTEGER NOT NULL DEFAULT 1,
    sort INTEGER NOT NULL DEFAULT 0
  );
  CREATE TABLE options (
    id INTEGER PRIMARY KEY,
    group_id INTEGER NOT NULL REFERENCES option_groups(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    price INTEGER CHECK (price IS NULL OR price >= 0),      -- NULL = not set yet, cannot be chosen
    default_on INTEGER NOT NULL DEFAULT 0,
    active INTEGER NOT NULL DEFAULT 1,
    linked_product_id INTEGER REFERENCES products(id),      -- choosing it consumes this product's stock
    sort INTEGER NOT NULL DEFAULT 0
  );
  CREATE TABLE combo_items (
    combo_id INTEGER NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES products(id),
    qty INTEGER NOT NULL DEFAULT 1 CHECK (qty > 0),
    PRIMARY KEY (combo_id, product_id)
  );
  CREATE TABLE zones (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    neighborhoods TEXT NOT NULL DEFAULT '[]',
    streets TEXT NOT NULL DEFAULT '[]',                     -- optional whitelist; empty = whole neighborhood
    fee INTEGER CHECK (fee IS NULL OR fee >= 0),            -- NULL = not set yet, zone is not offered
    min_order INTEGER NOT NULL DEFAULT 0,
    active INTEGER NOT NULL DEFAULT 1,
    sort INTEGER NOT NULL DEFAULT 0
  );
  CREATE TABLE users (
    id INTEGER PRIMARY KEY,
    username TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('owner','staff')),
    active INTEGER NOT NULL DEFAULT 1,
    created_at TEXT NOT NULL
  );
  CREATE TABLE sessions (
    token_hash TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TEXT NOT NULL
  );
  CREATE TABLE orders (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    token TEXT NOT NULL UNIQUE,
    idempotency_key TEXT NOT NULL UNIQUE,
    status TEXT NOT NULL,
    fulfillment TEXT NOT NULL CHECK (fulfillment IN ('delivery','pickup')),
    customer_name TEXT NOT NULL,
    customer_phone TEXT NOT NULL,
    zone_id INTEGER, zone_name TEXT, neighborhood TEXT, street TEXT, house TEXT, address_extra TEXT,
    notes TEXT NOT NULL DEFAULT '',
    scheduled_for TEXT,
    subtotal INTEGER NOT NULL,
    delivery_fee INTEGER NOT NULL,
    total INTEGER NOT NULL,
    created_at TEXT NOT NULL,
    local_date TEXT NOT NULL,
    updated_at TEXT NOT NULL
  );
  CREATE INDEX orders_status ON orders(status, id);
  CREATE INDEX orders_date ON orders(local_date);
  CREATE INDEX orders_phone ON orders(customer_phone);
  CREATE TABLE order_items (
    id INTEGER PRIMARY KEY,
    order_id INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    qty INTEGER NOT NULL,
    unit_price INTEGER NOT NULL,
    added TEXT NOT NULL,                                    -- JSON snapshot: chosen options
    removed TEXT NOT NULL,                                  -- JSON snapshot: default options taken out
    note TEXT NOT NULL DEFAULT '',
    stock_used TEXT NOT NULL                                -- JSON [[productId, qty]] to give back on cancel
  );
  CREATE INDEX order_items_order ON order_items(order_id);
  CREATE TABLE order_events (
    id INTEGER PRIMARY KEY,
    order_id INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    status TEXT NOT NULL,
    note TEXT NOT NULL DEFAULT '',
    user_id INTEGER,
    at TEXT NOT NULL
  );
  CREATE INDEX order_events_order ON order_events(order_id);
  CREATE TABLE audit_log (
    id INTEGER PRIMARY KEY, user_id INTEGER, action TEXT NOT NULL, detail TEXT NOT NULL, at TEXT NOT NULL
  );
  INSERT INTO sqlite_sequence (name, seq) VALUES ('orders', 1000);
  `,
];

export function openDb(file) {
  const db = new DatabaseSync(file);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 4000;');
  const { user_version: version } = db.prepare('PRAGMA user_version').get();
  for (let v = version; v < MIGRATIONS.length; v++) {
    tx(db, () => {
      db.exec(MIGRATIONS[v]);
      db.exec(`PRAGMA user_version = ${v + 1}`);
      if (v === 0) seed(db);
    });
  }
  return db;
}

// node:sqlite is synchronous, so nothing can interleave inside fn.
export function tx(db, fn) {
  db.exec('BEGIN IMMEDIATE');
  try {
    const out = fn();
    db.exec('COMMIT');
    return out;
  } catch (e) {
    db.exec('ROLLBACK');
    throw e;
  }
}

export const DEFAULT_SETTINGS = {
  phone: '',
  whatsapp: '',
  address: '',
  logo: '',
  heroVideo: '',
  heroPoster: '',
  pickupEnabled: true,
  deliveryEnabled: true,
  ordersPaused: false,
  // index 0 = Sunday. Each day is a list of [open, close]; empty = closed.
  hours: [[], [], [], [], [], [], []],
  closedDates: [],
  preorderDays: 0,
  paymentNote: 'התשלום לא דרך האתר. סוגרים אותו איתנו אחרי שליחת ההזמנה.',
  kosherAuthority: '',
  kosherText: '',
  kosherCertificate: '',
  kosherValidUntil: '',
  faq: [
    { q: 'לאן אתם שולחים?', a: 'לשכונת רמות ולסביבה הקרובה, בתוך ירושלים בלבד. באזור המשלוחים באתר אפשר לבחור שכונה ולראות מיד אם אנחנו מגיעים.' },
    { q: 'אפשר להוריד משהו מהחלה?', a: 'בטח. כשבוחרים את המנה מסמנים מה נכנס ומה נשאר בחוץ.' },
    { q: 'איך יודעים שההזמנה התקבלה?', a: 'אחרי שאנחנו מאשרים, עמוד ההזמנה שלכם מתעדכן לבד.' },
    { q: 'איך משלמים?', a: 'לא דרך האתר. שולחים הזמנה, וסוגרים איתנו את התשלום ישירות.' },
  ],
};

export function getSettings(db) {
  const out = structuredClone(DEFAULT_SETTINGS);
  for (const r of db.prepare('SELECT key, value FROM settings').all()) {
    if (r.key in out) out[r.key] = JSON.parse(r.value);
  }
  return out;
}

export function setSettings(db, patch) {
  const q = db.prepare('INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value');
  for (const [k, v] of Object.entries(patch)) q.run(k, JSON.stringify(v));
}

// Only what the owner described. No prices, hours, fees or contact details: those are set in the admin.
function seed(db) {
  const product = db.prepare('INSERT INTO products (kind, name, description, image, image_fit, sort) VALUES (?,?,?,?,?,?)');
  const add = (...a) => Number(product.run(...a).lastInsertRowid);
  const main = add('main', 'חלת שניצל', 'חלת מיני קלועה עם שניצל פריך, שום קונפי, חצילים, מטבוחה, טחינה ופלפל חריף.', '/img/main.webp', 'cover', 1);
  const fries = add('side', 'צ׳יפס', 'צ׳יפס זהוב בצד.', '/img/fries.webp', 'cover', 2);
  add('side', 'טבעות בצל', 'טבעות בצל בציפוי פריך וזהוב.', '/img/onion-rings.webp', 'cover', 3);
  const zero = add('drink', 'קוקה קולה זירו', 'פחית קרה.', '/img/cola-zero.webp', 'contain', 4);
  const classic = add('drink', 'קוקה קולה', 'פחית קרה.', '/img/cola.webp', 'contain', 5);
  const combo = add('combo', 'חלה, צ׳יפס ושתייה', 'חלת שניצל, צ׳יפס בצד ופחית קרה לבחירה.', null, 'cover', 6);

  const group = db.prepare('INSERT INTO option_groups (product_id, name, min, max, sort) VALUES (?,?,?,?,?)');
  const option = db.prepare('INSERT INTO options (group_id, name, price, default_on, linked_product_id, sort) VALUES (?,?,0,?,?,?)');
  const fill = Number(group.run(main, 'מה נכנס לחלה', 0, 5, 1).lastInsertRowid);
  ['שום קונפי', 'חצילים', 'מטבוחה', 'טחינה', 'פלפל חריף'].forEach((n, i) => option.run(fill, n, 1, null, i));
  const drink = Number(group.run(combo, 'איזו שתייה?', 1, 1, 1).lastInsertRowid);
  option.run(drink, 'קוקה קולה', 0, classic, 1);
  option.run(drink, 'קוקה קולה זירו', 0, zero, 2);
  const item = db.prepare('INSERT INTO combo_items (combo_id, product_id, qty) VALUES (?,?,1)');
  item.run(combo, main);
  item.run(combo, fries);

  const zone = db.prepare('INSERT INTO zones (name, neighborhoods, active, sort) VALUES (?,?,?,?)');
  zone.run('רמות', JSON.stringify(['רמות א׳', 'רמות ב׳', 'רמות ג׳', 'רמות ד׳']), 1, 1);
}

export function backup(db, dir, keep = 14) {
  mkdirSync(dir, { recursive: true });
  const file = join(dir, `backup-${new Date().toISOString().replace(/[:.]/g, '-')}.db`);
  db.prepare('VACUUM INTO ?').run(file);
  const old = readdirSync(dir).filter((f) => /^backup-.*\.db$/.test(f)).sort().slice(0, -keep);
  for (const f of old) rmSync(join(dir, f));
  return file;
}
