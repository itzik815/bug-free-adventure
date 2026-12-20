import { FrameSample, frameInterest, frameQuality } from '../analysis/score';
import { Grade, ReelStyle, STYLES } from './styles';

/**
 * The "editor": decides which seconds of which videos go into a reel, in what order.
 * Output is a Storyboard that the native renderer executes as-is.
 */

export interface ClipInput {
  mediaId: string;
  uri: string;
  takenAt: number;
  durationMs: number;
  /** Per-frame analysis; null if the video wasn't analyzed yet. */
  samples: FrameSample[] | null;
}

export interface Segment {
  mediaId: string;
  uri: string;
  startMs: number;
  endMs: number;
}

export interface Storyboard {
  style: ReelStyle;
  segments: Segment[];
  totalMs: number;
  grade: Grade;
  title: string;
  subtitle: string;
}

export interface StoryboardOptions {
  title: string;
  subtitle: string;
  /** Segments of earlier reels of the same event; overlapping candidates are avoided. */
  avoid?: Segment[];
  /** Beat times (ms) of a music track; segment cuts snap to them when given. */
  beatsMs?: number[];
  /** Override the style's target length. */
  targetMs?: number;
}

interface Candidate extends Segment {
  score: number;
  takenAt: number;
}

const UNANALYZED_SCORE = 0.2;

/** All reasonable windows of one clip, each scored by its frames. */
export function candidatesFor(clip: ClipInput, segmentMs: number, minMs: number): Candidate[] {
  if (clip.durationMs < minMs) return [];
  const len = Math.min(segmentMs, clip.durationMs);
  const base = { mediaId: clip.mediaId, uri: clip.uri, takenAt: clip.takenAt };

  if (!clip.samples || clip.samples.length === 0) {
    // Not analyzed: take the middle, with a low score so analyzed clips win.
    const start = Math.max(0, Math.round((clip.durationMs - len) / 2));
    return [{ ...base, startMs: start, endMs: start + len, score: UNANALYZED_SCORE }];
  }

  const out: Candidate[] = [];
  for (const s of clip.samples) {
    const start = Math.round(Math.min(Math.max(0, s.t - len / 2), clip.durationMs - len));
    const end = start + len;
    const inside = clip.samples.filter((x) => x.t >= start && x.t <= end);
    const frames = inside.length ? inside : [s];
    const interest = frames.reduce((a, f) => a + frameInterest(f), 0) / frames.length;
    const worstQuality = Math.min(...frames.map(frameQuality));
    const score = worstQuality < 0.2 ? interest * 0.4 : interest; // a blurry/dark second spoils the window
    out.push({ ...base, startMs: start, endMs: end, score });
  }
  return out;
}

function overlapMs(a: Segment, b: Segment): number {
  if (a.mediaId !== b.mediaId) return 0;
  return Math.max(0, Math.min(a.endMs, b.endMs) - Math.max(a.startMs, b.startMs));
}

/** Snaps the running cut points to the nearest beat, keeping each segment within its clip. */
export function snapToBeats(segments: Segment[], beatsMs: number[], minMs: number): Segment[] {
  if (!beatsMs.length) return segments;
  const out: Segment[] = [];
  let t = 0;
  for (const s of segments) {
    const len = s.endMs - s.startMs;
    const target = t + len;
    let best = target;
    let bestDist = Infinity;
    for (const b of beatsMs) {
      if (b <= t) continue;
      const d = Math.abs(b - target);
      if (d < bestDist) {
        bestDist = d;
        best = b;
      }
    }
    let newLen = Math.round(best - t);
    // Can't grow past the available footage we picked; can't shrink below the minimum.
    if (newLen > len) newLen = len;
    if (newLen < minMs) newLen = len;
    out.push({ ...s, endMs: s.startMs + newLen });
    t += newLen;
  }
  return out;
}

export function buildStoryboard(clips: ClipInput[], style: ReelStyle, opts: StoryboardOptions): Storyboard {
  const spec = STYLES[style];
  const target = opts.targetMs ?? spec.targetMs;
  const avoid = opts.avoid ?? [];

  const all = clips
    .flatMap((c) => candidatesFor(c, spec.segmentMs, spec.minSegmentMs))
    .filter((c) => !avoid.some((a) => overlapMs(c, a) > (c.endMs - c.startMs) * 0.25))
    .sort((a, b) => b.score - a.score || a.takenAt - b.takenAt || a.startMs - b.startMs);

  const chosen: Candidate[] = [];
  const perVideo = new Map<string, number>();
  let total = 0;

  const fits = (c: Candidate) =>
    (perVideo.get(c.mediaId) ?? 0) < spec.maxPerVideo &&
    // keep segments from the same video apart, so they don't look repeated
    !chosen.some((x) => x.mediaId === c.mediaId && overlapMs(x, { ...c, startMs: c.startMs - spec.segmentMs / 2, endMs: c.endMs + spec.segmentMs / 2 }) > 0);

  const take = (c: Candidate) => {
    chosen.push(c);
    perVideo.set(c.mediaId, (perVideo.get(c.mediaId) ?? 0) + 1);
    total += c.endMs - c.startMs;
  };

  // Pass 1: the best window of as many different videos as fit — variety first.
  const seen = new Set<string>();
  for (const c of all) {
    if (total >= target) break;
    if (seen.has(c.mediaId)) continue;
    seen.add(c.mediaId);
    take(c);
  }
  // Pass 2: fill up with the next-best windows.
  for (const c of all) {
    if (total >= target) break;
    if (chosen.includes(c) || !fits(c)) continue;
    take(c);
  }

  // Tell the story in the order it happened.
  let segments: Segment[] = chosen
    .sort((a, b) => a.takenAt - b.takenAt || a.startMs - b.startMs)
    .map(({ mediaId, uri, startMs, endMs }) => ({ mediaId, uri, startMs, endMs }));

  if (opts.beatsMs?.length) segments = snapToBeats(segments, opts.beatsMs, spec.minSegmentMs);

  return {
    style,
    segments,
    totalMs: segments.reduce((a, s) => a + s.endMs - s.startMs, 0),
    grade: spec.grade,
    title: opts.title,
    subtitle: opts.subtitle,
  };
}
