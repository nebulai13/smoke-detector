import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, member, problem, renderApp } from '@/test/app';
import { server } from '@/test/server';

// What the audit of the leagues screen found (3 December 2026): a past period without its year, results that
// are not announced, a friend's rank that only the server kept away, and cases without a test.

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

const league = (over: Partial<League> = {}): League => ({
  type: 'week',
  period: '2026-W47',
  startsOn: '2026-11-16',
  endsOn: '2026-11-22',
  final: false,
  entries: [entry(ME, { you: true, rank: 1, reductionPercent: 50 }), entry(BOB, { standing: 'behind' })],
  award: null,
  ...over,
});

function givenLeagues(byPeriod: Record<string, League | Response>) {
  server.use(
    http.get(`${BASE}/leagues`, ({ request }) => {
      const answer = byPeriod[new URL(request.url).searchParams.get('period') ?? ''];
      if (answer === undefined) {
        return problem(404, 'league_not_found');
      }

      return answer instanceof Response ? answer.clone() : HttpResponse.json(answer);
    }),
  );
}

async function open(byPeriod: Record<string, League | Response>, language: 'de' | 'en' = 'en') {
  givenSomebodyIsSignedIn({ me: member({ locale: language }) });
  givenLeagues(byPeriod);
  const app = renderApp('/leagues');
  await screen.findByRole('heading', { level: 1, name: language === 'en' ? 'Leagues' : 'Ligen' });

  return app;
}

const rows = () => within(screen.getByRole('list', { name: 'Standings' })).getAllByRole('listitem');

