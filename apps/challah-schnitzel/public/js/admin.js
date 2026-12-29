import { $, $$, html, telLink, api, money, time, dateTime, day, toast, DAYS, BLOCKED } from './common.js';
import { install } from './install.js';

const app = $('#app'), dlg = $('#dlg');
let me, tab = 'orders', known = null, paused = false, poll, audio;
const A = '/api/admin/';
const STATUS = { new: 'חדשה', confirmed: 'אושרה', preparing: 'בהכנה', ready: 'מוכנה', delivering: 'בדרך', completed: 'הושלמה', cancelled: 'בוטלה' };
const NEXT = { confirmed: 'אישור ההזמנה', preparing: 'התחלנו להכין', ready: 'מוכן', delivering: 'יצא למשלוח', completed: 'הושלם', cancelled: 'ביטול' };
const KIND = { main: 'מנה', side: 'בצד', drink: 'שתייה', combo: 'קומבו' };
const shekels = (v) => (v === null || v === undefined ? '' : v / 100);
const agorot = (s) => { const t = String(s).trim(); return t === '' ? null : Math.round(Number(t.replace(',', '.')) * 100); };

async function call(path, data, method) {
  try { return await api(A + path, data, method); } catch (e) { if (e.status === 401 && path !== 'login') { signIn(); } throw e; }
}
/** Runs an action from a button: blocks double taps and always shows the outcome. */
async function act(btn, fn, done) {
  if (btn?.disabled) return;
  if (btn) btn.disabled = true;
  try { const r = await fn(); if (done) toast(done); return r; } catch (e) { toast(e.message); throw e; } finally { if (btn) btn.disabled = false; }
}
const quiet = (p) => p.catch(() => {});

function signIn() {
  clearInterval(poll); me = null; if (dlg.open) dlg.close();
  app.innerHTML = html`<main class="login"><h1 class="wordmark">חלהשניצל</h1><form><div class="field"><label for="u">שם משתמש</label><input id="u" autocomplete="username" autocapitalize="off" required></div><div class="field"><label for="p">סיסמה</label><input id="p" type="password" autocomplete="current-password" required></div><p class="err" role="alert"></p><button class="btn inv">כניסה לניהול</button></form></main>`;
  $('form', app).onsubmit = async (e) => {
    e.preventDefault();
    const b = $('button', app); b.disabled = true;
    try { me = await api(A + 'login', { username: $('#u').value, password: $('#p').value }); shell(); } catch (err) { $('.err', app).textContent = err.message; b.disabled = false; }
  };
}

const TABS = [['orders', 'הזמנות'], ['menu', 'תפריט'], ['delivery', 'משלוחים', 1], ['reports', 'דוחות', 1], ['customers', 'לקוחות', 1], ['settings', 'הגדרות', 1], ['users', 'משתמשים', 1]];
const VIEWS = { orders, menu, delivery, reports, customers, settings, users };

function shell() {
  known = null;
  app.innerHTML = html`<header class="bar1"><a href="/" class="wordmark" style="text-decoration:none">חלהשניצל</a><button class="pause" id="pause"></button></header>
    <nav class="tabs" aria-label="ניהול">${TABS.filter((t) => !t[2] || me.role === 'owner').map(([k, n]) => html`<button data-tab="${k}">${n}${k === 'orders' && html`<b hidden></b>`}</button>`)}</nav><main class="wrap" id="view"></main>`;
  $('.tabs').onclick = (e) => { const b = e.target.closest('[data-tab]'); if (b) go(b.dataset.tab); };
  $('#pause').onclick = (e) => quiet(act(e.currentTarget, async () => { paused = (await call('pause', { paused: !paused })).paused; drawPause(); }));
  go('orders');
  clearInterval(poll);
  poll = setInterval(watch, 8000);
}
const drawPause = () => { const b = $('#pause'); if (!b) return; b.textContent = paused ? 'ההזמנות עצורות. להמשיך' : 'לעצור הזמנות'; b.classList.toggle('on', paused); };
function go(t) {
  tab = t;
  $$('[data-tab]').forEach((b) => (b.dataset.tab === t ? b.setAttribute('aria-current', 'page') : b.removeAttribute('aria-current')));
  $('#view').className = 'wrap';
  $('#view').innerHTML = html`<p>טוענים…</p>`;
  VIEWS[t]($('#view')).catch((e) => { if (me && tab === t) $('#view').innerHTML = html`<p class="err">${e.message}</p><button class="btn s" data-retry>לנסות שוב</button>`; });
}
app.addEventListener('click', (e) => { if (e.target.closest('[data-retry]')) go(tab); });

