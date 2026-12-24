import * as net from './net.js';
import * as vision from './vision.js';
import * as sfx from './sfx.js';
import { WEAPONS, createView } from './weapons.js';
import { progress as downloaded } from './files.js';
import qrcode from './vendor/qrcode.js';

const $ = id => document.getElementById(id);
const COLORS = ['#e02020', '#1677c9', '#1f9d4d', '#f2b705', '#8a3ffc', '#00a7a0', '#e0457b', '#7a5236'];
const MAX_SPARE = 5, START_SPARE = 3;
const now = () => performance.now();
const store = { get(k) { try { return localStorage[k]; } catch { return undefined; } }, set(k, v) { try { localStorage[k] = v; } catch { /* private mode */ } } };

const gun = createView($('gun'), $('cam'));

let screen = 'home', me = null, isHost = false, S = null, stateAt = 0, invite = null, practice = false, muted = false, note = '';
let wake = null;

function go(s) {
  screen = s;
  document.body.dataset.screen = s;
  gun.show(s === 'hud');
  if (s === 'hud' || s === 'scan') vision.start(); else vision.stop();
  if (s !== 'hud') { zoom(1); zoomNow = 1; $('cam').style.transform = ''; $('cam').classList.remove('weak'); }
  if (s !== 'hud') { stopFiring(); setAim(false); $('pause').classList.remove('on'); }
}
function el(tag, props = {}, ...kids) { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; }
const mine = () => S?.players.find(p => p.id === me);
const playing = () => screen === 'hud' && S?.phase === 'play' && mine()?.alive;
const buzz = p => navigator.vibrate?.(p);

function wait(title, text = '', { progress = null, button = null, action = null } = {}) {
  $('wait').classList.add('on');
  $('wait').querySelector('b').textContent = title;
  $('wait').querySelector('p').textContent = text;
  $('wait').querySelector('span').hidden = progress === null;
  if (progress !== null) $('wait').querySelector('i').style.width = Math.max(5, progress * 100) + '%';
  $('waitBtn').hidden = !button;
  if (button) { $('waitBtn').textContent = button; $('waitBtn').onclick = action; }
}
const ready = () => $('wait').classList.remove('on');

// ---- getting in ----

$('name').value ||= store.get('ziraName') || '';
const who = () => { const n = $('name').value.trim() || 'שחקן'; store.set('ziraName', n); return n; };

/** Everything that needs a finger on the screen first: sound, motion sensors, camera, full screen. */
async function prepare(again) {
  sfx.unlock();
  $('homeNote').textContent = $('joinNote').textContent = '';
  try { await Promise.all([window.DeviceOrientationEvent, window.DeviceMotionEvent].map(x => x?.requestPermission?.())); } catch { /* floor scanning just will not work */ }
  if (!net.inApp) document.documentElement.requestFullscreen?.().then(() => screen_lock()).catch(() => {});
  try { wake ||= await navigator.wakeLock?.request('screen'); wake?.addEventListener('release', () => { wake = null; }); } catch { /* ignore */ }
  wait('מפעילים מצלמה', 'אשרו גישה למצלמה. התמונה נשארת בטלפון ולא נשלחת לאף אחד.');
  try { await vision.openCamera($('cam')); } catch (e) {
    const denied = e?.name === 'NotAllowedError';
    wait(denied ? 'אין גישה למצלמה' : 'המצלמה לא נפתחה',
      denied ? (net.inApp ? 'אשרו "מצלמה" בהרשאות האפליקציה ונסו שוב.' : 'אשרו מצלמה בהגדרות האתר בדפדפן וטענו את הדף מחדש.') : 'סגרו אפליקציות אחרות שמשתמשות במצלמה ונסו שוב.',
      { button: denied && net.inApp ? 'פתיחת ההרשאות' : 'הבנתי', action: () => { ready(); if (denied) net.settings(); } });
    return false;
  }
  let step = 0;
  const say = (p = step) => {
    step = p; const [n, all] = downloaded(), mb = x => (x / 1e6).toFixed(0);
    if (net.inApp || n >= all) wait('מכינים את הכוונת', 'בפעם הראשונה זה לוקח כמה שניות.', { progress: net.inApp ? p : 0.8 + p * 0.2 });
    else wait('מורידים את המשחק מהטלפון המארח', `${mb(n)} מתוך ${mb(all)} MB. השאירו את המשחק פתוח אצל המארח. בפעם הבאה זה יהיה מהיר.`, { progress: n / all * 0.8 });
  };
  say(0.05); const ticking = setInterval(say, 300);
  await new Promise(r => setTimeout(r, 60));
  try { await Promise.all([vision.loadModels(say), gun.loaded]); } catch (e) {
    console.error(e);
    clearInterval(ticking);
    if (e?.lost) wait('ההורדה נקטעה', 'התקרבו לטלפון המארח, ודאו ששניכם על אותה רשת ושהמשחק פתוח אצלו. מה שכבר ירד נשמר.', { button: 'ננסה שוב', action: again });
    else wait('הכוונת לא הופעלה', (net.inApp ? 'עדכנו את "Android System WebView" בחנות Play ונסו שוב.' : 'סגרו לשוניות ואפליקציות אחרות ונסו שוב, או פתחו ב-Chrome מעודכן.') + ` (${String(e?.message ?? e).slice(0, 140)})`, { button: 'ננסה שוב', action: again });
    return false;
  } finally { clearInterval(ticking); }
  return true;
}
const screen_lock = () => window.screen.orientation?.lock?.('landscape').catch(() => {});

