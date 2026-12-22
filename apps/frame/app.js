{
const $ = id => document.getElementById(id), { LOOKS } = Engine, LK = Object.keys(LOOKS);
const RATIOS = [[0, 'מלא'], [2.39, '2.39'], [16 / 9, '16:9'], [.8, '4:5']];
const inClaude = !!window.claude?.use, motion = !matchMedia('(prefers-reduced-motion: reduce)').matches;
const nextFrame = () => new Promise(r => setTimeout(r, 0));
let photos = [], fav = false, waiting = [];

/* ---------- הודעות ---------- */
let toastT;
function toast(msg, { undo, progress, stay } = {}) {
  const t = $('toast'), b = t.querySelector('button'); clearTimeout(toastT);
  // dialog מודאלי מכסה את הדף, לכן ההודעה עוברת לתוכו
  (document.querySelector('dialog[open]') || document.body).append(t);
  t.hidden = false; t.firstElementChild.textContent = msg; t.style.setProperty('--p', (progress || 0) * 100 + '%');
  b.hidden = !undo; b.onclick = () => { t.hidden = true; undo(); };
  if (!stay) toastT = setTimeout(() => t.hidden = true, undo ? 7000 : 4000);
}

/* ---------- אחסון במכשיר ---------- */
let dbp;
const db = () => dbp ??= new Promise((ok, no) => {
  const r = indexedDB.open('frame', 1);
  r.onupgradeneeded = () => r.result.createObjectStore('photos', { keyPath: 'id' });
  r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error);
});
async function store(mode, fn) {
  const d = await db();
  return new Promise((ok, no) => { const t = d.transaction('photos', mode), q = fn(t.objectStore('photos')); t.oncomplete = () => ok(q?.result); t.onerror = t.onabort = () => no(t.error); });
}
let warned = false;
const put = p => { const { url, ...row } = p; return store('readwrite', s => s.put(row)).catch(() => { if (!warned) { warned = true; toast('אין מקום או הרשאה לשמור בדפדפן הזה. כדאי להוריד את התמונות לפני הסגירה.'); } }); };
const thumbUrl = p => p.url ??= URL.createObjectURL(p.thumb);
const optsOf = p => ({ look: p.look, amount: p.amount, light: p.light, warm: p.warm, ratio: p.ratio, pos: p.pos, crisp: !!(p.hq && p.master) });