/* ---------- orders ---------- */
document.addEventListener('pointerdown', () => { audio ??= new (window.AudioContext || window.webkitAudioContext)(); audio.resume?.(); });
function ring() {
  if (!audio) return;
  [0, .22, .44].forEach((d, i) => { const o = audio.createOscillator(), g = audio.createGain(), t = audio.currentTime + d; o.frequency.value = [660, 880, 1100][i]; g.gain.setValueAtTime(.3, t); g.gain.exponentialRampToValueAtTime(.001, t + .35); o.connect(g).connect(audio.destination); o.start(t); o.stop(t + .36); });
}
// Where an order stands, in the words of the counter. Every open order is in exactly one stage.
const STAGES = [
  ['check', 'בבדיקה', 'מחכות לאישור שלך', (o) => o.status === 'new'],
  ['pack', 'מכינים ואורזים', 'אושרו או כבר בהכנה', (o) => o.status === 'confirmed' || o.status === 'preparing'],
  ['courier', 'מחכות לשליח', 'ארוזות, עוד לא יצאו', (o) => o.status === 'ready' && o.fulfillment === 'delivery'],
  ['pickup', 'מחכות לאיסוף', 'ארוזות, הלקוח בא לקחת', (o) => o.status === 'ready' && o.fulfillment === 'pickup'],
  ['road', 'במשלוח', 'השליח בדרך', (o) => o.status === 'delivering'],
  ['done', 'נמסרו היום', 'הגיעו ללקוח', (o) => o.status === 'completed'],
];
let active = [], done = [], today = 0, stage = null, sig = '';
async function watch() {
  let r;
  try { r = await call('orders?view=active'); } catch (e) { if (me) $('#pause').textContent = 'אין חיבור'; return; }
  active = r.orders; done = r.done; today = r.today; paused = r.paused; drawPause();
  const fresh = active.filter((o) => o.status === 'new');
  if (known && fresh.some((o) => !known.has(o.id))) { ring(); navigator.vibrate?.([200, 100, 200]); toast('הזמנה חדשה!'); }
  known = new Set([...(known ?? []), ...active.map((o) => o.id)]);
  const b = $('[data-tab=orders] b'); b.hidden = !fresh.length; b.textContent = fresh.length;
  document.title = fresh.length ? `(${fresh.length}) הזמנות חדשות` : 'ניהול · חלהשניצל';
  const s = JSON.stringify([today, ...active, ...done].map((o) => [o.id ?? o, o.status]));
  if (tab === 'orders' && $('#live') && s !== sig) { sig = s; drawLive(); }
}
const since = (iso) => { const m = Math.max(0, Math.floor((Date.now() - new Date(iso)) / 6e4)); return m < 1 ? 'עכשיו' : m < 60 ? `לפני ${m} דק׳` : m < 1440 ? `לפני ${Math.floor(m / 60)} שע׳` : 'לפני יותר מיום'; };
setInterval(() => $$('[data-since]').forEach((x) => { x.textContent = since(x.dataset.since); }), 30e3);
const orderCard = (o) => html`<article class="panel order ${o.status}" data-order="${o.id}">
  <div class="t"><b class="ltr">#${o.id}</b>${!o.scheduledFor && !['completed', 'cancelled'].includes(o.status) && html`<span class="mute" data-since="${o.createdAt}">${since(o.createdAt)}</span>`}<span class="badge ${o.status === 'new' ? '' : 'l'}">${STATUS[o.status]}</span></div>
  <p><b>${o.fulfillment === 'delivery' ? 'משלוח' : 'איסוף עצמי'}</b>, ${o.scheduledFor ? html`<b>ל${dateTime(o.scheduledFor)}</b>` : 'כמה שיותר מהר'} <span class="mute">(התקבלה ${day(o.createdAt) === day(new Date()) ? 'ב-' + time(o.createdAt) : dateTime(o.createdAt)})</span></p>
  <ul>${o.items.map((i) => html`<li><b><span class="ltr">${i.qty}×</span> ${i.name}</b>${i.added.length > 0 && html`<small style="display:block">${i.added.map((a) => a.name).join(', ')}</small>`}${i.removed.length > 0 && html`<span class="out">בלי ${i.removed.join(', ')}</span>`}${i.note && html`<span class="out">${i.note}</span>`}</li>`)}</ul>
  ${o.notes && html`<p class="box">${o.notes}</p>`}
  <p>${o.name}, ${telLink(o.phone)}${o.phone.startsWith('05') && html` · <a href="https://wa.me/972${o.phone.slice(1)}" target="_blank" rel="noopener">וואטסאפ</a>`}</p>
  ${o.fulfillment === 'delivery' && html`<p>${o.street} ${o.house}, ${o.neighborhood}${o.addressExtra && html`, ${o.addressExtra}`}</p>`}
  <p><b>${money(o.total)}</b>${o.deliveryFee > 0 && html` <span class="mute">כולל משלוח ${money(o.deliveryFee)}</span>`}</p>
  ${o.next.length > 0 && html`<div class="acts">${o.next.map((s) => html`<button class="btn s ${s === 'cancelled' ? 'o' : ''}" data-to="${s}">${NEXT[s]}</button>`)}</div>`}
  <button class="link print" data-print="${o.id}">הדפסת פתק</button>
  <details><summary class="mute">מה קרה עם ההזמנה</summary>${o.events.map((e) => html`<p class="mute">${STATUS[e.status]}, ${dateTime(e.at)}${e.by && html`, ${e.by}`}${e.note && html`: ${e.note}`}</p>`)}</details></article>`;
