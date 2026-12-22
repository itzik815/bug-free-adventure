// עבודה בלי אינטרנט: רשת קודם, ואם אין - מהמטמון.
const C = 'frame-2', FILES = ['./', 'app.css', 'engine.js', 'app.js', 'enhance.js', 'vendor/tf-core.min.js', 'vendor/tf-backend-webgl.min.js', 'model/sr.bin', 'img/castle.jpg', 'img/icon.png'];
self.addEventListener('install', e => e.waitUntil(caches.open(C).then(c => c.addAll(FILES)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(k => Promise.all(k.filter(x => x !== C).map(x => caches.delete(x)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET' || !e.request.url.startsWith('http')) return;
  e.respondWith(fetch(e.request).then(r => { if (r.ok) { const k = r.clone(); caches.open(C).then(c => c.put(e.request, k)); } return r; }).catch(() => caches.match(e.request, { ignoreSearch: true })));
});