/* ---------- העלאה ועריכה אוטומטית ---------- */
let queue = Promise.resolve(), total = 0, done = 0, bad = 0, lastAdded, noGl = false;
function add(files) {
  files = [...files].filter(f => f.type.startsWith('image/') || /\.(jpe?g|png|webp|heic|heif|avif|gif)$/i.test(f.name));
  if (!files.length) return toast('לא נבחרו קובצי תמונה');
  if (!Engine.init()) return toast('הדפדפן הזה לא תומך בעיבוד תמונה (WebGL2). כדאי לעדכן אותו או לנסות אחר.');
  const single = files.length === 1 && total === done;
  total += files.length; waiting.push(...files.map(() => ({ a: 1.4 })));
  if (location.hash !== '#library') location.hash = 'library'; else draw();
  toast(`עורך ${total - done} תמונות`, { progress: .04, stay: true });
  navigator.storage?.persist?.().catch(() => {});
  for (const f of files) queue = queue.then(async () => {
    try { lastAdded = await process(f); } catch (e) { bad++; noGl = e.message !== 'bad-image'; }
    done++; waiting.shift(); draw();
    if (done < total) return toast(`עורך תמונה ${done + 1} מתוך ${total}`, { progress: done / total, stay: true });
    const ok = total - bad; total = done = 0;
    const failMsg = noGl ? 'העיבוד נכשל. כדאי לסגור יישומים אחרים ולנסות שוב.' : 'הדפדפן לא הצליח לפתוח את הקובץ. JPEG, PNG ו־WebP תמיד עובדים.';
    if (bad) toast(ok ? `${ok} תמונות מוכנות, ${bad} לא נפתחו` : failMsg); else toast(ok === 1 ? 'התמונה מוכנה' : `${ok} תמונות מוכנות`);
    bad = 0; if (single && ok) { openEditor(lastAdded.id); enhance([lastAdded]); }
  });
}
async function process(file) {
  await nextFrame();
  const c = await Engine.decode(file, 1600), img = Engine.load(c);
  try {
    const p = { id: crypto.randomUUID?.() || Date.now() + '-' + Math.random(), name: file.name || 'photo.jpg', date: Date.now(), file: new Blob([await file.arrayBuffer()], { type: file.type }), full: c.full, auto: img.stats.look, look: img.stats.look, amount: 1, light: 0, warm: 0, ratio: 0, pos: null, fav: false };
    await makeThumb(p, img); photos.unshift(p); await put(p); return p;
  } finally { img.free(); }
}
const source = p => p.hq && p.master ? p.master : p.file;
async function load(p, max, compare) {
  const c = await Engine.decode(source(p), max), o = compare && source(p) !== p.file ? await Engine.decode(p.file, 2048) : null;
  return Engine.load(c, o);
}
async function makeThumb(p, img) {
  const t = Engine.render(img, { ...optsOf(p), max: 1200 });
  p.v = 2; p.a = t.width / t.height; p.thumb = await Engine.toBlob(t, .9);
  if (p.url) URL.revokeObjectURL(p.url); p.url = null;
}
async function renderFull(p) {
  const img = await load(p, 8192, p.amount < 1);
  try { return await Engine.toBlob(Engine.render(img, { ...optsOf(p), full: true }), .97); } finally { img.free(); }
}

/* ---------- שיפור איכות ברשת נוירונים ---------- */
let job = null;   // {p, frac, stop}
async function enhance(list) {
  if (job) return toast('שיפור אחר עוד רץ. אפשר להמשיך כשיסתיים.');
  list = list.filter(p => !p.master); if (!list.length) return toast('כל התמונות כבר שופרו');
  job = {}; let ok = 0, err = 0, i = 0; $('hqAll').disabled = true;
  const wake = await navigator.wakeLock?.request('screen').catch(() => {});
  for (const p of list) {
    if (job.stop) break; if (!photos.includes(p)) continue;
    job.p = p; job.frac = 0; job.left = 0; job.n = ++i; job.of = list.length; hqUi();
    try {
      const m = await Enhance.run(p.file, (f, left) => { job.frac = f; job.left = left; hqUi(); return !job.stop && photos.includes(p); });
      if (!m) continue;
      p.master = m; p.hq = true; const im = await load(p, 1600); await makeThumb(p, im); im.free();
      if (photos.includes(p)) await put(p); ok++;
      if (cur === p && ed.open) openEditor(p.id); draw();
    } catch (e) { console.warn('enhance', e); err++; }
  }
  const stopped = job.stop; job = null; wake?.release?.(); hqUi(); draw();
  if (err) toast('שיפור האיכות לא הצליח במכשיר הזה. העריכה הרגילה נשמרה.'); else if (ok) toast(ok === 1 ? 'האיכות שופרה' : `האיכות שופרה ב־${ok} תמונות`); else if (stopped) toast('השיפור הופסק');
}
function hqUi() {
  const b = $('eHq'), mine = job && job.p === cur, pc = job ? Math.round(job.frac * 100) : 0, left = job?.left > 3 ? `, עוד כ־${Math.ceil(job.left)} שניות` : '';
  b.style.setProperty('--p', mine ? pc + '%' : '0%'); b.setAttribute('aria-pressed', !!(cur?.hq && cur.master) && !mine);
  b.textContent = mine ? `משפר איכות ${pc}%${left}` : cur?.master ? (cur.hq ? 'איכות משופרת: פועל' : 'איכות משופרת: כבוי') : 'שיפור איכות';
  $('hqBar').hidden = !job; $('hqText').textContent = job ? `משפר תמונה ${job.n || 1} מתוך ${job.of || 1}, ${pc}%${left}` : ''; $('hqBar').style.setProperty('--p', pc + '%');
}
$('eHq').onclick = async () => {
  if (job?.p === cur) { job.stop = true; return; }
  if (!cur.master) return enhance([cur]);
  const p = cur; await flush(); p.hq = !p.hq; const im = await load(p, 1600); await makeThumb(p, im); im.free(); await put(p); draw(); if (cur === p && ed.open) openEditor(p.id);
};
$('hqAll').onclick = () => enhance([...visible()]); $('hqStop').onclick = () => { if (job) job.stop = true; };

