import { cleanup, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import {
  BASE,
  day,
  givenSomebodyIsSignedIn,
  member,
  problem,
  progress,
  renderApp,
  TODAY,
  TWO_DAYS_AGO,
  YESTERDAY,
  type Day,
  type SignedIn,
} from '@/test/app';
import { server } from '@/test/server';

// The dashboard (HLD §6.2, slice 2; SRS FR-LOG-01 to FR-LOG-07, FR-GAME-06): today's count against the limit,
// one click to log, the check-in, and streaks, XP and level.

interface SentItem {
  id: string;
  smokedAt?: string;
  productType?: string;
  count?: number;
  deleted?: true;
}

interface SyncServer {
  /** Every item that arrived, in order. */
  items: SentItem[];
  requests: () => number;
}

/**
 * `POST /logs/sync` accepts everything and keeps count like the server: a log adds its count to today, a
 * deletion takes the log's count away again, and the dashboard answers with the same day from then on.
 */
function givenLogsAreAccepted(signedIn: SignedIn, start: Day = day()): SyncServer {
  const items: SentItem[] = [];
  const stored = new Map<string, number>();
  let requests = 0;
  let today = start;
  server.use(
    http.post(`${BASE}/logs/sync`, async ({ request }) => {
      requests += 1;
      const body = (await request.json()) as { items: SentItem[] };
      for (const item of body.items) {
        items.push(item);
        // A deletion takes away what the server has of that log: nothing, when the log never arrived.
        const change = item.deleted === true ? -(stored.get(item.id) ?? 0) : (item.count ?? 0) - (stored.get(item.id) ?? 0);
        stored.set(item.id, item.deleted === true ? 0 : (item.count ?? 0));
        const count = today.count + change;
        today = { ...today, count, remaining: Math.max(0, today.limit - count) };
      }
      signedIn.setDashboard({ today, progress: progress() });

      return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'accepted' })), days: [today] });
    }),
  );

  return { items, requests: () => requests };
}

function givenNoConnectionForLogs(): void {
  server.use(http.post(`${BASE}/logs/sync`, () => HttpResponse.error()));
}

const today = () => screen.getByRole('region', { name: 'Today’s count' });
const logButton = (product = 'Cigarette') => screen.getByRole('button', { name: `+1 ${product}` });

async function open(given: Parameters<typeof givenSomebodyIsSignedIn>[0] = {}) {
  const signedIn = givenSomebodyIsSignedIn(given);
  const app = renderApp('/');
  await screen.findByRole('region', { name: signedIn.me.locale === 'de' ? 'Heutiger Stand' : 'Today’s count' });

  return { app, signedIn };
}

