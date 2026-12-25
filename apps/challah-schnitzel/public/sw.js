// Network first, so prices, code and pages are never stale. The cache only helps when there is no connection.
// Orders, prices and admin data (/api) and uploads and video are never stored on the phone.
const CACHE = 'cs-v1';
self.addEventListener('install', (e) => { self.skipWaiting(); e.waitUntil(caches.open(CACHE).then((c) => c.addAll(['/offline', '/css/base.css', '/fonts/karantina-hebrew-700-normal.woff2', '/fonts/heebo-hebrew-wght-normal.woff2']))); });
self.addEventListener('activate', (e) => e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', (e) => {
  const { request: r } = e, u = new URL(r.url);
  if (r.method !== 'GET' || u.origin !== location.origin || /^\/(api|media|video)\//.test(u.pathname)) return;
  if (r.mode === 'navigate') { e.respondWith(fetch(r).catch(() => caches.match('/offline'))); return; }
  if (!/^\/(css|js|fonts|img)\//.test(u.pathname)) return;
  e.respondWith(fetch(r).then((res) => {
    if (res.ok) { const copy = res.clone(); e.waitUntil(caches.open(CACHE).then((c) => c.put(r, copy))); }
    return res;
  }).catch(() => caches.match(r).then((hit) => hit || Response.error())));
});
