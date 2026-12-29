import { $, $$, html, telLink, api, money, DAYS, todayDow, BLOCKED, CLOSED, brand, toast, cart, resolve, describe } from './common.js';
import { install } from './install.js';

install($('#install'), 'להתקנת האפליקציה');
const top = $('#top'), sheet = $('#sheet'), bagbox = $('#bagbox');
const onScroll = () => top.classList.toggle('solid', scrollY > innerHeight * .7);
addEventListener('scroll', onScroll, { passive: true }); onScroll();

const X = html`<button class="x" data-close aria-label="סגירה"><svg viewBox="0 0 20 20" stroke="currentColor" stroke-width="2.5" aria-hidden="true"><path d="M3 3l14 14M17 3 3 17"/></svg></button>`;
for (const d of [sheet, bagbox]) d.addEventListener('click', (e) => { if (e.target === d || e.target.closest('[data-close]')) d.close(); });

let site;
async function load() {
  try { site = await api('/api/site'); } catch (e) { reel(); $('#loadErr').hidden = false; $('#loadErr').textContent = e.message; return; }
  $('#loadErr').hidden = true;
  render();
}

function render() {
  brand(site);
  reel();
  const of = (k) => site.products.filter((p) => p.kind === k);
  const pic = (p) => html`<span class="pic ${p.imageFit}">${p.image && html`<img src="${p.image}" alt="" loading="lazy">`}</span>`;
  const buy = (p) => p.blocked ? html`<span class="buy off">${BLOCKED[p.blocked]}</span>` : html`<span class="buy">${money(p.price)}<span class="add">הוספה לסל</span></span>`;
  const card = (p, cls = '') => html`<button class="dish ${cls}" data-p="${p.id}">${pic(p)}<span><span class="name display">${p.name}</span><span class="desc">${p.description}</span></span>${buy(p)}</button>`;
  const mains = of('main');
  $('#lead').innerHTML = html`${mains.map((p) => card(p, 'lead'))}`;
  $('#grid').innerHTML = html`${[...of('side'), ...of('drink')].map((p) => card(p))}`;

  const combos = of('combo');
  $('#combos').hidden = !combos.length;
  $('#comboList').innerHTML = html`${combos.map((c) => {
    const parts = c.parts.map((x) => site.products.find((p) => p.id === x.productId)).filter((p) => p?.image);
    const drink = c.groups.some((g) => g.min === 1 && g.max === 1) && of('drink').find((p) => p.image);
    if (drink) parts.push(drink);
    const pics = c.image ? [{ image: c.image, imageFit: c.imageFit }] : parts;
    return html`<button class="combo" data-p="${c.id}"><span class="parts">${pics.map((p) => html`<span class="${p.imageFit}"><img src="${p.image}" alt="" loading="lazy"></span>`)}</span><span class="name display">${c.name}</span><span class="desc">${c.description}</span>${buy(c)}</button>`;
  })}`;

  const av = site.availability;
  $('#closedNote').hidden = av.asap;
  $('#closedNote').textContent = av.asap ? '' : av.reason === 'no_hours' ? 'עוד לא פתחנו להזמנות. בינתיים אפשר להציץ בתפריט.' : CLOSED[av.reason] + (av.slots.length ? '. אפשר להזמין מראש לשעה שנוחה לכם.' : '. אפשר להציץ בתפריט ולמלא את הסל בינתיים.');

  // delivery + pickup
  $('#checkWrap').hidden = !site.delivery;
  $('#ckHood').innerHTML = html`<option value="">בחירת שכונה</option>${site.zones.flatMap((z) => z.neighborhoods).map((n) => html`<option>${n}</option>`)}<option value="אחר">השכונה שלי לא ברשימה</option>`;
  $('#pickup').textContent = site.pickup ? `מזמינים באתר ואוספים מ${site.address}.` : 'כתובת האיסוף תתפרסם כאן בקרוב.';

  // hours
  const any = site.hours.some((d) => d.length), dow = todayDow();
  $('#hours').innerHTML = any ? html`<span class="state">${av.open ? 'פתוח עכשיו' : CLOSED[av.reason]}</span>
    <table class="hours">${site.hours.map((d, i) => html`<tr class="${i === dow ? 'today' : ''}"><th scope="row">${DAYS[i]}</th><td>${d.length ? d.map(([a, b], j) => html`${j ? ', ' : ''}<span class="ltr">${a}–${b}</span>`) : 'סגור'}</td></tr>`)}</table>
    ${site.closedDates.map((c) => html`<p class="note">סגור בתאריך <span class="ltr">${c.date.split('-').reverse().join('.')}</span>${c.note && html` (${c.note})`}</p>`)}` : html`<p>שעות הפעילות יתפרסמו כאן בקרוב.</p>`;

  const wa = site.whatsapp && '972' + site.whatsapp.slice(1);
  $('#contactList').innerHTML = site.phone || wa || site.address ? html`
    ${site.phone && html`<span>טלפון: ${telLink(site.phone)}</span>`}
    ${wa && html`<a href="https://wa.me/${wa}" rel="noopener" target="_blank">הודעה בוואטסאפ</a>`}
    ${site.address && html`<span>${site.address}</span>`}` : html`<p style="font-size:17px;font-weight:400">פרטי הקשר יתפרסמו כאן בקרוב.</p>`;

  const k = site.kosher;
  $('#kosher').hidden = !k;
  if (k) $('#kosher').innerHTML = html`<h3>כשרות</h3><p>${k.authority}${k.text && html`<br>${k.text}`}</p><a href="${k.certificate}" target="_blank" rel="noopener"><img src="${k.certificate}" alt="תעודת הכשרות של ${k.authority}, בתוקף עד ${k.validUntil}" loading="lazy"></a>`;

  seo();
  $('#faq').hidden = !site.faq.length;
  $('#faqList').innerHTML = html`${site.faq.map((f) => html`<details><summary>${f.q}</summary><p>${f.a}</p></details>`)}`;
  drawBag();
}