/* On a computer the stages stand side by side; on a phone they are counters to tap. */
const wide = matchMedia('(min-width: 1100px)');
wide.addEventListener('change', () => { if (tab === 'orders' && $('#live')) drawLive(); });
const seenOrders = new Map();
const slip = document.body.appendChild(Object.assign(document.createElement('section'), { id: 'slip' }));
/** The note that goes with the bag. Printed on its own, whatever the printer. */
function printOrder(o) {
  slip.innerHTML = html`<h1>הזמנה <span class="ltr">${o.id}</span></h1><p><b>${o.fulfillment === 'delivery' ? 'משלוח' : 'איסוף עצמי'}</b>, ${o.scheduledFor ? dateTime(o.scheduledFor) : 'כמה שיותר מהר'}</p>
    <ul>${o.items.map((i) => html`<li><b><span class="ltr">${i.qty}×</span> ${i.name}</b>${i.added.length > 0 && html`<br>${i.added.map((a) => a.name).join(', ')}`}${i.removed.length > 0 && html`<br><b>בלי ${i.removed.join(', ')}</b>`}${i.note && html`<br><b>${i.note}</b>`}</li>`)}</ul>
    ${o.notes && html`<p><b>${o.notes}</b></p>`}<p>${o.name}, <span class="ltr">${o.phone}</span></p>${o.fulfillment === 'delivery' && html`<p>${o.street} ${o.house}, ${o.neighborhood}${o.addressExtra && html`, ${o.addressExtra}`}</p>`}<p><b>סה״כ ${money(o.total)}</b></p>`;
  print();
}
function drawLive() {
  const all = STAGES.map(([key, name, hint, is]) => ({ key, name, hint, list: (key === 'done' ? done : active).filter(is) }));
  const focus = document.activeElement?.dataset?.stage;
  $('#sum').innerHTML = html`<b>${active.length}</b> פתוחות עכשיו, <b>${today}</b> התקבלו היום`;
  $('#board').innerHTML = html`${all.map((g) => html`<button class="${g.key === 'check' && g.list.length ? 'hot' : ''}" data-stage="${g.key}" aria-pressed="${g.key === stage}"><b>${g.list.length}</b><span>${g.name}</span></button>`)}`;
  if (focus) $(`[data-stage=${focus}]`).focus();
  if (wide.matches && stage !== 'done') stage = null; // the lanes already show every open stage
  const cols = wide.matches && !stage;
  $('#live').classList.toggle('lanes', cols && active.length > 0);
  for (const o of [...active, ...done]) seenOrders.set(o.id, o);
  const show = all.filter((g) => (cols ? g.key !== 'done' && active.length : stage ? g.key === stage : g.key !== 'done' && g.list.length));
  $('#live').innerHTML = show.length ? html`${show.map((g) => html`<section class="stage"><h2>${g.name} <small class="mute">${cols ? g.list.length : g.hint}</small></h2>${g.list.length ? html`<div class="orders">${g.list.map(orderCard)}</div>` : html`<p class="mute none">אין כרגע הזמנות כאן.</p>`}</section>`)}` : html`<p>אין הזמנות פתוחות. הזמנה חדשה תופיע כאן לבד, עם צליל.</p>`;
}

async function orders(v) {
  v.innerHTML = html`<div class="head"><h1>מצב ההזמנות</h1><p id="sum"></p></div><div class="board" id="board" role="group" aria-label="סינון לפי שלב"></div><div class="stages" id="live"></div><div id="setup"></div><div class="head"><h2>כל ההזמנות</h2><form id="find" class="field"><label class="sr" for="q">חיפוש הזמנה</label><input id="q" type="search" placeholder="שם, טלפון או מספר"></form></div><div class="orders" id="hist"></div><button class="btn s o" id="older" hidden>עוד הזמנות</button><section class="panel" id="install" hidden></section>`;
  install($('#install'), 'להתקין את הניהול כאפליקציה');
  v.onclick = async (e) => {
    const s = e.target.closest('[data-stage]');
    if (s) { stage = stage === s.dataset.stage ? null : s.dataset.stage; return drawLive(); } // a second tap shows everything again
    const pr = e.target.closest('[data-print]');
    if (pr) return printOrder(seenOrders.get(+pr.dataset.print));
    const b = e.target.closest('[data-to]'); if (!b) return;
    const id = b.closest('[data-order]').dataset.order, to = b.dataset.to;
    let note = '';
    if (to === 'cancelled') { note = await ask('לבטל את ההזמנה?', 'סיבת הביטול (לשימוש פנימי)', 'לבטל את ההזמנה'); if (note === null) return; }
    await quiet(act(b, () => call(`orders/${id}/status`, { status: to, note })));
    sig = ''; await watch(); hist();
  };
  let last;
  const hist = async (more) => {
    const r = await call(`orders?q=${encodeURIComponent($('#q').value)}${more ? `&before=${last}` : ''}`);
    if (!$('#hist')) return;
    for (const o of r.orders) seenOrders.set(o.id, o);
    const h = html`${r.orders.map(orderCard)}`;
    if (more) $('#hist').insertAdjacentHTML('beforeend', h); else $('#hist').innerHTML = r.orders.length ? h : html`<p class="mute">אין הזמנות להצגה.</p>`;
    last = r.orders.at(-1)?.id; $('#older').hidden = r.orders.length < 30;
  };
  $('#find').onsubmit = (e) => { e.preventDefault(); quiet(hist()); };
  $('#q').onsearch = () => quiet(hist());
  $('#older').onclick = () => quiet(hist(true));
  v.classList.add('full');
  sig = ''; await watch(); drawLive(); await hist();
  if (me.role === 'owner') await setup();
}
async function setup() {
  const [s, p, z] = await Promise.all([call('settings'), call('products'), call('zones')]);
  const on = p.filter((x) => x.active);
  const steps = [
    ['מחיר לכל מוצר פעיל', on.length > 0 && on.every((x) => x.price !== null), 'menu'],
    ['שעות פעילות', s.hours.some((d) => d.length), 'settings'],
    ['כתובת לאיסוף עצמי', !s.pickupEnabled || !!s.address, 'settings'],
    ['דמי משלוח לכל אזור פעיל', !s.deliveryEnabled || (z.some((x) => x.active) && z.filter((x) => x.active).every((x) => x.fee !== null)), 'delivery'],
    ['וואטסאפ לקבלת הזמנות', !!s.whatsapp, 'settings'], ['טלפון', !!s.phone, 'settings'], ['לוגו', !!s.logo, 'settings'], ['סרטון פתיחה', !!s.heroVideo, 'settings'], ['תעודת כשרות', !!s.kosherCertificate && !!s.kosherAuthority && !!s.kosherValidUntil, 'settings'],
  ];
  if (!$('#setup') || steps.every((x) => x[1])) return;
  $('#setup').innerHTML = html`<section class="panel setup"><h2>מה חסר כדי לפתוח</h2><ul>${steps.map(([n, ok, t]) => html`<li class="${ok ? 'ok' : ''}">${ok ? html`${n}<span class="sr">, הוגדר</span>` : html`<button class="link" data-tab2="${t}">${n}</button>`}</li>`)}</ul></section>`;
  $('#setup').onclick = (e) => { const b = e.target.closest('[data-tab2]'); if (b) go(b.dataset.tab2); };
}