async function create(alone) {
  const name = who();
  if (!await prepare(() => create(alone))) return;
  const r = net.host(alone, name);
  if (r.error) { ready(); $('homeNote').textContent = r.error; return; }
  practice = alone; invite = alone ? null : r;
  wait('פותחים משחק');
}
async function enter(code) {
  const name = who();
  if (!await prepare(() => enter(code))) return;
  practice = false; invite = null;
  if (!net.join(code, name)) { ready(); $('joinNote').textContent = 'הקוד לא תקין. הקלידו את המספר שמופיע אצל המארח.'; return; }
  wait('מתחברים', '', { button: 'ביטול', action: home });
}

function home() { net.close(); S = null; me = null; ready(); go('home'); }

$('who').onsubmit = e => { e.preventDefault(); $('name').blur(); if (!net.inApp) enter(); };
$('create').onclick = () => create(false);
$('practice').onclick = () => create(true);

let stopSearch = () => {};
const hosts = new Map();
$('toJoin').onclick = () => {
  who(); go('join'); hosts.clear(); drawHosts();
  stopSearch = net.search(h => { if (!hosts.has(h.ip) || hosts.get(h.ip) !== h.name) { hosts.set(h.ip, h.name); drawHosts(); } });
};
function drawHosts() {
  $('found').replaceChildren(...[...hosts].map(([ip, name]) => el('button', { className: 'row', onclick: () => { stopSearch(); enter(ip); } }, el('b', { textContent: 'המשחק של ' + name }), el('span', { textContent: 'הצטרפות' }))));
}
$('codeForm').onsubmit = e => { e.preventDefault(); $('code').blur(); const c = $('code').value.trim(); if (c) { stopSearch(); enter(c); } };

function back() {
  if ($('wait').classList.contains('on') && !$('waitBtn').hidden) { $('waitBtn').click(); return true; }
  if (screen === 'scan') { go('lobby'); return true; }
  if (screen === 'hud') { $('pause').classList.toggle('on'); return true; }
  if (screen === 'home') return false;
  stopSearch(); home();
  return true;
}
window.ziraBack = back;
document.querySelectorAll('[data-back]').forEach(b => { b.onclick = back; });

// ---- messages from the game ----

net.setup(m => handlers[m.t]?.(m), s => {
  if (s === 'lost') { stopFiring(); wait('החיבור נותק', 'מתחברים מחדש. התוצאה שלך נשמרת.', { button: 'יציאה', action: home }); }
  if (s === 'gone') { home(); $('homeNote').textContent = 'לא הצלחנו להתחבר למשחק. בדקו שכולם על אותה רשת ושהמארח פתח משחק.'; }
});

