// Shots and reloads are real recordings (see CREDITS.txt). Small interface sounds are synthesised.
const FILES = { rifle: 4, pistol: 3, sniper: 3, magout: 0, magin: 0, bolt: 0, clack: 0, slide: 0 };
let ac, out, room, noise, muted = false;
const clips = {};

export function unlock() {
  if (!ac) {
    ac = new (window.AudioContext || window.webkitAudioContext)({ latencyHint: 'interactive' });
    out = ac.createDynamicsCompressor(); out.threshold.value = -10; out.ratio.value = 6; out.attack.value = 0.001; out.release.value = 0.12;
    out.connect(ac.destination);
    noise = ac.createBuffer(1, ac.sampleRate, ac.sampleRate);
    const d = noise.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
    // The recordings were made outdoors. A short, dense echo puts them inside a room.
    room = ac.createConvolver();
    const n = ac.sampleRate * 0.45 | 0, ir = ac.createBuffer(2, n, ac.sampleRate);
    for (let c = 0; c < 2; c++) { const x = ir.getChannelData(c); let low = 0; for (let i = 0; i < n; i++) { low += ((Math.random() * 2 - 1) - low) * (0.75 - 0.55 * i / n); x[i] = i < ac.sampleRate * 0.006 ? 0 : low * Math.exp(-i / n * 6.5); } }
    room.buffer = ir;
    const wet = ac.createGain(); wet.gain.value = 0.35; room.connect(wet).connect(out);
    for (const [name, count] of Object.entries(FILES)) for (let i = 0; i < (count || 1); i++) fetch(new URL(`./sounds/${name}${count ? i : ''}.mp3`, import.meta.url))
      .then(r => r.arrayBuffer()).then(b => ac.decodeAudioData(b)).then(b => {
        // Some browsers leave silence in front of an mp3. Skip it, or every shot would sound late.
        const x = b.getChannelData(0); let k = 0; while (k < x.length && Math.abs(x[k]) < 0.03) k++;
        (clips[name] ||= []).push({ b, from: Math.max(0, k / b.sampleRate - 0.002) });
      }).catch(e => console.error('sound', name, e));
  }
  if (ac.state !== 'running') ac.resume();
}
export function mute(m) { muted = m; }

let lastClip = null;
function clip(name, { at = 0, vol = 1, rate = 1 } = {}) {
  const list = clips[name];
  if (!list?.length) return false;
  // Never the same recording twice in a row, and never at quite the same pitch.
  let c = list[Math.random() * list.length | 0]; if (c === lastClip && list.length > 1) c = list[(list.indexOf(c) + 1) % list.length]; lastClip = c;
  const s = ac.createBufferSource(), g = ac.createGain();
  s.buffer = c.b; s.playbackRate.value = rate * (0.97 + Math.random() * 0.06); g.gain.value = vol * (0.92 + Math.random() * 0.08);
  s.connect(g); g.connect(out); g.connect(room);
  s.start(ac.currentTime + at, c.from);
  return true;
}
function hiss({ at = 0, len, vol, freq, to = freq, q = 0.7, type = 'lowpass' }) {
  const t = ac.currentTime + at, s = ac.createBufferSource(), f = ac.createBiquadFilter(), g = ac.createGain();
  s.buffer = noise; f.type = type; f.Q.value = q;
  f.frequency.setValueAtTime(freq, t); f.frequency.exponentialRampToValueAtTime(to, t + len);
  g.gain.setValueAtTime(vol, t); g.gain.exponentialRampToValueAtTime(0.001, t + len);
  s.connect(f).connect(g).connect(out); g.connect(room);
  s.start(t, Math.random() * 0.5, len);
}
function tone({ at = 0, len, vol, freq, to = freq, type = 'sine' }) {
  const t = ac.currentTime + at, o = ac.createOscillator(), g = ac.createGain();
  o.type = type;
  o.frequency.setValueAtTime(freq, t); o.frequency.exponentialRampToValueAtTime(to, t + len);
  g.gain.setValueAtTime(vol, t); g.gain.exponentialRampToValueAtTime(0.001, t + len);
  o.connect(g).connect(out);
  o.start(t); o.stop(t + len);
}
/** An empty case bouncing on a hard floor. */
function casing(at, low = 1) {
  let gap = 0.13, vol = 0.07;
  for (let i = 0; i < 4; i++) {
    for (const f of [3150, 4870, 7240]) tone({ at, len: 0.05 + Math.random() * 0.05, vol: vol * Math.random(), freq: f * low * (0.95 + Math.random() * 0.1) });
    at += gap * (0.8 + Math.random() * 0.4); gap *= 0.6; vol *= 0.6;
  }
}
const click = (at, freq = 2400, vol = 0.35) => hiss({ at, len: 0.045, vol, freq, q: 3, type: 'bandpass' });