/* ---------- dialogs ---------- */
const closeX = html`<button class="ib" data-close aria-label="סגירה" type="button">✕</button>`;
dlg.addEventListener('click', (e) => { if (e.target.closest('[data-close]')) dlg.close(); });
function ask(title, label, yes) {
  return new Promise((ok) => {
    let out = null;
    dlg.innerHTML = html`<header><h2>${title}</h2>${closeX}</header><form id="af">${label && html`<div class="field"><label for="an">${label}</label><input id="an" maxlength="200"></div>`}</form><footer><button class="btn s" form="af">${yes}</button><button class="btn s o" data-close>לא</button></footer>`;
    $('#af').onsubmit = (e) => { e.preventDefault(); out = $('#an')?.value ?? ''; dlg.close(); };
    dlg.onclose = () => { dlg.onclose = null; ok(out); };
    dlg.showModal();
  });
}
const fld = (id, label, value, extra = html`type="text"`) => html`<div class="field"><label for="${id}">${label}</label><input id="${id}" value="${value ?? ''}" ${extra}></div>`;
const num = html`type="number" min="0" step="any" inputmode="decimal" dir="ltr"`;
const sw = (id, label, on) => html`<label class="sw"><input type="checkbox" role="switch" id="${id}" ${on && html`checked`}>${label}</label>`;
const fileIn = (id, label, url, kind = 'image') => html`<div class="field"><span class="label">${label}</span><div class="img-in" data-file="${id}" data-kind="${kind}" data-url="${url ?? ''}"></div></div>`;
function wireFiles(root) {
  $$('[data-file]', root).forEach((box) => {
    const video = box.dataset.kind === 'video', { file: id } = box.dataset;
    const draw = (msg) => {
      const u = box.dataset.url;
      box.innerHTML = html`${u && (video ? html`<video src="${u}" muted playsinline></video>` : html`<img src="${u}" alt="">`)}<label class="btn s o" for="${id}">${msg ?? (u ? 'החלפה' : 'העלאה')}</label><input class="sr" type="file" id="${id}" accept="${video ? 'video/mp4,video/webm' : 'image/*'}">${u && html`<button type="button" class="link">הסרה</button>`}`;
      $('input', box).onchange = async (e) => {
        const f = e.target.files[0]; if (!f) return;
        draw('מעלים…');
        try {
          const r = await fetch(A + 'upload/' + box.dataset.kind, { method: 'POST', body: f, headers: { 'Content-Type': f.type || 'application/octet-stream' } });
          const j = await r.json(); if (!r.ok) throw new Error(j.message);
          box.dataset.url = j.url;
        } catch (err) { toast(err.message || 'ההעלאה נכשלה.'); }
        draw();
      };
      const rm = $('button', box); if (rm) rm.onclick = () => { box.dataset.url = ''; draw(); };
    };
    draw();
  });
}
const fileUrl = (id) => $(`[data-file="${id}"]`).dataset.url;

