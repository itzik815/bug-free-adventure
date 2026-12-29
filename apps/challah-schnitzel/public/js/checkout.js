import { $, $$, html, api, money, time, day, cart, resolve, describe, brand, CLOSED } from './common.js';

const main = $('#main');
let site;
const fail = (msg, link = true) => { main.innerHTML = html`<h1 class="display">רגע</h1><p>${msg}</p>${link && html`<p><a class="btn" href="/#menu">לתפריט</a></p>`}`; };
// One key per attempt: a double tap or a retry after a dropped connection never makes a second order.
const idem = { get() { let k = sessionStorage.getItem('cs-idem'); if (!k) { k = [...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, '0')).join(''); sessionStorage.setItem('cs-idem', k); } return k; }, drop() { sessionStorage.removeItem('cs-idem'); } };

// Only when the customer ticks the box, and only in this browser.
const SAVED = ['name', 'phone', 'neighborhood', 'street', 'house', 'extra'];
const saved = {
  get() { try { const o = JSON.parse(localStorage.getItem('cs-me')); return o && Object.fromEntries(SAVED.filter((k) => typeof o[k] === 'string').map((k) => [k, o[k]])); } catch { return null; } },
  set(o) { try { if (o) localStorage.setItem('cs-me', JSON.stringify(o)); else localStorage.removeItem('cs-me'); } catch { /* private mode */ } },
};

try { site = await api('/api/site'); brand(site); await start(); } catch (e) { fail(e.message, false); }