const handlers = {
  welcome(m) { me = m.id; isHost = m.host; ready(); net.send({ t: 'set', weapon }); if (practice) net.send({ t: 'start' }); },
  state(m) {
    const was = S; S = m; stateAt = now();
    const p = mine();
    if (m.phase === 'lobby') { if (screen !== 'scan' && screen !== 'lobby') go('lobby'); drawLobby(); }
    else if (m.phase === 'end') { if (screen !== 'end') { go('end'); sfx.play('go'); } drawEnd(); }
    else {
      if (was?.phase !== 'countdown' && m.phase === 'countdown' || screen !== 'hud') { arm(); go('hud'); $('feed').replaceChildren(); }
      if (was?.phase === 'countdown' && m.phase === 'play') { sfx.play('go'); buzz(200); }
      const old = was?.players.find(q => q.id === me);
      if (p?.alive && old && !old.alive) { arm(); sfx.play('back'); }
      if (p && !p.alive) { stopFiring(); setAim(false); }
      drawHud();
    }
  },
  refused(m) { if (me) { note = m.why; drawLobby(); if (screen === 'hud') tip(m.why); } else { home(); $('homeNote').textContent = m.why; } },
  hit(m) {
    const b = el('b', { textContent: m.dmg, className: m.part === 'head' ? 'head' : '' });
    b.style.left = (Math.random() * 50 - 25) + 'px';
    $('marks').append(b); setTimeout(() => b.remove(), 700);
    sfx.play(m.part === 'head' ? 'head' : 'hit');
  },
  hurt(m) { const p = mine(); if (p) p.hp = m.hp; pain = Math.min(1, pain + 0.35 + m.dmg / 150); sfx.play('hurt'); buzz(m.dmg > 60 ? [90, 40, 90] : 60); drawHud(); },
  kill(m) {
    const line = el('p', { textContent: `${m.byName} ${m.part === 'head' ? 'פגע בראש של' : 'הוריד את'} ${m.toName}` });
    $('feed').append(line); setTimeout(() => line.remove(), 5000);
    if (m.by === me) { sfx.play('kill'); tip(`הורדת את ${m.toName}`); }
    if (m.to === me) { sfx.play('down'); buzz([200, 80, 300]); killer = m.byName; }
  },
  blocked(m) { tip(m.why === 'friend' ? `${m.name} בקבוצה שלך` : m.why === 'down' ? `${m.name} מחוץ למשחק כרגע` : `${m.name} מוגן לכמה שניות`); },
  unknown() { tip('לא ברור מי זה. כוונו לחולצה'); },
};

// ---- lobby ----

let weapon = store.get('ziraWeapon') in WEAPONS ? store.get('ziraWeapon') : 'rifle';
const PICTURES = {};
async function pictures() {
  await gun.loaded;
  for (const w in WEAPONS) PICTURES[w] = gun.portrait(w, 420, 150);
  $('hero').src = gun.portrait('rifle', 1100, 420);
  $('hero').classList.add('on');
  if (S && screen === 'lobby') drawArsenal();
}

function choices(label, key, current, list) {
  return el('div', { className: 'opt' }, el('span', { textContent: label }), el('div', {}, ...list.map(([v, text]) => {
    const b = el('button', { textContent: text, disabled: !isHost, onclick: () => net.send({ t: 'cfg', [key]: v }) });
    b.setAttribute('aria-pressed', v === current);
    return b;
  })));
}

function drawArsenal() {
  $('arsenal').replaceChildren(...Object.entries(WEAPONS).map(([k, w]) => {
    const b = el('button', { onclick: () => { choose(k); drawArsenal(); } }, el('img', { src: PICTURES[k] ?? 'data:,', alt: '' }), w.name);
    b.title = w.about;
    b.setAttribute('role', 'radio'); b.setAttribute('aria-checked', k === weapon);
    return b;
  }));
}
function choose(k) { weapon = k; store.set('ziraWeapon', k); net.send({ t: 'set', weapon: k }); }