/* ---------- menu ---------- */
async function menu(v) {
  const list = await call('products'), owner = me.role === 'owner';
  const pic = (p) => p.image || list.find((x) => x.id === p.items[0]?.product_id)?.image; // a combo shows its main dish
  v.innerHTML = html`<div class="head"><h1>התפריט</h1>${owner && html`<button class="btn s" data-new>מוצר חדש</button>`}</div><div class="orders">${list.map((p) => html`<article class="panel" data-id="${p.id}"><div class="prod">${pic(p) ? html`<img class="${p.image_fit}" src="${pic(p)}" alt="">` : html`<span class="ph"></span>`}<b>${p.name}</b><b>${p.price === null ? html`<span class="err">אין מחיר</span>` : money(p.price)}</b><span class="mute">${KIND[p.kind]}${p.stock !== null && `, במלאי: ${p.stock}`}${p.active && p.blocked === 'out_of_stock' && ', אזל'}</span>
    <div class="acts">${sw('on' + p.id, 'מופיע בתפריט', p.active)}<button class="btn s o" data-stock>מלאי</button>${owner && html`<button class="btn s" data-edit>עריכה</button>`}</div></div></article>`)}</div>`;
  const reload = () => tab === 'menu' && menu(v);
  v.onclick = async (e) => {
    const id = +e.target.closest('[data-id]')?.dataset.id, p = list.find((x) => x.id === id);
    if (e.target.closest('[data-new]')) editProduct({ kind: 'side', name: '', description: '', price: null, image: null, image_fit: 'cover', active: true, stock: null, sort: list.length + 1, groups: [], items: [] }, list, reload);
    if (e.target.closest('[data-edit]')) editProduct(p, list, reload);
    if (e.target.closest('[data-stock]')) {
      const s = await ask(`מלאי: ${p.name}`, 'כמה יחידות נשארו? ריק = בלי מעקב', 'שמירה');
      if (s === null) return;
      quiet(act(null, () => call(`products/${id}/availability`, { stock: s.trim() === '' ? null : Number(s) }), 'המלאי עודכן').then(reload));
    }
  };
  v.onchange = (e) => { if (e.target.id.startsWith('on')) quiet(act(e.target, () => call(`products/${e.target.id.slice(2)}/availability`, { active: e.target.checked }), e.target.checked ? 'המוצר בתפריט' : 'המוצר ירד מהתפריט').catch(reload)); };
}
function editProduct(src, list, done) {
  const p = structuredClone(src);
  const simple = list.filter((x) => x.kind !== 'combo' && x.id !== p.id);
  dlg.innerHTML = html`<header><h2>${p.id ? p.name : 'מוצר חדש'}</h2>${closeX}</header><form id="ef">
    ${fld('name', 'שם', p.name, html`maxlength="80" required`)}
    <div class="field"><label for="description">תיאור</label><textarea id="description" maxlength="400">${p.description}</textarea></div>
    <div class="cols">${fld('price', 'מחיר בשקלים', shekels(p.price), num)}<div class="field"><label for="kind">סוג</label><select id="kind">${Object.entries(KIND).map(([k, n]) => html`<option value="${k}" ${k === p.kind && html`selected`}>${n}</option>`)}</select></div>${fld('stock', 'מלאי (ריק = בלי מעקב)', p.stock, num)}${fld('sort', 'מקום בתפריט', p.sort, num)}</div>
    ${fileIn('image', 'תמונה', p.image)}${sw('fit', 'להציג את התמונה בשלמותה (מתאים לפחיות)', p.image_fit === 'contain')}${sw('active', 'מופיע בתפריט', p.active)}
    <div id="items"></div><div id="groups" style="display:grid;gap:14px"></div><button type="button" class="btn s o" data-g="add">קבוצת תוספות חדשה</button></form>
    <footer><button class="btn s" form="ef">שמירה</button>${p.id && html`<button class="btn s o" data-del>מחיקה</button>`}</footer>`;
  const form = $('#ef');
  const items = () => { $('#items').innerHTML = $('#kind').value !== 'combo' ? '' : html`<div class="grp"><b>מה כלול בקומבו</b>${simple.map((x) => html`<div class="field" style="grid-template-columns:1fr 90px;align-items:center"><label for="ci${x.id}">${x.name}</label><input id="ci${x.id}" data-ci="${x.id}" value="${p.items.find((i) => i.product_id === x.id)?.qty ?? 0}" type="number" min="0" max="20" dir="ltr"></div>`)}</div>`; };
  const groups = () => { $('#groups').innerHTML = html`${p.groups.map((g, gi) => html`<div class="grp" data-gi="${gi}">${fld(`gn${gi}`, 'שם הקבוצה', g.name, html`data-k="name" maxlength="60"`)}<div class="cols">${fld(`gi${gi}`, 'לבחור לפחות', g.min, html`data-k="min" type="number" min="0" dir="ltr"`)}${fld(`gx${gi}`, 'לבחור עד', g.max, html`data-k="max" type="number" min="1" dir="ltr"`)}</div>
    ${g.options.map((o, oi) => html`<div class="oline field" data-oi="${oi}"><input aria-label="שם האפשרות" data-k="name" value="${o.name}" maxlength="60"><input aria-label="תוספת מחיר בשקלים" data-k="price" value="${shekels(o.price)}" ${num} placeholder="₪"><div class="x2"><label><input type="checkbox" style="width:22px;min-height:22px" data-k="default_on" ${o.default_on ? html`checked` : ''}>כלול מראש</label><label>מוריד מלאי של <select data-k="linked_product_id" style="width:auto"><option value="">כלום</option>${simple.map((x) => html`<option value="${x.id}" ${x.id === o.linked_product_id && html`selected`}>${x.name}</option>`)}</select></label><button type="button" class="link" data-g="delo">הסרה</button></div></div>`)}
    <div class="acts"><button type="button" class="btn s o" data-g="addo">אפשרות נוספת</button><button type="button" class="link" data-g="del">מחיקת הקבוצה</button></div></div>`)}`; };
  form.oninput = (e) => {
    const k = e.target.dataset.k, g = p.groups[e.target.closest('[data-gi]')?.dataset.gi]; if (!k || !g) return;
    const o = g.options[e.target.closest('[data-oi]')?.dataset.oi], t = o ?? g;
    t[k] = k === 'default_on' ? e.target.checked : k === 'price' ? agorot(e.target.value) : k === 'linked_product_id' ? +e.target.value || null : ['min', 'max'].includes(k) ? +e.target.value : e.target.value;
  };
  $('#kind').onchange = items;
  dlg.onclick = (e) => {
    const b = e.target.closest('[data-g]'), gi = e.target.closest('[data-gi]')?.dataset.gi, oi = e.target.closest('[data-oi]')?.dataset.oi;
    if (b) {
      if (b.dataset.g === 'add') p.groups.push({ name: '', min: 0, max: 1, options: [{ name: '', price: null, default_on: 0 }] });
      if (b.dataset.g === 'addo') p.groups[gi].options.push({ name: '', price: null, default_on: 0 });
      if (b.dataset.g === 'delo') p.groups[gi].options.splice(oi, 1);
      if (b.dataset.g === 'del') p.groups.splice(gi, 1);
      groups();
    }
    const del = e.target.closest('[data-del]');
    if (del) {
      if (!del.dataset.sure) { del.dataset.sure = 1; del.textContent = 'בטוח? למחוק'; return; }
      quiet(act(del, () => call('products/' + p.id, undefined, 'DELETE'), 'המוצר נמחק').then(() => { dlg.close(); done(); }));
    }
  };
  dlg.onclose = () => { dlg.onclick = dlg.onclose = null; };
  form.onsubmit = (e) => {
    e.preventDefault();
    const stock = $('#stock').value === '' ? null : +$('#stock').value;
    const body = { name: $('#name').value, description: $('#description').value, kind: $('#kind').value, price: agorot($('#price').value), sort: +$('#sort').value, image: fileUrl('image') || null, image_fit: $('#fit').checked ? 'contain' : 'cover', active: $('#active').checked, groups: p.groups, items: $$('[data-ci]').filter((i) => +i.value > 0).map((i) => ({ product_id: +i.dataset.ci, qty: +i.value })), ...(stock !== src.stock && { stock }) };
    quiet(act($('footer .btn', dlg), () => call('products' + (p.id ? '/' + p.id : ''), body, p.id ? 'PUT' : 'POST'), 'נשמר').then(() => { dlg.close(); done(); }));
  };
  items(); groups(); wireFiles(dlg); dlg.showModal();
}