describe('the dashboard', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-LOG-05: shows today’s count against the limit and what is left', async () => {
    await open();

    expect(screen.getByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(today()).toHaveTextContent('3 of 5');
    expect(today()).toHaveTextContent('2 left for today');
    expect(document.title).toBe('Today · Smoke Detector');
  });

  it('FR-LOG-05: with nothing left it says so without blame', async () => {
    await open({ dashboard: { today: day({ count: 5, remaining: 0 }), progress: progress() } });

    expect(today()).toHaveTextContent('5 of 5');
    expect(today()).toHaveTextContent('That is your limit for today.');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-LOG-06: over the limit it stays neutral and encouraging, and is no alarm', async () => {
    await open({ dashboard: { today: day({ count: 7, remaining: 0 }), progress: progress() } });

    expect(today()).toHaveTextContent('7 of 5');
    expect(today()).toHaveTextContent('Over your limit today. It happens: tomorrow is a new day.');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-LOG-05: a limit of 0 (a day without) is said as such', async () => {
    await open({ dashboard: { today: day({ count: 0, limit: 0, remaining: 0 }), progress: progress() } });

    expect(today()).toHaveTextContent('0 of 0');
    expect(today()).toHaveTextContent('Smoke-free so far today.');
  });

  it('FR-LOG-01: one click logs one of the product of the plan, and the count follows', async () => {
    const { app, signedIn } = await open();
    const sync = givenLogsAreAccepted(signedIn);

    await app.user.click(logButton());

    // At once, before the server has answered.
    expect(today()).toHaveTextContent('4 of 5');
    await waitFor(() => {
      expect(sync.items).toHaveLength(1);
    });
    expect(sync.items[0]).toEqual({
      id: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/) as string,
      smokedAt: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/) as string,
      productType: 'cigarette',
      count: 1,
    });
    await waitFor(() => {
      expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    });
    expect(today()).toHaveTextContent('4 of 5');
    expect(today()).toHaveTextContent('1 left for today');
  });

  it('FR-LOG-01: the count shown after a log is the one the server answers with', async () => {
    const { app } = await open();
    // Two more were logged on the phone meanwhile.
    server.use(
      http.post(`${BASE}/logs/sync`, async ({ request }) => {
        const body = (await request.json()) as { items: SentItem[] };

        return HttpResponse.json({
          results: body.items.map((item) => ({ id: item.id, status: 'accepted' })),
          days: [day({ count: 6, remaining: 0 })],
        });
      }),
    );

    await app.user.click(logButton());

    await waitFor(() => {
      expect(today()).toHaveTextContent('6 of 5');
    });
  });

  it('FR-LOG-01: two quick clicks are two logs with ids of their own', async () => {
    const { app, signedIn } = await open();
    const sync = givenLogsAreAccepted(signedIn);

    await app.user.click(logButton());
    await app.user.click(logButton());

    await waitFor(() => {
      expect(sync.items).toHaveLength(2);
    });
    expect(new Set(sync.items.map((item) => item.id)).size).toBe(2);
    await waitFor(() => {
      expect(today()).toHaveTextContent('5 of 5');
    });
  });

  it('FR-LOG-01: another product is two clicks away, and is the one of the big button from then on', async () => {
    const { app, signedIn } = await open();
    const sync = givenLogsAreAccepted(signedIn);

    await app.user.click(screen.getByRole('button', { name: 'Something else' }));
    await app.user.click(screen.getByRole('button', { name: '+1 Vape' }));

    await waitFor(() => {
      expect(sync.items).toMatchObject([{ productType: 'vape', count: 1 }]);
    });
    // The list closes, and the big button is the vape now.
    expect(screen.queryByRole('button', { name: '+1 Shisha' })).not.toBeInTheDocument();
    expect(logButton('Vape')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '+1 Cigarette' })).not.toBeInTheDocument();

    // Also when the app is opened the next time, for this account.
    cleanup();
    givenSomebodyIsSignedIn({ me: signedIn.me });
    renderApp('/');
    expect(await screen.findByRole('button', { name: '+1 Vape' })).toBeInTheDocument();
  });

  it('FR-LOG-01: the list of products offers every other product of the contract and can be closed', async () => {
    const { app } = await open();
    const other = screen.getByRole('button', { name: 'Something else' });
    expect(other).toHaveAttribute('aria-expanded', 'false');

    await app.user.click(other);

    expect(other).toHaveAttribute('aria-expanded', 'true');
    for (const product of ['Hand-rolled', 'Cigar', 'Pipe', 'Shisha', 'Vape', 'Heated tobacco', 'Something else entirely']) {
      expect(screen.getByRole('button', { name: `+1 ${product}` })).toBeInTheDocument();
    }
    await app.user.click(other);
    expect(screen.queryByRole('button', { name: '+1 Shisha' })).not.toBeInTheDocument();
  });

  it('FR-LOG-01: the product of one account is not the product of the next one on this device', async () => {
    const first = await open();
    givenLogsAreAccepted(first.signedIn);
    await app_click(first.app, 'Something else');
    await first.app.user.click(screen.getByRole('button', { name: '+1 Pipe' }));
    await screen.findByRole('button', { name: '+1 Pipe' });
    cleanup();

    givenSomebodyIsSignedIn({ me: member() });
    renderApp('/');

    expect(await screen.findByRole('button', { name: '+1 Cigarette' })).toBeInTheDocument();
  });

  it('FR-LOG-02: without a connection the log counts at once and waits to be sent', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();

    await app.user.click(logButton());
    await app.user.click(logButton());

    expect(today()).toHaveTextContent('5 of 5');
    expect(await screen.findByText('2 logs waiting to be sent')).toBeInTheDocument();
    // Waiting is nothing the user did wrong.
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();

    // The connection comes back: the browser says so, and the logs go out without a click.
    const sync = givenLogsAreAccepted(signedIn);
    window.dispatchEvent(new Event('online'));

    await waitFor(() => {
      expect(sync.items).toHaveLength(2);
    });
    await waitFor(() => {
      expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    });
    expect(today()).toHaveTextContent('5 of 5');
  });

  it('FR-LOG-02: one waiting log is said in the singular', async () => {
    const { app } = await open();
    givenNoConnectionForLogs();

    await app.user.click(logButton());

    expect(await screen.findByText('1 log waiting to be sent')).toBeInTheDocument();
  });

  it('NFR-03: a log that could not be sent goes out when the app is opened the next time', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');
    cleanup();

    // The next visit: the server knows three, the log of the last visit makes four.
    givenSomebodyIsSignedIn({ me: signedIn.me });
    const sync = givenLogsAreAccepted(signedIn);
    renderApp('/');

    await waitFor(() => {
      expect(sync.items).toMatchObject([{ productType: 'cigarette', count: 1 }]);
    });
    await waitFor(() => {
      expect(today()).toHaveTextContent('4 of 5');
    });
    expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
  });

  it('FR-LOG-02: a server that fails keeps the log waiting, and says nothing alarming', async () => {
    const { app } = await open();
    server.use(http.post(`${BASE}/logs/sync`, () => problem(503, 'service_unavailable')));

    await app.user.click(logButton());

    expect(await screen.findByText('1 log waiting to be sent')).toBeInTheDocument();
    expect(today()).toHaveTextContent('4 of 5');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-LOG-03: the log just made can be taken back', async () => {
    const { app, signedIn } = await open();
    const sync = givenLogsAreAccepted(signedIn);
    expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();

    await app.user.click(logButton());
    await waitFor(() => {
      expect(sync.items).toHaveLength(1);
    });
    await app.user.click(await screen.findByRole('button', { name: 'Undo' }));

    await waitFor(() => {
      expect(sync.items).toHaveLength(2);
    });
    expect(sync.items[1]).toEqual({ id: sync.items[0]?.id, deleted: true });
    await waitFor(() => {
      expect(today()).toHaveTextContent('3 of 5');
    });
    // One log, one undo.
    expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
  });

  it('FR-LOG-03: a log whose sending failed is taken back with a deletion, because the request may have arrived', async () => {
    // HLD §6.1: a log counts as sent from the moment its batch leaves. The click tried to send it, so the
    // server may have it: taking it back must tell the server.
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');

    await app.user.click(screen.getByRole('button', { name: 'Undo' }));

    await waitFor(() => {
      expect(today()).toHaveTextContent('3 of 5');
    });
    expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
    const sync = givenLogsAreAccepted(signedIn);
    window.dispatchEvent(new Event('online'));
    await waitFor(() => {
      expect(sync.items).toHaveLength(1);
    });
    // The deletion alone: the log it replaces in the outbox is never sent again.
    expect(sync.items[0]).toEqual({ id: expect.stringMatching(/^[0-9a-f-]{36}$/) as string, deleted: true });
    await waitFor(() => {
      expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    });
    expect(today()).toHaveTextContent('3 of 5');
  });

  it.each([
    ['day_finalized', 'A log was not counted: its day is already closed.'],
    ['in_future', 'A log was not counted: its time lies in the future. Is the clock of this device right?'],
    ['before_start', 'A log was not counted: it is from before your plan began.'],
    ['day_full', 'A log was not counted: that day is full.'],
    ['not_yours', 'A log was not counted. Please log it again.'],
  ])('FR-LOG-07: a log the server refuses (%s) is explained, and the count is the server’s', async (reason, words) => {
    const { app, signedIn } = await open();
    server.use(
      http.post(`${BASE}/logs/sync`, async ({ request }) => {
        const body = (await request.json()) as { items: SentItem[] };

        return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'rejected', reason })), days: [] });
      }),
    );
    const before = signedIn.dashboardRequests();

    await app.user.click(logButton());

    expect(await screen.findByText(words)).toBeInTheDocument();
    // Nothing came back about today: the dashboard is asked again.
    await waitFor(() => {
      expect(signedIn.dashboardRequests()).toBeGreaterThan(before);
    });
    await waitFor(() => {
      expect(today()).toHaveTextContent('3 of 5');
    });
    expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    // A refused log cannot be taken back.
    expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
  });

  it('FR-LOG-07: the explanation stays until it is dismissed, also over a restart', async () => {
    const { app, signedIn } = await open();
    server.use(
      http.post(`${BASE}/logs/sync`, async ({ request }) => {
        const body = (await request.json()) as { items: SentItem[] };

        return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'rejected', reason: 'day_finalized' })), days: [] });
      }),
    );
    await app.user.click(logButton());
    await screen.findByText('A log was not counted: its day is already closed.');
    cleanup();

    givenSomebodyIsSignedIn({ me: signedIn.me });
    const again = renderApp('/');
    const notice = (await screen.findByText('A log was not counted: its day is already closed.')).closest('li');
    expect(notice).not.toBeNull();

    await again.user.click(within(notice as HTMLElement).getByRole('button', { name: 'OK' }));

    await waitFor(() => {
      expect(screen.queryByText('A log was not counted: its day is already closed.')).not.toBeInTheDocument();
    });
    cleanup();
    givenSomebodyIsSignedIn({ me: signedIn.me });
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    expect(screen.queryByText('A log was not counted: its day is already closed.')).not.toBeInTheDocument();
  });

  it('FR-GAME-06: shows streaks, freezes, XP and level', async () => {
    await open();
    const numbers = screen.getByRole('region', { name: 'Your progress' });

    expect(within(numbers).getByText('Check-in streak').closest('div')).toHaveTextContent('3 days');
    expect(within(numbers).getByText('Under-limit streak').closest('div')).toHaveTextContent('2 days');
    expect(within(numbers).getByText('Streak freezes').closest('div')).toHaveTextContent('1');
    expect(within(numbers).getByText('Level').closest('div')).toHaveTextContent('2');
    expect(within(numbers).getByText('XP').closest('div')).toHaveTextContent('140');
    expect(within(numbers).getByRole('progressbar', { name: 'XP to the next level' })).toHaveAttribute('aria-valuenow', '40');
    expect(within(numbers).getByRole('progressbar', { name: 'XP to the next level' })).toHaveAttribute('aria-valuemax', '150');
    expect(numbers).not.toHaveTextContent('can still change');
  });

  it('FR-GAME-06: a streak of one day is a day, and numbers that are not final say so', async () => {
    await open({
      dashboard: { today: day(), progress: progress({ checkInStreak: { current: 1, longest: 1 }, provisional: true }) },
    });
    const numbers = screen.getByRole('region', { name: 'Your progress' });

    expect(within(numbers).getByText('Check-in streak').closest('div')).toHaveTextContent('1 day');
    expect(within(numbers).getByText('Check-in streak').closest('div')).not.toHaveTextContent('1 days');
    expect(numbers).toHaveTextContent('These numbers can still change until your last days are final.');
  });

  it('FR-LOG-04: "Done for today" checks the day in and shows what it gives', async () => {
    const { app } = await open();
    const checkedIn: string[] = [];
    server.use(
      http.post(`${BASE}/days/:date/check-in`, ({ params }) => {
        checkedIn.push(String(params.date));

        return HttpResponse.json({
          day: day({ checkedIn: true }),
          events: [{ type: 'checked_in' }, { type: 'under_limit_day', value: 3 }, { type: 'streak_extended', value: 4 }, { type: 'level_up', value: 3 }],
          progress: progress({ checkInStreak: { current: 4, longest: 9 }, underLimitStreak: { current: 3, longest: 4 }, provisional: true }),
        });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    const celebration = await screen.findByRole('status', { name: 'Checked in' });
    expect(checkedIn).toEqual([TODAY]);
    const lines = within(celebration)
      .getAllByRole('listitem')
      .map((line) => line.textContent);
    expect(lines).toEqual(['Checked in.', 'Under your limit: 3 days in a row.', 'Check-in streak: 4 days.', 'Level 3!']);
    expect(screen.queryByRole('button', { name: 'Done for today' })).not.toBeInTheDocument();
    const numbers = screen.getByRole('region', { name: 'Your progress' });
    expect(within(numbers).getByText('Check-in streak').closest('div')).toHaveTextContent('4 days');
    expect(numbers).toHaveTextContent('These numbers can still change');
  });

  it.each([
    [{ type: 'smoke_free_day' }, 'A smoke-free day!'],
    [{ type: 'streak_milestone', value: 30 }, '30 days checked in. A milestone!'],
    [{ type: 'freeze_earned' }, 'You earned a streak freeze.'],
    [{ type: 'freeze_used' }, 'A streak freeze saved your streak.'],
    [{ type: 'streak_broken' }, 'Your streak starts again today.'],
  ])('FR-LOG-04: the check-in says %j as "%s"', async (event, words) => {
    const { app } = await open();
    server.use(
      http.post(`${BASE}/days/:date/check-in`, () =>
        HttpResponse.json({ day: day({ checkedIn: true }), events: [event], progress: progress() }),
      ),
    );

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(within(await screen.findByRole('status', { name: 'Checked in' })).getByRole('listitem')).toHaveTextContent(words);
  });

  it('FR-LOG-04: an event this version does not know is left out, not shown raw', async () => {
    const { app } = await open();
    server.use(
      http.post(`${BASE}/days/:date/check-in`, () =>
        HttpResponse.json({ day: day({ checkedIn: true }), events: [{ type: 'checked_in' }, { type: 'something_new', value: 1 }], progress: progress() }),
      ),
    );

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    const celebration = await screen.findByRole('status', { name: 'Checked in' });
    expect(within(celebration).getAllByRole('listitem')).toHaveLength(1);
    expect(celebration).not.toHaveTextContent('something_new');
  });

  it('FR-LOG-04: a day that is checked in says so and offers no second check-in, but logging stays possible', async () => {
    await open({ dashboard: { today: day({ checkedIn: true }), progress: progress() } });

    expect(screen.queryByRole('button', { name: 'Done for today' })).not.toBeInTheDocument();
    expect(screen.getByText('Checked in for today.')).toBeInTheDocument();
    expect(logButton()).toBeEnabled();
  });

  it('FR-LOG-04: logs that wait are sent before the day is checked in', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');

    const order: string[] = [];
    const sync = givenLogsAreAccepted(signedIn);
    server.use(
      http.post(`${BASE}/logs/sync`, () => {
        order.push('sync');

        return undefined;
      }),
      http.post(`${BASE}/days/:date/check-in`, () => {
        order.push('check-in');

        return HttpResponse.json({ day: day({ count: 4, remaining: 1, checkedIn: true }), events: [{ type: 'checked_in' }], progress: progress() });
      }),
    );
    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    await screen.findByRole('status', { name: 'Checked in' });
    expect(order).toEqual(['sync', 'check-in']);
    expect(sync.items).toHaveLength(1);
    expect(today()).toHaveTextContent('4 of 5');
  });

  it('FR-LOG-04: without a connection the day is not checked in, and it says so', async () => {
    const { app } = await open();
    server.use(http.post(`${BASE}/days/:date/check-in`, () => HttpResponse.error()));

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('button', { name: 'Done for today' })).toBeEnabled();
    expect(screen.queryByRole('status', { name: 'Checked in' })).not.toBeInTheDocument();
  });

  it('FR-LOG-04: with logs that cannot be sent the day is not checked in', async () => {
    const { app } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');

    // No handler for the check-in: asking for it would fail the test.
    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('button', { name: 'Done for today' })).toBeEnabled();
  });

  it('FR-LOG-04: a day that became final meanwhile says so and loads the dashboard again', async () => {
    const { app, signedIn } = await open();
    server.use(http.post(`${BASE}/days/:date/check-in`, () => problem(409, 'day_finalized')));
    const before = signedIn.dashboardRequests();

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This day is already closed.');
    await waitFor(() => {
      expect(signedIn.dashboardRequests()).toBeGreaterThan(before);
    });
  });

  it('FR-LOG-04: yesterday can be checked in while it is open', async () => {
    const asked: string[] = [];
    const { app } = await open({ earlierDays: [day({ date: YESTERDAY, count: 6, limit: 5, remaining: 0 })] });
    server.use(
      http.get(`${BASE}/days`, ({ request }) => {
        asked.push(new URL(request.url).search);

        return undefined;
      }),
    );
    const checkedIn: string[] = [];
    server.use(
      http.post(`${BASE}/days/:date/check-in`, ({ params }) => {
        checkedIn.push(String(params.date));

        return HttpResponse.json({
          day: day({ date: YESTERDAY, count: 6, remaining: 0, checkedIn: true }),
          events: [{ type: 'checked_in' }],
          progress: progress({ checkInStreak: { current: 4, longest: 9 } }),
        });
      }),
    );
    const open_ = await screen.findByRole('region', { name: 'Still open' });
    expect(open_).toHaveTextContent('Yesterday: 6 of 5');

    await app.user.click(within(open_).getByRole('button', { name: 'Check in yesterday' }));

    await waitFor(() => {
      expect(checkedIn).toEqual([YESTERDAY]);
    });
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Check in yesterday' })).not.toBeInTheDocument();
    });
    // Today is still to do, and the progress is the one of the answer.
    expect(screen.getByRole('button', { name: 'Done for today' })).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'Your progress' })).getByText('Check-in streak').closest('div')).toHaveTextContent('4 days');
  });

  it('FR-LOG-04: asks for the two days before today, in the dates of the user’s today', async () => {
    const asked: string[] = [];
    givenSomebodyIsSignedIn();
    server.use(
      http.get(`${BASE}/days`, ({ request }) => {
        asked.push(new URL(request.url).search);

        return HttpResponse.json({ days: [] });
      }),
    );
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await waitFor(() => {
      expect(asked).toEqual([`?from=${TWO_DAYS_AGO}&to=${YESTERDAY}`]);
    });
    expect(screen.queryByRole('region', { name: 'Still open' })).not.toBeInTheDocument();
  });

  it('FR-LOG-04: only days that are open and not checked in are offered, the day before yesterday by its date', async () => {
    await open({
      earlierDays: [day({ date: TWO_DAYS_AGO, count: 2, remaining: 3 }), day({ date: YESTERDAY, checkedIn: true })],
    });

    const open_ = await screen.findByRole('region', { name: 'Still open' });
    expect(within(open_).getAllByRole('button')).toHaveLength(1);
    expect(within(open_).getByRole('button', { name: 'Check in 30 November' })).toBeInTheDocument();
    expect(open_).toHaveTextContent('30 November: 2 of 5');
    expect(screen.queryByRole('button', { name: 'Check in yesterday' })).not.toBeInTheDocument();
  });

  it('FR-LOG-04: a final day is not offered', async () => {
    await open({ earlierDays: [day({ date: TWO_DAYS_AGO, status: 'final' })] });

    await new Promise((resolve) => setTimeout(resolve, 30));
    expect(screen.queryByRole('region', { name: 'Still open' })).not.toBeInTheDocument();
  });

  it('FR-LOG-04: the earlier days failing to load does not take the dashboard away', async () => {
    givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/days`, () => problem(503, 'service_unavailable')));
    renderApp('/');

    expect(await screen.findByRole('region', { name: 'Today’s count' })).toHaveTextContent('3 of 5');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('the dashboard cannot be loaded: it says so, logging still works, and it tries again when asked', async () => {
    const signedIn = givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/me/dashboard`, () => HttpResponse.error()));
    const app = renderApp('/');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    // FR-LOG-02: the one thing that must work without a connection.
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    expect(await screen.findByText('1 log waiting to be sent')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Done for today' })).not.toBeInTheDocument();

    // The server that answers again is one server: the dashboard it gives counts the logs it accepted, whether
    // the outbox is sent before "Try again" (by itself) or after it.
    const back = givenSomebodyIsSignedIn({ me: signedIn.me });
    const sync = givenLogsAreAccepted(back);
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    await waitFor(() => {
      expect(today()).toHaveTextContent('4 of 5');
    });
    expect(sync.items).toHaveLength(1);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-LOG-02: coming back to the app loads the day again (another device may have logged)', async () => {
    const { signedIn } = await open();
    givenLogsAreAccepted(signedIn);
    signedIn.setDashboard({ today: day({ count: 5, remaining: 0 }), progress: progress() });

    document.dispatchEvent(new Event('visibilitychange'));

    await waitFor(() => {
      expect(today()).toHaveTextContent('5 of 5');
    });
  });

  it('FR-ACC-04: logging out with nothing waiting ends the session', async () => {
    const { app } = await open();
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
  });

  it('NFR-03: logging out sends what waits first', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');
    const sync = givenLogsAreAccepted(signedIn);
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(sync.items).toHaveLength(1);
  });

  it('NFR-03: logging out with logs that cannot be sent asks first, and staying keeps them', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    const question = await screen.findByRole('alertdialog', { name: 'Log out anyway?' });
    expect(question).toHaveTextContent('1 log could not be sent yet. If you log out now, it is lost.');
    await app.user.click(within(question).getByRole('button', { name: 'Stay logged in' }));

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(app.services.session.status()).toBe('signedIn');
    const sync = givenLogsAreAccepted(signedIn);
    window.dispatchEvent(new Event('online'));
    await waitFor(() => {
      expect(sync.items).toHaveLength(1);
    });
  });

  it('NFR-03: "Log out anyway" ends the session and leaves nothing of the logs on the device', async () => {
    const { app, signedIn } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));
    await app.user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Log out anyway' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    cleanup();

    // The same account logs in again on this device: nothing is sent, nothing waits.
    givenSomebodyIsSignedIn({ me: signedIn.me });
    const sync = givenLogsAreAccepted(signedIn);
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(sync.items).toEqual([]);
    expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    expect(today()).toHaveTextContent('3 of 5');
  });

  it('FR-I18N-01: the dashboard in German, with German numbers and dates', async () => {
    await open({
      me: member({ locale: 'de' }),
      earlierDays: [day({ date: TWO_DAYS_AGO, count: 2, remaining: 3 })],
      dashboard: { today: day(), progress: progress({ xp: 12500 }) },
    });

    expect(screen.getByRole('heading', { level: 1, name: 'Heute' })).toBeInTheDocument();
    const count = screen.getByRole('region', { name: 'Heutiger Stand' });
    expect(count).toHaveTextContent('3 von 5');
    expect(count).toHaveTextContent('Noch 2 für heute');
    expect(screen.getByRole('button', { name: '+1 Zigarette' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Fertig für heute' })).toBeInTheDocument();
    const numbers = screen.getByRole('region', { name: 'Dein Fortschritt' });
    expect(within(numbers).getByText('XP').closest('div')).toHaveTextContent('12.500');
    expect(within(numbers).getByText('Check-in-Serie').closest('div')).toHaveTextContent('3 Tage');
    expect(await screen.findByRole('button', { name: 'Check-in für 30. November' })).toBeInTheDocument();
  });
});

async function app_click(app: { user: { click: (element: Element) => Promise<void> } }, name: string): Promise<void> {
  await app.user.click(screen.getByRole('button', { name }));
}