/* What a search engine may show about the shop. Only what the owner has actually set. */
const DAY_EN = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
function seo() {
  let el = $('#ld');
  if (!el) { el = document.createElement('script'); el.id = 'ld'; el.type = 'application/ld+json'; document.head.append(el); }
  el.textContent = JSON.stringify({
    '@context': 'https://schema.org', '@type': 'FastFoodRestaurant', name: 'חלהשניצל', url: location.origin, image: location.origin + '/img/share.jpg',
    telephone: site.phone || undefined, address: site.address ? { '@type': 'PostalAddress', streetAddress: site.address, addressLocality: 'ירושלים', addressCountry: 'IL' } : undefined,
    openingHoursSpecification: site.hours.flatMap((d, i) => d.map(([opens, closes]) => ({ '@type': 'OpeningHoursSpecification', dayOfWeek: DAY_EN[i], opens, closes }))),
  });
}

/* The owner's uploaded film wins; otherwise the built-in cut that fits the screen. */
const reelBox = $('#reel'), film = $('video', reelBox), pauseBtn = $('.pause', reelBox);
let userPaused = matchMedia('(prefers-reduced-motion: reduce)').matches;
const tall = matchMedia('(max-aspect-ratio: 5/4)');
// The name is part of the built-in film, so a film that is not running shows a frame that has it.
const still = (on) => reelBox.classList.toggle('still', on);
if (userPaused) still(true);
const play = () => { if (!userPaused) film.play().catch((e) => { if (e.name === 'NotAllowedError') still(true); }); }; // blocked autoplay (battery saver): the poster and the play button stay
function reel() {
  const src = site?.heroVideo || `/video/hero-${tall.matches ? 'tall' : 'wide'}.mp4`;
  if (film.getAttribute('src') === src) return;
  reelBox.classList.toggle('own', !!site?.heroVideo);
  if (site?.heroPoster) reelBox.style.backgroundImage = `url("${site.heroPoster}")`;
  film.classList.remove('on');
  film.muted = true;
  film.src = src;
  play();
}
const syncFilm = () => { pauseBtn.textContent = film.paused ? '▶' : '❚❚'; pauseBtn.setAttribute('aria-label', film.paused ? 'הפעלת הסרטון' : 'עצירת הסרטון'); };
film.onplay = film.onpause = syncFilm;
film.onplaying = () => film.classList.add('on');
pauseBtn.onclick = () => { userPaused = !film.paused; if (userPaused) film.pause(); else play(); };
tall.addEventListener('change', reel);
new IntersectionObserver(([e]) => { if (e.isIntersecting) play(); else film.pause(); }).observe(reelBox); // no decoding off screen