const sounds = {
  pistol() { clip('pistol'); casing(0.5 + Math.random() * 0.15, 1.1); },
  rifle() { clip('rifle', { vol: 0.9 }); if (Math.random() < 0.6) casing(0.5 + Math.random() * 0.2); },
  sniper() { clip('sniper'); clip('slide', { at: 0.5, vol: 0.55 }); clip('clack', { at: 0.86, vol: 0.55 }); casing(1.2, 0.75); },
  empty() { click(0, 2000, 0.5); click(0.03, 1200, 0.3); },
  reload({ weapon, len, empty }) {
    if (weapon === 'sniper') { clip('slide', { at: len * 0.16, vol: 0.6, rate: 0.85 }); clip('magin', { at: len * 0.5, vol: 0.6 }); clip('clack', { at: len * 0.74, vol: 0.7, rate: 0.88 }); return; }
    const rate = weapon === 'pistol' ? 1.12 : 1;
    clip('magout', { at: len * 0.2, vol: 0.6, rate }); clip('magin', { at: len * 0.56, vol: 0.75, rate });
    if (empty) clip(weapon === 'pistol' ? 'clack' : 'bolt', { at: len * 0.8, vol: 0.75, rate });
  },
  hit() { tone({ len: 0.05, vol: 0.28, freq: 1500, to: 1100, type: 'triangle' }); hiss({ len: 0.06, vol: 0.35, freq: 900, to: 200 }); },
  head() { tone({ len: 0.22, vol: 0.28, freq: 2650, to: 2500, type: 'triangle' }); tone({ len: 0.3, vol: 0.14, freq: 4120 }); hiss({ len: 0.05, vol: 0.4, freq: 1800, to: 300 }); },
  hurt() { hiss({ len: 0.2, vol: 1, freq: 620, to: 70 }); tone({ len: 0.22, vol: 0.9, freq: 95, to: 38 }); },
  heart() { tone({ len: 0.14, vol: 0.9, freq: 62, to: 38 }); tone({ at: 0.24, len: 0.16, vol: 0.6, freq: 55, to: 34 }); },
  kill() { [660, 880, 1320].forEach((f, i) => tone({ at: i * 0.08, len: 0.2, vol: 0.25, freq: f, type: 'triangle' })); },
  down() { tone({ len: 1.1, vol: 0.7, freq: 180, to: 32 }); hiss({ len: 0.9, vol: 0.5, freq: 900, to: 60 }); },
  back() { tone({ len: 0.3, vol: 0.3, freq: 330, to: 880, type: 'triangle' }); },
  ammo() { clip('magin', { vol: 0.6, rate: 1.1 }); },
  beep() { tone({ len: 0.1, vol: 0.3, freq: 700, type: 'square' }); },
  go() { tone({ len: 0.5, vol: 0.35, freq: 1400, type: 'square' }); },
};
export function play(name, arg) { if (ac?.state === 'running' && !muted) sounds[name]?.(arg); }
export const ready = () => Object.keys(clips).length;