describe('leagues: what the audit found', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-COMP-06: a period says its year, and both years when it crosses one', async () => {
    const app = await open({
      current: league({ period: '2027-W01', startsOn: '2027-01-04', endsOn: '2027-01-10' }),
      '2026-W53': league({ period: '2026-W53', startsOn: '2026-12-28', endsOn: '2027-01-03', final: true }),
    });
    expect(await screen.findByText('4 January to 10 January 2027')).toBeInTheDocument();

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    expect(await screen.findByText('28 December 2026 to 3 January 2027')).toBeInTheDocument();
  });

  it('FR-COMP-08: a period that is over and has no final result is not called running (found with the real server)', async () => {
    // The server calls a league final only when a result is stored for the user: a week before the user's first
    // day, or one whose result is still being worked out, stays "not final" although it is over.
    const app = await open({
      current: league(),
      '2026-W46': league({ period: '2026-W46', startsOn: '2026-11-09', endsOn: '2026-11-15', final: false }),
    });
    await screen.findByText('16 November to 22 November 2026');
    expect(screen.getByText(/^This league is still running\./)).toBeInTheDocument();

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    await screen.findByText('9 November to 15 November 2026');
    expect(screen.queryByText(/still running/)).not.toBeInTheDocument();
    expect(screen.getByText('This period is over. There is no final result for you: it is still being worked out, or you were not in it.')).toBeInTheDocument();
  });

  it('FR-I18N-01: the years in German', async () => {
    await open({ current: league({ period: '2026-W53', startsOn: '2026-12-28', endsOn: '2027-01-03' }) }, 'de');

    expect(await screen.findByText('28. Dezember 2026 bis 3. Januar 2027')).toBeInTheDocument();
  });

  it('NFR-09: which period is shown is said in a live region that is in the page before the league is', async () => {
    let release: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      release = resolve;
    });
    givenSomebodyIsSignedIn();
    server.use(
      http.get(`${BASE}/leagues`, async () => {
        await held;

        return HttpResponse.json(league());
      }),
    );
    renderApp('/leagues');
    await screen.findByRole('heading', { level: 1, name: 'Leagues' });
    const live = document.querySelector('main [aria-live="polite"]');
    expect(live).not.toBeNull();

    release();

    const dates = await screen.findByText('16 November to 22 November 2026');
    expect(dates.closest('[aria-live="polite"]')).toBe(live);
  });

  it('NFR-09: a period without a league is said in the same live region', async () => {
    const app = await open({ current: league() });
    const dates = await screen.findByText('16 November to 22 November 2026');
    const live = dates.closest('[aria-live="polite"]');
    expect(live).not.toBeNull();

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    const none = await screen.findByText('There is no league for you in this period.');
    expect(none.closest('[aria-live="polite"]')).toBe(live);
  });

  it('FR-COMP-08: a rank or a percentage of a friend in a running league is not shown, even if the server sent one', async () => {
    await open({
      current: league({
        entries: [entry(ME, { you: true, rank: 2, reductionPercent: 50 }), entry(BOB, { standing: 'ahead', rank: 1, reductionPercent: 77 })],
      }),
    });
    await screen.findByRole('list', { name: 'Standings' });

    expect(rows()[1]).toHaveTextContent(/^Bob.*ahead of you$/);
    expect(rows()[1]).not.toHaveTextContent('77');
    expect(rows()[1]).not.toHaveTextContent('%');
    expect(rows()[1]).not.toHaveTextContent('1.');
  });

  it('FR-COMP-08: an own entry without a day says so, running and final', async () => {
    const own = entry(ME, { you: true, smokeFreeDays: null, checkIns: null, countedDays: null });
    const app = await open({
      current: league({ entries: [own, entry(BOB)] }),
      '2026-W46': league({ period: '2026-W46', startsOn: '2026-11-09', endsOn: '2026-11-15', final: true, entries: [entry(BOB, { rank: 1, reductionPercent: 10 }), own] }),
    });
    await screen.findByRole('list', { name: 'Standings' });
    expect(rows()[0]).toHaveTextContent(/^You.*No day counts yet$/);
    expect(rows()[1]).toHaveTextContent(/^Bob.*compared once you have a final day$/);

    await app.user.click(screen.getByRole('button', { name: 'The one before' }));

    await screen.findByText('9 November to 15 November 2026');
    expect(rows()[1]).toHaveTextContent(/^You.*No day counted$/);
  });

  it('FR-COMP-06: alone in a league, the way to the friends is offered', async () => {
    const app = await open({ current: league({ entries: [entry(ME, { you: true, rank: 1, reductionPercent: 50 })] }) });
    await screen.findByRole('list', { name: 'Standings' });

    expect(screen.getByText('Nobody to compare with yet.')).toBeInTheDocument();
    await app.user.click(within(screen.getByRole('main')).getByRole('link', { name: 'Add friends' }));

    expect(app.where()).toBe('/friends');
  });

  it('FR-COMP-06: with a friend in the league nothing is said about adding friends', async () => {
    await open({ current: league() });
    await screen.findByRole('list', { name: 'Standings' });

    expect(screen.queryByText('Nobody to compare with yet.')).not.toBeInTheDocument();
  });

  it.each([
    ['en', 'Set up your plan first: a league needs it.'],
    ['de', 'Richte zuerst deinen Plan ein: Eine Liga braucht ihn.'],
  ] as const)('FR-COMP-06: without a plan the league says what is missing (%s)', async (language, words) => {
    await open({ current: problem(409, 'plan_required') }, language);

    expect(await screen.findByRole('alert')).toHaveTextContent(words);
  });

  it('FR-COMP-07: the XP of the week cannot be loaded: it says so, and tries the XP again when asked', async () => {
    const app = await open({ current: league() });
    await screen.findByRole('list', { name: 'Standings' });
    let fail = true;
    server.use(
      http.get(`${BASE}/leagues/xp`, () =>
        fail
          ? problem(503, 'service_unavailable')
          : HttpResponse.json({ period: '2026-W47', startsOn: '2026-11-16', endsOn: '2026-11-22', entries: [{ rank: 1, user: ME, you: true, xp: 140 }] }),
      ),
    );

    await app.user.click(screen.getByRole('button', { name: 'XP of the week' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.queryByRole('list', { name: 'Standings' })).not.toBeInTheDocument();

    fail = false;
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    await waitFor(() => {
      expect(rows().map((row) => row.textContent)).toEqual([expect.stringMatching(/^1\.\s*You.*140 XP$/) as string]);
    });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-COMP-06: a late failure of an earlier click does not replace the league that was asked for last', async () => {
    let fail: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      fail = resolve;
    });
    givenSomebodyIsSignedIn();
    server.use(
      http.get(`${BASE}/leagues`, async ({ request }) => {
        const type = new URL(request.url).searchParams.get('type');
        if (type === 'month') {
          await held;

          return problem(503, 'service_unavailable');
        }

        return HttpResponse.json(type === 'quarter' ? league({ type: 'quarter', period: '2026-Q4', startsOn: '2026-10-01', endsOn: '2026-12-31' }) : league());
      }),
    );
    const app = renderApp('/leagues');
    await screen.findByText('16 November to 22 November 2026');

    await app.user.click(screen.getByRole('button', { name: 'Month' }));
    await app.user.click(screen.getByRole('button', { name: 'Quarter' }));
    await screen.findByText('1 October to 31 December 2026');
    fail();
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByText('1 October to 31 December 2026')).toBeInTheDocument();
  });
});
