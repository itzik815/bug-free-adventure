// The big files. In a browser they all come from the host phone over Wi-Fi, so each one is fetched once,
// tried again when the connection drops, and kept on this phone for the next game.
// (Browsers do not cache anything from a page whose certificate they do not know, so we have to.)
const VERSION = '1.2.0';
/** Everything needed before a game, with its size in bytes. */
export const NEEDED = {
  'vendor/wasm/vision_wasm_internal.wasm': 13793926,
  'vendor/pose_landmarker_lite.task': 5777746,
  'vendor/blaze_face_short_range.tflite': 229746,
  'models/rifle.glb': 455512,
  'models/pistol.glb': 1168144,
  'models/sniper.glb': 1528892,
  'models/arms.glb': 1440868,
};
const keep = !window.ZiraApp; // inside the app the files are already on the phone
const got = {}, jobs = {};
let db = null;

const ask = r => new Promise((ok, no) => { r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); r.onblocked = () => no(new Error('blocked')); });
const shelf = async mode => {
  db ||= (async () => { const r = indexedDB.open('zira', 1); r.onupgradeneeded = () => r.result.createObjectStore('files'); return ask(r); })();
  return (await db).transaction('files', mode).objectStore('files');
};
const soon = (p, ms) => Promise.race([p, new Promise((_, no) => setTimeout(() => no(new Error('slow')), ms))]);
async function saved(path) { if (!keep) return null; try { return await soon((async () => ask((await shelf('readonly')).get(VERSION + path)))(), 10000); } catch { return null; } }
async function save(path, data) {
  if (!keep) return;
  try {
    const s = await shelf('readwrite');
    for (const k of await ask(s.getAllKeys())) if (!k.startsWith(VERSION)) s.delete(k);
    s.put(data, VERSION + path);
  } catch { /* private mode or a full phone: it will just download again */ }
}

async function download(path) {
  const stop = new AbortController(); let timer;
  const alive = () => { clearTimeout(timer); timer = setTimeout(() => stop.abort(), 15000); }; // only silence counts as failure, not slowness
  try {
    alive();
    const r = await fetch(new URL(path, import.meta.url), { signal: stop.signal });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    const reader = r.body.getReader(), parts = []; let n = 0;
    for (;;) { const { done, value } = await reader.read(); if (done) break; alive(); parts.push(value); n += value.length; got[path] = n; }
    const all = new Uint8Array(n); let at = 0; for (const p of parts) { all.set(p, at); at += p.length; }
    return all.buffer;
  } finally { clearTimeout(timer); }
}

async function fetchFile(path) {
  const old = await saved(path); if (old) { got[path] = old.byteLength; return old; }
  for (let i = 1; ; i++) try {
    const data = await download(path); save(path, data); return data;
  } catch (e) {
    got[path] = 0;
    if (i === 6) throw Object.assign(new Error(`${path}: ${e.message}`), { lost: true });
    await new Promise(r => setTimeout(r, 400 * i));
  }
}
/** The bytes of a file. Asking twice does not download twice; asking after a failure tries again. */
export function load(path) { return jobs[path] ||= fetchFile(path).catch(e => { delete jobs[path]; throw e; }); }
/** Lets go of the memory once a file has been used. */
export function forget(path) { delete jobs[path]; }
/** [done, total] in bytes. */
export const progress = () => Object.entries(NEEDED).reduce(([a, b], [p, n]) => [a + Math.min(n, got[p] || 0), b + n], [0, 0]);
