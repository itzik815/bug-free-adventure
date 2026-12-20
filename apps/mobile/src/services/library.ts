import { ReliveMedia, NativeVideo } from '../../modules/relive-media';
import { getDb, getSetting, setSetting } from '../core/db/database';
import { chooseScanMode, planSync, StoreCursor, ScanMode } from '../core/scan/planSync';

const CURSOR_KEY = 'scan.cursor';

export interface ScanResult {
  mode: ScanMode;
  scanned: number;
  inserted: number;
  updated: number;
  deleted: number;
  ms: number;
}

let running: Promise<ScanResult> | null = null;

/** Syncs MediaStore videos into the local DB. Concurrent calls share one run. */
export function syncLibrary(opts: { forceFull?: boolean } = {}): Promise<ScanResult> {
  if (!running) {
    running = doSync(!!opts.forceFull).finally(() => {
      running = null;
    });
  }
  return running;
}

async function doSync(forceFull: boolean): Promise<ScanResult> {
  const t0 = Date.now();
  const db = await getDb();
  const runId = (
    await db.runAsync('INSERT INTO scan_runs (started_at, mode) VALUES (?, ?)', t0, 'pending')
  ).lastInsertRowId;

  try {
    // Snapshot the store state *before* reading so nothing written mid-scan is skipped next time.
    const store = ReliveMedia.getStoreState();
    const current: StoreCursor = { version: store.version, generation: store.generation };
    const prevRaw = await getSetting(CURSOR_KEY);
    const prev: StoreCursor | null = prevRaw && !forceFull ? JSON.parse(prevRaw) : null;
    const mode = chooseScanMode(prev, current);

    // Albums: keep the user's selection, add new albums as selected, drop vanished ones.
    const albums = await ReliveMedia.listAlbums();
    await db.withExclusiveTransactionAsync(async (tx) => {
      for (const a of albums) {
        await tx.runAsync(
          `INSERT INTO albums (id, name, count, selected) VALUES (?, ?, ?, 1)
           ON CONFLICT(id) DO UPDATE SET name = excluded.name, count = excluded.count`,
          a.id,
          a.name,
          a.count
        );
      }
      const ids = albums.map((a) => a.id);
      await tx.runAsync(
        `DELETE FROM albums WHERE id NOT IN (${ids.map(() => '?').join(',') || "''"})`,
        ...ids
      );
    });
    const selectedRows = await db.getAllAsync<{ id: string }>('SELECT id FROM albums WHERE selected = 1');
    const selected = new Set(selectedRows.map((r) => r.id));

    const [scanned, visibleIds, existingRows] = await Promise.all([
      ReliveMedia.scanVideos(mode === 'incremental' ? prev!.generation : null),
      ReliveMedia.listIds(),
      db.getAllAsync<{ id: string }>('SELECT id FROM media'),
    ]);

    const plan = planSync<NativeVideo>({
      mode,
      existingIds: existingRows.map((r) => r.id),
      scanned,
      visibleIds,
      selectedAlbums: selected,
    });

    const now = Date.now();
    await db.withExclusiveTransactionAsync(async (tx) => {
      const ins = await tx.prepareAsync(
        `INSERT INTO media (id, uri, name, album_id, album_name, taken_at, modified_at, duration_ms,
           width, height, rotation, size_bytes, mime, generation, first_seen_at, updated_at)
         VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`
      );
      const upd = await tx.prepareAsync(
        `UPDATE media SET uri=?, name=?, album_id=?, album_name=?, taken_at=?, modified_at=?, duration_ms=?,
           width=?, height=?, rotation=?, size_bytes=?, mime=?, generation=?, updated_at=? WHERE id=?`
      );
      const del = await tx.prepareAsync('DELETE FROM media WHERE id = ?');
      try {
        for (const v of plan.inserts) {
          await ins.executeAsync(
            v.id, v.uri, v.name, v.albumId, v.albumName, v.takenAt, v.modifiedAt, v.durationMs,
            v.width, v.height, v.rotation, v.sizeBytes, v.mime, v.generation, now, now
          );
        }
        for (const v of plan.updates) {
          await upd.executeAsync(
            v.uri, v.name, v.albumId, v.albumName, v.takenAt, v.modifiedAt, v.durationMs,
            v.width, v.height, v.rotation, v.sizeBytes, v.mime, v.generation, now, v.id
          );
        }
        for (const id of plan.deletes) await del.executeAsync(id);
      } finally {
        await ins.finalizeAsync();
        await upd.finalizeAsync();
        await del.finalizeAsync();
      }
    });

    await setSetting(CURSOR_KEY, JSON.stringify(current));
    const result: ScanResult = {
      mode,
      scanned: scanned.length,
      inserted: plan.inserts.length,
      updated: plan.updates.length,
      deleted: plan.deletes.length,
      ms: Date.now() - t0,
    };
    await db.runAsync(
      `UPDATE scan_runs SET finished_at=?, mode=?, scanned=?, inserted=?, updated=?, deleted=? WHERE id=?`,
      Date.now(), mode, result.scanned, result.inserted, result.updated, result.deleted, runId
    );
    return result;
  } catch (e) {
    await db.runAsync('UPDATE scan_runs SET finished_at=?, error=? WHERE id=?', Date.now(), String(e), runId);
    throw e;
  }
}

