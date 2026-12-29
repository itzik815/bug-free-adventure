import express from 'express';
import { createWriteStream, mkdirSync, readFileSync, openSync, readSync, closeSync, rmSync, renameSync } from 'node:fs';
import { join } from 'node:path';
import { randomBytes } from 'node:crypto';
import { pipeline } from 'node:stream/promises';
import { Transform } from 'node:stream';
import sharp from 'sharp';
import { backup, getSettings, setSettings, tx } from './db.js';
import { AppError, blockedReason, loadCatalog, publicCatalog, text } from './catalog.js';
import { availability, local } from './time.js';
import { checkDelivery, createOrder, nextStatuses, orderDetail, phone, setStatus, whatsappUrl, zones } from './orders.js';
import { cookie, createUser, hashPassword, limiter, login, logout, sessionUser, verifyPassword } from './auth.js';

const PUBLIC = new URL('../public/', import.meta.url).pathname;
const invalid = (message, field) => new AppError(400, 'invalid', message, field && { field });

export function createApp({ db, dataDir, secureCookies = false, trustProxy = false, orderLimit = 12 }) {
  const media = join(dataDir, 'media');
  mkdirSync(media, { recursive: true });
  const app = express();
  app.disable('x-powered-by');
  if (trustProxy) app.set('trust proxy', 1);

  app.use((req, res, next) => {
    res.set({
      'Content-Security-Policy': "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; media-src 'self' blob:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'",
      'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'same-origin', 'X-Frame-Options': 'DENY',
      'Permissions-Policy': 'camera=(), microphone=(), geolocation=()',
    });
    if (secureCookies) res.set('Strict-Transport-Security', 'max-age=31536000');
    if (req.path.startsWith('/api/')) {
      res.set('Cache-Control', 'no-store');
      const origin = req.headers.origin;
      if (!['GET', 'HEAD'].includes(req.method) && origin && !sameHost(origin, req.headers.host)) {
        return next(new AppError(403, 'bad_origin', 'הבקשה נחסמה.'));
      }
    }
    next();
  });

  app.get('/healthz', (req, res) => { db.prepare('SELECT 1').get(); res.json({ ok: true }); });
  app.use('/api', express.json({ limit: '200kb' }));

  /* ---------- storefront ---------- */

  app.get('/api/site', (req, res) => {
    const s = getSettings(db);
    const today = local(new Date()).date;
    const kosher = s.kosherCertificate && s.kosherAuthority && s.kosherValidUntil >= today
      ? { authority: s.kosherAuthority, text: s.kosherText, certificate: s.kosherCertificate, validUntil: s.kosherValidUntil } : null;
    const pub = Object.fromEntries(['phone', 'whatsapp', 'address', 'logo', 'heroVideo', 'heroPoster', 'hours', 'paymentNote', 'faq'].map((k) => [k, s[k]]));
    res.json({
      ...pub, kosher,
      closedDates: s.closedDates.filter((c) => c.date >= today),
      pickup: s.pickupEnabled && !!s.address,
      delivery: s.deliveryEnabled,
      zones: s.deliveryEnabled ? zones(db).filter((z) => z.active).map((z) => ({ name: z.name, neighborhoods: z.neighborhoods, fee: z.fee, minOrder: z.min_order })) : [],
      availability: availability(s),
      products: publicCatalog(loadCatalog(db)),
    });
  });

  app.post('/api/delivery-check', (req, res) => res.json(checkDelivery(db, text(req.body?.neighborhood, 60), text(req.body?.street, 80))));

  const orderLimiter = limiter(orderLimit, 10 * 60e3);
  app.post('/api/orders', (req, res) => {
    orderLimiter.check(req.ip);
    const out = createOrder(db, req.body);
    if (!out.duplicate) orderLimiter.hit(req.ip);
    res.status(out.duplicate ? 200 : 201).json({ token: out.token, whatsappUrl: whatsappUrl(db, orderDetail(db, db.prepare('SELECT * FROM orders WHERE token = ?').get(out.token))) });
  });

  app.get('/api/orders/:token', (req, res) => {
    const o = db.prepare('SELECT * FROM orders WHERE token = ?').get(req.params.token);
    if (!o) throw new AppError(404, 'not_found', 'לא מצאנו את ההזמנה הזאת.');
    const d = orderDetail(db, o);
    // Staff names and internal notes stay internal.
    res.json({ ...d, whatsappUrl: whatsappUrl(db, d), events: d.events.map(({ status, at }) => ({ status, at })) });
  });

  /* ---------- admin ---------- */

  const admin = express.Router();
  app.use('/api/admin', admin);
  const loginLimiter = limiter(8, 15 * 60e3);

  admin.post('/login', (req, res) => {
    const key = `${req.ip}|${String(req.body?.username ?? '').toLowerCase()}`;
    loginLimiter.check(key); 
    let out;
    try { out = login(db, req.body?.username, req.body?.password); } catch (e) { loginLimiter.hit(key); throw e; }
    loginLimiter.clear(key);
    res.set('Set-Cookie', cookie(out.token, secureCookies)).json(out.user);
  });

  admin.use((req, res, next) => {
    req.user = sessionUser(db, req);
    next(req.user ? undefined : new AppError(401, 'login_required', 'צריך להתחבר מחדש.'));
  });
  const owner = (req, res, next) => next(req.user.role === 'owner' ? undefined : new AppError(403, 'forbidden', 'הפעולה הזאת פתוחה רק לבעל העסק.'));
  const log = (req, action, detail = {}) =>
    db.prepare('INSERT INTO audit_log (user_id, action, detail, at) VALUES (?,?,?,?)').run(req.user.id, action, JSON.stringify(detail), new Date().toISOString());

  admin.get('/me', (req, res) => res.json(req.user));
  admin.post('/logout', (req, res) => { logout(db, req); res.set('Set-Cookie', cookie('', secureCookies)).json({ ok: true }); });
  admin.post('/password', (req, res) => {
    const u = db.prepare('SELECT password FROM users WHERE id = ?').get(req.user.id);
    loginLimiter.check(`pw|${req.user.id}`);
    if (!verifyPassword(req.body?.current ?? '', u.password)) { loginLimiter.hit(`pw|${req.user.id}`); throw invalid('הסיסמה הנוכחית לא נכונה.', 'current'); }
    db.prepare('UPDATE users SET password = ? WHERE id = ?').run(hashPassword(req.body?.password), req.user.id);
    db.prepare('DELETE FROM sessions WHERE user_id = ?').run(req.user.id);
    log(req, 'password_changed');
    res.set('Set-Cookie', cookie('', secureCookies)).json({ ok: true });
  });

  /* orders: owner + staff */
  const adminOrder = (o) => ({ ...orderDetail(db, o), next: nextStatuses(o) });
  admin.get('/orders', (req, res) => {
    const q = text(req.query.q, 60), before = Number(req.query.before) || Number.MAX_SAFE_INTEGER;
    let rows;
    if (req.query.view === 'active') rows = db.prepare("SELECT * FROM orders WHERE status NOT IN ('completed','cancelled') ORDER BY id").all();
    else if (q) {
      const like = `%${q.replace(/[%_\\]/g, '\\$&')}%`;
      rows = db.prepare(`SELECT * FROM orders WHERE id < ? AND (customer_name LIKE ? ESCAPE '\\' OR customer_phone LIKE ? ESCAPE '\\' OR id = ?) ORDER BY id DESC LIMIT 30`).all(before, like, phone(q) ?? like, Number(q) || -1);
    } else rows = db.prepare('SELECT * FROM orders WHERE id < ? ORDER BY id DESC LIMIT 30').all(before);
    const out = { orders: rows.map(adminOrder), paused: getSettings(db).ordersPaused };
    if (req.query.view === 'active') {
      // The board also shows what was finished today, by the Jerusalem day it was finished on.
      const today = local(new Date()).date;
      out.done = db.prepare("SELECT * FROM orders WHERE status = 'completed' AND updated_at >= ? ORDER BY updated_at DESC").all(new Date(Date.now() - 26 * 3600e3).toISOString())
        .filter((o) => local(new Date(o.updated_at)).date === today).map(adminOrder);
      out.today = db.prepare("SELECT count(*) AS n FROM orders WHERE local_date = ? AND status <> 'cancelled'").get(today).n;
    }
    res.json(out);
  });
  admin.post('/orders/:id/status', (req, res) => {
    setStatus(db, Number(req.params.id), req.body?.status, req.user.id, req.body?.note);
    res.json(adminOrder(db.prepare('SELECT * FROM orders WHERE id = ?').get(Number(req.params.id))));
  });
  admin.post('/pause', (req, res) => {
    setSettings(db, { ordersPaused: !!req.body?.paused });
    log(req, 'pause', { paused: !!req.body?.paused });
    res.json({ paused: !!req.body?.paused });
  });

  /* products */
  const productView = () => {
    const c = loadCatalog(db);
    return [...c.values()].map((p) => ({ ...p, active: !!p.active, blocked: blockedReason(c, p) }));
  };
  admin.get('/products', (req, res) => res.json(productView()));
  // Staff can switch a dish off or update stock mid-shift; everything else is the owner's.
  admin.post('/products/:id/availability', (req, res) => {
    const id = Number(req.params.id);
    const p = db.prepare('SELECT * FROM products WHERE id = ? AND deleted_at IS NULL').get(id);
    if (!p) throw new AppError(404, 'not_found', 'המוצר לא נמצא.');
    const active = 'active' in req.body ? (req.body.active ? 1 : 0) : p.active;
    const stock = 'stock' in req.body ? int(req.body.stock, 0, 100000, 'המלאי לא תקין.', true) : p.stock;
    db.prepare('UPDATE products SET active = ?, stock = ? WHERE id = ?').run(active, stock, id);
    log(req, 'availability', { id, active, stock });
    res.json({ ok: true });
  });

  const saveProduct = (req, id) => tx(db, () => {
    const b = req.body ?? {};
    const name = text(b.name, 80);
    if (!name) throw invalid('חסר שם למוצר.', 'name');
    if (!['main', 'side', 'drink', 'combo'].includes(b.kind)) throw invalid('סוג המוצר לא תקין.', 'kind');
    const row = [b.kind, name, text(b.description, 400), int(b.price, 0, 1e7, 'המחיר לא תקין.', true, 'price'), assetUrl(b.image), b.image_fit === 'contain' ? 'contain' : 'cover',
      b.active ? 1 : 0,
      // Orders change stock while the form is open, so it is only written when the owner edited it.
      'stock' in b ? int(b.stock, 0, 100000, 'המלאי לא תקין.', true, 'stock') : (id ? db.prepare('SELECT stock FROM products WHERE id=?').get(id)?.stock ?? null : null), int(b.sort ?? 0, 0, 9999, 'הסדר לא תקין.')];
    if (id) {
      const r = db.prepare('UPDATE products SET kind=?, name=?, description=?, price=?, image=?, image_fit=?, active=?, stock=?, sort=? WHERE id=? AND deleted_at IS NULL').run(...row, id);
      if (!r.changes) throw new AppError(404, 'not_found', 'המוצר לא נמצא.');
    } else id = Number(db.prepare('INSERT INTO products (kind,name,description,price,image,image_fit,active,stock,sort) VALUES (?,?,?,?,?,?,?,?,?)').run(...row).lastInsertRowid);

    const exists = db.prepare('SELECT kind FROM products WHERE id = ? AND deleted_at IS NULL');
    const keepG = new Set();
    for (const [gi, g] of list(b.groups, 20).entries()) {
      const gName = text(g.name, 60);
      if (!gName) throw invalid('חסר שם לקבוצת התוספות.');
      const opts = list(g.options, 40);
      if (!opts.length) throw invalid(`בקבוצה "${gName}" אין אפשרויות.`);
      const min = int(g.min, 0, 40, 'המינימום לא תקין.'), max = int(g.max, 1, 40, 'המקסימום לא תקין.');
      if (min > max) throw invalid(`בקבוצה "${gName}" המינימום גדול מהמקסימום.`);
      if (opts.filter((o) => o.default_on).length > max) throw invalid(`בקבוצה "${gName}" יש יותר ברירות מחדל מהמקסימום.`);
      let gid = Number(g.id) || 0;
      if (gid && db.prepare('SELECT 1 FROM option_groups WHERE id=? AND product_id=?').get(gid, id)) db.prepare('UPDATE option_groups SET name=?, min=?, max=?, sort=? WHERE id=?').run(gName, min, max, gi, gid);
      else gid = Number(db.prepare('INSERT INTO option_groups (product_id,name,min,max,sort) VALUES (?,?,?,?,?)').run(id, gName, min, max, gi).lastInsertRowid);
      keepG.add(gid);
      const keepO = new Set();
      for (const [oi, o] of opts.entries()) {
        const oName = text(o.name, 60);
        if (!oName) throw invalid(`חסר שם לאפשרות בקבוצה "${gName}".`);
        const linked = o.linked_product_id ? Number(o.linked_product_id) : null;
        if (linked && !exists.get(linked)) throw invalid('המוצר המקושר לא נמצא.');
        const vals = [oName, int(o.price, 0, 1e7, `המחיר של ${oName} לא תקין.`, true), o.default_on ? 1 : 0, o.active === false || o.active === 0 ? 0 : 1, linked, oi];
        let oid = Number(o.id) || 0;
        if (oid && db.prepare('SELECT 1 FROM options WHERE id=? AND group_id=?').get(oid, gid)) db.prepare('UPDATE options SET name=?,price=?,default_on=?,active=?,linked_product_id=?,sort=? WHERE id=?').run(...vals, oid);
        else oid = Number(db.prepare('INSERT INTO options (name,price,default_on,active,linked_product_id,sort,group_id) VALUES (?,?,?,?,?,?,?)').run(...vals, gid).lastInsertRowid);
        keepO.add(oid);
      }
      for (const o of db.prepare('SELECT id FROM options WHERE group_id=?').all(gid)) if (!keepO.has(o.id)) db.prepare('DELETE FROM options WHERE id=?').run(o.id);
    }
    for (const g of db.prepare('SELECT id FROM option_groups WHERE product_id=?').all(id)) if (!keepG.has(g.id)) db.prepare('DELETE FROM option_groups WHERE id=?').run(g.id);

    db.prepare('DELETE FROM combo_items WHERE combo_id=?').run(id);
    if (b.kind === 'combo') {
      const items = list(b.items, 20);
      if (!items.length) throw invalid('קומבו צריך לכלול מוצר אחד לפחות.');
      for (const i of items) {
        const part = exists.get(Number(i.product_id));
        if (!part || part.kind === 'combo') throw invalid('אחד המוצרים בקומבו לא תקין.');
        db.prepare('INSERT INTO combo_items VALUES (?,?,?)').run(id, Number(i.product_id), int(i.qty, 1, 20, 'הכמות בקומבו לא תקינה.'));
      }
    }
    log(req, 'product_saved', { id, name, price: row[3] });
    return id;
  });
  admin.post('/products', owner, (req, res) => res.status(201).json({ id: saveProduct(req, null) }));
  admin.put('/products/:id', owner, (req, res) => res.json({ id: saveProduct(req, Number(req.params.id)) }));
  admin.delete('/products/:id', owner, (req, res) => {
    const id = Number(req.params.id);
    const used = db.prepare('SELECT p.name FROM combo_items c JOIN products p ON p.id = c.combo_id WHERE c.product_id = ? AND p.deleted_at IS NULL').get(id);
    if (used) throw new AppError(409, 'in_combo', `המוצר נמצא בקומבו "${used.name}". צריך להוציא אותו משם קודם.`);
    const r = db.prepare('UPDATE products SET deleted_at = ?, active = 0 WHERE id = ? AND deleted_at IS NULL').run(new Date().toISOString(), id);
    if (!r.changes) throw new AppError(404, 'not_found', 'המוצר לא נמצא.');
    log(req, 'product_deleted', { id });
    res.json({ ok: true });
  });

  /* zones */
  admin.get('/zones', owner, (req, res) => res.json(zones(db)));
  const saveZone = (req, id) => {
    const b = req.body ?? {};
    const name = text(b.name, 60);
    const names = (v) => [...new Set(list(v, 300).map((x) => text(x, 60)).filter(Boolean))];
    if (!name) throw invalid('חסר שם לאזור.', 'name');
    const hoods = names(b.neighborhoods);
    if (!hoods.length) throw invalid('צריך להוסיף שכונה אחת לפחות.', 'neighborhoods');
    const row = [name, JSON.stringify(hoods), JSON.stringify(names(b.streets)), int(b.fee, 0, 1e6, 'דמי המשלוח לא תקינים.', true, 'fee'), int(b.min_order ?? 0, 0, 1e7, 'המינימום לא תקין.'), b.active ? 1 : 0];
    if (id) {
      if (!db.prepare('UPDATE zones SET name=?,neighborhoods=?,streets=?,fee=?,min_order=?,active=? WHERE id=?').run(...row, id).changes) throw new AppError(404, 'not_found', 'האזור לא נמצא.');
    } else id = Number(db.prepare('INSERT INTO zones (name,neighborhoods,streets,fee,min_order,active) VALUES (?,?,?,?,?,?)').run(...row).lastInsertRowid);
    log(req, 'zone_saved', { id, name });
    return { id };
  };
  admin.post('/zones', owner, (req, res) => res.status(201).json(saveZone(req, null)));
  admin.put('/zones/:id', owner, (req, res) => res.json(saveZone(req, Number(req.params.id))));
  admin.delete('/zones/:id', owner, (req, res) => { db.prepare('DELETE FROM zones WHERE id=?').run(Number(req.params.id)); log(req, 'zone_deleted', { id: req.params.id }); res.json({ ok: true }); });

  /* settings */
  const HHMM = /^([01]\d|2[0-3]):[0-5]\d$/, YMD = /^\d{4}-\d\d-\d\d$/;
  const str = (n) => (v) => text(v, n);
  const optPhone = (v) => { if (!v) return ''; const p = phone(v); if (!p) throw invalid('מספר הטלפון לא תקין.', 'phone'); return p; };
  const SETTERS = {
    phone: optPhone, whatsapp: optPhone, address: str(160), logo: (v) => assetUrl(v) ?? '', heroVideo: (v) => assetUrl(v) ?? '', heroPoster: (v) => assetUrl(v) ?? '',
    pickupEnabled: Boolean, deliveryEnabled: Boolean, ordersPaused: Boolean, paymentNote: str(200), kosherAuthority: str(120), kosherText: str(400), kosherCertificate: (v) => assetUrl(v) ?? '',
    kosherValidUntil: (v) => { if (v && !YMD.test(v)) throw invalid('תאריך לא תקין.'); return v || ''; },
    preorderDays: (v) => int(v, 0, 7, 'אפשר לפתוח הזמנות מראש עד 7 ימים.'),
    hours: (v) => {
      if (!Array.isArray(v) || v.length !== 7) throw invalid('שעות הפעילות לא תקינות.');
      return v.map((d) => list(d, 4).map(([a, b]) => { if (!HHMM.test(a) || !HHMM.test(b) || a === b) throw invalid('אחת השעות לא תקינה.'); return [a, b]; }));
    },
    closedDates: (v) => list(v, 200).map((c) => { if (!YMD.test(c?.date)) throw invalid('תאריך סגירה לא תקין.'); return { date: c.date, note: text(c.note, 60) }; }).sort((a, b) => a.date.localeCompare(b.date)),
    faq: (v) => list(v, 30).map((f) => ({ q: text(f?.q, 160), a: text(f?.a, 800) })).filter((f) => f.q && f.a),
  };
  admin.get('/settings', owner, (req, res) => res.json(getSettings(db)));
  admin.patch('/settings', owner, (req, res) => {
    const patch = {};
    for (const [k, v] of Object.entries(req.body ?? {})) {
      if (!Object.hasOwn(SETTERS, k)) throw invalid('הגדרה לא מוכרת.');
      patch[k] = SETTERS[k](v);
    }
    tx(db, () => setSettings(db, patch));
    log(req, 'settings_saved', { keys: Object.keys(patch) });
    res.json(getSettings(db));
  });

  /* uploads: images are decoded and re-encoded, so only real pictures get in */
  admin.post('/upload/image', owner, express.raw({ type: () => true, limit: '20mb' }), async (req, res) => {
    const name = randomBytes(12).toString('hex') + '.webp';
    try {
      await sharp(req.body, { limitInputPixels: 6e7 }).rotate().resize(2000, 2000, { fit: 'inside', withoutEnlargement: true }).webp({ quality: 84 }).toFile(join(media, name));
    } catch { throw invalid('הקובץ הוא לא תמונה שאפשר לקרוא. אפשר להעלות JPG,‏ PNG או WebP.'); }
    log(req, 'image_uploaded', { name });
    res.status(201).json({ url: `/media/${name}` });
  });
  admin.post('/upload/video', owner, async (req, res) => {
    const id = randomBytes(12).toString('hex'), tmp = join(media, id + '.part');
    let size = 0;
    const cap = new Transform({ transform(c, _, cb) { size += c.length; cb(size > 80e6 ? invalid('הסרטון גדול מדי. המקסימום הוא 80MB.') : null, c); } });
    try {
      await pipeline(req, cap, createWriteStream(tmp));
      const head = Buffer.alloc(12), fd = openSync(tmp); readSync(fd, head, 0, 12, 0); closeSync(fd);
      const ext = head.toString('latin1', 4, 8) === 'ftyp' ? 'mp4' : head.readUInt32BE(0) === 0x1a45dfa3 ? 'webm' : null;
      if (!ext) throw invalid('אפשר להעלות סרטון MP4 או WebM בלבד.');
      renameSync(tmp, join(media, `${id}.${ext}`));
      log(req, 'video_uploaded', { id });
      res.status(201).json({ url: `/media/${id}.${ext}` });
    } catch (e) { rmSync(tmp, { force: true }); throw e; }
  });

  /* reports */
  admin.get('/reports', owner, (req, res) => {
    const { from, to } = req.query;
    if (!YMD.test(from) || !YMD.test(to) || from > to) throw invalid('טווח התאריכים לא תקין.');
    const totals = db.prepare(`SELECT
      COUNT(*) FILTER (WHERE status='completed') completed, COALESCE(SUM(total) FILTER (WHERE status='completed'),0) revenue,
      COUNT(*) FILTER (WHERE status NOT IN ('completed','cancelled')) open, COALESCE(SUM(total) FILTER (WHERE status NOT IN ('completed','cancelled')),0) openTotal,
      COUNT(*) FILTER (WHERE status='cancelled') cancelled,
      COUNT(*) FILTER (WHERE status='completed' AND fulfillment='delivery') deliveries,
      COALESCE(SUM(delivery_fee) FILTER (WHERE status='completed'),0) deliveryFees
      FROM orders WHERE local_date BETWEEN ? AND ?`).get(from, to);
    const days = db.prepare(`SELECT local_date date, COUNT(*) orders, SUM(total) revenue FROM orders WHERE status='completed' AND local_date BETWEEN ? AND ? GROUP BY 1 ORDER BY 1 DESC`).all(from, to);
    const products = db.prepare(`SELECT i.name, SUM(i.qty) qty, SUM(i.qty*i.unit_price) revenue FROM order_items i JOIN orders o ON o.id=i.order_id WHERE o.status='completed' AND o.local_date BETWEEN ? AND ? GROUP BY i.product_id, i.name ORDER BY qty DESC`).all(from, to);
    res.json({ totals, days, products });
  });
  admin.get('/customers', owner, (req, res) => {
    const like = `%${text(req.query.q, 60).replace(/[%_\\]/g, '\\$&')}%`;
    res.json(db.prepare(`SELECT customer_phone phone, (SELECT customer_name FROM orders x WHERE x.customer_phone=o.customer_phone ORDER BY id DESC LIMIT 1) name,
      COUNT(*) FILTER (WHERE status<>'cancelled') orders, COALESCE(SUM(total) FILTER (WHERE status='completed'),0) spent, MAX(created_at) last
      FROM orders o WHERE customer_name LIKE ?1 ESCAPE '\\' OR customer_phone LIKE ?1 ESCAPE '\\' GROUP BY customer_phone ORDER BY last DESC LIMIT 100`).all(like));
  });

  /* users + backup */
  admin.get('/users', owner, (req, res) => res.json(db.prepare('SELECT id, username, role, active FROM users ORDER BY id').all()));
  admin.post('/users', owner, (req, res) => { const id = createUser(db, req.body?.username, req.body?.password, req.body?.role); log(req, 'user_created', { id }); res.status(201).json({ id }); });
  admin.patch('/users/:id', owner, (req, res) => {
    const id = Number(req.params.id);
    if (id === req.user.id) throw invalid('אי אפשר לשנות כאן את המשתמש שלך.');
    if ('active' in req.body) db.prepare('UPDATE users SET active=? WHERE id=?').run(req.body.active ? 1 : 0, id);
    if (req.body.password) db.prepare('UPDATE users SET password=? WHERE id=?').run(hashPassword(req.body.password), id);
    db.prepare('DELETE FROM sessions WHERE user_id=?').run(id);
    log(req, 'user_updated', { id });
    res.json({ ok: true });
  });
  admin.get('/backup', owner, (req, res) => { log(req, 'backup_downloaded'); res.download(backup(db, join(dataDir, 'backups'))); });

  app.use('/api', (req, res, next) => next(new AppError(404, 'not_found', 'הכתובת לא קיימת.')));

  /* ---------- pages ---------- */
  app.use('/media', express.static(media, { immutable: true, maxAge: '1y' }));
  app.use('/fonts', express.static(join(PUBLIC, 'fonts'), { immutable: true, maxAge: '1y' }));
  // WhatsApp and search engines need full addresses in the share tags.
  const home = readFileSync(join(PUBLIC, 'index.html'), 'utf8');
  app.get('/', (req, res) => {
    const host = /^[\w.:-]+$/.test(req.headers.host ?? '') ? req.headers.host : 'localhost';
    res.set('Cache-Control', 'no-cache').type('html').send(home.replaceAll('%ORIGIN%', `${req.protocol}://${host}`));
  });
  app.get('/index.html', (req, res) => res.redirect(301, '/'));
  app.use(express.static(PUBLIC, { extensions: ['html'], maxAge: 0 }));
  app.get('/order/:token', (req, res) => res.set('Referrer-Policy', 'no-referrer').sendFile(join(PUBLIC, 'order.html')));
  app.use((req, res) => res.status(404).sendFile(join(PUBLIC, '404.html')));

  app.use((err, req, res, next) => {
    if (res.headersSent) return next(err);
    if (err instanceof AppError) return res.status(err.status).json({ error: err.code, message: err.message, ...err.extra });
    if (err.type === 'entity.too.large') return res.status(413).json({ error: 'too_large', message: 'הקובץ גדול מדי.' });
    if (err.status >= 400 && err.status < 500) return res.status(err.status).json({ error: 'bad_request', message: 'הבקשה לא תקינה.' });
    console.error(err);
    res.status(500).json({ error: 'server', message: 'משהו השתבש אצלנו. אפשר לנסות שוב.' });
  });
  return app;
}

function sameHost(origin, host) { try { return new URL(origin).host === host; } catch { return false; } }
function list(v, max) { if (v === undefined || v === null) return []; if (!Array.isArray(v) || v.length > max) throw invalid('הנתונים לא תקינים.'); return v; }
function int(v, min, max, message, nullable = false, field) {
  if (nullable && (v === null || v === undefined || v === '')) return null;
  if (!Number.isInteger(v) || v < min || v > max) throw invalid(message, field);
  return v;
}
function assetUrl(v) {
  if (!v) return null;
  if (!/^\/(img|media)\/[\w.-]+$/.test(v)) throw invalid('כתובת הקובץ לא תקינה.');
  return v;
}