let qrFor = '';
function drawLobby() {
  if (screen !== 'lobby' && screen !== 'scan') return;
  const n = S.players.length;
  $('lobbyTitle').textContent = n < 2 ? 'ממתינים לשחקנים' : `${n} שחקנים מחוברים`;
  $('start').hidden = !isHost;
  $('players').replaceChildren(...S.players.map(p => {
    const row = el('div', { className: `row ${S.teams ? 'team' + p.team : ''} ${p.online ? '' : 'off'}` });
    const dot = el('span', { className: 'dot' }); dot.style.background = COLORS[p.color];
    row.append(dot, el('b', { textContent: p.name }));
    const tags = [p.id === me && 'אני', p.id === S.host && 'מארח', !p.online && 'מנותק'].filter(Boolean).join(', ');
    if (tags) row.append(el('small', { textContent: tags }));
    if (S.teams && p.id === me) row.append(el('button', { textContent: 'החלפת קבוצה', onclick: () => net.send({ t: 'set', team: 1 - p.team }) }));
    if (S.needLooks) {
      if (p.id !== me) row.append(el('button', { className: p.looks ? 'done' : '', textContent: p.looks ? 'נסרק ✓' : 'סריקה', onclick: () => scan(p) }));
      else if (!p.looks) row.append(el('small', { textContent: 'מחכה שיסרקו אותך' }));
    }
    return row;
  }));
  const missing = S.players.filter(p => !p.looks);
  let text = note;
  if (!text && S.similar.length) text = `${S.similar.map(p => p.join(' ו')).join(', ')} לבושים דומה מדי, והמשחק עלול להתבלבל ביניהם. כדאי שאחד יחליף חולצה או ילבש משהו בצבע אחר, ואז לסרוק שוב.`;
  else if (!text && S.needLooks && missing.length) text = 'עם 3 שחקנים ומעלה המשחק מבדיל ביניכם לפי צבע החולצה. סרקו כל שחקן פעם אחת, מכל טלפון שהוא.';
  else if (!text && !isHost) text = 'המארח יתחיל את המשחק.';
  $('lobbyNote').textContent = text; note = '';
  $('invite').hidden = !invite;
  if (invite) {
    const url = `https://${invite.ip}:${invite.port}/`;
    if (qrFor !== url) { const q = qrcode(0, 'M'); q.addData(url); q.make(); $('qr').innerHTML = q.createSvgTag({ scalable: true, margin: 2 }); qrFor = url; }
    $('inviteCode').textContent = invite.code;
  }
  drawArsenal();
  $('cfg').replaceChildren(
    choices('מצב', 'teams', S.teams, [[false, 'כולם נגד כולם'], [true, 'קבוצות']]),
    choices('זמן', 'minutes', S.minutes, [[3, '3 דק׳'], [5, '5 דק׳'], [10, '10 דק׳']]),
    choices('חיים', 'lives', S.lives, [[0, 'בלי הגבלה'], [3, '3'], [1, 'אחד']]));
}
$('start').onclick = () => { sfx.unlock(); net.send({ t: 'start' }); };

// ---- scanning a shirt ----

let subject = null, shots = 0;
function scan(p) {
  subject = p; shots = 0;
  if (p.looks) net.send({ t: 'clearLook', of: p.id });
  $('scanTitle').textContent = `סריקה: ${p.name}`;
  $('scanNote').textContent = 'עמדו במרחק 2 מטר, כך שהראש והחולצה בתוך המסגרת.';
  $('snap').textContent = 'סריקה מלפנים';
  go('scan');
}
setInterval(() => { if (screen === 'scan') { const p = vision.person(); $('frame').className = p?.sig ? 'ok' : ''; $('snap').disabled = !p?.sig; } }, 120);
$('snap').onclick = () => {
  const p = vision.person();
  if (!p?.sig) return;
  net.send({ t: 'look', of: subject.id, sig: p.sig });
  sfx.play('ammo'); buzz(40);
  if (++shots === 2) return go('lobby'), drawLobby();
  $('scanNote').textContent = `מעולה. עכשיו בקשו מ${subject.name} להסתובב, כדי שנזהה גם מאחור.`;
  $('snap').textContent = 'סריקה מאחור';
};

// ---- playing ----

let ammo = {}, spare = START_SPARE, reloading = 0, lastFire = 0, firing = null, aiming = false, pain = 0, killer = '', scanStart = 0, scanRest = 0, tilt = 0, lastBeep = 0, zoomTo = 1, zoomNow = 1, punch = 0, twist = 0, beat = 0;

