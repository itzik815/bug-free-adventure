import { chooseScanMode, planSync } from '../scan/planSync';

const v = (id: string, albumId: string | null = 'cam') => ({ id, albumId });

describe('chooseScanMode', () => {
  const cur = { version: 'A', generation: 50 };
  it('does a full scan the first time', () => expect(chooseScanMode(null, cur)).toBe('full'));
  it('does a full scan when the store was rebuilt', () =>
    expect(chooseScanMode({ version: 'B', generation: 40 }, cur)).toBe('full'));
  it('does a full scan without generations (Android 10)', () => {
    expect(chooseScanMode({ version: 'A', generation: null }, cur)).toBe('full');
    expect(chooseScanMode({ version: 'A', generation: 40 }, { version: 'A', generation: null })).toBe('full');
  });
  it('does a full scan if the generation went backwards', () =>
    expect(chooseScanMode({ version: 'A', generation: 60 }, cur)).toBe('full'));
  it('scans incrementally when the cursor is valid', () =>
    expect(chooseScanMode({ version: 'A', generation: 40 }, cur)).toBe('incremental'));
});

describe('planSync — full scan', () => {
  it('inserts new videos and updates known ones', () => {
    const p = planSync({
      mode: 'full',
      existingIds: ['1'],
      scanned: [v('1'), v('2')],
      visibleIds: ['1', '2'],
      selectedAlbums: null,
    });
    expect(p.inserts.map((x) => x.id)).toEqual(['2']);
    expect(p.updates.map((x) => x.id)).toEqual(['1']);
    expect(p.deletes).toEqual([]);
  });

  it('deletes videos that disappeared from the device', () => {
    const p = planSync({ mode: 'full', existingIds: ['1', '9'], scanned: [v('1')], visibleIds: ['1'], selectedAlbums: null });
    expect(p.deletes).toEqual(['9']);
  });

  it('only keeps videos from selected albums', () => {
    const p = planSync({
      mode: 'full',
      existingIds: ['3'],
      scanned: [v('1', 'cam'), v('2', 'whatsapp'), v('3', 'whatsapp'), v('4', null)],
      visibleIds: ['1', '2', '3', '4'],
      selectedAlbums: new Set(['cam']),
    });
    expect(p.inserts.map((x) => x.id)).toEqual(['1']);
    expect(p.deletes).toEqual(['3']);
  });

  it('ignores rows that vanished between the two queries', () => {
    const p = planSync({ mode: 'full', existingIds: [], scanned: [v('1')], visibleIds: [], selectedAlbums: null });
    expect(p.inserts).toEqual([]);
  });
});

describe('planSync — incremental scan', () => {
  it('keeps unchanged videos that were not returned', () => {
    const p = planSync({
      mode: 'incremental',
      existingIds: ['1', '2'],
      scanned: [v('3')],
      visibleIds: ['1', '2', '3'],
      selectedAlbums: null,
    });
    expect(p.inserts.map((x) => x.id)).toEqual(['3']);
    expect(p.deletes).toEqual([]);
  });

  it('still detects deletions', () => {
    const p = planSync({ mode: 'incremental', existingIds: ['1', '2'], scanned: [], visibleIds: ['1'], selectedAlbums: null });
    expect(p.deletes).toEqual(['2']);
  });

  it('removes a video that moved into an excluded album', () => {
    const p = planSync({
      mode: 'incremental',
      existingIds: ['1'],
      scanned: [v('1', 'hidden')],
      visibleIds: ['1'],
      selectedAlbums: new Set(['cam']),
    });
    expect(p.deletes).toEqual(['1']);
    expect(p.updates).toEqual([]);
  });

  it('handles a 20,000-video library quickly', () => {
    const ids = Array.from({ length: 20000 }, (_, i) => String(i));
    const t0 = Date.now();
    const p = planSync({ mode: 'full', existingIds: ids.slice(0, 19000), scanned: ids.map((id) => v(id)), visibleIds: ids, selectedAlbums: null });
    expect(p.inserts).toHaveLength(1000);
    expect(p.updates).toHaveLength(19000);
    expect(Date.now() - t0).toBeLessThan(500);
  });
});
