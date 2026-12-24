// One line to the game. Inside the app it goes through the phone's own code; in a browser, over https to the host phone.
const app = window.ZiraApp;
export const inApp = !!app;

let key = null;
try { key = localStorage.ziraKey; } catch { /* private mode */ }
if (!key) { key = crypto.randomUUID(); try { localStorage.ziraKey = key; } catch { /* ignore */ } }

let on = () => {}, status = () => {}, name = '', where = null, live = false, source = null, token = '';
let heardAt = 0, lostAt = 0, retry = 0, outbox = [], posting = false;
const finders = new Set();

window.ziraEvent = (kind, data) => {
  if (kind === 'line') heard(data);
  else if (kind === 'closed') dropped();
  else if (kind === 'found') finders.forEach(f => f(data));
};

export function setup(onMessage, onStatus) { on = onMessage; status = onStatus; }

export function host(practice, who) {
  const r = JSON.parse(app.host(practice, who));
  if (r.error) return r;
  begin(who, { host: true });
  hello();
  return r;
}

/** Joins and keeps trying. False only if the code makes no sense. */
export function join(code, who) {
  begin(who, { code });
  if (open()) return true;
  where = null;
  return false;
}

function begin(who, place) { close(); name = who; where = place; heardAt = lostAt = performance.now(); }

function open() {
  heardAt = performance.now();
  if (inApp) { if (!app.join(where.code)) return false; hello(); return true; }
  source?.close();
  token = crypto.randomUUID();
  outbox = [];
  source = new EventSource('/api/events?c=' + token);
  source.onopen = hello;
  source.onmessage = e => heard(JSON.parse(e.data));
  source.onerror = dropped;
  return true;
}

function hello() { send({ t: 'hello', name, key }); }

function heard(m) {
  if (!where) return;
  heardAt = performance.now();
  if (m.t === 'welcome') { live = true; lostAt = 0; status('live'); }
  if (m.t !== 'pong') on(m);
}

function dropped() {
  if (!where || retry) return;
  source?.close();
  live = false;
  lostAt ||= performance.now();
  if (where.host || performance.now() - lostAt > 25000) { close(); status('gone'); return; }
  status('lost');
  retry = setTimeout(() => { retry = 0; if (where && !open()) dropped(); }, 1200);
}

export function send(m) {
  const line = JSON.stringify(m);
  if (inApp) return app.send(line);
  outbox.push(line);
  flush();
}

async function flush() {
  if (posting || !outbox.length) return;
  posting = true;
  const mine = token, body = outbox.splice(0).join('\n');
  try {
    const r = await fetch('/api/send?c=' + mine, { method: 'POST', body });
    if (!r.ok && mine === token) dropped();
  } catch { if (mine === token) dropped(); }
  posting = false;
  flush();
}

export function close() {
  if (where && live) { if (inApp) app.send('{"t":"leave"}'); else navigator.sendBeacon('/api/send?c=' + token, '{"t":"leave"}'); }
  where = null; live = false;
  clearTimeout(retry); retry = 0;
  const s = source; source = null;
  if (s) setTimeout(() => s.close(), 300); // let "leave" get there first
  if (inApp) setTimeout(() => { if (!where) app.leave(); }, 100);
}

setInterval(() => {
  if (!where || retry) return;
  if (performance.now() - heardAt > 9000) return dropped();
  if (live) send({ t: 'ping' });
}, 3000);

export function search(f) { if (!inApp) return () => {}; finders.add(f); app.search(); return () => { finders.delete(f); app.stopSearch(); }; }
export const settings = () => app?.openSettings();