/* ---------- הורדה ושיתוף ---------- */
const outName = p => p.name.replace(/\.[^.]+$/, '').replace(/[\\/:*?"<>|]/g, '-') + '-frame.jpg';
async function saveFile(filename, data) {
  if (inClaude) {
    const d = await claude.use('downloads'); if (!d) { toast('אי אפשר להוריד מהתצוגה הזאת. כדאי לפתוח את הדף בדפדפן.'); return false; }
    try { await d.save({ filename, data }); return true; }
    catch (e) { if (e.code !== 'declined') toast(e.code === 'host_unavailable' ? 'האפליקציה הזאת לא יכולה לשמור קבצים. כדאי לפתוח את הדף בדפדפן.' : 'ההורדה לא הצליחה. אפשר לנסות שוב.'); return false; }
  }
  const a = document.createElement('a'); a.href = URL.createObjectURL(data); a.download = filename; a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60000); return true;
}
const CRC = Uint32Array.from({ length: 256 }, (_, n) => { for (let k = 0; k < 8; k++) n = n & 1 ? 0xEDB88320 ^ (n >>> 1) : n >>> 1; return n >>> 0; });
function crc(u) { let c = ~0; for (let i = 0; i < u.length; i++) c = CRC[(c ^ u[i]) & 255] ^ (c >>> 8); return ~c >>> 0; }
async function zipAll(list) {   // ZIP בלי דחיסה: JPEG כבר דחוס
  const parts = [], dir = [], used = new Set(); let off = 0, n = 0, failed = 0;
  for (const p of list) {
    toast(`מכין תמונה ${++n} מתוך ${list.length}`, { progress: n / list.length, stay: true }); await nextFrame();
    let blob; try { blob = await renderFull(p); } catch { failed++; continue; }
    let nm = outName(p), i = 2; while (used.has(nm)) nm = outName(p).replace('.jpg', `-${i++}.jpg`); used.add(nm);
    const name = new TextEncoder().encode(nm), sum = crc(new Uint8Array(await blob.arrayBuffer()));
    const common = [0x0800, 0, 0, 0x21]; // UTF-8, ללא דחיסה, תאריך ריק תקין
    const head = (sig, central) => { const b = new DataView(new ArrayBuffer(central ? 46 : 30)); let o = 0; const u16 = v => { b.setUint16(o, v, true); o += 2; }, u32 = v => { b.setUint32(o, v, true); o += 4; };
      u32(sig); if (central) u16(20); u16(20); common.forEach(u16); u32(sum); u32(blob.size); u32(blob.size); u16(name.length); u16(0); if (central) { u16(0); u16(0); u16(0); u32(0); u32(off); } return b; };
    dir.push(head(0x02014b50, true), name); parts.push(head(0x04034b50), name, blob); off += 30 + name.length + blob.size;
  }
  const size = dir.reduce((s, x) => s + x.byteLength, 0), end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true); end.setUint16(8, used.size, true); end.setUint16(10, used.size, true); end.setUint32(12, size, true); end.setUint32(16, off, true);
  return { blob: new Blob([...parts, ...dir, end], { type: 'application/zip' }), failed, count: used.size };
}

