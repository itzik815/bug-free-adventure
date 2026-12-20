import type { Segment } from '../storyboard/storyboard';

/** Share (0..1) of `a`'s footage that also appears in `b`. */
export function footageOverlap(a: Segment[], b: Segment[]): number {
  const total = a.reduce((s, x) => s + (x.endMs - x.startMs), 0);
  if (total === 0) return 0;
  let shared = 0;
  for (const x of a) {
    for (const y of b) {
      if (x.mediaId !== y.mediaId) continue;
      shared += Math.max(0, Math.min(x.endMs, y.endMs) - Math.max(x.startMs, y.startMs));
    }
  }
  return Math.min(1, shared / total);
}

/** A new reel is a near-duplicate if most of its footage was already used in one earlier reel. */
export const DUPLICATE_THRESHOLD = 0.4;

export function isNearDuplicate(candidate: Segment[], previous: Segment[][]): boolean {
  return previous.some((p) => footageOverlap(candidate, p) > DUPLICATE_THRESHOLD);
}