async function start(keep, was) {
  const r = resolve(site), av = site.availability;
  if (!r.lines.length) return fail('הסל ריק. צריך לבחור משהו קודם.');
  if (r.bad) return fail('יש בסל פריט שכבר אי אפשר להזמין. צריך להסיר אותו מהסל כדי להמשיך.');
  if (!av.asap && !av.slots.length) return fail(`${CLOSED[av.reason]}. הסל נשמר, ואפשר לחזור כשנפתח.`);
  const hoods = site.zones.filter((z) => z.fee !== null).flatMap((z) => z.neighborhoods);
  const canDeliver = site.delivery && hoods.length > 0;
  if (!canDeliver && !site.pickup) return fail('כרגע אין משלוחים ואין איסוף עצמי. אפשר לנסות שוב מאוחר יותר.');

  const days = Object.entries(Object.groupBy ? Object.groupBy(av.slots, day) : av.slots.reduce((a, s) => ((a[day(s)] ??= []).push(s), a), {}));
  main.innerHTML = html`<h1 class="display">סוגרים הזמנה</h1>
  <form id="f" class="split" novalidate><div class="col">
    <fieldset class="card"><legend>איך מקבלים?</legend>
      <div class="seg"><label><input type="radio" name="how" value="delivery" ${canDeliver ? html`checked` : html`disabled`}>משלוח</label><label><input type="radio" name="how" value="pickup" ${!site.pickup ? html`disabled` : !canDeliver && html`checked`}>איסוף עצמי</label></div>
      <div id="addr" style="display:grid;gap:16px">
        <div class="field"><label for="neighborhood">שכונה בירושלים</label><select id="neighborhood"><option value="">בחירת שכונה</option>${hoods.map((h) => html`<option>${h}</option>`)}<option value="אחר">השכונה שלי לא ברשימה</option></select></div>
        <div class="pair"><div class="field"><label for="street">רחוב</label><input id="street" autocomplete="address-line1" maxlength="80"></div><div class="field"><label for="house">בית</label><input id="house" maxlength="20"></div></div>
        <div class="field"><label for="extra">כניסה, קומה, דירה</label><input id="extra" autocomplete="address-line2" maxlength="160"></div>
        <p class="box" id="zone" role="status" hidden></p>
      </div>
      <p class="box" id="pick" hidden>אוספים מ${site.address}</p>
    </fieldset>
    <section class="card"><h2>מתי?</h2><div class="field"><label for="time">שעה</label><select id="time">${av.asap && html`<option value="">כמה שיותר מהר</option>`}${days.map(([d, s]) => html`<optgroup label="${d}">${s.map((x) => html`<option value="${x}">${time(x)}</option>`)}</optgroup>`)}</select></div></section>
    <section class="card"><h2>פרטים</h2>
      <div class="field"><label for="name">שם</label><input id="name" autocomplete="name" maxlength="60"></div>
      <div class="field"><label for="phone">טלפון</label><input id="phone" type="tel" inputmode="tel" autocomplete="tel" dir="ltr" style="text-align:right" maxlength="20"></div>
      <div class="field"><label for="notes">הערות להזמנה</label><textarea id="notes" maxlength="400"></textarea></div>
      <p class="note">הפרטים משמשים רק לטיפול בהזמנה. <a href="/privacy">על הפרטיות</a></p>
      <label class="check"><input type="checkbox" id="remember">לזכור את הפרטים במכשיר הזה לפעם הבאה</label></section></div>
    <div class="col side"><section class="card"><h2>סיכום</h2><ul class="items">${r.lines.map((l) => html`<li><b>${l.qty > 1 && html`<span class="ltr">${l.qty}×</span> `}${l.p.name}</b><span>${money(l.total)}</span><small>${describe(l)}</small></li>`)}</ul><div class="tot" id="tot"></div><p class="note">${site.paymentNote}</p>${site.whatsapp && html`<p class="note">בלחיצה נפתח וואטסאפ עם כל פרטי ההזמנה. נשאר רק ללחוץ שם על שליחה.</p>`}</section>
    <div style="display:grid;gap:14px"><p class="box bad" id="err" role="alert" hidden></p><button class="btn wide" id="go"></button></div></div>
  </form>`;

  const f = $('#f'), go = $('#go'), v = (id) => $('#' + id).value.trim();
  const how = () => $('[name=how]:checked').value;
  let zone = null, busy = false;
  const total = () => r.subtotal + (how() === 'delivery' ? zone?.fee ?? 0 : 0);
  const draw = () => {
    const del = how() === 'delivery';
    $('#addr').hidden = !del; $('#pick').hidden = del;
    const short = del && zone?.ok && r.subtotal < zone.minOrder;
    $('#zone').hidden = !zone;
    $('#zone').classList.toggle('bad', !!zone && (!zone.ok || short));
    if (zone) $('#zone').innerHTML = !zone.ok ? html`${zone.message}` : short ? html`מינימום הזמנה למשלוח לכאן: ${money(zone.minOrder)}. חסרים ${money(zone.minOrder - r.subtotal)}.` : html`מגיעים אליכם. דמי משלוח: ${zone.fee ? money(zone.fee) : 'חינם'}.`;
    $('#tot').innerHTML = html`<span>סכום ביניים</span><span>${money(r.subtotal)}</span>${del && html`<span>משלוח</span><span>${zone?.ok ? (zone.fee ? money(zone.fee) : 'חינם') : 'לפי השכונה'}</span>`}<span class="big">סה״כ</span><span class="big">${money(total())}</span>`;
    go.disabled = busy || (del && !!zone && (!zone.ok || short));
    go.innerHTML = busy ? 'שולחים…' : del && zone && !zone.ok ? 'אין משלוחים לכתובת הזאת' : short ? 'לא הגעתם למינימום למשלוח' : html`${site.whatsapp ? 'להזמנה בוואטסאפ' : 'לשליחת ההזמנה'} · ${money(total())}`;
  };
  let seq = 0;
  const check = async () => {
    const n = v('neighborhood'), me = ++seq;
    if (!n) { zone = null; return draw(); }
    try { const z = await api('/api/delivery-check', { neighborhood: n, street: v('street') }); if (me === seq) zone = z; } catch (e) { if (me === seq) { zone = null; show(e.message); } }
    draw();
  };
  const show = (msg, field) => {
    $('#err').hidden = !msg; $('#err').textContent = msg ?? '';
    $$('[aria-invalid]', f).forEach((x) => { x.removeAttribute('aria-invalid'); x.removeAttribute('aria-describedby'); });
    const el = field && $('#' + field);
    if (el) { el.setAttribute('aria-invalid', 'true'); el.setAttribute('aria-describedby', 'err'); el.focus(); }
  };
  $('#neighborhood').onchange = check; $('#street').onchange = check;
  $$('[name=how]').forEach((x) => { x.onchange = () => { draw(); }; });
  const known = keep ? null : saved.get();
  $('#remember').checked = !!(keep ? was.remember : known);
  if (known) { keep = known; was = { how: $('[name=how]:checked').value }; }
  if (keep) {
    for (const [id, val] of Object.entries(keep)) { const el = $('#' + id); if (el) { el.value = val; if (el.selectedIndex === -1) el.selectedIndex = 0; } }
    const radio = $(`[name=how][value=${was.how}]`); if (!radio.disabled) radio.checked = true;
    await check();
  }
  draw();

  f.onsubmit = async (e) => {
    e.preventDefault();
    if (busy) return;
    const del = how() === 'delivery';
    const need = [...(del ? [['neighborhood', 'באיזו שכונה?'], ['street', 'חסר שם רחוב.'], ['house', 'חסר מספר בית.']] : []), ['name', 'איך קוראים לך?'], ['phone', 'חסר מספר טלפון.']].find(([id]) => !v(id));
    if (need) return show(need[1], need[0]);
    show(); busy = true; draw();
    try {
      const { token, whatsappUrl } = await api('/api/orders', {
        idempotencyKey: idem.get(), fulfillment: how(), neighborhood: v('neighborhood'), street: v('street'), house: v('house'), addressExtra: v('extra'),
        scheduledFor: v('time') || null, name: v('name'), phone: v('phone'), notes: v('notes'), expectedTotal: total(),
        items: r.lines.map(({ productId, optionIds, note, qty }) => ({ productId, optionIds, note, qty })),
      });
      idem.drop(); cart.clear();
      if ($('#remember').checked) saved.set(Object.fromEntries(SAVED.map((id) => [id, v(id)]))); else saved.set(null);
      const page = '/order/' + token;
      if (!whatsappUrl) return location.replace(page);
      // Coming back from WhatsApp, by any route, lands on the order page and never on a form that was already sent.
      history.replaceState(null, '', page);
      main.innerHTML = html`<h1 class="display">פותחים וואטסאפ</h1><p>ההודעה עם ההזמנה מוכנה. צריך ללחוץ שם על שליחה.</p><p><a class="btn wide" href="${whatsappUrl}">וואטסאפ לא נפתח? לחצו כאן</a></p><p><a href="${page}">לעמוד ההזמנה</a></p>`;
      let left = false;
      document.addEventListener('visibilitychange', () => { if (document.hidden) left = true; else if (left) location.replace(page); });
      addEventListener('pageshow', (ev) => { if (ev.persisted) location.replace(page); });
      location.href = whatsappUrl;
    } catch (err) {
      busy = false;
      if (err.code === 'price_changed') {
        const fresh = await api('/api/site').catch(() => null);
        if (fresh) {
          const keep = Object.fromEntries($$('input:not([type=radio], [type=checkbox]), select, textarea', f).map((x) => [x.id, x.value])), was = { how: how(), remember: $('#remember').checked };
          site = fresh; await start(keep, was);
          if (!$('#err')) return; // the shop closed or a dish ran out meanwhile; start() already says so
          $('#err').hidden = false; $('#err').textContent = err.message; $('#err').scrollIntoView({ block: 'center' }); return;
        }
      }
      show(err.message, err.field); draw();
    }
  };
}
