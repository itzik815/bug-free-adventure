import { getDb } from '../core/db/database';
import { clusterEvents, EventKind, VideoPoint } from '../core/events/cluster';
import { estimateHome } from '../core/events/geo';

/**
 * Re-clusters the whole library into events. Fast (pure computation over metadata),
 * so it simply runs after every scan. Keeps per-event user state (hidden, reel_count)
 * for events whose id survives.
 */
export async function rebuildEvents(): Promise<{ events: number; ms: number }> {
  const t0 = Date.now();
  const db = await getDb();
  const rows = await db.getAllAsync<{
    id: string; taken_at: number | null; duration_ms: number | null; lat: number | null; lng: number | null;
  }>('SELECT id, taken_at, duration_ms, lat, lng FROM media WHERE excluded = 0 AND taken_at IS NOT NULL');

  const points: VideoPoint[] = rows.map((r) => ({
    id: r.id,
    takenAt: r.taken_at!,
    durationMs: r.duration_ms ?? 0,
    lat: r.lat,
    lng: r.lng,
  }));
  const home = estimateHome(points);
  const events = clusterEvents(points, { home });
  const now = Date.now();

  await db.withExclusiveTransactionAsync(async (tx) => {
    await tx.execAsync('CREATE TEMP TABLE IF NOT EXISTS keep_events (id TEXT PRIMARY KEY); DELETE FROM keep_events;');
    const up = await tx.prepareAsync(
      `INSERT INTO events (id, kind, start_at, end_at, days, video_count, total_ms, lat, lng, away_km, updated_at)
       VALUES (?,?,?,?,?,?,?,?,?,?,?)
       ON CONFLICT(id) DO UPDATE SET kind=excluded.kind, start_at=excluded.start_at, end_at=excluded.end_at,
         days=excluded.days, video_count=excluded.video_count, total_ms=excluded.total_ms, lat=excluded.lat,
         lng=excluded.lng, away_km=excluded.away_km, updated_at=excluded.updated_at`
    );
    const keep = await tx.prepareAsync('INSERT INTO keep_events (id) VALUES (?)');
    const link = await tx.prepareAsync('INSERT INTO event_media (event_id, media_id) VALUES (?, ?)');
    try {
      await tx.execAsync('DELETE FROM event_media');
      for (const e of events) {
        await up.executeAsync(
          e.id, e.kind, e.start, e.end, e.days, e.mediaIds.length, e.totalMs,
          e.center?.lat ?? null, e.center?.lng ?? null, e.awayKm, now
        );
        await keep.executeAsync(e.id);
        for (const m of e.mediaIds) await link.executeAsync(e.id, m);
      }
    } finally {
      await up.finalizeAsync();
      await keep.finalizeAsync();
      await link.finalizeAsync();
    }
    await tx.execAsync('DELETE FROM events WHERE id NOT IN (SELECT id FROM keep_events)');
  });
  await refreshEventScores();
  return { events: events.length, ms: Date.now() - t0 };
}

/**
 * Picks each event's cover (its most interesting analyzed video, else the first one)
 * and a score used to rank events. Cheap; called as analysis progresses.
 */
export async function refreshEventScores(): Promise<void> {
  const db = await getDb();
  await db.execAsync(`
    UPDATE events SET
      cover_media_id = COALESCE(
        (SELECT em.media_id FROM event_media em JOIN media_analysis a ON a.media_id = em.media_id
          WHERE em.event_id = events.id AND a.error IS NULL ORDER BY a.interest DESC LIMIT 1),
        (SELECT em.media_id FROM event_media em JOIN media m ON m.id = em.media_id
          WHERE em.event_id = events.id ORDER BY m.taken_at LIMIT 1)
      ),
      score = (
        SELECT AVG(a.interest) FROM media_analysis a JOIN event_media em ON em.media_id = a.media_id
        WHERE em.event_id = events.id AND a.error IS NULL
      );
  `);
}

export interface EventRow {
  id: string;
  kind: EventKind;
  start_at: number;
  end_at: number;
  days: number;
  video_count: number;
  total_ms: number;
  away_km: number | null;
  cover_media_id: string | null;
  score: number | null;
  reel_count: number;
  analyzed: number;
}

export async function getEvents(opts: { includeMoments?: boolean } = {}): Promise<EventRow[]> {
  const db = await getDb();
  return db.getAllAsync<EventRow>(
    `SELECT e.*, (SELECT COUNT(*) FROM event_media em JOIN media_analysis a ON a.media_id = em.media_id
                  WHERE em.event_id = e.id) AS analyzed
     FROM events e
     WHERE e.hidden = 0 ${opts.includeMoments ? '' : "AND e.kind != 'moment'"}
     ORDER BY e.start_at DESC`
  );
}

export interface EventVideo {
  id: string;
  taken_at: number | null;
  duration_ms: number | null;
  quality: number | null;
  interest: number | null;
  best_ms: number | null;
  faces_max: number | null;
  smile_max: number | null;
  error: string | null;
  analyzed: number;
}

export async function getEventVideos(eventId: string): Promise<EventVideo[]> {
  const db = await getDb();
  return db.getAllAsync<EventVideo>(
    `SELECT m.id, m.taken_at, m.duration_ms, a.quality, a.interest, a.best_ms, a.faces_max, a.smile_max, a.error,
            (a.media_id IS NOT NULL) AS analyzed
     FROM event_media em JOIN media m ON m.id = em.media_id
     LEFT JOIN media_analysis a ON a.media_id = m.id
     WHERE em.event_id = ? ORDER BY m.taken_at`,
    eventId
  );
}

export async function setEventHidden(id: string, hidden: boolean) {
  const db = await getDb();
  await db.runAsync('UPDATE events SET hidden = ? WHERE id = ?', hidden ? 1 : 0, id);
}
