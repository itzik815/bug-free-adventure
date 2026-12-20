import { clusterEvents, VideoPoint } from '../events/cluster';
import { estimateHome, haversineKm } from '../events/geo';
import { eventDateLine, eventTitle } from '../events/title';

const TLV = { lat: 32.08, lng: 34.78 };
const EILAT = { lat: 29.55, lng: 34.95 };
const JLM = { lat: 31.77, lng: 35.21 };

let n = 0;
function vid(when: string, loc: { lat: number; lng: number } | null = TLV, durationMs = 20_000): VideoPoint {
  return { id: String(++n), takenAt: new Date(when).getTime(), durationMs, lat: loc?.lat ?? null, lng: loc?.lng ?? null };
}

beforeEach(() => (n = 0));

describe('geo', () => {
  it('measures distance', () => {
    expect(Math.round(haversineKm(TLV, EILAT))).toBeGreaterThan(280);
    expect(Math.round(haversineKm(TLV, EILAT))).toBeLessThan(300);
  });

  it('finds home from the place filmed on the most days', () => {
    const items = [
      ...['2024-01-01', '2024-01-05', '2024-02-10', '2024-03-03'].map((d) => ({ takenAt: new Date(d + 'T18:00').getTime(), ...TLV })),
      // one big event elsewhere with many videos on a single day
      ...Array.from({ length: 30 }, () => ({ takenAt: new Date('2024-04-01T12:00').getTime(), ...EILAT })),
    ];
    const home = estimateHome(items)!;
    expect(haversineKm(home, TLV)).toBeLessThan(2);
  });

  it('gives up on home with too little evidence', () => {
    expect(estimateHome([{ takenAt: 0, lat: 1, lng: 1 }])).toBeNull();
  });
});

describe('clusterEvents', () => {
  it('keeps one birthday party as one event', () => {
    const v = [vid('2023-05-10T17:00'), vid('2023-05-10T17:40'), vid('2023-05-10T19:30'), vid('2023-05-10T20:15')];
    const ev = clusterEvents(v, { home: TLV });
    expect(ev).toHaveLength(1);
    expect(ev[0].kind).toBe('day');
    expect(ev[0].mediaIds).toHaveLength(4);
  });

  it('splits a long gap into two events', () => {
    const v = [vid('2023-05-10T09:00'), vid('2023-05-10T09:30'), vid('2023-05-10T18:00'), vid('2023-05-10T18:20')];
    expect(clusterEvents(v, { home: TLV })).toHaveLength(2);
  });

  it('merges a multi-day trip away from home, including clips without GPS', () => {
    const v = [
      vid('2022-04-03T11:00', EILAT), vid('2022-04-03T15:00', EILAT),
      vid('2022-04-04T10:00', null), // GPS missing
      vid('2022-04-04T13:00', EILAT), vid('2022-04-05T09:00', EILAT),
      vid('2022-04-06T08:00', EILAT),
      vid('2022-04-07T19:00', TLV), // back home
    ];
    const ev = clusterEvents(v, { home: TLV });
    expect(ev).toHaveLength(2);
    expect(ev[0].kind).toBe('trip');
    expect(ev[0].days).toBe(4);
    expect(ev[0].mediaIds).toHaveLength(6);
    expect(ev[1].kind).toBe('moment');
  });

  it('labels a day trip as an outing', () => {
    const ev = clusterEvents([vid('2022-06-01T10:00', JLM), vid('2022-06-01T12:00', JLM)], { home: TLV });
    expect(ev[0].kind).toBe('outing');
  });

  it('splits when the place changes a lot', () => {
    const v = [vid('2022-06-01T10:00', TLV), vid('2022-06-01T11:30', JLM)];
    expect(clusterEvents(v, { home: TLV })).toHaveLength(2);
  });

  it('works with no location data at all', () => {
    const v = [vid('2021-01-01T10:00', null), vid('2021-01-01T10:20', null), vid('2021-01-02T10:00', null)];
    const ev = clusterEvents(v, { home: null });
    expect(ev).toHaveLength(2);
    expect(ev.every((e) => e.awayKm === null)).toBe(true);
  });

  it('keeps event ids stable when later videos are added', () => {
    const base = [vid('2023-05-10T17:00'), vid('2023-05-10T17:40')];
    const id1 = clusterEvents(base, { home: TLV })[0].id;
    const id2 = clusterEvents([...base, vid('2023-05-10T18:30')], { home: TLV })[0].id;
    expect(id2).toBe(id1);
  });

  it('is fast on a large library', () => {
    const v: VideoPoint[] = [];
    const t0 = new Date('2015-01-01').getTime();
    for (let i = 0; i < 20000; i++) v.push({ id: String(i), takenAt: t0 + i * 3_000_000, durationMs: 15000, lat: 32 + (i % 7) * 0.3, lng: 34.8 });
    const s = Date.now();
    clusterEvents(v, { home: TLV });
    expect(Date.now() - s).toBeLessThan(1500);
  });
});

describe('titles', () => {
  const t = (s: string) => new Date(s).getTime();
  it('writes natural Hebrew dates', () => {
    expect(eventDateLine(t('2021-03-12T10:00'), t('2021-03-12T12:00'), 1)).toBe('יום שישי, 12 במרץ 2021');
    expect(eventDateLine(t('2022-04-03T10:00'), t('2022-04-06T12:00'), 4)).toBe('3–6 באפריל 2022');
    expect(eventDateLine(t('2022-03-28T10:00'), t('2022-04-02T12:00'), 6)).toBe('28 במרץ – 2 באפריל 2022');
    expect(eventDateLine(t('2021-12-30T10:00'), t('2022-01-02T12:00'), 4)).toBe('30 בדצמבר 2021 – 2 בינואר 2022');
  });
  it('uses the dual form for two days', () => {
    expect(eventTitle('trip', 2)).toBe('טיול של יומיים');
    expect(eventTitle('trip', 5)).toBe('טיול של 5 ימים');
  });
});
