import { ReliveRenderer } from '../../modules/relive-renderer';
import { getDb } from '../core/db/database';
import type { FrameSample } from '../core/analysis/score';
import { ClipInput, Segment, buildStoryboard } from '../core/storyboard/storyboard';
import { ReelStyle } from '../core/storyboard/styles';
import { isNearDuplicate } from '../core/dedup/dedup';
import { eventDateLine, eventTitle } from '../core/events/title';
import type { EventKind } from '../core/events/cluster';
import { startAnalysis, stopAnalysis } from './analysis';
import { notifyLibraryChanged } from './pipeline';

export interface ReelRow {
  id: string;
  event_id: string | null;
  style: ReelStyle;
  title: string;
  subtitle: string | null;
  status: 'rendering' | 'ready' | 'failed';
  error: string | null;
  cover_media_id: string | null;
  file_path: string | null;
  duration_ms: number | null;
  size_bytes: number | null;
  gallery_uri: string | null;
  created_at: number;
  render_ms: number | null;
}

export class ReelError extends Error {}

type ProgressListener = (reelId: string, progress: number) => void;
const progressListeners = new Set<ProgressListener>();
let nativeSub: { remove(): void } | null = null;

export function onReelProgress(l: ProgressListener): () => void {
  if (!nativeSub) nativeSub = ReliveRenderer.addListener('onRenderProgress', (e) => progressListeners.forEach((x) => x(e.id, e.progress)));
  progressListeners.add(l);
  return () => progressListeners.delete(l);
}

let rendering = false;

/** Builds a storyboard for the event and renders it. Resolves with the finished reel. */
export async function createReel(eventId: string, style: ReelStyle): Promise<ReelRow> {
  if (rendering) throw new ReelError('כבר נוצר ריל אחר. רגע אחד.');
  rendering = true;
  const db = await getDb();
  try {
    const ev = await db.getFirstAsync<{ kind: EventKind; days: number; start_at: number; end_at: number; cover_media_id: string | null }>(
      'SELECT kind, days, start_at, end_at, cover_media_id FROM events WHERE id = ?',
      eventId
    );
    if (!ev) throw new ReelError('האירוע לא נמצא. אולי הספרייה התעדכנה.');

    const rows = await db.getAllAsync<{ id: string; uri: string; taken_at: number; duration_ms: number | null; samples: string | null }>(
      `SELECT m.id, m.uri, m.taken_at, m.duration_ms, a.samples
       FROM event_media em JOIN media m ON m.id = em.media_id
       LEFT JOIN media_analysis a ON a.media_id = m.id AND a.error IS NULL
       WHERE em.event_id = ? AND m.excluded = 0 ORDER BY m.taken_at`,
      eventId
    );
    const clips: ClipInput[] = rows.map((r) => ({
      mediaId: r.id,
      uri: r.uri,
      takenAt: r.taken_at,
      durationMs: r.duration_ms ?? 0,
      samples: r.samples ? (JSON.parse(r.samples) as FrameSample[]) : null,
    }));

    const prev = await db.getAllAsync<{ segments: string }>(
      "SELECT segments FROM reels WHERE event_id = ? AND status = 'ready'",
      eventId
    );
    const previous: Segment[][] = prev.map((p) => JSON.parse(p.segments));

    const title = eventTitle(ev.kind, ev.days);
    const subtitle = eventDateLine(ev.start_at, ev.end_at, ev.days);
    const sb = buildStoryboard(clips, style, { title, subtitle, avoid: previous.flat() });
    if (sb.segments.length === 0) {
      throw new ReelError(previous.length ? 'כבר השתמשנו בכל הרגעים הטובים של האירוע הזה.' : 'אין באירוע הזה מספיק וידאו לריל.');
    }
    if (isNearDuplicate(sb.segments, previous)) {
      throw new ReelError('יצא ריל כמעט זהה לקודם, אז לא יצרנו אותו. נסו סגנון אחר.');
    }

    const id = `reel_${Date.now().toString(36)}`;
    const outputPath = `${ReliveRenderer.reelsDir()}/${id}.mp4`;
    const t0 = Date.now();
    await db.runAsync(
      `INSERT INTO reels (id, event_id, style, title, subtitle, status, segments, cover_media_id, created_at)
       VALUES (?,?,?,?,?, 'rendering', ?,?,?)`,
      id, eventId, style, title, subtitle, JSON.stringify(sb.segments), ev.cover_media_id, t0
    );

    // Rendering and analysis both use the video decoder; give rendering the phone.
    stopAnalysis();
    try {
      const res = await ReliveRenderer.renderReel({
        id,
        outputPath,
        width: 1080,
        height: 1920,
        title,
        subtitle,
        grade: sb.grade,
        segments: sb.segments.map((s) => ({ uri: s.uri, startMs: s.startMs, endMs: s.endMs })),
      });
      await db.runAsync(
        "UPDATE reels SET status='ready', file_path=?, duration_ms=?, size_bytes=?, render_ms=? WHERE id=?",
        res.path, res.durationMs > 0 ? res.durationMs : sb.totalMs, res.sizeBytes, Date.now() - t0, id
      );
      await db.runAsync('UPDATE events SET reel_count = reel_count + 1 WHERE id = ?', eventId);
    } catch (e) {
      await db.runAsync("UPDATE reels SET status='failed', error=? WHERE id=?", String(e).slice(0, 400), id);
      throw new ReelError('הייצוא נכשל. ' + String((e as Error)?.message ?? e).slice(0, 160));
    } finally {
      startAnalysis().catch(() => {});
    }
    notifyLibraryChanged();
    return (await getReel(id))!;
  } finally {
    rendering = false;
  }
}

export async function getReel(id: string): Promise<ReelRow | null> {
  const db = await getDb();
  return db.getFirstAsync<ReelRow>('SELECT * FROM reels WHERE id = ?', id);
}

export async function getReels(): Promise<ReelRow[]> {
  const db = await getDb();
  return db.getAllAsync<ReelRow>("SELECT * FROM reels WHERE status = 'ready' ORDER BY created_at DESC");
}

export async function deleteReel(id: string): Promise<void> {
  const db = await getDb();
  const r = await getReel(id);
  if (!r) return;
  if (r.file_path) await ReliveRenderer.deleteFile(r.file_path).catch(() => false);
  await db.runAsync('DELETE FROM reels WHERE id = ?', id);
  if (r.event_id && r.status === 'ready') {
    await db.runAsync('UPDATE events SET reel_count = MAX(0, reel_count - 1) WHERE id = ?', r.event_id);
  }
  notifyLibraryChanged();
}

/** Copies the reel to the gallery once; later calls reuse the same gallery entry. */
export async function saveReel(id: string): Promise<string> {
  const db = await getDb();
  const r = await getReel(id);
  if (!r?.file_path) throw new ReelError('הריל לא נמצא');
  if (r.gallery_uri) return r.gallery_uri;
  const uri = await ReliveRenderer.saveToGallery(r.file_path, `RELIVE_${id}.mp4`);
  await db.runAsync('UPDATE reels SET gallery_uri = ? WHERE id = ?', uri, id);
  return uri;
}

export async function shareReel(id: string): Promise<void> {
  const uri = await saveReel(id);
  await ReliveRenderer.share(uri, 'שיתוף ריל');
}
