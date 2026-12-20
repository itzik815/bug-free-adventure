import { ReliveAnalyzer } from '../../modules/relive-analyzer';
import { getDb } from '../core/db/database';
import { sampleCount, scoreVideo } from '../core/analysis/score';
import { refreshEventScores } from './events';

/** Bump when the analyzer or scoring changes in a way that needs re-analysis. */
export const ANALYSIS_VERSION = 1;

export interface AnalysisProgress {
  running: boolean;
  done: number;
  total: number;
  /** Average seconds per video over this run. */
  secPerVideo: number | null;
}

type Listener = (p: AnalysisProgress) => void;

let state: AnalysisProgress = { running: false, done: 0, total: 0, secPerVideo: null };
let stopRequested = false;
const listeners = new Set<Listener>();

function emit(patch: Partial<AnalysisProgress>) {
  state = { ...state, ...patch };
  listeners.forEach((l) => l(state));
}

export function onAnalysisProgress(l: Listener): () => void {
  listeners.add(l);
  l(state);
  return () => listeners.delete(l);
}

export async function getAnalysisCounts(): Promise<{ done: number; total: number }> {
  const db = await getDb();
  const r = await db.getFirstAsync<{ done: number; total: number }>(
    `SELECT (SELECT COUNT(*) FROM media_analysis WHERE version = ?) AS done,
            (SELECT COUNT(*) FROM media WHERE excluded = 0) AS total`,
    ANALYSIS_VERSION
  );
  return r ?? { done: 0, total: 0 };
}

/**
 * Analyzes videos one at a time, newest first, until done or stopped.
 * Runs while the app is open; stage 4 moves this to a background job while charging.
 */
export async function startAnalysis(): Promise<void> {
  if (state.running) return;
  stopRequested = false;
  const db = await getDb();
  const counts = await getAnalysisCounts();
  emit({ running: true, done: counts.done, total: counts.total, secPerVideo: null });

  let processed = 0;
  let spent = 0;
  try {
    while (!stopRequested) {
      const next = await db.getFirstAsync<{ id: string; duration_ms: number | null }>(
        `SELECT m.id, m.duration_ms FROM media m
         LEFT JOIN media_analysis a ON a.media_id = m.id
         WHERE m.excluded = 0 AND (a.media_id IS NULL OR a.version < ?)
         ORDER BY m.taken_at DESC LIMIT 1`,
        ANALYSIS_VERSION
      );
      if (!next) break;

      const t0 = Date.now();
      let samplesJson: string | null = null;
      let score = null;
      let error: string | null = null;
      try {
        const res = await ReliveAnalyzer.analyzeVideo(next.id, sampleCount(next.duration_ms ?? 0));
        samplesJson = JSON.stringify(res.samples);
        score = scoreVideo(res.samples);
        if (!score) error = 'no frames';
      } catch (e) {
        error = String(e).slice(0, 300);
      }
      const ms = Date.now() - t0;
      await db.runAsync(
        `INSERT INTO media_analysis (media_id, version, analyzed_at, ms_taken, samples, quality, interest, best_ms,
           usable, faces_max, smile_max, error)
         VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
         ON CONFLICT(media_id) DO UPDATE SET version=excluded.version, analyzed_at=excluded.analyzed_at,
           ms_taken=excluded.ms_taken, samples=excluded.samples, quality=excluded.quality, interest=excluded.interest,
           best_ms=excluded.best_ms, usable=excluded.usable, faces_max=excluded.faces_max,
           smile_max=excluded.smile_max, error=excluded.error`,
        next.id, ANALYSIS_VERSION, Date.now(), ms, samplesJson,
        score?.quality ?? null, score?.interest ?? null, score?.bestMomentMs ?? null, score?.usable ?? null,
        score?.facesMax ?? null, score?.smileMax ?? null, error
      );

      processed++;
      spent += ms;
      emit({ done: state.done + 1, secPerVideo: spent / processed / 1000 });
      if (processed % 10 === 0) await refreshEventScores();
    }
  } finally {
    await refreshEventScores();
    emit({ running: false });
  }
}

export function stopAnalysis() {
  stopRequested = true;
}