function arm() {
  ammo = Object.fromEntries(Object.entries(WEAPONS).map(([k, w]) => [k, w.mag]));
  spare = START_SPARE; reloading = 0; pain = 0;
  gun.use(weapon);
}
function zoom(z) { zoomTo = z; vision.setZoom(z); }
function setAim(v) {
  aiming = v && !reloading;
  $('aim').classList.toggle('on', aiming);
  gun.aim(aiming);
  zoom(aiming ? WEAPONS[weapon].zoom : 1);
}

function shoot() {
  if (!playing() || reloading || $('pause').classList.contains('on')) return;
  const w = WEAPONS[weapon], t = now();
  if (t - lastFire < w.every) return;
  if (!ammo[weapon]) { if (spare) reload(); else { sfx.play('empty'); lastFire = t; tip('נגמרה התחמושת. כוונו את המצלמה לרצפה'); } return; }
  lastFire = t;
  ammo[weapon]--;
  const hit = vision.target();
  gun.fire(!ammo[weapon], !!hit); sfx.play(weapon); buzz(weapon === 'sniper' ? 60 : 18);
  punch = Math.min(1.6, punch + w.kick * 0.6); twist = (Math.random() - 0.5) * w.kick;
  const glare = $('glare'); glare.style.opacity = weapon === 'sniper' ? 0.75 : 0.42; requestAnimationFrame(() => requestAnimationFrame(() => { glare.style.opacity = 0; }));
  $('cross').classList.add('shot'); setTimeout(() => $('cross').classList.remove('shot'), 80);
  if (hit) net.send({ t: 'shot', weapon, part: hit.part, sig: hit.sig });
  drawAmmo();
  if (!ammo[weapon] && spare) setTimeout(reload, 250);
}
function pull() { shoot(); stopFiring(); if (WEAPONS[weapon].auto) firing = setInterval(shoot, 16); }
function stopFiring() { clearInterval(firing); firing = null; }

function reload() {
  const w = WEAPONS[weapon];
  if (!playing() || reloading || ammo[weapon] === w.mag) return;
  if (!spare) return tip('אין מחסניות. כוונו את המצלמה לרצפה');
  setAim(false);
  gun.reload(w.reload); sfx.play('reload', { weapon, len: w.reload, empty: !ammo[weapon] });
  const id = reloading = now(), which = weapon;
  setTimeout(() => {
    if (reloading !== id) return; // swapped weapon or went down in the middle
    reloading = 0; spare--; ammo[which] = w.mag; drawAmmo();
  }, w.reload * 1000);
}

/** Fingers may slide off a button, so listen on the whole screen for the release. */
function hold(id, press, release) {
  const b = $(id); let finger = null;
  b.addEventListener('pointerdown', e => { e.preventDefault(); sfx.unlock(); finger = e.pointerId; b.classList.add('on'); press(); });
  const up = e => { if (e.pointerId === finger) { finger = null; b.classList.remove('on'); release?.(); } };
  addEventListener('pointerup', up); addEventListener('pointercancel', up);
}
hold('fire', pull, stopFiring);
hold('reload', reload);
hold('swap', () => {
  if (!playing()) return;
  const all = Object.keys(WEAPONS);
  stopFiring(); setAim(false); reloading = 0;
  choose(all[(all.indexOf(weapon) + 1) % all.length]);
  gun.use(weapon); drawAmmo();
});
$('aim').addEventListener('pointerdown', e => { e.preventDefault(); if (playing()) setAim(!aiming); });
$('menu').onclick = () => { stopFiring(); $('pause').classList.add('on'); $('finish').hidden = !isHost; };
$('resume').onclick = () => $('pause').classList.remove('on');
const soundLabel = () => { $('sound').textContent = muted ? 'הפעלת צליל' : 'השתקה'; };
$('sound').onclick = () => { muted = !muted; sfx.mute(muted); soundLabel(); };
soundLabel();
$('finish').onclick = () => net.send({ t: 'end' });
$('quit').onclick = home;
$('endQuit').onclick = home;
$('again').onclick = () => net.send({ t: practice ? 'start' : 'lobby' });

let tipUntil = 0;
function tip(s, ms = 1600) { $('tip').textContent = s; $('tip').classList.add('on'); tipUntil = now() + ms; }