// A combo without its own picture borrows the main dish's.
const thumb = (p) => p && (p.image || site.products.find((x) => x.id === p.parts[0]?.productId)?.image);

/* ---------- product sheet ---------- */
document.addEventListener('click', (e) => { const b = e.target.closest('[data-p]'); if (b) openSheet(site.products.find((p) => p.id === +b.dataset.p)); });

function openSheet(p) {
  let qty = 1;
  const image = thumb(p);
  sheet.innerHTML = html`${X}<div class="scroll ${image && 'pics'}">${image && html`<img class="hero ${p.imageFit}" src="${image}" alt="">`}
    <form class="in" id="pf"><div><h2 class="display" id="sheetT">${p.name}</h2><p class="note">${p.description}</p></div>
    ${p.groups.map((g) => { const one = g.min === 1 && g.max === 1; return html`<fieldset data-g="${g.id}"><legend>${g.name}</legend>${!one && !g.options.some((o) => o.on) && html`<p class="note">אפשר לבחור עד ${g.max}</p>`}
      ${g.options.map((o) => html`<label class="opt ${o.on ? 'was' : ''}"><input type="${one ? 'radio' : 'checkbox'}" name="g${g.id}" value="${o.id}" ${o.on && html`checked`}><span>${o.name}</span>${o.price > 0 && html`<span>+${money(o.price)}</span>`}</label>`)}
      <p class="err" role="alert"></p></fieldset>`; })}
    <div class="field"><label for="pn">הערה למנה</label><input id="pn" maxlength="200"></div></form></div>
    <div class="bar">${p.blocked ? html`<button class="btn" disabled>${BLOCKED[p.blocked]}</button>` : html`<div class="stepper"><button type="button" data-q="-1" aria-label="פחות">−</button><output aria-live="polite">1</output><button type="button" data-q="1" aria-label="עוד">+</button></div><button class="btn" form="pf"><span>הוספה לסל</span><span id="ps"></span></button>`}</div>`;
  const form = $('#pf');
  const picked = () => $$('.opt input:checked', form).map((i) => +i.value);
  const update = () => {
    for (const g of p.groups) { // stop at the group's maximum
      if (g.max === 1 && g.min === 1) continue;
      const boxes = $$(`[data-g="${g.id}"] input`, form), full = boxes.filter((b) => b.checked).length >= g.max;
      boxes.forEach((b) => { b.disabled = full && !b.checked; });
    }
    if (p.blocked) return;
    const all = p.groups.flatMap((g) => g.options), ids = picked();
    $('output', sheet).textContent = qty;
    $('[data-q="-1"]', sheet).disabled = qty === 1;
    $('#ps').innerHTML = money((p.price + ids.reduce((s, id) => s + all.find((o) => o.id === id).price, 0)) * qty);
  };
  form.onchange = update;
  $('.bar', sheet).onclick = (e) => { const q = e.target.closest('[data-q]'); if (q) { qty = Math.min(50, Math.max(1, qty + +q.dataset.q)); update(); } };
  form.onsubmit = (e) => {
    e.preventDefault();
    if (p.blocked) return;
    let first;
    for (const g of p.groups) {
      const fs = $(`[data-g="${g.id}"]`, form), n = $$('input:checked', fs).length;
      $('.err', fs).textContent = n < g.min ? (g.min === 1 ? 'צריך לבחור אחת מהאפשרויות.' : `צריך לבחור לפחות ${g.min}.`) : '';
      if (n < g.min) first ??= $('input', fs);
    }
    if (first) { first.focus(); first.closest('fieldset').scrollIntoView({ block: 'center' }); return; }
    cart.add({ productId: p.id, optionIds: picked(), note: $('#pn').value.trim(), qty });
    sheet.close();
    toast(`${p.name} בסל`);
  };
  update();
  sheet.showModal();
}