/* ---------- delivery ---------- */
async function delivery(v) {
  const [zs, s] = await Promise.all([call('zones'), call('settings')]);
  const reload = () => tab === 'delivery' && delivery(v);
  v.innerHTML = html`<div class="head"><h1>משלוחים</h1><button class="btn s" data-new>אזור חדש</button></div><section class="panel">${sw('deliveryEnabled', 'מקבלים הזמנות למשלוח', s.deliveryEnabled)}${sw('pickupEnabled', 'מקבלים הזמנות לאיסוף עצמי', s.pickupEnabled)}${s.pickupEnabled && !s.address && html`<p class="err">האיסוף העצמי ייפתח ללקוחות אחרי שתוגדר כתובת בהגדרות.</p>`}</section>
    <div class="orders">${zs.map((z) => html`<article class="panel" data-id="${z.id}"><div class="head"><h2>${z.name}</h2><span class="badge ${z.active ? '' : 'l'}">${z.active ? 'פעיל' : 'כבוי'}</span></div><p>${z.neighborhoods.join(', ')}</p><p>דמי משלוח: ${z.fee === null ? html`<span class="err">לא הוגדרו, האזור סגור למשלוחים</span>` : money(z.fee)}${z.min_order > 0 && html`, מינימום ${money(z.min_order)}`}</p>${z.streets.length > 0 && html`<p class="mute">רק ברחובות: ${z.streets.join(', ')}</p>`}<button class="btn s o" data-edit>עריכה</button></article>`)}</div>`;
  v.onchange = (e) => { if (e.target.id in s) quiet(act(e.target, () => call('settings', { [e.target.id]: e.target.checked }, 'PATCH'), 'נשמר').then(reload)); };
  v.onclick = (e) => {
    const isNew = e.target.closest('[data-new]'), ed = e.target.closest('[data-edit]'); if (!isNew && !ed) return;
    const z = isNew ? { name: '', neighborhoods: [], streets: [], fee: null, min_order: 0, active: 1 } : zs.find((x) => x.id === +ed.closest('[data-id]').dataset.id);
    dlg.innerHTML = html`<header><h2>${z.name || 'אזור חדש'}</h2>${closeX}</header><form id="zf">${fld('zname', 'שם האזור', z.name, html`maxlength="60" required`)}
      <div class="field"><label for="zh">שכונות, אחת בכל שורה</label><textarea id="zh" rows="6">${z.neighborhoods.join('\n')}</textarea></div>
      <div class="cols">${fld('zfee', 'דמי משלוח בשקלים (0 = חינם)', shekels(z.fee), num)}${fld('zmin', 'מינימום הזמנה בשקלים', shekels(z.min_order), num)}</div>
      <div class="field"><label for="zs">רחובות מותרים, אחד בכל שורה</label><textarea id="zs" rows="4">${z.streets.join('\n')}</textarea><p class="note">ריק = כל הרחובות בשכונות האלה.</p></div>${sw('zon', 'אזור פעיל', z.active)}</form><footer><button class="btn s" form="zf">שמירה</button>${z.id && html`<button class="btn s o" id="zdel">מחיקה</button>`}</footer>`;
    const rows = (id) => $(id).value.split('\n').map((x) => x.trim()).filter(Boolean);
    $('#zf').onsubmit = (ev) => { ev.preventDefault(); quiet(act($('footer .btn', dlg), () => call('zones' + (z.id ? '/' + z.id : ''), { name: $('#zname').value, neighborhoods: rows('#zh'), streets: rows('#zs'), fee: agorot($('#zfee').value), min_order: agorot($('#zmin').value) ?? 0, active: $('#zon').checked }, z.id ? 'PUT' : 'POST'), 'נשמר').then(() => { dlg.close(); reload(); })); };
    if (z.id) $('#zdel').onclick = (ev) => { const b = ev.currentTarget; if (!b.dataset.sure) { b.dataset.sure = 1; b.textContent = 'בטוח? למחוק'; return; } quiet(act(b, () => call('zones/' + z.id, undefined, 'DELETE'), 'האזור נמחק').then(() => { dlg.close(); reload(); })); };
    dlg.showModal();
  };
}

/* ---------- reports ---------- */
const ymd = (d) => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Jerusalem' }).format(d);
const ago = (n) => ymd(new Date(Date.now() - n * 864e5));
async function reports(v, from = ymd(new Date()), to = ymd(new Date())) {
  const r = await call(`reports?from=${from}&to=${to}`), t = r.totals;
  const stat = (n, x) => html`<div class="panel"><span class="mute">${n}</span><b>${x}</b></div>`;
  v.innerHTML = html`<h1>דוחות</h1><div class="acts" style="justify-content:start">${[['היום', 0], ['7 ימים', 6], ['30 ימים', 29]].map(([n, d]) => html`<button class="btn s ${from === ago(d) && to === ago(0) ? '' : 'o'}" style="flex:none" data-d="${d}">${n}</button>`)}</div>
    <form class="cols" id="rf">${fld('rfrom', 'מתאריך', from, html`type="date" required`)}${fld('rto', 'עד תאריך', to, html`type="date" required`)}<button class="btn s" style="align-self:end">הצגה</button></form>
    <div class="stats">${stat('הכנסות מהזמנות שהושלמו', money(t.revenue))}${stat('הזמנות שהושלמו', t.completed)}${stat('ממוצע להזמנה', t.completed ? money(Math.round(t.revenue / t.completed)) : 'אין עדיין')}${stat('עדיין פתוחות', html`${t.open}${t.open > 0 && html` (${money(t.openTotal)})`}`)}${stat('בוטלו', t.cancelled)}${stat('דמי משלוח מתוך ההכנסות', money(t.deliveryFees))}</div>
    <section class="panel tbl"><h2>לפי יום</h2>${r.days.length ? html`<table><tr><th>תאריך</th><th>הזמנות</th><th>הכנסות</th></tr>${r.days.map((d) => html`<tr><td>${day(d.date + 'T12:00:00Z')}</td><td>${d.orders}</td><td>${money(d.revenue)}</td></tr>`)}</table>` : html`<p class="mute">אין הזמנות שהושלמו בתאריכים האלה.</p>`}</section>
    <section class="panel tbl"><h2>מה נמכר</h2>${r.products.length ? html`<table><tr><th>מוצר</th><th>כמות</th><th>סכום</th></tr>${r.products.map((p) => html`<tr><td>${p.name}</td><td>${p.qty}</td><td>${money(p.revenue)}</td></tr>`)}</table>` : html`<p class="mute">עוד לא נמכר כלום בתאריכים האלה.</p>`}</section>`;
  v.onchange = null;
  v.onclick = (e) => { const b = e.target.closest('[data-d]'); if (b) quiet(reports(v, ago(+b.dataset.d), ago(0))); };
  $('#rf').onsubmit = (e) => { e.preventDefault(); reports(v, $('#rfrom').value, $('#rto').value).catch((x) => toast(x.message)); };
}