function drawAmmo() {
  const w = WEAPONS[weapon], n = ammo[weapon];
  $('ammo').className = n <= w.mag * 0.25 ? 'low' : '';
  $('ammo').querySelector('b').replaceChildren(String(n), el('small', { textContent: ' /' + spare }));
  const t = $('ticks');
  if (t.childElementCount !== w.mag) t.replaceChildren(...Array.from({ length: w.mag }, () => el('i')));
  [...t.children].forEach((e, i) => { e.className = i < n ? '' : 'x'; });
}
function drawHud() {
  const p = mine();
  if (!p) return;
  $('hp').querySelector('b').textContent = p.hp;
  $('hp').querySelector('i').style.height = p.hp / S.maxHp * 100 + '%';
  $('hp').className = p.hp <= S.maxHp * 0.3 ? 'low' : '';
  if (S.teams) $('score').replaceChildren(...S.score.map((n, i) => el('span', { className: 't' + i, textContent: n })));
  else $('score').replaceChildren(el('span', { dir: 'rtl', textContent: S.lives ? `חיים: ${p.lives}` : `הורדות: ${p.kills}` }));
  drawAmmo();
}

const clock = ms => { const s = Math.ceil(ms / 1000); return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`; };

// How far the camera points down, the same on Android and iPhone: 1 is straight at the floor.
// The full direction also goes to the 3D view, which keeps bullet marks where they landed.
const RAD = Math.PI / 180;
const turn = (a, b) => [a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0], a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]];
const about = (axis, angle) => { const q = [0, 0, 0, Math.cos(angle / 2)]; q[axis] = Math.sin(angle / 2); return q; };
const screenAngle = () => window.screen.orientation?.angle ?? window.orientation ?? 0;
addEventListener('deviceorientation', e => {
  if (e.beta === null) return;
  tilt = Math.cos(e.beta * RAD) * Math.cos(e.gamma * RAD);
  // Device turns are Z-X'-Y''; then z-up becomes y-up, and the picture turns with the screen.
  const device = turn(turn(about(2, (e.alpha || 0) * RAD), about(0, e.beta * RAD)), about(1, e.gamma * RAD));
  const [x, y, z, w] = turn(turn(about(0, -Math.PI / 2), device), about(2, -screenAngle() * RAD));
  gun.look({ x, y, z, w });
});
let walking = 0;
addEventListener('devicemotion', e => {
  const r = e.rotationRate, a = e.acceleration;
  if (a?.x != null) walking += (Math.min(1, Math.max(0, Math.hypot(a.x, a.y, a.z) - 0.6) / 3.5) - walking) * 0.08;
  if (r?.alpha == null) return;
  // alpha and beta are around the phone's own x and y; held sideways they swap roles.
  const s = screenAngle() === 90 ? 1 : screenAngle() === 0 ? 0 : -1;
  const yaw = s ? r.alpha * -s : r.beta, pitch = s ? r.beta * s : r.alpha;
  gun.move(yaw * RAD, -pitch * RAD, walking);
});

function floor(t) {
  if (!playing() || spare >= MAX_SPARE || t < scanRest || tilt < 0.78) { scanStart = 0; return; }
  scanStart ||= t;
  const part = (t - scanStart) / 1500;
  if (part >= 1) { spare++; scanStart = 0; scanRest = t + 2500; sfx.play('ammo'); buzz(50); tip('מחסנית נוספת +1'); drawAmmo(); }
  else tip('אוספים תחמושת מהרצפה ' + '●'.repeat(1 + Math.floor(part * 3)), 200);
}

let last = now();
function tick() {
  const t = now(), dt = (t - last) / 1000; last = t;
  if (screen === 'hud' && S) {
    const p = mine(), since = t - stateAt, left = Math.max(0, S.left - since);
    $('clock').textContent = clock(left);
    pain = Math.max(0, pain - dt * 0.9);
    // The whole picture kicks with every shot and every hit taken.
    zoomNow += (zoomTo - zoomNow) * Math.min(1, dt * 14); punch *= Math.exp(-dt * 13); twist *= Math.exp(-dt * 9);
    const hurtX = Math.sin(t / 23) * pain * pain * 9, hurtY = Math.cos(t / 17) * pain * pain * 7;
    $('cam').style.transform = `translate(${hurtX.toFixed(1)}px,${(hurtY + punch * 5).toFixed(1)}px) scale(${(zoomNow * (1.035 + punch * 0.012)).toFixed(4)}) rotate(${(twist * 0.5 + hurtX * 0.06).toFixed(2)}deg)`;
    gun.zoom(zoomNow);
    const weak = p?.alive && S.phase === 'play' && p.hp <= S.maxHp * 0.3;
    if ($('hud').classList.contains('weak') !== !!weak) { $('hud').classList.toggle('weak', !!weak); $('cam').classList.toggle('weak', !!weak); }
    if (weak && t - beat > 850) { beat = t; sfx.play('heart'); }
    $('hurt').style.opacity = Math.max(pain, p && p.alive && p.hp <= S.maxHp * 0.3 ? 0.35 + Math.sin(t / 250) * 0.1 : 0);
    const big = $('big');
    let title = '', text = '';
    if (S.phase === 'countdown') {
      title = Math.ceil(left / 1000); text = practice ? 'כוונו על מישהו שמסכים להיות המטרה' : 'תתפזרו ותתפסו מחסה';
      if (left < 3500 && title !== lastBeep) { lastBeep = title; if (title) sfx.play('beep'); }
    } else if (p && !p.alive) {
      const backIn = Math.max(0, p.back - since);
      title = 'ירדת'; text = (killer ? `${killer} פגע בך. ` : '') + (p.back ? `חוזרים בעוד ${Math.ceil(backIn / 1000)}` : 'נגמרו החיים. אפשר להמשיך לצפות');
    }
    big.className = title === '' ? '' : typeof title === 'string' ? 'on words' : 'on';
    big.querySelector('b').textContent = title; big.querySelector('p').textContent = text;
    gun.down(!(p?.alive) );
    const lock = vision.target();
    $('cross').classList.toggle('lock', !!lock && S.phase === 'play');
    $('cross').classList.toggle('hide', aiming || !p?.alive);
    $('scope').classList.toggle('on', gun.scoped());
    if (S.phase === 'play' && p?.alive && p.safe - since > 0) tip(`מוגנים עוד ${Math.ceil((p.safe - since) / 1000)}`, 150);
    floor(t);
    if (t > tipUntil) $('tip').classList.remove('on');
  }
  requestAnimationFrame(tick);
}

// ---- the end ----

function drawEnd() {
  const w = S.winner, p = mine();
  $('winner').textContent = practice ? `${p?.kills ?? 0} הורדות באימון`
    : S.teams ? (w.team < 0 ? 'תיקו' : w.team === p?.team ? 'הקבוצה שלך ניצחה' : 'הקבוצה השנייה ניצחה')
    : !w.id ? 'תיקו' : w.id === me ? 'ניצחת!' : `${S.players.find(q => q.id === w.id)?.name ?? ''} במקום הראשון`;
  $('again').hidden = !isHost;
  $('table').replaceChildren(...S.players.filter(q => !q.bot).map((q, i) => {
    const dot = el('span', { className: 'dot' }); dot.style.background = COLORS[q.color];
    return el('div', { className: `row ${S.teams ? 'team' + q.team : ''}` }, el('span', { textContent: i + 1 }), dot, el('b', { textContent: q.name }),
      el('span', { className: 'num', textContent: `${q.kills} הורדות` }), el('span', { className: 'num', textContent: `${q.deaths} נפילות` }));
  }));
}

document.addEventListener('visibilitychange', async () => {
  if (document.hidden) return stopFiring();
  $('cam').play?.().catch(() => {});
  if (screen !== 'home') { try { wake ||= await navigator.wakeLock?.request('screen'); } catch { /* ignore */ } }
});
addEventListener('contextmenu', e => e.preventDefault());

arm();
pictures().catch(e => console.error(e));
if (!net.inApp) vision.prefetch();
for (const id of ['create', 'toJoin', 'practice', 'webJoin']) $(id).disabled = false;
$('webJoin').textContent = 'כניסה למשחק';
requestAnimationFrame(tick);
window.zira = { vision, gun, get state() { return S; } }; // for tests and tuning
