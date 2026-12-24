export class AppError extends Error {
  constructor(status, code, message, extra) { super(message); Object.assign(this, { status, code, extra }); }
}

export function loadCatalog(db) {
  const products = db.prepare('SELECT * FROM products WHERE deleted_at IS NULL ORDER BY sort, id').all();
  const byId = new Map(products.map((p) => [p.id, Object.assign(p, { groups: [], items: [] })]));
  const groups = new Map();
  for (const g of db.prepare('SELECT * FROM option_groups ORDER BY sort, id').all()) {
    g.options = [];
    groups.set(g.id, g);
    byId.get(g.product_id)?.groups.push(g);
  }
  for (const o of db.prepare('SELECT * FROM options ORDER BY sort, id').all()) groups.get(o.group_id)?.options.push(o);
  for (const c of db.prepare('SELECT * FROM combo_items').all()) byId.get(c.combo_id)?.items.push(c);
  return byId;
}

/** A combo is customised through its own groups plus those of the dishes inside it. */
export function groupsOf(catalog, p) {
  return [...p.items.flatMap((i) => catalog.get(i.product_id)?.groups ?? []), ...p.groups];
}

const inStock = (p, n = 1) => p.stock === null || p.stock >= n;

const optionAvailable = (catalog, o) => {
  if (!o.active || o.price === null) return false;
  if (o.linked_product_id === null) return true;
  const linked = catalog.get(o.linked_product_id);
  return !!linked && !!linked.active && inStock(linked);
};

/** null when it can be ordered, otherwise why not. */
export function blockedReason(catalog, p) {
  if (!p.active) return 'inactive';
  if (p.price === null) return 'no_price';
  if (!inStock(p)) return 'out_of_stock';
  for (const i of p.items) {
    const part = catalog.get(i.product_id);
    if (!part || !part.active || !inStock(part, i.qty)) return 'out_of_stock';
  }
  for (const g of groupsOf(catalog, p)) {
    if (g.options.filter((o) => optionAvailable(catalog, o)).length < g.min) return 'out_of_stock';
  }
  return null;
}

export function publicCatalog(catalog) {
  return [...catalog.values()].filter((p) => p.active).map((p) => ({
    id: p.id, kind: p.kind, name: p.name, description: p.description, price: p.price,
    image: p.image, imageFit: p.image_fit, blocked: blockedReason(catalog, p),
    parts: p.items.map((i) => ({ productId: i.product_id, qty: i.qty })),
    groups: groupsOf(catalog, p).map((g) => ({
      id: g.id, name: g.name, min: g.min, max: g.max,
      options: g.options.filter((o) => optionAvailable(catalog, o))
        .map((o) => ({ id: o.id, name: o.name, price: o.price, on: !!o.default_on })),
    })).filter((g) => g.options.length),
  }));
}

/** Prices a cart from the database only. Client prices are never trusted. */
export function priceCart(catalog, items) {
  if (!Array.isArray(items) || !items.length) throw new AppError(400, 'empty_cart', 'הסל ריק.');
  if (items.length > 40) throw new AppError(400, 'cart_too_big', 'יש יותר מדי שורות בסל.');
  const used = new Map();
  const lines = items.map((it) => {
    const p = catalog.get(it?.productId);
    if (!p || !p.active) throw new AppError(409, 'unavailable', 'אחד הפריטים בסל כבר לא בתפריט. צריך להוריד אותו כדי להמשיך.', { productId: it?.productId });
    if (p.price === null) throw new AppError(409, 'unavailable', `אי אפשר להזמין כרגע ${p.name}.`, { productId: p.id });
    const qty = it.qty;
    if (!Number.isInteger(qty) || qty < 1 || qty > 50) throw new AppError(400, 'bad_qty', 'הכמות לא תקינה.');
    const chosen = new Set(Array.isArray(it.optionIds) ? it.optionIds : []);
    let unit = p.price;
    const added = [], removed = [];
    const uses = [[p.id, qty], ...p.items.map((i) => [i.product_id, i.qty * qty])];
    for (const i of p.items) {
      if (!catalog.get(i.product_id)?.active) throw new AppError(409, 'unavailable', `אי אפשר להזמין כרגע ${p.name}.`, { productId: p.id });
    }
    for (const g of groupsOf(catalog, p)) {
      const picked = g.options.filter((o) => chosen.delete(o.id));
      if (picked.length < g.min || picked.length > g.max) throw new AppError(400, 'bad_options', `צריך לבחור מחדש ב"${g.name}" של ${p.name}.`, { productId: p.id });
      for (const o of picked) {
        if (!optionAvailable(catalog, o)) throw new AppError(409, 'unavailable', `${o.name} לא זמין כרגע.`, { productId: p.id });
        unit += o.price;
        if (o.linked_product_id !== null) uses.push([o.linked_product_id, qty]);
        if (!o.default_on || o.price > 0) added.push({ name: o.name, price: o.price });
      }
      for (const o of g.options) if (o.default_on && optionAvailable(catalog, o) && !picked.includes(o)) removed.push(o.name);
    }
    if (chosen.size) throw new AppError(409, 'unavailable', `האפשרויות של ${p.name} השתנו. צריך לבחור אותן מחדש.`, { productId: p.id });
    for (const [id, n] of uses) used.set(id, (used.get(id) ?? 0) + n);
    return { productId: p.id, name: p.name, qty, unit, added, removed, note: text(it.note, 200), uses };
  });
  for (const [id, n] of used) {
    const p = catalog.get(id);
    if (!inStock(p, n)) throw new AppError(409, 'out_of_stock', p.stock ? `נשארו רק ${p.stock} יחידות של ${p.name}.` : `${p.name} אזל להיום.`, { productId: id });
  }
  return { lines, subtotal: lines.reduce((s, l) => s + l.unit * l.qty, 0), used };
}

export const text = (v, max) => (typeof v === 'string' ? v.replace(/[\u0000-\u0009\u000b-\u001f]/g, ' ').trim().slice(0, max) : '');
