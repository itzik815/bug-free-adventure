/** Hebrew-friendly formatting helpers. */

/** 75_000 → "1:15", 3_725_000 → "1:02:05". */
export function formatDuration(ms: number | null | undefined): string {
  if (ms == null || !Number.isFinite(ms) || ms < 0) return '0:00';
  const total = Math.round(ms / 1000);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const ss = String(s).padStart(2, '0');
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
}

/** Total library length in words: "12 שעות ו-5 דקות", "40 דקות", "שעה אחת". */
export function formatTotalDuration(ms: number): string {
  const minutes = Math.round(ms / 60000);
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  const hours = h === 1 ? 'שעה אחת' : h === 2 ? 'שעתיים' : `${h} שעות`;
  const mins = m === 1 ? 'דקה אחת' : `${m} דקות`;
  if (h === 0) return mins;
  if (m === 0) return hours;
  // Maqaf before a digit ("ו-5 דקות"), none before a word ("ודקה אחת").
  return m === 1 ? `${hours} ודקה אחת` : `${hours} ו-${mins}`;
}

/** Bytes → "1.4 GB" / "350 MB". */
export function formatBytes(bytes: number): string {
  if (bytes >= 1e9) return `${(bytes / 1e9).toFixed(1)} GB`;
  if (bytes >= 1e6) return `${Math.round(bytes / 1e6)} MB`;
  return `${Math.max(1, Math.round(bytes / 1e3))} KB`;
}

/**
 * Hebrew count with correct singular and gender:
 * (1, 'סרטון', 'סרטונים') → "סרטון אחד", (1, 'יציאה', 'יציאות', true) → "יציאה אחת".
 */
export function countLabel(n: number, one: string, many: string, feminine = false): string {
  if (n === 1) return `${one} ${feminine ? 'אחת' : 'אחד'}`;
  return `${n.toLocaleString('he-IL')} ${many}`;
}

/** Day-first Israeli date: "14.3.2021". */
export function formatDate(ms: number | null | undefined): string {
  if (ms == null) return '';
  const d = new Date(ms);
  return `${d.getDate()}.${d.getMonth() + 1}.${d.getFullYear()}`;
}

/** "עכשיו", "לפני 5 דקות", "לפני שעתיים", "לפני 3 ימים". */
export function timeAgo(ms: number, now: number = Date.now()): string {
  const sec = Math.max(0, Math.round((now - ms) / 1000));
  if (sec < 60) return 'עכשיו';
  const min = Math.round(sec / 60);
  if (min < 60) return min === 1 ? 'לפני דקה' : `לפני ${min} דקות`;
  const h = Math.round(min / 60);
  if (h < 24) return h === 1 ? 'לפני שעה' : h === 2 ? 'לפני שעתיים' : `לפני ${h} שעות`;
  const d = Math.round(h / 24);
  return d === 1 ? 'אתמול' : d === 2 ? 'לפני יומיים' : `לפני ${d} ימים`;
}
