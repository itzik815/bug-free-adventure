import { LatLng, centroid, haversineKm } from './geo';

/**
 * Groups videos into events using time and (when available) location.
 *
 * 1. Sessions: consecutive videos with no long gap and no big jump in place.
 * 2. Trips: consecutive away-from-home sessions on nearby days are merged.
 * 3. Each event gets a kind: trip / outing / day / moment.
 *
 * Pure and deterministic: the same input always gives the same events and ids.
 */

export interface VideoPoint {
  id: string;
  takenAt: number;
  durationMs: number;
  lat: number | null;
  lng: number | null;
}

export type EventKind = 'trip' | 'outing' | 'day' | 'moment';

export interface ClusteredEvent {
  /** Stable id: derived from the earliest video, so it survives adding later videos. */
  id: string;
  kind: EventKind;
  start: number;
  end: number;
  mediaIds: string[];
  totalMs: number;
  center: LatLng | null;
  /** Distance of the event's center from home, when both are known. */
  awayKm: number | null;
  /** Number of calendar days the event touches. */
  days: number;
}

export interface ClusterOptions {
  home: LatLng | null;
  /** Gap that always starts a new session. */
  sessionGapMs?: number;
  /** A jump this far (km) starts a new session even after a short gap... */
  jumpKm?: number;
  /** ...as long as at least this much time passed. */
  jumpGapMs?: number;
  /** Farther than this from home counts as "away". */
  awayKm?: number;
  /** Away sessions closer in time than this can form one trip. */
  tripGapMs?: number;
  /** ...and their centers must be within this distance. */
  tripRadiusKm?: number;
}

const H = 3_600_000;

const DEFAULTS = {
  sessionGapMs: 4 * H,
  jumpKm: 25,
  jumpGapMs: 0.75 * H,
  awayKm: 40,
  tripGapMs: 36 * H,
  tripRadiusKm: 300,
};

interface Session {
  items: VideoPoint[];
  start: number;
  end: number;
  center: LatLng | null;
}

const located = (v: VideoPoint): v is VideoPoint & LatLng => v.lat != null && v.lng != null;

function endOf(v: VideoPoint) {
  return v.takenAt + Math.max(0, v.durationMs || 0);
}

function makeSession(items: VideoPoint[]): Session {
  return {
    items,
    start: items[0].takenAt,
    end: items.reduce((m, v) => Math.max(m, endOf(v)), -Infinity),
    center: centroid(items.filter(located)),
  };
}

export function buildSessions(videos: VideoPoint[], opts: ClusterOptions): Session[] {
  const o = { ...DEFAULTS, ...opts };
  const sorted = [...videos].sort((a, b) => a.takenAt - b.takenAt || a.id.localeCompare(b.id));
  const sessions: Session[] = [];
  let cur: VideoPoint[] = [];
  let curEnd = -Infinity;
  let lastLoc: LatLng | null = null;

  for (const v of sorted) {
    if (cur.length > 0) {
      const gap = v.takenAt - curEnd;
      const jumped =
        located(v) && lastLoc != null && gap > o.jumpGapMs && haversineKm(lastLoc, v) > o.jumpKm;
      if (gap > o.sessionGapMs || jumped) {
        sessions.push(makeSession(cur));
        cur = [];
        lastLoc = null;
      }
    }
    cur.push(v);
    curEnd = Math.max(cur.length > 1 ? curEnd : -Infinity, endOf(v));
    if (located(v)) lastLoc = { lat: v.lat, lng: v.lng };
  }
  if (cur.length) sessions.push(makeSession(cur));
  return sessions;
}

function dayKey(ms: number) {
  const d = new Date(ms);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}

function countDays(start: number, end: number): number {
  const keys = new Set<string>();
  // Walk in 12h steps so DST shifts can't skip a day.
  for (let t = start; t <= end; t += 12 * H) keys.add(dayKey(t));
  keys.add(dayKey(end));
  return keys.size;
}

export function clusterEvents(videos: VideoPoint[], opts: ClusterOptions): ClusteredEvent[] {
  const o = { ...DEFAULTS, ...opts };
  const sessions = buildSessions(videos, opts);
  const isAway = (s: Session) => o.home != null && s.center != null && haversineKm(o.home, s.center) > o.awayKm;

  // Merge away sessions into trips.
  const groups: Session[][] = [];
  for (let i = 0; i < sessions.length; i++) {
    const s = sessions[i];
    const g = groups[groups.length - 1];
    if (g) {
      const last = g[g.length - 1];
      const anchor = [...g].reverse().find((x) => x.center != null);
      const gap = s.start - last.end;
      const groupAway = g.some(isAway);
      let join = false;
      if (groupAway && gap < o.tripGapMs) {
        if (isAway(s) && anchor?.center && s.center && haversineKm(anchor.center, s.center) < o.tripRadiusKm) {
          join = true;
        } else if (s.center == null) {
          // No GPS for this session: keep it in the trip if the next located session is still away.
          const next = sessions.slice(i + 1).find((x) => x.center != null);
          join = gap < 20 * H && (next == null ? true : isAway(next) && next.start - s.end < o.tripGapMs);
        }
      }
      if (join) {
        g.push(s);
        continue;
      }
    }
    groups.push([s]);
  }

  return groups.map((g) => {
    const items = g.flatMap((s) => s.items);
    const start = g[0].start;
    const end = g.reduce((m, s) => Math.max(m, s.end), -Infinity);
    const center = centroid(items.filter(located));
    const awayKm = o.home && center ? haversineKm(o.home, center) : null;
    const days = countDays(start, end);
    const totalMs = items.reduce((sum, v) => sum + (v.durationMs || 0), 0);
    const away = awayKm != null && awayKm > o.awayKm;
    let kind: EventKind;
    if (away && days >= 2) kind = 'trip';
    else if (away) kind = 'outing';
    else if (items.length >= 3 || totalMs >= 60_000) kind = 'day';
    else kind = 'moment';
    return {
      id: `ev_${items[0].id}`,
      kind,
      start,
      end,
      mediaIds: items.map((v) => v.id),
      totalMs,
      center,
      awayKm,
      days,
    };
  });
}
