import { FrameSample, frameInterest, frameQuality, sampleCount, scoreVideo } from '../analysis/score';

const base: FrameSample = { t: 0, sharp: 400, bright: 0.5, motion: 0.05, faces: 0, smile: 0, faceArea: 0 };
const f = (o: Partial<FrameSample>): FrameSample => ({ ...base, ...o });

describe('frame scores', () => {
  it('rejects dark, blown-out and blurry frames', () => {
    expect(frameQuality(f({ bright: 0.03 }))).toBeLessThan(frameQuality(base));
    expect(frameQuality(f({ bright: 0.98 }))).toBeLessThan(frameQuality(base));
    expect(frameQuality(f({ sharp: 3 }))).toBeLessThan(0.5);
    expect(frameQuality(base)).toBeGreaterThan(0.8);
  });

  it('penalizes camera whip', () => {
    expect(frameQuality(f({ motion: 0.6 }))).toBeLessThan(frameQuality(base) * 0.6);
  });

  it('prefers smiling people over an empty scene', () => {
    expect(frameInterest(f({ faces: 2, smile: 0.9, faceArea: 0.1 }))).toBeGreaterThan(frameInterest(base) * 1.8);
  });

  it('a smile does not rescue a blurry frame', () => {
    expect(frameInterest(f({ sharp: 2, bright: 0.04, faces: 2, smile: 1 }))).toBeLessThan(frameInterest(base));
  });
});

describe('scoreVideo', () => {
  it('finds the best moment', () => {
    const samples = Array.from({ length: 10 }, (_, k) => f({ t: k * 1000 }));
    samples[6] = f({ t: 6000, faces: 3, smile: 0.95, faceArea: 0.15 });
    samples[7] = f({ t: 7000, faces: 3, smile: 0.9, faceArea: 0.15 });
    const s = scoreVideo(samples)!;
    expect([6000, 7000]).toContain(s.bestMomentMs);
    expect(s.facesMax).toBe(3);
    expect(s.usable).toBe(1);
  });

  it('handles empty and tiny inputs', () => {
    expect(scoreVideo([])).toBeNull();
    expect(scoreVideo([base])!.bestMomentMs).toBe(0);
  });

  it('samples about once a second, within limits', () => {
    expect(sampleCount(500)).toBe(4);
    expect(sampleCount(20_000)).toBe(20);
    expect(sampleCount(600_000)).toBe(48);
  });
});