/* ---------- ספרייה ---------- */
const visible = () => fav ? photos.filter(p => p.fav) : photos;
const star = '<svg><use href="#i-star"/></svg>';
function draw() {
  const list = visible(), g = $('grid');
  $('navCount').hidden = !photos.length; $('navCount').textContent = photos.length;
  g.replaceChildren(...(fav ? [] : waiting).map(w => { const d = document.createElement('div'); d.className = 'cell wait'; d.style.setProperty('--a', w.a); return d; }), ...list.map(p => {
    const d = document.createElement('div'); d.className = 'cell'; d.style.setProperty('--a', p.a);
    const b = document.createElement('button'), im = new Image(); im.src = thumbUrl(p); im.loading = 'lazy'; im.alt = p.name; b.append(im); b.onclick = () => openEditor(p.id);
    const s = document.createElement('button'); s.className = 'ic'; s.innerHTML = star; s.setAttribute('aria-label', 'מועדפת'); s.setAttribute('aria-pressed', p.fav);
    s.onclick = () => { p.fav = !p.fav; put(p); if (fav) draw(); else s.setAttribute('aria-pressed', p.fav); };
    d.append(b, s); return d;
  }));
  const none = !list.length && !(waiting.length && !fav); $('empty').hidden = !none;
  $('emptyT').textContent = fav && photos.length ? 'עוד אין מועדפות' : 'האולם ריק';
  $('emptyP').textContent = fav && photos.length ? 'לחיצה על הכוכב בפינת תמונה תוסיף אותה לכאן.' : 'בוחרים תמונה אחת או הרבה יחד, וכל אחת נערכת לבד. אפשר גם לגרור לכאן.';
  $('play').disabled = $('zip').disabled = !list.length; $('hqAll').disabled = !!job || !list.some(p => !p.master); hqUi();
  const mb = photos.reduce((s, p) => s + p.file.size + p.thumb.size + (p.master?.size || 0), 0) / 1e6;
  $('store').textContent = photos.length ? `הספרייה שמורה רק בדפדפן הזה (${mb < 1 ? 'פחות מ־1' : Math.round(mb)} מגה־בייט). ניקוי נתוני הדפדפן מוחק אותה, אז כדאי להוריד את מה שחשוב.` : '';
}
const setFav = v => { fav = v; $('fAll').setAttribute('aria-pressed', !v); $('fFav').setAttribute('aria-pressed', v); draw(); };
$('fAll').onclick = () => setFav(false); $('fFav').onclick = () => setFav(true);
$('zip').onclick = async () => {
  const list = visible(); $('zip').disabled = true;
  try { const z = await zipAll(list); if (!z.count) toast('לא הצלחנו להכין את התמונות'); else if (await saveFile('frame-photos.zip', z.blob)) toast(z.failed ? `${z.count} תמונות ירדו, ${z.failed} נכשלו` : `${z.count} תמונות בקובץ אחד`); else $('toast').hidden ||= $('toast').textContent.includes('מכין'); }
  finally { $('zip').disabled = !visible().length; }
};