/* ---------- customers ---------- */
async function customers(v, q = '') {
  const r = await call('customers?q=' + encodeURIComponent(q));
  v.onclick = v.onchange = null;
  v.innerHTML = html`<div class="head"><h1>לקוחות</h1><form id="cf" class="field"><label class="sr" for="cq">חיפוש לקוח</label><input id="cq" type="search" placeholder="שם או טלפון" value="${q}"></form></div><section class="panel tbl">${r.length ? html`<table><tr><th>שם</th><th>טלפון</th><th>הזמנות</th><th>סך קניות</th><th>הזמנה אחרונה</th></tr>${r.map((c) => html`<tr><td>${c.name}</td><td>${telLink(c.phone)}</td><td>${c.orders}</td><td>${money(c.spent)}</td><td>${dateTime(c.last)}</td></tr>`)}</table>` : html`<p class="mute">${q ? 'לא נמצאו לקוחות.' : 'לקוחות יופיעו כאן אחרי ההזמנה הראשונה.'}</p>`}</section>`;
  $('#cf').onsubmit = (e) => { e.preventDefault(); customers(v, $('#cq').value).catch((x) => toast(x.message)); };
}

/* ---------- settings ---------- */
async function settings(v) {
  const s = await call('settings');
  const hours = structuredClone(s.hours), closed = structuredClone(s.closedDates), faq = structuredClone(s.faq);
  v.onchange = null;
  v.innerHTML = html`<h1>הגדרות</h1><form id="sf" style="display:grid;gap:18px">
    <section class="panel"><h2>שעות פעילות</h2><p class="note">שעת סגירה אחרי חצות? כותבים אותה כרגיל, למשל 18:00 עד 01:00.</p><div id="hrs"></div>
      <h2>ימים סגורים (חגים, חופשה)</h2><div id="cls"></div><div class="win"><label class="sr" for="cd">תאריך סגור</label><input type="date" id="cd"><button type="button" class="btn s o" data-a="addc">הוספה</button></div>
      <div class="field"><label for="preorderDays">הזמנות מראש</label><select id="preorderDays">${[0, 1, 2, 3, 7].map((n) => html`<option value="${n}" ${n === s.preorderDays && html`selected`}>${n === 0 ? 'רק כשפתוח' : n === 1 ? 'עד מחר' : `עד ${n} ימים קדימה`}</option>`)}</select></div></section>
    <section class="panel"><h2>פרטי העסק</h2>${fld('phone', 'טלפון', s.phone, html`type="tel" dir="ltr"`)}${fld('whatsapp', 'וואטסאפ שאליו נשלחות ההזמנות', s.whatsapp, html`type="tel" dir="ltr"`)}${fld('address', 'כתובת לאיסוף עצמי', s.address, html`maxlength="160"`)}${fld('paymentNote', 'איך משלמים (מוצג בסיום ההזמנה)', s.paymentNote, html`maxlength="200"`)}</section>
    <section class="panel"><h2>מיתוג</h2>${fileIn('logo', 'לוגו (לבן על רקע שקוף)', s.logo)}${fileIn('heroVideo', 'סרטון פתיחה, MP4 או WebM עד 80MB', s.heroVideo, 'video')}${fileIn('heroPoster', 'תמונה שמופיעה עד שהסרטון נטען', s.heroPoster)}</section>
    <section class="panel"><h2>כשרות</h2><p class="note">מוצג באתר רק כשיש תעודה, גוף כשרות ותוקף שלא עבר.</p>${fld('kosherAuthority', 'גוף הכשרות, כמו שכתוב בתעודה', s.kosherAuthority, html`maxlength="120"`)}${fld('kosherText', 'פרטים נוספים', s.kosherText, html`maxlength="400"`)}${fld('kosherValidUntil', 'בתוקף עד', s.kosherValidUntil, html`type="date"`)}${fileIn('kosherCertificate', 'צילום התעודה', s.kosherCertificate)}</section>
    <section class="panel"><h2>שאלות נפוצות</h2><div id="fq" style="display:grid;gap:14px"></div><button type="button" class="btn s o" data-a="addf">שאלה חדשה</button></section>
    <button class="btn savebar">שמירת ההגדרות</button></form>`;
  const dh = () => { $('#hrs').innerHTML = html`${hours.map((d, i) => html`<div class="day"><b>${DAYS[i]}</b><div>${d.map(([a, b], j) => html`<div class="win"><input type="time" aria-label="פתיחה, יום ${DAYS[i]}" data-h="${i},${j},0" value="${a}" required><span>עד</span><input type="time" aria-label="סגירה, יום ${DAYS[i]}" data-h="${i},${j},1" value="${b}" required><button type="button" class="ib" data-a="delh" data-i="${i}" data-j="${j}" aria-label="הסרת השעות">✕</button></div>`)}<button type="button" class="link" data-a="addh" data-i="${i}">${d.length ? 'עוד שעות' : 'סגור. להוסיף שעות'}</button>${i === 0 && d.length > 0 && html` · <button type="button" class="link" data-a="copyh">להעתיק עד יום חמישי</button>`}</div></div>`)}`; };
  const dc = () => { $('#cls').innerHTML = html`${closed.map((c, i) => html`<div class="win"><span class="ltr">${c.date.split('-').reverse().join('.')}</span><button type="button" class="ib" data-a="delc" data-i="${i}" aria-label="הסרה">✕</button></div>`)}`; };
  const df = () => { $('#fq').innerHTML = html`${faq.map((f, i) => html`<div class="grp">${fld('q' + i, 'שאלה', f.q, html`data-f="${i},q" maxlength="160"`)}<div class="field"><label for="a${i}">תשובה</label><textarea id="a${i}" data-f="${i},a" maxlength="800">${f.a}</textarea></div><button type="button" class="link" data-a="delf" data-i="${i}" style="justify-self:start">מחיקה</button></div>`)}`; };
  $('#sf').oninput = (e) => { const { h, f } = e.target.dataset; if (h) { const [i, j, k] = h.split(','); hours[i][j][k] = e.target.value; } if (f) { const [i, k] = f.split(','); faq[i][k] = e.target.value; } };
  v.onclick = (e) => {
    const b = e.target.closest('[data-a]'); if (!b) return;
    const i = +b.dataset.i;
    ({ copyh: () => { for (let n = 1; n < 5; n++) hours[n] = structuredClone(hours[0]); dh(); }, addh: () => { hours[i].push(['', '']); dh(); }, delh: () => { hours[i].splice(b.dataset.j, 1); dh(); }, addc: () => { const d = $('#cd').value; if (d && !closed.some((c) => c.date === d)) { closed.push({ date: d, note: '' }); dc(); } }, delc: () => { closed.splice(i, 1); dc(); }, addf: () => { faq.push({ q: '', a: '' }); df(); }, delf: () => { faq.splice(i, 1); df(); } })[b.dataset.a]();
  };
  $('#sf').onsubmit = (e) => {
    e.preventDefault();
    const val = (k) => $('#' + k).value;
    quiet(act($('.savebar'), () => call('settings', { hours, closedDates: closed, faq, preorderDays: +val('preorderDays'), ...Object.fromEntries(['phone', 'whatsapp', 'address', 'paymentNote', 'kosherAuthority', 'kosherText', 'kosherValidUntil'].map((k) => [k, val(k)])), ...Object.fromEntries(['logo', 'heroVideo', 'heroPoster', 'kosherCertificate'].map((k) => [k, fileUrl(k)])) }, 'PATCH'), 'ההגדרות נשמרו'));
  };
  dh(); dc(); df(); wireFiles(v);
}

