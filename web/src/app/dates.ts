import type { Language } from '@/i18n';

// Local days of the user as the server names them (`YYYY-MM-DD`). Worked out from the date string alone, never from
// the clock or the time zone of the device: the user's day is the server's word (HLD §6.2 "Earlier days").

function parts(date: string): [number, number, number] {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (match === null) {
    throw new RangeError(`Not a date: ${date}`);
  }

  return [Number(match[1]), Number(match[2]), Number(match[3])];
}

/** The day `days` after `date` (before it, for a negative number). */
export function addDays(date: string, days: number): string {
  const [year, month, day] = parts(date);

  return new Date(Date.UTC(year, month - 1, day + days)).toISOString().slice(0, 10);
}

/** "30 November" or "30. November": the day and the month, in the language of the app. */
export function dayAndMonth(date: string, language: Language): string {
  const [year, month, day] = parts(date);
  // British English puts the day first, as the German does; the US order ("November 30") reads oddly next to it.
  const locale = language === 'en' ? 'en-GB' : language;

  return new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'long', timeZone: 'UTC' }).format(new Date(Date.UTC(year, month - 1, day)));
}

/** "22 November 2026" or "22. November 2026": the day, the month and the year, in the language of the app. */
export function dayMonthAndYear(date: string, language: Language): string {
  const [year, month, day] = parts(date);
  const locale = language === 'en' ? 'en-GB' : language;

  return new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' }).format(
    new Date(Date.UTC(year, month - 1, day)),
  );
}

/**
 * The two ends of a period, for "16 November to 22 November 2026". A period the user looks back on may be of an
 * earlier year, so the year is always said, once at the end; and at both ends when the period crosses New Year
 * ("28 December 2026 to 3 January 2027"), as one year at the end would be wrong for the start.
 */
export function periodEnds(startsOn: string, endsOn: string, language: Language): { from: string; to: string } {
  const sameYear = parts(startsOn)[0] === parts(endsOn)[0];

  return {
    from: sameYear ? dayAndMonth(startsOn, language) : dayMonthAndYear(startsOn, language),
    to: dayMonthAndYear(endsOn, language),
  };
}

/** Formats a moment in the account's time zone; a zone this browser does not know falls back to UTC. */
function formatAt(instant: string, timeZone: string, language: Language, options: Intl.DateTimeFormatOptions): string {
  const locale = language === 'en' ? 'en-GB' : language;
  const moment = new Date(instant);
  try {
    return new Intl.DateTimeFormat(locale, { ...options, timeZone }).format(moment);
  } catch {
    return new Intl.DateTimeFormat(locale, { ...options, timeZone: 'UTC' }).format(moment);
  }
}

/**
 * The day and the month of a moment (`2026-12-04T12:00:00Z`) in the account's time zone (`me.timeZone`), not the
 * device's. A zone this browser does not know falls back to UTC.
 */
export function dayAndMonthAt(instant: string, timeZone: string, language: Language): string {
  return formatAt(instant, timeZone, language, { day: 'numeric', month: 'long' });
}

/** "22 November 2026" or "22. November 2026" for a moment, in the account's time zone (as `dayAndMonthAt`). */
export function dayMonthAndYearAt(instant: string, timeZone: string, language: Language): string {
  return formatAt(instant, timeZone, language, { day: 'numeric', month: 'long', year: 'numeric' });
}

/** "08:00" for a moment, in the account's time zone (as `dayAndMonthAt`): a 24-hour clock in both languages. */
export function timeAt(instant: string, timeZone: string, language: Language): string {
  return formatAt(instant, timeZone, language, { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
}