/* ---------- עורך ---------- */
let cur, img, token = 0, dirty = false, raf;
const ed = $('editor'), eCv = $('eCv');
async function openEditor(id) {
  const p = photos.find(x => x.id === id); if (!p) return;
  await flush(); const my = ++token; img?.free(); img = null; cur = p;
  if (!ed.open) ed.showModal();
  sync(); eCv.getContext('2d').clearRect(0, 0, eCv.width, eCv.height);
  try {
    const im = await load(p, Math.min(2560, Math.max(1600, Math.max(innerWidth, innerHeight) * devicePixelRatio)), true);
    if (my !== token) return im.free(); img = im; paint();
    for (const b of $('eLooks').children) Engine.render(img, { ...optsOf(p), look: b.dataset.k, ratio: 0, max: 240 }, b.firstChild);
  } catch { if (my === token) toast('לא הצלחנו לפתוח את התמונה'); }
}
$('eLooks').append(...LK.map(k => { const b = document.createElement('button'); b.dataset.k = k; b.append(document.createElement('canvas'), LOOKS[k].name); b.onclick = () => change({ look: k }); return b; }));
$('ratios').append(...RATIOS.map(([v, n]) => { const b = document.createElement('button'); b.textContent = n; b.dataset.v = v; b.onclick = () => change({ ratio: v, pos: null }); return b; }));
function sync() {
  const p = cur, list = visible(), i = list.indexOf(p);
  $('eInfo').textContent = p.look === p.auto ? `אוטומטי: ${LOOKS[p.look].name}` : LOOKS[p.look].name;
  for (const b of $('eLooks').children) b.setAttribute('aria-pressed', b.dataset.k === p.look);
  for (const b of $('ratios').children) b.setAttribute('aria-pressed', +b.dataset.v === p.ratio);
  for (const [k, o] of [['amount', 'oAmount'], ['light', 'oLight'], ['warm', 'oWarm']]) { const v = Math.round(p[k] * 100); $(k).value = v; $(o).textContent = k !== 'amount' && v > 0 ? '+' + v : v; }
  $('eFav').setAttribute('aria-pressed', p.fav); $('ePrev').hidden = i <= 0; $('eNext').hidden = i < 0 || i >= list.length - 1;
  hqUi(); $('stage').classList.toggle('crop', !!p.ratio);
}
function paint(orig) {
  if (!img) return;
  try { Engine.render(img, orig ? { ...optsOf(cur), amount: 0 } : optsOf(cur), eCv); }
  catch { openEditor(cur.id); }   // המכשיר שחרר את המעבד הגרפי: טוענים מחדש
}
function change(o) { Object.assign(cur, o); dirty = true; sync(); cancelAnimationFrame(raf); raf = requestAnimationFrame(() => paint()); }
async function flush() { if (!dirty || !img || !cur) return; dirty = false; const p = cur; await makeThumb(p, img); await put(p); draw(); }
$('amount').oninput = e => change({ amount: e.target.value / 100 });
$('light').oninput = e => change({ light: e.target.value / 100 });
$('warm').oninput = e => change({ warm: e.target.value / 100 });
for (const k of ['amount', 'light', 'warm']) $(k).onchange = () => flush();
$('reset').onclick = () => change({ look: cur.auto, amount: 1, light: 0, warm: 0, ratio: 0, pos: null });
$('eFav').onclick = () => { cur.fav = !cur.fav; $('eFav').setAttribute('aria-pressed', cur.fav); put(cur); draw(); };
const step = d => { const l = visible(), n = l[l.indexOf(cur) + d]; if (n) openEditor(n.id); };
$('ePrev').onclick = () => step(-1); $('eNext').onclick = () => step(1);
$('eClose').onclick = () => ed.close();
ed.addEventListener('close', async () => { document.body.append($('toast')); await flush(); if (!ed.open) { token++; img?.free(); img = null; } });
const hold = on => { $('eHold').classList.toggle('on', on); paint(on); };
$('eHold').onpointerdown = e => { e.target.setPointerCapture(e.pointerId); hold(true); };
$('eHold').onpointerup = $('eHold').onpointercancel = () => hold(false);
$('eHold').oncontextmenu = e => e.preventDefault();
$('eHold').onkeydown = e => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); if (!e.repeat) hold(true); } }; $('eHold').onkeyup = $('eHold').onblur = () => hold(false);
ed.onkeydown = e => { if (e.target.type === 'range') return; if (e.key === 'ArrowLeft') step(1); if (e.key === 'ArrowRight') step(-1); };
let drag;
eCv.onpointerdown = e => { if (!cur?.ratio || !img) return; const r = Engine.cropRect(img.w, img.h, cur.ratio, cur.pos, img.stats.focus); drag = { x: e.clientX, y: e.clientY, r, b: eCv.getBoundingClientRect() }; eCv.setPointerCapture(e.pointerId); };
eCv.onpointermove = e => { if (!drag) return; const { r, b } = drag, f = (at, size, d, px) => size > .999 ? .5 : Math.min(1, Math.max(0, (at - d / px * size) / (1 - size))); change({ pos: [f(r[0], r[2], e.clientX - drag.x, b.width), f(r[1], r[3], e.clientY - drag.y, b.height)] }); };
eCv.onpointerup = eCv.onpointercancel = () => { drag = null; flush(); };
$('eSave').onclick = async () => {
  const p = cur; $('eSave').disabled = true; toast('מכין באיכות מלאה', { progress: .5, stay: true });
  try { await nextFrame(); const b = await renderFull(p); $('toast').hidden = true; if (await saveFile(outName(p), b)) toast('התמונה נשמרה'); }
  catch { toast('הכנת הקובץ נכשלה. אפשר לנסות שוב.'); } finally { $('eSave').disabled = false; }
};
$('eShare').hidden = inClaude || !navigator.canShare?.({ files: [new File(['x'], 'x.jpg', { type: 'image/jpeg' })] });
$('eShare').onclick = async () => { try { const f = new File([await renderFull(cur)], outName(cur), { type: 'image/jpeg' }); await navigator.share({ files: [f] }); } catch (e) { if (e.name !== 'AbortError') toast('השיתוף לא הצליח. אפשר להוריד ולשתף מהגלריה.'); } };
$('eDel').onclick = async () => {
  const p = cur, i = photos.indexOf(p); dirty = false; photos.splice(i, 1); ed.close(); draw();
  await store('readwrite', s => s.delete(p.id)).catch(() => {});
  toast('התמונה נמחקה', { undo: () => { photos.splice(i, 0, p); put(p); draw(); } });
};