/* ---------- users ---------- */
async function users(v) {
  const list = await call('users');
  const reload = () => tab === 'users' && users(v);
  v.innerHTML = html`<h1>משתמשים</h1><section class="panel tbl"><table><tr><th>שם</th><th>תפקיד</th><th></th></tr>${list.map((u) => html`<tr><td>${u.username}</td><td>${u.role === 'owner' ? 'בעל העסק' : 'צוות'}</td><td>${u.id !== me.id && sw('u' + u.id, 'פעיל', u.active)}</td></tr>`)}</table></section>
    <section class="panel"><h2>משתמש חדש</h2><p class="note">צוות רואה הזמנות, ויכול לעצור הזמנות, לעדכן מלאי ולהוריד מוצר מהתפריט. מחירים, דוחות והגדרות פתוחים רק לבעל העסק.</p><form id="nu" class="cols">${fld('nn', 'שם משתמש', '', html`autocomplete="off" autocapitalize="off" required`)}${fld('np', 'סיסמה, 10 תווים לפחות', '', html`type="password" autocomplete="new-password" minlength="10" required`)}<div class="field"><label for="nr">תפקיד</label><select id="nr"><option value="staff">צוות</option><option value="owner">בעל העסק</option></select></div><button class="btn s" style="align-self:end">הוספה</button></form></section>
    <section class="panel"><h2>החלפת הסיסמה שלי</h2><form id="pw" class="cols">${fld('pc', 'סיסמה נוכחית', '', html`type="password" autocomplete="current-password" required`)}${fld('pn', 'סיסמה חדשה', '', html`type="password" autocomplete="new-password" minlength="10" required`)}<button class="btn s" style="align-self:end">החלפה</button></form></section>
    <section class="panel"><h2>גיבוי</h2><p class="note">המערכת מגבה את הנתונים פעם ביום על השרת. כדאי להוריד עותק למחשב מדי פעם. הקובץ מכיל פרטי לקוחות.</p><a class="btn s o" href="/api/admin/backup" download style="justify-self:start">הורדת גיבוי</a></section><button class="btn s o" id="out" style="justify-self:start">יציאה מהמערכת</button>`;
  v.onclick = null;
  v.onchange = (e) => { if (/^u\d+$/.test(e.target.id)) quiet(act(e.target, () => call('users/' + e.target.id.slice(1), { active: e.target.checked }, 'PATCH'), 'נשמר').catch(reload)); };
  $('#nu').onsubmit = (e) => { e.preventDefault(); quiet(act($('#nu button'), () => call('users', { username: $('#nn').value, password: $('#np').value, role: $('#nr').value }), 'המשתמש נוסף').then(reload)); };
  $('#pw').onsubmit = (e) => { e.preventDefault(); quiet(act($('#pw button'), () => call('password', { current: $('#pc').value, password: $('#pn').value }), 'הסיסמה הוחלפה. צריך להתחבר מחדש').then(signIn)); };
  $('#out').onclick = (e) => quiet(act(e.currentTarget, () => call('logout', {})).then(signIn));
}

try { me = await api(A + 'me'); shell(); } catch { signIn(); }
