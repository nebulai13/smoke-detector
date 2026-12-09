import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, TWO_DAYS_AGO, YESTERDAY, day, givenSomebodyIsSignedIn, member, progress, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// A check-in of an earlier day whose streak a later open day has ended (SRS FR-GAME-06; decided by the owner on
// 2026-12-09): the server leaves the streak out of what the day celebrates, and the screen says which day is still
// open and that checking it in keeps the streak.

type DayEvent = components['schemas']['DayEvent'];

const NO_STREAK: DayEvent[] = [{ type: 'checked_in' }, { type: 'under_limit_day', value: 4 }];
const WITH_STREAK: DayEvent[] = [...NO_STREAK, { type: 'streak_extended', value: 4 }];

async function checkInTheDayBeforeYesterday(given: { events: DayEvent[]; yesterdayCheckedIn?: boolean; me?: Me }) {
  const me = given.me ?? member();
  givenSomebodyIsSignedIn({
    me,
    earlierDays: [day({ date: TWO_DAYS_AGO, count: 2, remaining: 3 }), day({ date: YESTERDAY, count: 1, remaining: 4, checkedIn: given.yesterdayCheckedIn ?? false })],
  });
  server.use(
    http.post(`${BASE}/days/:date/check-in`, ({ params }) =>
      HttpResponse.json({
        day: day({ date: String(params.date), count: 2, remaining: 3, checkedIn: true }),
        events: given.events,
        progress: progress({ checkInStreak: { current: given.events === NO_STREAK ? 0 : 4, longest: 9 } }),
      }),
    ),
  );
  const app = renderApp('/');
  const german = me.locale === 'de';
  const open = await screen.findByRole('region', { name: german ? 'Noch offen' : 'Still open' });
  await app.user.click(within(open).getByRole('button', { name: german ? 'Check-in für 30. November' : 'Check in 30 November' }));

  return app;
}

describe('a check-in whose streak a later open day has ended', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-GAME-06: says that yesterday is still open and that checking it in keeps the streak', async () => {
    await checkInTheDayBeforeYesterday({ events: NO_STREAK });

    const said = await screen.findByText('Yesterday is not checked in yet, and that ended your check-in streak. Check in yesterday while it is open, and the streak goes on.');
    // With what the day brought, in the region that is read out.
    expect(said.closest('[role="status"]')).not.toBeNull();
    expect(screen.queryByText(/^Check-in streak: \d+ days?\.$/)).not.toBeInTheDocument();
    // The way to do it is still there.
    expect(screen.getByRole('button', { name: 'Check in yesterday' })).toBeInTheDocument();
  });

  it('FR-GAME-06: says nothing of the kind when the day celebrates its streak', async () => {
    await checkInTheDayBeforeYesterday({ events: WITH_STREAK });

    expect(await screen.findByText('Check-in streak: 4 days.')).toBeInTheDocument();
    expect(screen.queryByText(/ended your check-in streak/)).not.toBeInTheDocument();
  });

  it('FR-GAME-06: says nothing of the kind when no later day is open and not checked in', async () => {
    // No streak in the answer for another reason (an app from before, a server that says less): nothing to point at.
    await checkInTheDayBeforeYesterday({ events: NO_STREAK, yesterdayCheckedIn: true });

    await screen.findByText(/^Checked in/);
    expect(screen.queryByText(/ended your check-in streak/)).not.toBeInTheDocument();
  });

  it('FR-ACC-09: in German', async () => {
    await checkInTheDayBeforeYesterday({ events: NO_STREAK, me: member({ locale: 'de' }) });

    expect(
      await screen.findByText('Für gestern fehlt noch der Check-in, und das hat deine Check-in-Serie beendet. Hol ihn nach, solange der Tag offen ist, dann läuft die Serie weiter.'),
    ).toBeInTheDocument();
  });
});