/* ---------- הקרנה ---------- */
let sList, sI, sT, sTok = 0;
async function slide(d) {
  clearTimeout(sT); const my = ++sTok; sI = (sI + d + sList.length) % sList.length; const p = sList[sI], cv = $('sCv');
  try {
    const im = await load(p, 2560); if (my !== sTok || !$('show').open) return im.free();
    cv.classList.remove('in'); Engine.render(im, optsOf(p), cv); im.free(); void cv.offsetWidth; cv.classList.add('in');
  } catch {}
  if (sList.length > 1 && motion) sT = setTimeout(() => slide(1), 4500);
}
$('play').onclick = () => { sList = [...visible()]; sI = 0; $('show').showModal(); $('show').requestFullscreen?.().catch(() => {}); slide(0); };
$('sNext').onclick = () => slide(1); $('sPrev').onclick = () => slide(-1); $('sClose').onclick = () => $('show').close();
$('show').onkeydown = e => { if (e.key === 'ArrowLeft') slide(1); if (e.key === 'ArrowRight') slide(-1); };
$('show').onclose = () => { clearTimeout(sT); sTok++; if (document.fullscreenElement) document.exitFullscreen(); };

/* ---------- ניווט, בחירה וגרירה ---------- */
let was;
function route() {
  const lib = location.hash === '#library'; $('home').hidden = lib; $('library').hidden = !lib;
  if (lib) draw(); if (was !== lib) scrollTo({ top: 0, behavior: 'instant' }); was = lib;
}
addEventListener('hashchange', route);
$('file').onchange = e => { const f = [...e.target.files]; e.target.value = ''; add(f); };
let depth = 0; const hasFiles = e => [...(e.dataTransfer?.types || [])].includes('Files');
addEventListener('dragenter', e => { if (hasFiles(e)) { depth++; $('drop').hidden = false; } });
addEventListener('dragleave', e => { if (hasFiles(e) && --depth <= 0) { depth = 0; $('drop').hidden = true; } });
addEventListener('dragover', e => { if (hasFiles(e)) e.preventDefault(); });
addEventListener('drop', e => { if (!hasFiles(e)) return; e.preventDefault(); depth = 0; $('drop').hidden = true; add(e.dataTransfer.files); });
addEventListener('paste', e => { if (e.clipboardData?.files.length) add(e.clipboardData.files); });