/* ---------- bag ---------- */
function drawBag() {
  if (!site) return;
  const r = resolve(site);
  const b = $('#bagBtn b');
  b.hidden = !r.count; b.textContent = r.count;
  $('#bagSum').innerHTML = r.count ? money(r.subtotal) : '';
  $('#bagBtn').setAttribute('aria-label', r.count ? `הסל, ${r.count} פריטים` : 'הסל, ריק');
  $('#dock').classList.toggle('on', r.count > 0);
  $('#dockSum').innerHTML = html`${r.count} · ${money(r.subtotal)}`;
  const inCart = new Set(r.lines.map((l) => l.productId));
  const more = site.products.filter((p) => !p.blocked && ['side', 'drink'].includes(p.kind) && !p.groups.some((g) => g.min) && !inCart.has(p.id));
  const focus = document.activeElement?.dataset?.f;
  bagbox.innerHTML = html`<header><h2 class="display" id="bagT">הסל</h2>${X}</header><div class="scroll">
    ${r.lines.length ? html`<ul>${r.lines.map((l, i) => html`<li class="row">${thumb(l.p) ? html`<img class="${l.p.imageFit}" src="${thumb(l.p)}" alt="">` : html`<span class="ph"></span>`}
      <b>${l.p?.name ?? 'פריט שירד מהתפריט'}</b><span>${!l.bad && money(l.total)}</span><small class="${l.bad ? 'err' : ''}">${describe(l)}</small>
      <div class="ctl"><div class="stepper"><button data-i="${i}" data-d="-1" data-f="m${i}" aria-label="פחות">−</button><output>${l.qty}</output><button data-i="${i}" data-d="1" data-f="p${i}" aria-label="עוד">+</button></div><button class="link" data-i="${i}" data-d="-99" aria-label="הסרה מהסל">הסרה</button></div></li>`)}</ul>
      ${more.length > 0 && html`<div class="more"><h3>להוסיף משהו בצד?</h3>${more.map((p) => html`<button data-quick="${p.id}"><span>${p.name}</span><span>${money(p.price)} +</span></button>`)}</div>`}`
    : html`<p style="margin-block:20px">עוד אין כאן כלום.</p><button class="btn" data-close>לתפריט</button>`}</div>
    ${r.lines.length > 0 && html`<footer><p class="sum"><span>סכום ביניים</span><span>${money(r.subtotal)}</span></p>
      ${r.bad ? html`<p class="err">יש בסל פריט שאי אפשר להזמין. צריך להסיר אותו כדי להמשיך.</p>` : !site.availability.asap && !site.availability.slots.length && html`<p class="note">${CLOSED[site.availability.reason]}. הסל נשמר.</p>`}
      ${r.bad || (!site.availability.asap && !site.availability.slots.length) ? html`<button class="btn wide" disabled>להמשך הזמנה</button>` : html`<a class="btn wide" href="/checkout">להמשך הזמנה</a>`}</footer>`}`;
  if (focus) $(`[data-f="${focus}"]`, bagbox)?.focus();
}
addEventListener('cart', drawBag);
addEventListener('storage', drawBag);
bagbox.addEventListener('click', (e) => {
  const d = e.target.closest('[data-d]'), q = e.target.closest('[data-quick]');
  if (d) { const i = +d.dataset.i; cart.setQty(i, cart.lines[i].qty + +d.dataset.d); }
  if (q) { const p = site.products.find((x) => x.id === +q.dataset.quick); cart.add({ productId: p.id, optionIds: p.groups.flatMap((g) => g.options.filter((o) => o.on).map((o) => o.id)), note: '', qty: 1 }); }
});
const openBag = () => { drawBag(); bagbox.showModal(); };
$('#bagBtn').onclick = openBag; $('#dock').onclick = openBag;

$('#checker').onsubmit = async (e) => {
  e.preventDefault();
  const out = $('#ckOut');
  out.hidden = false; out.className = 'box'; out.textContent = 'בודקים…';
  try {
    const r = await api('/api/delivery-check', { neighborhood: $('#ckHood').value, street: $('#ckStreet').value });
    out.classList.toggle('bad', !r.ok);
    out.innerHTML = r.ok ? html`מגיעים אליכם. דמי משלוח: ${r.fee ? money(r.fee) : 'חינם'}${r.minOrder > 0 && html`, מינימום הזמנה ${money(r.minOrder)}`}.` : html`${r.message}`;
  } catch (err) { out.classList.add('bad'); out.textContent = err.message; }
};

// Back on this tab after a while: prices, stock and hours may have moved.
let seen = Date.now();
document.addEventListener('visibilitychange', () => { if (!document.hidden && Date.now() - seen > 60e3 && !$('dialog[open]')) { seen = Date.now(); load(); } });
load();
