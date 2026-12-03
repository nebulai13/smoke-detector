import { addDays } from './dates';

// The keys of the league periods (HLD §4.9 "Periods"): `2026-W47` (ISO week, the year of the key is the ISO year),
// `2026-11` (month), `2026-Q4` (quarter), `2026-H2` (half-year). Worked out from the date string alone, in UTC, never
// from the clock or the time zone of the device: the dates of a period are the server's word.

export type PeriodType = 'week' | 'month' | 'quarter' | 'half_year';

const pad = (number: number): string => String(number).padStart(2, '0');

/** The key of the period of `type` that holds the day `date` (`YYYY-MM-DD`). */
export function periodOf(type: PeriodType, date: string): string {
  const day = new Date(`${date}T00:00:00Z`);
  if (Number.isNaN(day.getTime()) || !/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    throw new RangeError(`Not a date: ${date}`);
  }
  const year = day.getUTCFullYear();
  const month = day.getUTCMonth() + 1;
  switch (type) {
    case 'week': {
      // The ISO week is the one of its Thursday, and so is its year.
      const weekday = (day.getUTCDay() + 6) % 7;
      const thursday = new Date(day.getTime() + (3 - weekday) * 86_400_000);
      const isoYear = thursday.getUTCFullYear();
      const firstOfYear = Date.UTC(isoYear, 0, 1);
      const week = Math.floor((thursday.getTime() - firstOfYear) / (7 * 86_400_000)) + 1;

      return `${isoYear}-W${pad(week)}`;
    }
    case 'month':
      return `${year}-${pad(month)}`;
    case 'quarter':
      return `${year}-Q${Math.ceil(month / 3)}`;
    case 'half_year':
      return `${year}-H${month <= 6 ? 1 : 2}`;
  }
}

/** The key of the period before the one that starts on `startsOn`: the period of the day before it. */
export const periodBefore = (type: PeriodType, startsOn: string): string => periodOf(type, addDays(startsOn, -1));
