/**
 * Turns raw per-frame measurements from the native analyzer into scores.
 * Kept in TypeScript so the "editor's taste" is tested and easy to tune.
 */

export interface FrameSample {
  /** Position in the video, ms. */
  t: number;
  /** Variance of the Laplacian on a small grayscale frame. Higher = sharper. */
  sharp: number;
  /** Mean luminance 0..1. */
  bright: number;
  /** Mean absolute difference from the previous sample, 0..1. */
  motion: number;
  /** Number of faces detected. */
  faces: number;
  /** Highest smiling probability among faces, 0..1 (0 when no faces). */
  smile: number;
  /** Area of the largest face as a share of the frame, 0..1. */
  faceArea: number;
}

const clamp = (x: number, lo = 0, hi = 1) => Math.min(hi, Math.max(lo, x));

/** 0..1: is this frame technically usable (in focus, not too dark or blown out)? */
export function frameQuality(s: FrameSample): number {
  const sharpN = clamp(Math.log10(s.sharp + 1) / 2.8); // ~630 → 1.0, ~30 → 0.53
  const exposure = s.bright < 0.08 || s.bright > 0.95 ? 0 : clamp(1 - Math.abs(s.bright - 0.5) * 1.6);
  const shake = s.motion > 0.35 ? 0.5 : 1; // very large frame changes are usually camera whip
  // Multiplicative: a blurry or unlit frame is unusable no matter how good the rest is.
  return clamp(sharpN * (0.2 + 0.8 * exposure) * shake);
}

/** 0..1: how likely this moment is worth putting in a reel. */
export function frameInterest(s: FrameSample): number {
  const q = frameQuality(s);
  const people = clamp(Math.min(s.faces, 4) / 4) * 0.25 + clamp(s.faceArea * 4) * 0.1;
  const joy = s.smile * 0.3;
  const action = clamp(s.motion * 5) * 0.15; // some movement is lively; quality() handles whip
  return clamp(q * (0.35 + people + joy + action));
}

export interface VideoScore {
  /** Average technical quality, 0..1. */
  quality: number;
  /** Interest of the best stretch of the video, 0..1. */
  interest: number;
  /** Middle of the best ~3-sample window, ms. */
  bestMomentMs: number;
  /** Share of samples that are usable. */
  usable: number;
  facesMax: number;
  smileMax: number;
}

export function scoreVideo(samples: FrameSample[]): VideoScore | null {
  if (samples.length === 0) return null;
  const q = samples.map(frameQuality);
  const i = samples.map(frameInterest);
  const W = Math.min(3, samples.length);
  let best = 0;
  let bestAt = 0;
  for (let k = 0; k + W <= samples.length; k++) {
    let sum = 0;
    for (let j = k; j < k + W; j++) sum += i[j];
    if (sum > best) {
      best = sum;
      bestAt = k;
    }
  }
  const mid = samples[bestAt + Math.floor(W / 2)];
  return {
    quality: q.reduce((a, b) => a + b, 0) / q.length,
    interest: best / W,
    bestMomentMs: mid.t,
    usable: q.filter((x) => x >= 0.35).length / q.length,
    facesMax: Math.max(...samples.map((s) => s.faces)),
    smileMax: Math.max(...samples.map((s) => s.smile)),
  };
}

/** How many frames to sample: ~1 per second, at least 4, at most 48 (long videos get spread out). */
export function sampleCount(durationMs: number): number {
  const sec = Math.max(1, durationMs / 1000);
  return Math.round(clamp(sec, 4, 48));
}