/**
 * Reads embedded GPS for videos not checked yet, in small batches.
 * Returns how many locations were found. Safe to call repeatedly.
 */
export async function fillLocations(batchSize = 25, maxBatches = 40): Promise<number> {
  if (!ReliveMedia.hasLocationAccess()) return 0;
  const db = await getDb();
  let found = 0;
  for (let i = 0; i < maxBatches; i++) {
    const rows = await db.getAllAsync<{ id: string }>(
      'SELECT id FROM media WHERE location_checked = 0 ORDER BY taken_at DESC LIMIT ?',
      batchSize
    );
    if (rows.length === 0) break;
    const ids = rows.map((r) => r.id);
    const locs = await ReliveMedia.readLocations(ids);
    await db.withExclusiveTransactionAsync(async (tx) => {
      for (const id of ids) {
        const l = locs[id];
        await tx.runAsync(
          'UPDATE media SET lat = ?, lng = ?, location_checked = 1 WHERE id = ?',
          l?.lat ?? null,
          l?.lng ?? null,
          id
        );
        if (l) found++;
      }
    });
  }
  return found;
}

export interface LibraryStats {
  videos: number;
  totalMs: number;
  totalBytes: number;
  withLocation: number;
  oldest: number | null;
  newest: number | null;
  lastScan: { finishedAt: number; mode: string; ms: number; inserted: number; deleted: number } | null;
}

export async function getStats(): Promise<LibraryStats> {
  const db = await getDb();
  const s = await db.getFirstAsync<{
    videos: number; totalMs: number | null; totalBytes: number | null;
    withLocation: number; oldest: number | null; newest: number | null;
  }>(
    `SELECT COUNT(*) AS videos, SUM(duration_ms) AS totalMs, SUM(size_bytes) AS totalBytes,
            SUM(lat IS NOT NULL) AS withLocation, MIN(taken_at) AS oldest, MAX(taken_at) AS newest
     FROM media WHERE excluded = 0`
  );
  const last = await db.getFirstAsync<{
    finished_at: number; started_at: number; mode: string; inserted: number; deleted: number;
  }>('SELECT * FROM scan_runs WHERE finished_at IS NOT NULL AND error IS NULL ORDER BY id DESC LIMIT 1');
  return {
    videos: s?.videos ?? 0,
    totalMs: s?.totalMs ?? 0,
    totalBytes: s?.totalBytes ?? 0,
    withLocation: s?.withLocation ?? 0,
    oldest: s?.oldest ?? null,
    newest: s?.newest ?? null,
    lastScan: last
      ? {
          finishedAt: last.finished_at,
          mode: last.mode,
          ms: last.finished_at - last.started_at,
          inserted: last.inserted,
          deleted: last.deleted,
        }
      : null,
  };
}

export interface AlbumRow {
  id: string;
  name: string;
  count: number;
  selected: number;
}

export async function getAlbums(): Promise<AlbumRow[]> {
  const db = await getDb();
  return db.getAllAsync<AlbumRow>('SELECT * FROM albums ORDER BY count DESC, name');
}

/** Turning an album off removes its videos from the library; turning it on triggers a full rescan. */
export async function setAlbumSelected(id: string, selected: boolean): Promise<void> {
  const db = await getDb();
  await db.runAsync('UPDATE albums SET selected = ? WHERE id = ?', selected ? 1 : 0, id);
  if (!selected) {
    await db.runAsync('DELETE FROM media WHERE album_id = ?', id);
  } else {
    await setSetting(CURSOR_KEY, null);
  }
}

export interface MediaRow {
  id: string;
  name: string | null;
  album_name: string | null;
  taken_at: number | null;
  duration_ms: number | null;
  width: number | null;
  height: number | null;
  lat: number | null;
  excluded: number;
}

export async function getRecentMedia(limit = 200): Promise<MediaRow[]> {
  const db = await getDb();
  return db.getAllAsync<MediaRow>(
    `SELECT id, name, album_name, taken_at, duration_ms, width, height, lat, excluded
     FROM media ORDER BY taken_at DESC LIMIT ?`,
    limit
  );
}

export async function setExcluded(id: string, excluded: boolean): Promise<void> {
  const db = await getDb();
  await db.runAsync('UPDATE media SET excluded = ? WHERE id = ?', excluded ? 1 : 0, id);
}
