import { FrameSample } from '../analysis/score';
import { ClipInput, buildStoryboard, candidatesFor, snapToBeats } from '../storyboard/storyboard';
import { STYLES, STYLE_ORDER } from '../storyboard/styles';
import { footageOverlap, isNearDuplicate } from '../dedup/dedup';

const good = (t: number, o: Partial<FrameSample> = {}): FrameSample => ({ t, sharp: 400, bright: 0.5, motion: 0.05, faces: 0, smile: 0, faceArea: 0, ...o });

function clip(id: string, takenAt: number, durationMs: number, hot?: [number, number]): ClipInput {
  const samples: FrameSample[] = [];
  for (let t = 500; t < durationMs; t += 1000) {
    const isHot = hot && t >= hot[0] && t <= hot[1];
    samples.push(good(t, isHot ? { faces: 3, smile: 0.95, faceArea: 0.12 } : {}));
  }
  return { mediaId: id, uri: `content://v/${id}`, takenAt, durationMs, samples };
}

const T0 = new Date('2023-05-10T17:00').getTime();
const party = [
  clip('1', T0, 20_000, [12_000, 15_000]),
  clip('2', T0 + 600_000, 8_000),
  clip('3', T0 + 1_200_000, 30_000, [3_000, 6_000]),
  clip('4', T0 + 1_800_000, 15_000),
  clip('5', T0 + 2_400_000, 12_000, [9_000, 11_000]),
];

describe('candidatesFor', () => {
  it('centers windows on the smiles', () => {
    const best = candidatesFor(party[0], 3000, 1500).sort((a, b) => b.score - a.score)[0];
    expect(best.startMs).toBeGreaterThanOrEqual(10_500);
    expect(best.endMs).toBeLessThanOrEqual(17_000);
  });

  it('uses the middle of unanalyzed clips', () => {
    const c = candidatesFor({ ...party[1], samples: null }, 3000, 1500);
    expect(c).toHaveLength(1);
    expect(c[0].startMs).toBe(2500);
  });

  it('skips clips that are too short', () => {
    expect(candidatesFor({ ...party[1], durationMs: 900 }, 3000, 1500)).toEqual([]);
  });

  it('penalizes a window with a dark second', () => {
    const c = clip('x', 0, 10_000);
    c.samples![4] = good(4500, { bright: 0.02 });
    const cands = candidatesFor(c, 3000, 1500);
    const dark = cands.find((x) => x.startMs <= 4500 && x.endMs >= 4500)!;
    const bright = cands.find((x) => x.endMs < 3500)!;
    expect(dark.score).toBeLessThan(bright.score);
  });
});

describe('buildStoryboard', () => {
  it('produces a chronological reel near the target length for every style', () => {
    for (const style of STYLE_ORDER) {
      const sb = buildStoryboard(party, style, { title: 't', subtitle: 's' });
      expect(sb.segments.length).toBeGreaterThan(0);
      const starts = sb.segments.map((s) => party.find((c) => c.mediaId === s.mediaId)!.takenAt * 1e6 + s.startMs);
      expect([...starts].sort((a, b) => a - b)).toEqual(starts);
      expect(sb.totalMs).toBeLessThanOrEqual(STYLES[style].targetMs + STYLES[style].segmentMs);
      for (const s of sb.segments) {
        const c = party.find((x) => x.mediaId === s.mediaId)!;
        expect(s.startMs).toBeGreaterThanOrEqual(0);
        expect(s.endMs).toBeLessThanOrEqual(c.durationMs);
      }
    }
  });

  it('includes every video before repeating one (variety)', () => {
    const sb = buildStoryboard(party, 'cinematic', { title: '', subtitle: '' });
    expect(new Set(sb.segments.map((s) => s.mediaId)).size).toBe(5);
  });

  it('respects the per-video limit', () => {
    const sb = buildStoryboard([clip('long', 0, 120_000)], 'dynamic', { title: '', subtitle: '' });
    expect(sb.segments.length).toBeLessThanOrEqual(STYLES.dynamic.maxPerVideo);
  });

  it('includes the smiling moments', () => {
    const sb = buildStoryboard(party, 'emotional', { title: '', subtitle: '' });
    const fromClip1 = sb.segments.filter((s) => s.mediaId === '1');
    expect(fromClip1.some((s) => s.startMs <= 14_000 && s.endMs >= 13_000)).toBe(true);
  });

  it('makes a different reel when told to avoid the previous one', () => {
    const first = buildStoryboard(party, 'cinematic', { title: '', subtitle: '' });
    const second = buildStoryboard(party, 'cinematic', { title: '', subtitle: '', avoid: first.segments });
    expect(footageOverlap(second.segments, first.segments)).toBeLessThan(0.4);
    expect(isNearDuplicate(first.segments, [first.segments])).toBe(true);
    expect(isNearDuplicate(second.segments, [first.segments])).toBe(false);
  });

  it('returns an empty storyboard when nothing is usable', () => {
    const sb = buildStoryboard([{ ...party[0], durationMs: 300 }], 'fun', { title: '', subtitle: '' });
    expect(sb.segments).toEqual([]);
    expect(sb.totalMs).toBe(0);
  });
});

describe('snapToBeats', () => {
  it('moves cuts onto the beat without using footage that was not chosen', () => {
    const segs = [
      { mediaId: 'a', uri: '', startMs: 0, endMs: 3000 },
      { mediaId: 'b', uri: '', startMs: 1000, endMs: 4000 },
    ];
    const beats = [500, 1000, 1500, 2000, 2500, 2900, 3500, 4000, 4500, 5000, 5500, 5800];
    const out = snapToBeats(segs, beats, 1000);
    expect(out[0].endMs - out[0].startMs).toBe(2900);
    expect(2900 + (out[1].endMs - out[1].startMs)).toBe(5800);
  });
});

describe('footageOverlap', () => {
  it('measures shared footage', () => {
    const a = [{ mediaId: 'x', uri: '', startMs: 0, endMs: 4000 }];
    expect(footageOverlap(a, [{ mediaId: 'x', uri: '', startMs: 2000, endMs: 9000 }])).toBe(0.5);
    expect(footageOverlap(a, [{ mediaId: 'y', uri: '', startMs: 0, endMs: 4000 }])).toBe(0);
  });
});