/* ---------- דף הנחיתה: המנוע האמיתי על תמונות הדוגמה ---------- */
const SAMPLES = [['castle', 'טירה'], ['street', 'רחוב'], ['sea', 'ים'], ['forest', 'יער'], ['berries', 'פטל']];
const screen = $('screen'), setX = v => screen.style.setProperty('--x', v + '%');
$('wipe').oninput = e => setX(e.target.value);
$('samples').append(...SAMPLES.map(([k, n], i) => { const b = document.createElement('button'), im = new Image(); im.src = `img/${k}-s.jpg`; im.alt = n; b.append(im); b.setAttribute('aria-pressed', !i); b.onclick = () => sample(k, n); b.dataset.k = k; return b; }));
let sampTok = 0;
async function sample(k, n) {
  const my = ++sampTok, path = `img/${k}.jpg`;
  for (const b of $('samples').children) b.setAttribute('aria-pressed', b.dataset.k === k);
  const c = await Engine.decode(await (await fetch(path)).blob(), 2400); if (my !== sampTok) return;
  const im = Engine.load(c); $('heroImg').src = path; $('heroImg').alt = n + ', לפני העריכה'; Engine.render(im, { ratio: 0 }, $('heroCv')); screen.classList.add('on');
  return im;
}
async function landing() {
  const im = await sample('castle', 'טירה עם שביל רחב ושמיים מעוננים'); if (!im) return;
  const E = LOOKS.epic, off = { con: 0, sat: 0, vib: 0, teal: 0, sh: [0, 0, 0], hi: [0, 0, 0], lift: 0, bloom: 0, vig: 0, grain: 0, warm: 0, detail: 1, sharp: 0 };
  const depthOff = { bloom: 0, vig: 0, grain: 0, detail: 1, sharp: 0 };
  $('strip').append(...[{ amount: 0 }, { only: { ...off, con: E.con * .6 } }, { only: depthOff }, {}].map((o, i) => {
    const d = document.createElement('div'), cv = Engine.render(im, { look: 'epic', max: 1400, ...o }); cv.style.right = `calc(${-i * 100}% - ${i * 4}px)`; d.append(cv); return d;
  }));
  $('reel').append(...LK.map(k => { const f = document.createElement('figure'), cap = document.createElement('figcaption'), b = document.createElement('b'); b.textContent = LOOKS[k].name; cap.append(b, LOOKS[k].note); f.append(Engine.render(im, { look: k, max: 900 }), cap); return f; }));
  im.free();
}
$('reel').onkeydown = e => { const d = { ArrowLeft: -1, ArrowRight: 1 }[e.key]; if (d) { e.preventDefault(); $('reel').scrollBy({ left: d * 400, behavior: motion ? 'smooth' : 'instant' }); } };

route();
store('readonly', s => s.getAll()).then(r => { const ids = new Set(photos.map(p => p.id)); photos = [...photos, ...r.filter(p => !ids.has(p.id)).sort((a, b) => b.date - a.date)]; draw();
  // תמונות שנשמרו לפני שיפור המנוע: מרעננים להן את התצוגה ברקע
  for (const p of photos.filter(p => p.v !== 2)) queue = queue.then(async () => { try { const im = await load(p, 1600); await makeThumb(p, im); im.free(); await put(p); draw(); } catch {} });
}).catch(() => draw());
if (Engine.init()) landing().catch(e => console.warn('landing', e));
if (!inClaude && 'serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});
}
