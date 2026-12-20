import type { EventKind } from './cluster';

const MONTHS = ['ינואר', 'פברואר', 'מרץ', 'אפריל', 'מאי', 'יוני', 'יולי', 'אוגוסט', 'ספטמבר', 'אוקטובר', 'נובמבר', 'דצמבר'];
const DAYS = ['יום ראשון', 'יום שני', 'יום שלישי', 'יום רביעי', 'יום חמישי', 'יום שישי', 'שבת'];

export const KIND_LABEL: Record<EventKind, string> = {
  trip: 'טיול',
  outing: 'יציאה',
  day: 'יום',
  moment: 'רגע',
};

export function monthName(m: number) {
  return MONTHS[m];
}

/** "14 במרץ 2021" */
export function hebrewDate(ms: number, withYear = true): string {
  const d = new Date(ms);
  return `${d.getDate()} ב${MONTHS[d.getMonth()]}${withYear ? ` ${d.getFullYear()}` : ''}`;
}

/**
 * Date line for an event:
 *   one day      → "יום שישי, 14 במרץ 2021"
 *   same month   → "3–6 באפריל 2022"
 *   across months→ "28 במרץ – 2 באפריל 2022"
 *   across years → "30 בדצמבר 2021 – 2 בינואר 2022"
 */
export function eventDateLine(start: number, end: number, days: number): string {
  const a = new Date(start);
  const b = new Date(end);
  if (days <= 1) return `${DAYS[a.getDay()]}, ${hebrewDate(start)}`;
  if (a.getFullYear() !== b.getFullYear()) return `${hebrewDate(start)} – ${hebrewDate(end)}`;
  if (a.getMonth() !== b.getMonth()) return `${hebrewDate(start, false)} – ${hebrewDate(end)}`;
  return `${a.getDate()}–${b.getDate()} ב${MONTHS[a.getMonth()]} ${a.getFullYear()}`;
}

/** Short title until place names arrive (stage 2b): "טיול של 4 ימים", "יציאה", ... */
export function eventTitle(kind: EventKind, days: number): string {
  if (kind === 'trip') return days === 2 ? 'טיול של יומיים' : `טיול של ${days} ימים`;
  if (kind === 'outing') return 'יציאה מחוץ לבית';
  if (kind === 'day') return 'יום של זיכרונות';
  return 'רגע קטן';
}
