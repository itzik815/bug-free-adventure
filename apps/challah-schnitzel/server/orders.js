import { randomBytes } from 'node:crypto';
import { getSettings, tx } from './db.js';
import { AppError, loadCatalog, priceCart, text } from './catalog.js';
import { availability, local } from './time.js';

export const TRANSITIONS = {
  new: ['confirmed', 'cancelled'],
  confirmed: ['preparing', 'cancelled'],
  preparing: ['ready', 'cancelled'],
  ready: ['delivering', 'completed', 'cancelled'],
  delivering: ['completed', 'cancelled'],
  completed: [],
  cancelled: [],
};

export function nextStatuses(order) {
  return TRANSITIONS[order.status].filter((s) =>
    s !== 'delivering' || order.fulfillment === 'delivery').filter((s) =>
    !(order.status === 'ready' && order.fulfillment === 'delivery' && s === 'completed'));
}

const norm = (s) => s.replace(/['"׳״`’.\-־]/g, '').replace(/^(רחוב|רח|שדרות|שד)\s+/, '').replace(/\s+/g, ' ').trim();

export function zones(db) {
  return db.prepare('SELECT * FROM zones ORDER BY sort, id').all()
    .map((z) => ({ ...z, neighborhoods: JSON.parse(z.neighborhoods), streets: JSON.parse(z.streets) }));
}

/** Only an active zone with a fee serves a neighborhood; a street whitelist narrows it further. */
export function checkDelivery(db, neighborhood, street) {
  if (!getSettings(db).deliveryEnabled) return { ok: false, message: 'כרגע אין משלוחים. אפשר להזמין לאיסוף עצמי.' };
  const z = zones(db).find((x) => x.active && x.fee !== null && x.neighborhoods.some((n) => norm(n) === norm(neighborhood || '')));
  if (!z) return { ok: false, message: 'לכתובת הזאת אנחנו לא מגיעים. המשלוחים הם לרמות ולסביבה הקרובה, בתוך ירושלים בלבד. אפשר להזמין לאיסוף עצמי.' };
  if (street && z.streets.length && !z.streets.some((s) => norm(s) === norm(street))) {
    return { ok: false, message: `לרחוב ${street} אנחנו לא מגיעים. אפשר להזמין לאיסוף עצמי.` };
  }
  return { ok: true, zoneId: z.id, zoneName: z.name, fee: z.fee, minOrder: z.min_order };
}

export function phone(v) {
  let d = String(v ?? '').replace(/[\s\-().]/g, '');
  if (d.startsWith('+972')) d = '0' + d.slice(4);
  else if (d.startsWith('972')) d = '0' + d.slice(3);
  return /^0(5\d{8}|7\d{8}|[23489]\d{7})$/.test(d) ? d : null;
}

const bad = (field, message) => new AppError(400, 'invalid', message, { field });

export function createOrder(db, body, now = new Date()) {
  const key = text(body?.idempotencyKey, 80);
  if (key.length < 16) throw new AppError(400, 'invalid', 'הבקשה לא תקינה. צריך לרענן את העמוד.');
  return tx(db, () => {
    const dup = db.prepare('SELECT token FROM orders WHERE idempotency_key = ?').get(key);
    if (dup) return { token: dup.token, duplicate: true };

    const s = getSettings(db);
    const name = text(body.name, 60);
    if (name.length < 2) throw bad('name', 'איך קוראים לך?');
    const tel = phone(body.phone);
    if (!tel) throw bad('phone', 'מספר הטלפון לא נראה תקין.');

    const av = availability(s, now);
    let scheduled = null;
    if (body.scheduledFor) {
      if (!av.slots.includes(body.scheduledFor)) throw new AppError(409, 'slot_gone', 'השעה שבחרת כבר לא פנויה. צריך לבחור שעה אחרת.', { field: 'time' });
      scheduled = body.scheduledFor;
    } else if (!av.asap) {
      throw new AppError(409, 'closed', av.reason === 'paused' ? 'עצרנו לרגע את קבלת ההזמנות. אפשר לנסות שוב עוד מעט.' : 'אנחנו סגורים כרגע, ולכן אי אפשר להזמין עכשיו.');
    }

    const { lines, subtotal, used } = priceCart(loadCatalog(db), body.items);

    let zone = null, addr = {};
    if (body.fulfillment === 'delivery') {
      addr = { neighborhood: text(body.neighborhood, 60), street: text(body.street, 80), house: text(body.house, 20), extra: text(body.addressExtra, 160) };
      if (!addr.neighborhood) throw bad('neighborhood', 'באיזו שכונה?');
      if (addr.street.length < 2) throw bad('street', 'חסר שם רחוב.');
      if (!addr.house) throw bad('house', 'חסר מספר בית.');
      zone = checkDelivery(db, addr.neighborhood, addr.street);
      if (!zone.ok) throw new AppError(409, 'out_of_area', zone.message, { field: 'street' });
      if (subtotal < zone.minOrder) throw new AppError(409, 'min_order', `מינימום הזמנה למשלוח ל${zone.zoneName}: ₪${zone.minOrder / 100}.`);
    } else if (body.fulfillment === 'pickup') {
      if (!s.pickupEnabled || !s.address) throw new AppError(409, 'no_pickup', 'איסוף עצמי לא זמין כרגע.');
    } else throw bad('fulfillment', 'משלוח או איסוף עצמי?');

    const fee = zone?.fee ?? 0;
    const total = subtotal + fee;
    // The customer must have seen the amount they are committing to.
    if (body.expectedTotal !== total) throw new AppError(409, 'price_changed', 'המחיר התעדכן מאז שמילאת את הסל. בדקו את הסכום החדש ואשרו שוב.', { total });

    const token = randomBytes(18).toString('base64url');
    const at = now.toISOString();
    const id = Number(db.prepare(`INSERT INTO orders
      (token, idempotency_key, status, fulfillment, customer_name, customer_phone, zone_id, zone_name, neighborhood, street, house, address_extra, notes, scheduled_for, subtotal, delivery_fee, total, created_at, local_date, updated_at)
      VALUES (?,?,'new',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`)
      .run(token, key, body.fulfillment, name, tel, zone?.zoneId ?? null, zone?.zoneName ?? null, addr.neighborhood ?? null, addr.street ?? null,
        addr.house ?? null, addr.extra ?? null, text(body.notes, 400), scheduled, subtotal, fee, total, at, local(now).date, at).lastInsertRowid);
    const ins = db.prepare('INSERT INTO order_items (order_id, product_id, name, qty, unit_price, added, removed, note, stock_used) VALUES (?,?,?,?,?,?,?,?,?)');
    for (const l of lines) ins.run(id, l.productId, l.name, l.qty, l.unit, JSON.stringify(l.added), JSON.stringify(l.removed), l.note, JSON.stringify(l.uses));
    const dec = db.prepare('UPDATE products SET stock = stock - ? WHERE id = ? AND stock IS NOT NULL');
    for (const [pid, n] of used) dec.run(n, pid);
    db.prepare("INSERT INTO order_events (order_id, status, at) VALUES (?, 'new', ?)").run(id, at);
    return { token, id };
  });
}

export function setStatus(db, id, status, userId, note = '') {
  return tx(db, () => {
    const o = db.prepare('SELECT * FROM orders WHERE id = ?').get(id);
    if (!o) throw new AppError(404, 'not_found', 'ההזמנה לא נמצאה.');
    if (!nextStatuses(o).includes(status)) throw new AppError(409, 'bad_transition', 'הסטטוס כבר השתנה. רעננו את הרשימה.');
    const at = new Date().toISOString();
    db.prepare('UPDATE orders SET status = ?, updated_at = ? WHERE id = ?').run(status, at, id);
    db.prepare('INSERT INTO order_events (order_id, status, note, user_id, at) VALUES (?,?,?,?,?)').run(id, status, text(note, 200), userId, at);
    // Food already being made is gone; only give stock back when cooking had not started.
    if (status === 'cancelled' && ['new', 'confirmed'].includes(o.status)) {
      const inc = db.prepare('UPDATE products SET stock = stock + ? WHERE id = ? AND stock IS NOT NULL');
      for (const it of db.prepare('SELECT stock_used FROM order_items WHERE order_id = ?').all(id)) {
        for (const [pid, n] of JSON.parse(it.stock_used)) inc.run(n, pid);
      }
    }
  });
}

export function orderDetail(db, o) {
  return {
    id: o.id, token: o.token, status: o.status, fulfillment: o.fulfillment, name: o.customer_name, phone: o.customer_phone,
    zone: o.zone_name, neighborhood: o.neighborhood, street: o.street, house: o.house, addressExtra: o.address_extra,
    notes: o.notes, scheduledFor: o.scheduled_for, subtotal: o.subtotal, deliveryFee: o.delivery_fee, total: o.total, createdAt: o.created_at,
    items: db.prepare('SELECT name, qty, unit_price AS unit, added, removed, note FROM order_items WHERE order_id = ? ORDER BY id').all(o.id)
      .map((i) => ({ ...i, added: JSON.parse(i.added), removed: JSON.parse(i.removed) })),
    events: db.prepare(`SELECT e.status, e.note, e.at, u.username AS by FROM order_events e LEFT JOIN users u ON u.id = e.user_id WHERE order_id = ? ORDER BY e.id`).all(o.id),
  };
}

const nis = (agorot) => `₪${agorot % 100 ? (agorot / 100).toFixed(2) : agorot / 100}`;
const when = new Intl.DateTimeFormat('he-IL', { timeZone: 'Asia/Jerusalem', weekday: 'long', day: 'numeric', month: 'numeric', hour: '2-digit', minute: '2-digit' });

/** The message the customer sends to the shop. Built from the stored order, so the prices are the server's. */
export function whatsappText(o) {
  const lines = o.items.flatMap((i) => [
    `*${i.qty} × ${i.name}* - ${nis(i.unit * i.qty)}`,
    i.added.length > 0 && `תוספות: ${i.added.map((a) => a.name).join(', ')}`,
    i.removed.length > 0 && `בלי: ${i.removed.join(', ')}`,
    !!i.note && `הערה: ${i.note}`,
  ]);
  const delivery = o.fulfillment === 'delivery';
  return [
    `*הזמנה חדשה מהאתר, מספר ${o.id}*`, '',
    ...lines, '',
    delivery && `סכום ביניים: ${nis(o.subtotal)}`,
    delivery && `משלוח: ${o.deliveryFee ? nis(o.deliveryFee) : 'חינם'}`,
    `*סה״כ לתשלום: ${nis(o.total)}*`, '',
    delivery ? `משלוח ל${o.street} ${o.house}, ${o.neighborhood}${o.addressExtra ? `, ${o.addressExtra}` : ''}` : 'איסוף עצמי',
    `מתי: ${o.scheduledFor ? when.format(new Date(o.scheduledFor)) : 'כמה שיותר מהר'}`,
    `שם: ${o.name}`, `טלפון: ${o.phone}`,
    !!o.notes && `הערות: ${o.notes}`,
  ].filter((l) => l === '' || l).join('\n');
}

/** null when no WhatsApp number is set, or when the order is no longer waiting for the shop. */
export function whatsappUrl(db, o) {
  const { whatsapp } = getSettings(db);
  return whatsapp && o.status === 'new' ? `https://wa.me/972${whatsapp.slice(1)}?text=${encodeURIComponent(whatsappText(o))}` : null;
}
