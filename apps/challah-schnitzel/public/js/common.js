export const $ = (s, r = document) => r.querySelector(s);
export const $$ = (s, r = document) => [...r.querySelectorAll(s)];

/* html`` escapes every value; nested html`` and arrays of it pass through. */
class Safe { constructor(s) { this.s = s; } toString() { return this.s; } }
const esc = (v) => String(v).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
const put = (v) => (v instanceof Safe ? v.s : Array.isArray(v) ? v.map(put).join('') : v === null || v === undefined || v === false ? '' : esc(v));
export const html = (s, ...v) => new Safe(s.reduce((a, x, i) => a + put(v[i - 1]) + x));

export async function api(path, data, method = data === undefined ? 'GET' : 'POST') {
  let res;
  try {
    res = await fetch(path, data === undefined ? { method } : { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });
  } catch { throw Object.assign(new Error('אין חיבור לשרת. בדקו את האינטרנט ונסו שוב.'), { code: 'offline' }); }
  const out = await res.json().catch(() => ({}));
  if (!res.ok) throw Object.assign(new Error(out.message || 'משהו השתבש. נסו שוב.'), { code: out.error, status: res.status, ...out });
  return out;
}

export const money = (agorot) => html`<span class="ltr">₪${agorot % 100 ? (agorot / 100).toFixed(2) : agorot / 100}</span>`;
export const telLink = (p) => html`<a href="tel:${p}"><span class="ltr">${p.replace(/^(0[57]\d|0\d)(?=\d{7}$)/, '$1-')}</span></a>`;
const tz = 'Asia/Jerusalem';
export const time = (iso) => new Intl.DateTimeFormat('he-IL', { timeZone: tz, hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
export const day = (iso) => new Intl.DateTimeFormat('he-IL', { timeZone: tz, weekday: 'long', day: 'numeric', month: 'numeric' }).format(new Date(iso));
export const dateTime = (iso) => `${day(iso)}, ${time(iso)}`;
export const todayDow = () => ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].indexOf(new Intl.DateTimeFormat('en', { timeZone: tz, weekday: 'short' }).format(new Date()));
export const DAYS = ['ראשון', 'שני', 'שלישי', 'רביעי', 'חמישי', 'שישי', 'שבת'];

export const BLOCKED = { no_price: 'המחיר יתעדכן בקרוב', out_of_stock: 'אזל להיום', inactive: 'לא זמין כרגע' };
export const CLOSED = { paused: 'עצרנו לרגע את קבלת ההזמנות', no_hours: 'עוד לא פתחנו להזמנות', closed: 'סגור עכשיו' };

export function brand(site) {
  if (site?.logo) for (const el of $$('[data-brand]')) el.innerHTML = html`<img src="${site.logo}" alt="חלהשניצל">`;
}

let timer;
export function toast(msg) {
  let t = $('.toast');
  if (!t) { t = document.createElement('div'); t.className = 'toast'; t.setAttribute('role', 'status'); }
  // An open modal dialog hides everything outside it, so the message lives inside it.
  ($$('dialog[open]').at(-1) ?? document.body).append(t);
  t.textContent = msg;
  requestAnimationFrame(() => t.classList.add('on'));
  clearTimeout(timer);
  timer = setTimeout(() => t.classList.remove('on'), 3200);
}

/* ---------- cart ---------- */
const KEY = 'cs-cart-v1';
const keyOf = (l) => `${l.productId}|${[...l.optionIds].sort((a, b) => a - b).join(',')}|${l.note}`;
let mem = [];
export const cart = {
  get lines() { try { const v = JSON.parse(localStorage.getItem(KEY)); return Array.isArray(v) ? v : mem; } catch { return mem; } },
  save(lines) { mem = lines; try { localStorage.setItem(KEY, JSON.stringify(lines)); } catch { /* private mode: this page only */ } dispatchEvent(new Event('cart')); },
  add(line) {
    const lines = this.lines, same = lines.find((l) => keyOf(l) === keyOf(line));
    if (same) same.qty = Math.min(50, same.qty + line.qty); else lines.push(line);
    this.save(lines);
  },
  setQty(i, qty) { const l = this.lines; if (qty < 1) l.splice(i, 1); else l[i].qty = Math.min(50, qty); this.save(l); },
  clear() { this.save([]); },
};

/** Join cart lines with the live catalog. Lines that can no longer be ordered are marked, not hidden. */
export function resolve(site) {
  const lines = cart.lines.map((l) => {
    const p = site.products.find((x) => x.id === l.productId);
    const opts = p?.groups.flatMap((g) => g.options) ?? [];
    const chosen = l.optionIds.map((id) => opts.find((o) => o.id === id));
    const badGroup = p?.groups.some((g) => { const n = g.options.filter((o) => l.optionIds.includes(o.id)).length; return n < g.min || n > g.max; });
    const bad = !p ? 'כבר לא בתפריט' : p.blocked ? BLOCKED[p.blocked] : chosen.includes(undefined) || badGroup ? 'האפשרויות השתנו, צריך לבחור מחדש' : null;
    const unit = bad ? 0 : p.price + chosen.reduce((s, o) => s + o.price, 0);
    return { ...l, p, bad, unit, total: unit * l.qty, extra: bad ? [] : chosen.filter((o) => !o.on || o.price).map((o) => o.name), without: bad ? [] : opts.filter((o) => o.on && !l.optionIds.includes(o.id)).map((o) => o.name) };
  });
  return { lines, count: lines.reduce((s, l) => s + l.qty, 0), subtotal: lines.reduce((s, l) => s + l.total, 0), bad: lines.some((l) => l.bad) };
}
export const describe = (l) => [l.bad, l.extra?.join(', '), l.without?.length && `בלי ${l.without.join(', ')}`, l.note].filter(Boolean).join(' · ');
