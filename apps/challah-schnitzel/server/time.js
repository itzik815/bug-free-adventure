// All business time is Jerusalem wall-clock time, wherever the server runs.
const fmt = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Jerusalem', hourCycle: 'h23', weekday: 'short',
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
});
const DOW = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };

export function local(date) {
  const p = Object.fromEntries(fmt.formatToParts(date).map((x) => [x.type, x.value]));
  return { date: `${p.year}-${p.month}-${p.day}`, dow: DOW[p.weekday], minutes: +p.hour * 60 + +p.minute };
}

const mins = (hhmm) => { const [h, m] = hhmm.split(':').map(Number); return h * 60 + m; };
const prevDate = (d) => new Date(Date.parse(d + 'T12:00:00Z') - 864e5).toISOString().slice(0, 10);

export function isOpenAt(settings, date) {
  const t = local(date);
  const closed = new Set(settings.closedDates.map((c) => c.date));
  if (!closed.has(t.date)) {
    for (const [o, c] of settings.hours[t.dow]) {
      const a = mins(o), b = mins(c);
      if (b > a ? t.minutes >= a && t.minutes < b : t.minutes >= a) return true;
    }
  }
  // a window that began yesterday and runs past midnight
  if (!closed.has(prevDate(t.date))) {
    for (const [o, c] of settings.hours[(t.dow + 6) % 7]) {
      if (mins(c) <= mins(o) && t.minutes < mins(c)) return true;
    }
  }
  return false;
}

const STEP = 15 * 60e3;

/** What a customer may choose right now: asap and/or 15-minute slots inside opening hours. */
export function availability(settings, now = new Date()) {
  const configured = settings.hours.some((d) => d.length);
  const open = isOpenAt(settings, now);
  let reason = null;
  if (settings.ordersPaused) reason = 'paused';
  else if (!configured) reason = 'no_hours';
  else if (!open) reason = 'closed';

  const slots = [];
  if (!settings.ordersPaused && configured && (open || settings.preorderDays > 0)) {
    const last = local(new Date(now.getTime() + settings.preorderDays * 864e5)).date;
    const first = Math.ceil((now.getTime() + STEP * 2) / STEP) * STEP;
    for (let t = first; t < now.getTime() + (settings.preorderDays + 1) * 864e5; t += STEP) {
      const d = new Date(t);
      if (local(d).date > last) break;
      if (isOpenAt(settings, d)) slots.push(d.toISOString());
    }
  }
  return { open: open && !settings.ordersPaused, asap: open && !settings.ordersPaused, slots, reason };
}
