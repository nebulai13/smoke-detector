import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, problem, renderApp } from '@/test/app';
import { server } from '@/test/server';

// Leagues (HLD §6.2, slice 3c; SRS FR-COMP-06 to FR-COMP-08): the user and their friends over a week, a month,
// a quarter or half a year, and the XP of the week. While a period runs, of a friend only "ahead, level or
// behind" is shown: the app shows what the server gives and works nothing out about anybody.

type Schemas = components['schemas'];
type League = Schemas['League'];
type Entry = Schemas['LeagueEntry'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const ME = person(1, 'Kim');
const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');
const DAVE = person(4, 'Dave');

const entry = (user: PublicUser, over: Partial<Entry> = {}): Entry => ({
  rank: null,
  standing: null,
  user,
  you: false,
  reductionPercent: null,
  smokeFreeDays: 1,
  checkIns: 2,
  countedDays: 2,
  ...over,
});

const RUNNING: League = {
  type: 'week',
  period: '2026-W47',
  startsOn: '2026-11-16',
  endsOn: '2026-11-22',
  final: false,
  entries: [
    entry(BOB, { standing: 'ahead' }),
    entry(ME, { you: true, rank: 2, reductionPercent: 50 }),
    entry(CAROL, { standing: 'behind' }),
    entry(DAVE, { smokeFreeDays: null, checkIns: null, countedDays: null }),
  ],
  award: null,
};

const FINAL: League = {
  type: 'week',
  period: '2026-W46',
  startsOn: '2026-11-09',
  endsOn: '2026-11-15',
  final: true,
  entries: [
    entry(BOB, { rank: 1, reductionPercent: 62, smokeFreeDays: 3, checkIns: 7, countedDays: 7 }),
    entry(ME, { you: true, rank: 2, reductionPercent: 50, smokeFreeDays: 1, checkIns: 7, countedDays: 7 }),
    // A result over fewer than seven days: ranked, without a percentage.
    entry(CAROL, { rank: 3, reductionPercent: null, smokeFreeDays: 0, checkIns: 3, countedDays: 3 }),
    entry(DAVE, { smokeFreeDays: null, checkIns: null, countedDays: null }),
  ],
  award: { rank: 2, participants: 3, xp: 100 },
};

/** `GET /leagues` answers by the `period` asked for, and notes every question. */
function givenLeagues(byPeriod: Record<string, League | Response>) {
  const asked: string[] = [];
  server.use(
    http.get(`${BASE}/leagues`, ({ request }) => {
      const url = new URL(request.url);
      asked.push(url.search);
      const answer = byPeriod[url.searchParams.get('period') ?? ''];
      if (answer === undefined) {
        return problem(404, 'league_not_found');
      }

      return answer instanceof Response ? answer : HttpResponse.json(answer);
    }),
  );

  return asked;
}

async function open(byPeriod: Record<string, League | Response> = { current: RUNNING }) {
  givenSomebodyIsSignedIn();
  const asked = givenLeagues(byPeriod);
  const app = renderApp('/leagues');
  await screen.findByRole('heading', { level: 1, name: 'Leagues' });

  return { app, asked };
}

const table = () => screen.getByRole('list', { name: 'Standings' });
const rows = () => within(table()).getAllByRole('listitem');

describe('leagues', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('the main menu leads to the leagues, and the week is shown first', async () => {
    givenSomebodyIsSignedIn();
    const asked = givenLeagues({ current: RUNNING });
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Leagues' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Leagues' })).toBeInTheDocument();
    expect(app.where()).toBe('/leagues');
    await screen.findByRole('list', { name: 'Standings' });
    expect(asked).toEqual(['?type=week&period=current']);
    expect(screen.getByRole('button', { name: 'Week' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Month' })).toHaveAttribute('aria-pressed', 'false');
  });

  it('FR-COMP-06: nobody who is signed out sees the leagues', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/leagues');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-COMP-08: a running league shows the own rank and percentage, and of friends only ahead or behind', async () => {
    await open();

    await screen.findByRole('list', { name: 'Standings' });
    expect(screen.getByText('16 November to 22 November 2026')).toBeInTheDocument();
    expect(rows().map((row) => row.textContent)).toEqual([
      expect.stringMatching(/^Bob.*ahead of you$/) as string,
      expect.stringMatching(/^2\.\s*You.*50 % less/) as string,
      expect.stringMatching(/^Carol.*behind you$/) as string,
      expect.stringMatching(/^Dave.*No day counts yet$/) as string,
    ]);
    // Of a friend no rank and no percentage while it runs, and never a "null".
    expect(rows()[0]).not.toHaveTextContent('%');
    expect(rows()[0]).not.toHaveTextContent('1.');
    expect(table()).not.toHaveTextContent('null');
    expect(rows()[1]).toHaveAttribute('aria-current', 'true');
    expect(screen.getByText('This league is still running. Of your friends you see who is ahead, over the days that are final for both of you.')).toBeInTheDocument();
  });

  it('FR-COMP-08: a friend who is level is said to be level, and an own entry without a day says so', async () => {
    await open({
      current: { ...RUNNING, entries: [entry(ME, { you: true, rank: 1, reductionPercent: 0 }), entry(BOB, { standing: 'level' })] },
    });

    await screen.findByRole('list', { name: 'Standings' });
    expect(rows()[1]).toHaveTextContent(/^Bob.*level with you$/);
    expect(rows()[0]).toHaveTextContent('0 % less');
  });

  it('FR-COMP-06: more smoked than the baseline is said without a minus sign', async () => {
    await open({ current: { ...RUNNING, entries: [entry(ME, { you: true, rank: 1, reductionPercent: -8 })] } });

    await screen.findByRole('list', { name: 'Standings' });
    expect(rows()[0]).toHaveTextContent('8 % more');
    expect(rows()[0]).not.toHaveTextContent('-8');
  });

  it('FR-COMP-08: a final league shows the ranks, the percentages that are there, and what the user won', async () => {
    const { app, asked } = await open({ current: RUNNING, '2026-W46': FINAL });
    await screen.findByRole('list', { name: 'Standings' });

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    await screen.findByText('9 November to 15 November 2026');
    expect(asked).toEqual(['?type=week&period=current', '?type=week&period=2026-W46']);
    expect(rows().map((row) => row.textContent)).toEqual([
      expect.stringMatching(/^1\.\s*Bob.*62 % less/) as string,
      expect.stringMatching(/^2\.\s*You.*50 % less/) as string,
      expect.stringMatching(/^3\.\s*Carol/) as string,
      expect.stringMatching(/^Dave.*No day counted$/) as string,
    ]);
    expect(rows()[2]).not.toHaveTextContent('%');
    expect(rows()[2]).toHaveTextContent('too few days for a percentage');
    expect(screen.getByText('You finished 2nd of 3 and earned 100 XP.')).toBeInTheDocument();
    expect(screen.queryByText(/still running/)).not.toBeInTheDocument();

    // And back to the running one.
    await app.user.click(screen.getByRole('button', { name: 'The current one' }));
    await screen.findByText('16 November to 22 November 2026');
  });

  it.each([
    [{ rank: 1, participants: 4, xp: 150 }, 'You finished 1st of 4 and earned 150 XP.'],
    [{ rank: 3, participants: 5, xp: 50 }, 'You finished 3rd of 5 and earned 50 XP.'],
    [{ rank: 4, participants: 5, xp: 0 }, 'You finished 4th of 5.'],
    [{ rank: 1, participants: 2, xp: 0 }, 'You finished 1st of 2.'],
    [{ rank: 11, participants: 12, xp: 0 }, 'You finished 11th of 12.'],
    [{ rank: 22, participants: 30, xp: 0 }, 'You finished 22nd of 30.'],
  ])('FR-COMP-08: the award %j is said as "%s"', async (award, words) => {
    await open({ current: { ...FINAL, award } });

    expect(await screen.findByText(words)).toBeInTheDocument();
  });

  it.each([
    ['Month', 'month', { startsOn: '2026-11-01', endsOn: '2026-11-30', period: '2026-11' }, '2026-10'],
    ['Quarter', 'quarter', { startsOn: '2026-10-01', endsOn: '2026-12-31', period: '2026-Q4' }, '2026-Q3'],
    ['Half-year', 'half_year', { startsOn: '2026-07-01', endsOn: '2026-12-31', period: '2026-H2' }, '2026-H1'],
  ] as const)('FR-COMP-06: the %s league is asked for by its type, and the one before by its key', async (name, type, dates, before) => {
    givenSomebodyIsSignedIn();
    const asked: string[] = [];
    server.use(
      http.get(`${BASE}/leagues`, ({ request }) => {
        const url = new URL(request.url);
        asked.push(url.search);

        return HttpResponse.json({ ...RUNNING, ...dates, type: url.searchParams.get('type') });
      }),
    );
    const app = renderApp('/leagues');
    await screen.findByRole('list', { name: 'Standings' });

    await app.user.click(screen.getByRole('button', { name }));
    await waitFor(() => {
      expect(asked).toContain(`?type=${type}&period=current`);
    });
    expect(screen.getByRole('button', { name })).toHaveAttribute('aria-pressed', 'true');
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'The one before' })).toBeEnabled();
    });
    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    await waitFor(() => {
      expect(asked.at(-1)).toBe(`?type=${type}&period=${before}`);
    });
  });

  it.each([
    ['2026-11-16', '2026-W46'],
    // The first ISO week of 2027 begins on 4 January: the week before is the 53rd of 2026.
    ['2027-01-04', '2026-W53'],
    // The first ISO week of 2026 begins on 29 December 2025: the week before is the 52nd of 2025.
    ['2025-12-29', '2025-W52'],
    ['2026-01-05', '2026-W01'],
  ])('FR-COMP-06: the week before the one that starts on %s is %s', async (startsOn, before) => {
    givenSomebodyIsSignedIn();
    const asked: string[] = [];
    server.use(
      http.get(`${BASE}/leagues`, ({ request }) => {
        asked.push(new URL(request.url).searchParams.get('period') ?? '');

        return HttpResponse.json({ ...RUNNING, startsOn });
      }),
    );
    const app = renderApp('/leagues');
    await screen.findByRole('list', { name: 'Standings' });

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    await waitFor(() => {
      expect(asked).toEqual(['current', before]);
    });
  });

  it('FR-COMP-06: a period that has not begun for the user says so, and the way back stays', async () => {
    const { app } = await open({ current: RUNNING });
    await screen.findByRole('list', { name: 'Standings' });

    // No league before this one: the server answers `league_not_found`.
    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    expect(await screen.findByText('There is no league for you in this period.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    await app.user.click(screen.getByRole('button', { name: 'The current one' }));
    await screen.findByText('16 November to 22 November 2026');
  });

  it('FR-COMP-07: the XP of the week are a ranking of their own', async () => {
    const { app } = await open();
    await screen.findByRole('list', { name: 'Standings' });
    server.use(
      http.get(`${BASE}/leagues/xp`, () =>
        HttpResponse.json({
          period: '2026-W47',
          startsOn: '2026-11-16',
          endsOn: '2026-11-22',
          entries: [
            { rank: 1, user: BOB, you: false, xp: 1320 },
            { rank: 2, user: ME, you: true, xp: 140 },
            { rank: 2, user: CAROL, you: false, xp: 140 },
          ],
        }),
      ),
    );

    await app.user.click(screen.getByRole('button', { name: 'XP of the week' }));

    await waitFor(() => {
      expect(rows().map((row) => row.textContent)).toEqual([
        expect.stringMatching(/^1\.\s*Bob.*1,320 XP$/) as string,
        expect.stringMatching(/^2\.\s*You.*140 XP$/) as string,
        expect.stringMatching(/^2\.\s*Carol.*140 XP$/) as string,
      ]);
    });
    expect(screen.getByRole('button', { name: 'XP of the week' })).toHaveAttribute('aria-pressed', 'true');
    // The XP are those of the running week: there is no "one before".
    expect(screen.queryByRole('button', { name: 'The one before' })).not.toBeInTheDocument();
    expect(screen.getByText('XP say how active somebody was, not how much they smoked.')).toBeInTheDocument();
  });

  it('the league cannot be loaded: it says so and tries again when asked', async () => {
    givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/leagues`, () => HttpResponse.error()));
    const app = renderApp('/leagues');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('heading', { level: 1, name: 'Leagues' })).toBeInTheDocument();

    givenLeagues({ current: RUNNING });
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('list', { name: 'Standings' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-COMP-06: the answer to an earlier click does not replace the league that was asked for last', async () => {
    givenSomebodyIsSignedIn();
    let releaseMonth: () => void = () => undefined;
    server.use(
      http.get(`${BASE}/leagues`, async ({ request }) => {
        const type = new URL(request.url).searchParams.get('type');
        if (type === 'month') {
          await new Promise<void>((resolve) => {
            releaseMonth = resolve;
          });

          return HttpResponse.json({ ...RUNNING, type: 'month', period: '2026-11', startsOn: '2026-11-01', endsOn: '2026-11-30' });
        }

        return HttpResponse.json(type === 'quarter' ? { ...RUNNING, type: 'quarter', period: '2026-Q4', startsOn: '2026-10-01', endsOn: '2026-12-31' } : RUNNING);
      }),
    );
    const app = renderApp('/leagues');
    await screen.findByRole('list', { name: 'Standings' });

    await app.user.click(screen.getByRole('button', { name: 'Month' }));
    await app.user.click(screen.getByRole('button', { name: 'Quarter' }));
    await screen.findByText('1 October to 31 December 2026');
    releaseMonth();
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(screen.getByText('1 October to 31 December 2026')).toBeInTheDocument();
    expect(screen.queryByText('1 November to 30 November 2026')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Quarter' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('FR-I18N-01: the leagues in German', async () => {
    givenSomebodyIsSignedIn({ me: member({ locale: 'de' }) });
    givenLeagues({ current: RUNNING });
    renderApp('/leagues');

    expect(await screen.findByRole('heading', { level: 1, name: 'Ligen' })).toBeInTheDocument();
    const standings = await screen.findByRole('list', { name: 'Stand' });
    const items = within(standings).getAllByRole('listitem');
    expect(items[0]).toHaveTextContent(/^Bob.*vor dir$/);
    expect(items[1]).toHaveTextContent(/^2\.\s*Du.*50 % weniger/);
    expect(items[2]).toHaveTextContent(/^Carol.*hinter dir$/);
    expect(screen.getByText('16. November bis 22. November 2026')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Woche' })).toHaveAttribute('aria-pressed', 'true');
  });
});
