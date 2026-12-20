import { countLabel, formatBytes, formatDate, formatDuration, formatTotalDuration, timeAgo } from '../format/format';

describe('format', () => {
  it('formats clip durations', () => {
    expect(formatDuration(0)).toBe('0:00');
    expect(formatDuration(9_400)).toBe('0:09');
    expect(formatDuration(75_000)).toBe('1:15');
    expect(formatDuration(3_725_000)).toBe('1:02:05');
    expect(formatDuration(null)).toBe('0:00');
  });

  it('formats total length in natural Hebrew', () => {
    expect(formatTotalDuration(40 * 60000)).toBe('40 דקות');
    expect(formatTotalDuration(60 * 60000)).toBe('שעה אחת');
    expect(formatTotalDuration(120 * 60000)).toBe('שעתיים');
    expect(formatTotalDuration((12 * 60 + 5) * 60000)).toBe('12 שעות ו-5 דקות');
    expect(formatTotalDuration(61 * 60000)).toBe('שעה אחת ודקה אחת');
  });

  it('uses the singular for one item', () => {
    expect(countLabel(1, 'סרטון', 'סרטונים')).toBe('סרטון אחד');
    expect(countLabel(0, 'סרטון', 'סרטונים')).toBe('0 סרטונים');
    expect(countLabel(1, 'יציאה', 'יציאות', true)).toBe('יציאה אחת');
  });

  it('formats sizes and day-first dates', () => {
    expect(formatBytes(1_400_000_000)).toBe('1.4 GB');
    expect(formatBytes(350_000_000)).toBe('350 MB');
    expect(formatDate(new Date(2021, 2, 14).getTime())).toBe('14.3.2021');
  });

  it('says how long ago', () => {
    const now = 1_000_000_000_000;
    expect(timeAgo(now - 10_000, now)).toBe('עכשיו');
    expect(timeAgo(now - 5 * 60_000, now)).toBe('לפני 5 דקות');
    expect(timeAgo(now - 2 * 3_600_000, now)).toBe('לפני שעתיים');
    expect(timeAgo(now - 26 * 3_600_000, now)).toBe('אתמול');
  });
});
