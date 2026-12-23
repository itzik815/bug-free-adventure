// Every sound is synthesised, so there are no audio files to load.
let ac, out, noise, muted = false;

export function unlock() {
  if (!ac) {
    ac = new (window.AudioContext || window.webkitAudioContext)();
    out = ac.createDynamicsCompressor();
    out.connect(ac.destination);
    noise = ac.createBuffer(1, ac.sampleRate, ac.sampleRate);
    const d = noise.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  }
  if (ac.state !== 'running') ac.resume();
}
export function mute(m) { muted = m; }

function hiss({ at = 0, len, vol, freq, to = freq, q = 0.7, type = 'lowpass' }) {
  const t = ac.currentTime + at, s = ac.createBufferSource(), f = ac.createBiquadFilter(), g = ac.createGain();
  s.buffer = noise; f.type = type; f.Q.value = q;
  f.frequency.setValueAtTime(freq, t); f.frequency.exponentialRampToValueAtTime(to, t + len);
  g.gain.setValueAtTime(vol, t); g.gain.exponentialRampToValueAtTime(0.001, t + len);
  s.connect(f).connect(g).connect(out);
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
const click = (at, freq = 2400, vol = 0.35) => hiss({ at, len: 0.045, vol, freq, q: 3, type: 'bandpass' });

const sounds = {
  pistol() { hiss({ len: 0.2, vol: 0.9, freq: 5200, to: 500 }); tone({ len: 0.13, vol: 0.8, freq: 190, to: 48 }); click(0.09, 3200, 0.15); },
  rifle() { hiss({ len: 0.13, vol: 0.75, freq: 6500, to: 700 }); tone({ len: 0.09, vol: 0.7, freq: 150, to: 50 }); },
  sniper() { hiss({ len: 0.7, vol: 1, freq: 4200, to: 160 }); tone({ len: 0.35, vol: 1, freq: 130, to: 30 }); click(0.55, 1700); click(0.72, 2300); },
  empty() { click(0, 2000, 0.4); },
  reload(len) { click(0.1, 1500, 0.5); click(len * 0.6, 1100, 0.6); click(len * 0.85, 2300, 0.6); click(len * 0.9, 1800, 0.5); },
  hit() { tone({ len: 0.07, vol: 0.35, freq: 1500, to: 1100, type: 'triangle' }); },
  head() { tone({ len: 0.1, vol: 0.4, freq: 2300, to: 1900, type: 'triangle' }); tone({ at: 0.06, len: 0.12, vol: 0.3, freq: 3000, type: 'triangle' }); },
  hurt() { hiss({ len: 0.16, vol: 0.7, freq: 700, to: 120 }); tone({ len: 0.18, vol: 0.6, freq: 110, to: 55 }); },
  kill() { [660, 880, 1320].forEach((f, i) => tone({ at: i * 0.08, len: 0.2, vol: 0.3, freq: f, type: 'triangle' })); },
  down() { tone({ len: 0.8, vol: 0.5, freq: 330, to: 60, type: 'sawtooth' }); },
  back() { tone({ len: 0.3, vol: 0.3, freq: 330, to: 880, type: 'triangle' }); },
  ammo() { click(0, 1300, 0.5); tone({ at: 0.05, len: 0.15, vol: 0.25, freq: 990, type: 'triangle' }); },
  beep() { tone({ len: 0.1, vol: 0.3, freq: 700, type: 'square' }); },
  go() { tone({ len: 0.5, vol: 0.35, freq: 1400, type: 'square' }); },
};
export function play(name, arg) { if (ac?.state === 'running' && !muted) sounds[name]?.(arg); }
