/**
 * Pure planning logic for syncing the device's videos into the local database.
 * No I/O here: the caller feeds in what MediaStore reported and what the DB already has.
 */

export interface StoreCursor {
  /** MediaStore database identity. Generations are only comparable within the same version. */
  version: string;
  /** Last MediaStore generation that was fully synced (null when unsupported). */
  generation: number | null;
}

export type ScanMode = 'full' | 'incremental';

/** Chooses a cheap incremental scan when the previous cursor is still valid. */
export function chooseScanMode(prev: StoreCursor | null, current: StoreCursor): ScanMode {
  if (!prev) return 'full';
  if (prev.version !== current.version) return 'full';
  if (prev.generation == null || current.generation == null) return 'full';
  // A generation that went backwards means the store was reset.
  if (current.generation < prev.generation) return 'full';
  return 'incremental';
}

export interface ScannedVideo {
  id: string;
  albumId: string | null;
}

export interface SyncInput<V extends ScannedVideo> {
  mode: ScanMode;
  /** Ids already stored locally. */
  existingIds: Iterable<string>;
  /** Rows MediaStore returned: every video (full) or only changed ones (incremental). */
  scanned: V[];
  /** Every video id MediaStore can currently see; used to detect deletions. */
  visibleIds: Iterable<string>;
  /** Albums the user chose to include. null means "all albums". */
  selectedAlbums: ReadonlySet<string> | null;
}

export interface SyncPlan<V> {
  inserts: V[];
  updates: V[];
  deletes: string[];
}

export function planSync<V extends ScannedVideo>(input: SyncInput<V>): SyncPlan<V> {
  const existing = new Set(input.existingIds);
  const visible = new Set(input.visibleIds);
  const inScope = (v: V) =>
    input.selectedAlbums == null || (v.albumId != null && input.selectedAlbums.has(v.albumId));

  const inserts: V[] = [];
  const updates: V[] = [];
  const deletes = new Set<string>();
  const kept = new Set<string>();

  for (const v of input.scanned) {
    if (!visible.has(v.id)) continue; // vanished between the two queries
    if (!inScope(v)) {
      if (existing.has(v.id)) deletes.add(v.id); // moved to an album the user excluded
      continue;
    }
    kept.add(v.id);
    (existing.has(v.id) ? updates : inserts).push(v);
  }

  for (const id of existing) {
    if (!visible.has(id)) deletes.add(id);
    // In a full scan, anything stored that wasn't returned in scope is out of scope now.
    else if (input.mode === 'full' && !kept.has(id)) deletes.add(id);
  }

  return { inserts, updates, deletes: [...deletes] };
}
