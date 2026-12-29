import { $, html, telLink, api, money, time, dateTime, describe, brand } from './common.js';

const main = $('#main'), token = location.pathname.split('/').pop();
const site = await api('/api/site').catch(() => null);
brand(site);
const LABEL = {
  new: 'ההזמנה נרשמה, מחכים לאישור', confirmed: 'אישרנו את ההזמנה', preparing: 'מכינים לך את החלה',
  ready: { pickup: 'מוכן, אפשר לבוא לאסוף', delivery: 'מוכן, מחכה לשליח' }, delivering: 'השליח בדרך', completed: { pickup: 'נאסף. בתיאבון', delivery: 'נמסר. בתיאבון' },
};
let last = '';
async function load() {
  let o;
  try { o = await api('/api/orders/' + encodeURIComponent(token)); } catch (e) {
    if (!last) main.innerHTML = html`<h1 class="display">רגע</h1><p>${e.message}</p>`;
    return e.status === 404 ? null : setTimeout(load, 15000);
  }
  const label = (s) => LABEL[s][o.fulfillment] ?? LABEL[s];
  const path = ['new', 'confirmed', 'preparing', 'ready', ...(o.fulfillment === 'delivery' ? ['delivering'] : []), 'completed'];
  const at = path.indexOf(o.status), off = o.status === 'cancelled';
  const when = Object.fromEntries(o.events.map((e) => [e.status, e.at]));
  const state = o.status;
  if (state !== last) {
    last = state;
    main.innerHTML = html`<div><h1 class="display">${off ? 'ההזמנה בוטלה' : o.status === 'new' ? (o.whatsappUrl ? 'סוגרים בוואטסאפ' : 'קיבלנו!') : o.status === 'completed' ? 'בתיאבון' : 'בדרך להיות מוכן'}</h1>
      <p style="font-size:20px">הזמנה מספר <b class="ltr">${o.id}</b>${o.scheduledFor && html`, ל${dateTime(o.scheduledFor)}`}</p></div>
    <div class="split"><div class="col">${o.whatsappUrl && html`<section class="card"><h2>שלחתם לנו את ההודעה?</h2><p>את ההזמנה והתשלום סוגרים בוואטסאפ. אם עוד לא שלחתם, זה הזמן.</p><a class="btn wide" href="${o.whatsappUrl}">לשליחה בוואטסאפ</a></section>`}
    ${off ? html`<p class="box">ההזמנה הזאת בוטלה. אם זה לא היה מתוכנן, דברו איתנו.</p>` : html`<ol class="steps" aria-label="מצב ההזמנה">${path.map((s, i) => html`<li class="${i <= at ? 'done' : ''} ${i === at ? 'now' : ''}" ${i === at && html`aria-current="step"`}>${i === 0 && at > 0 ? 'ההזמנה נרשמה' : label(s)}${when[s] && html`<time>${time(when[s])}</time>`}</li>`)}</ol>`}
    ${site?.phone && html`<p>שאלה על ההזמנה? ${telLink(site.phone)}</p>`}</div>
    <div class="col side"><section class="card"><h2>מה הזמנת</h2><ul class="items">${o.items.map((i) => html`<li><b>${i.qty > 1 && html`<span class="ltr">${i.qty}×</span> `}${i.name}</b><span>${money(i.unit * i.qty)}</span><small>${describe({ extra: i.added.map((a) => a.name), without: i.removed, note: i.note })}</small></li>`)}</ul>
      <div class="tot">${o.fulfillment === 'delivery' && html`<span>משלוח</span><span>${o.deliveryFee ? money(o.deliveryFee) : 'חינם'}</span>`}<span class="big">סה״כ</span><span class="big">${money(o.total)}</span></div>
      <p>${o.fulfillment === 'delivery' ? html`משלוח ל${o.street} ${o.house}, ${o.neighborhood}${o.addressExtra && html`, ${o.addressExtra}`}` : html`איסוף עצמי${site?.address && html` מ${site.address}`}`}</p>
      ${o.notes && html`<p>הערות: ${o.notes}</p>`}<p class="note">${site?.paymentNote}</p></section>
    <p class="note">העמוד מתעדכן לבד. אפשר לשמור את הקישור ולחזור אליו.</p></div></div>`;
    document.title = `הזמנה ${o.id} · חלהשניצל`;
  }
  if (!off && o.status !== 'completed') setTimeout(load, 12000);
}
load();
