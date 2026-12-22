// שיפור איכות: רשת Real-ESRGAN (realesr-general-x4v3) שרצה על המעבד הגרפי דרך TensorFlow.js.
// הספרייה והמשקלים (כ-3 מגה) נטענים רק בשימוש הראשון.
const Enhance = (() => {
  let net;
  const script = src => new Promise((ok, no) => { const s = document.createElement('script'); s.src = src; s.onload = ok; s.onerror = () => no(new Error('load ' + src)); document.head.append(s); });
  const get = () => net ??= start().catch(e => { net = null; throw e; });
  async function start() {
    if (!window.tf?.webgl) { await script('vendor/tf-core.min.js'); await script('vendor/tf-backend-webgl.min.js'); }
    // חצי מהזיכרון באותה מהירות, ושחרור טקסטורות כדי שטלפונים לא ייסגרו
    tf.env().set('WEBGL_CONV_IM2COL', false); tf.env().set('WEBGL_EXP_CONV', true); tf.env().set('WEBGL_DELETE_TEXTURE_THRESHOLD', Engine.touch ? 1e8 : 4e8);
    if (!await tf.setBackend('webgl')) throw new Error('no-webgl'); await tf.ready();
    const r = await fetch('model/sr.bin'); if (!r.ok) throw new Error('model ' + r.status);
    const h = new Uint16Array(await r.arrayBuffer()), f = new Float32Array(h.length);
    if (h.length !== 1213296) throw new Error('model size');
    for (let i = 0; i < f.length; i++) { const u = h[i], e = u >> 10 & 31, m = u & 1023; f[i] = (u >> 15 ? -1 : 1) * (e ? 2 ** (e - 15) * (1 + m / 1024) : 2 ** -14 * m / 1024); }
    let o = 0; const T = s => { const k = s.reduce((a, b) => a * b); return tf.tensor(f.subarray(o, o += k), s); };
    const conv = (i, c) => [T([3, 3, i, c]), T([c])], L = [[...conv(3, 64), T([1, 1, 64])]];
    for (let i = 0; i < 32; i++) L.push([...conv(64, 64), T([1, 1, 64])]);
    const [lk, lb] = conv(64, 48);
    return (rgba, w, h) => tf.tidy(() => {
      const x = tf.div(tf.slice(tf.tensor(rgba, [1, h, w, 4], 'int32'), [0, 0, 0, 0], [1, h, w, 3]), 255); let z = x;
      for (const [k, b, p] of L) z = tf.prelu(tf.add(tf.conv2d(z, k, 1, 'same'), b), p);
      z = tf.reshape(tf.add(tf.conv2d(z, lk, 1, 'same'), lb), [h, w, 3, 4, 4]);
      z = tf.reshape(tf.transpose(z, [0, 3, 1, 4, 2]), [1, h * 4, w * 4, 3]);
      return tf.mul(tf.clipByValue(tf.add(z, tf.image.resizeNearestNeighbor(x, [h * 4, w * 4])), 0, 1), 255);
    });
  }

  // tick(חלק שהושלם, שניות שנותרו) מחזיר false כדי לעצור. מחזיר JPEG, או null אם נעצר.
  async function run(blob, tick, cap = Engine.touch ? 1e6 : 2e6) {
    tick(0, 0); const infer = await get(), src = await Engine.decode(blob, 8192), W0 = src.width, H0 = src.height;
    const sc = Math.min(1, Math.sqrt(cap / (W0 * H0))), snap = v => Math.max(16, Math.round(v * sc / 16) * 16), w = snap(W0), h = snap(H0);
    const inp = document.createElement('canvas'); inp.width = w; inp.height = h;
    const ix = inp.getContext('2d', { willReadFrequently: true }); ix.imageSmoothingQuality = 'high'; ix.drawImage(src, 0, 0, w, h);
    // יעד: פי 4, אבל לא מעבר למה שהמכשיר מחזיק. כפולות של 1/16 מונעות תפרים בין אריחים.
    const area = Math.min(Engine.maxArea, 20e6), k = Math.max(1, Math.floor(Math.min(4, Math.sqrt(area / (w * h)), 8000 / Math.max(w, h)) * 16) / 16);
    const out = document.createElement('canvas'); out.width = w * k; out.height = h * k; const ox = out.getContext('2d'); ox.imageSmoothingQuality = 'high';
    const tile = Engine.touch ? 128 : 192, pad = 12, tiles = [], tmp = document.createElement('canvas');
    for (let y = 0; y < h; y += tile) for (let x = 0; x < w; x += tile) tiles.push([x, y]);
    let t0 = 0;
    for (let i = 0; i < tiles.length; i++) {
      const [x, y] = tiles[i], tw = Math.min(tile, w - x), th = Math.min(tile, h - y), x0 = Math.max(0, x - pad), y0 = Math.max(0, y - pad), x1 = Math.min(w, x + tw + pad), y1 = Math.min(h, y + th + pad), a = x1 - x0, b = y1 - y0;
      const t = infer(Int32Array.from(ix.getImageData(x0, y0, a, b).data), a, b), d = await t.data(); t.dispose();
      const im = new ImageData(a * 4, b * 4), q = im.data;
      for (let j = 0, n = a * b * 16; j < n; j++) { q[j * 4] = d[j * 3]; q[j * 4 + 1] = d[j * 3 + 1]; q[j * 4 + 2] = d[j * 3 + 2]; q[j * 4 + 3] = 255; }
      tmp.width = a * 4; tmp.height = b * 4; tmp.getContext('2d').putImageData(im, 0, 0);
      ox.drawImage(tmp, (x - x0) * 4, (y - y0) * 4, tw * 4, th * 4, x * k, y * k, tw * k, th * k);
      if (!i) t0 = performance.now();                            // האריח הראשון כולל הידור, לא נמדד
      const per = i ? (performance.now() - t0) / i / 1000 : 0, left = per * (tiles.length - i - 1);
      if (i === 2 && left > 90 && w * h > 5e5) { src.width = 0; return run(blob, tick, 4.5e5); }   // מכשיר איטי: קלט קטן יותר
      if (tick((i + 1) / tiles.length, left) === false) return null;
      await new Promise(r => setTimeout(r, 0));
    }
    // מקור גדול מהקלט של הרשת מכיל פרטים אמיתיים: מחזירים חצי מהם
    if (sc < .77) { ox.globalAlpha = .5; ox.drawImage(src, 0, 0, out.width, out.height); }
    return Engine.toBlob(out, .95);
  }
  return { run };
})();
