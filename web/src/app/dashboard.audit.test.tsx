import { screen, waitFor, within } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { BASE, day, givenSomebodyIsSignedIn, member, problem, progress, renderApp, tokenFor, YESTERDAY, type Day } from '@/test/app';
import { server } from '@/test/server';

// What an audit of the dashboard found on 2026-12-02 (HLD §6.2 "Changed after an audit"): each test is a case
// that went wrong, or one nobody had pinned down.

interface SentItem {
  id: string;
  count?: number;
  deleted?: true;
}

interface Sync {
  /** Every item that arrived, with the token it came with. */
  arrived: { item: SentItem; authorization: string | null }[];
}

/** `POST /logs/sync` accepts everything, answers with `today`, and notes whose token each item came with. */
function givenLogsAreAccepted(today: Day = day({ count: 4, remaining: 1 }), wait = 0): Sync {
  const arrived: Sync['arrived'] = [];
  server.use(
    http.post(`${BASE}/logs/sync`, async ({ request }) => {
      const body = (await request.json()) as { items: SentItem[] };
      await delay(wait);
      for (const item of body.items) {
        arrived.push({ item, authorization: request.headers.get('Authorization') });
      }

      return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'accepted' })), days: [today] });
    }),
  );

  return { arrived };
}

const givenNoConnectionForLogs = (): void => {
  server.use(http.post(`${BASE}/logs/sync`, () => HttpResponse.error()));
};

const today = () => screen.getByRole('region', { name: 'Today’s count' });
const logButton = (product = 'Cigarette') => screen.getByRole('button', { name: `+1 ${product}` });

async function open(given: Parameters<typeof givenSomebodyIsSignedIn>[0] = {}) {
  const signedIn = givenSomebodyIsSignedIn(given);
  const app = renderApp('/');
  await screen.findByRole('region', { name: 'Today’s count' });

  return { app, signedIn };
}

describe('the dashboard, after its audit', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('FR-LOG-01: the click counts before the server has answered', async () => {
    const { app } = await open();
    const sync = givenLogsAreAccepted(day({ count: 4, remaining: 1 }), 300);

    await app.user.click(logButton());

    // The answer is still 300 ms away.
    expect(sync.arrived).toHaveLength(0);
    expect(today()).toHaveTextContent('4 of 5');
  });

  it('NFR-09: the count is read out when it changes, as a whole', async () => {
    const { app } = await open();
    givenLogsAreAccepted();
    const spoken = today().querySelector('[aria-live="polite"]');
    expect(spoken).not.toBeNull();
    expect(spoken).toHaveAttribute('aria-atomic', 'true');
    expect(spoken).toHaveTextContent('3 of 5');

    await app.user.click(logButton());

    await waitFor(() => {
      expect(spoken).toHaveTextContent('4 of 5');
    });
    // The same element, not a new one: a screen reader announces a change, not an arrival.
    expect(today().querySelector('[aria-live="polite"]')).toBe(spoken);
  });

  it('NFR-09: choosing another product leaves the focus on the big button, and Escape closes the list', async () => {
    const { app } = await open();
    givenLogsAreAccepted();
    const other = screen.getByRole('button', { name: 'Something else' });

    await app.user.click(other);
    await app.user.keyboard('{Escape}');

    expect(other).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('button', { name: '+1 Vape' })).not.toBeInTheDocument();
    expect(other).toHaveFocus();

    await app.user.click(other);
    await app.user.click(screen.getByRole('button', { name: '+1 Vape' }));

    await waitFor(() => {
      expect(logButton('Vape')).toHaveFocus();
    });
  });

  it('NFR-09: taking a log back leaves the focus on the big button', async () => {
    const { app } = await open();
    givenLogsAreAccepted();
    await app.user.click(logButton());

    await app.user.click(await screen.findByRole('button', { name: 'Undo' }));

    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
    });
    expect(logButton()).toHaveFocus();
  });

  it('NFR-09: the question before logging out keeps the keyboard inside, and gives the focus back', async () => {
    const { app } = await open();
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');
    await app.user.click(screen.getByRole('button', { name: 'Log out' }));
    const question = await screen.findByRole('alertdialog', { name: 'Log out anyway?' });
    const stay = within(question).getByRole('button', { name: 'Stay logged in' });
    const leave = within(question).getByRole('button', { name: 'Log out anyway' });
    expect(stay).toHaveFocus();

    // Around, forwards and backwards: never out to the page behind.
    for (let step = 0; step < 4; step++) {
      await app.user.tab();
      expect(question).toContainElement(document.activeElement as HTMLElement);
    }
    await app.user.tab({ shift: true });
    expect(question).toContainElement(document.activeElement as HTMLElement);
    expect([stay, leave]).toContain(document.activeElement);

    await app.user.keyboard('{Escape}');

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Log out' })).toHaveFocus();
    expect(app.services.session.status()).toBe('signedIn');
  });

  it('NFR-03: when somebody else signed in in another tab, their token never carries this account’s logs', async () => {
    const anna = member();
    const bob = member({ displayName: 'Bob' });
    const signedIn = givenSomebodyIsSignedIn({ me: anna });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json({ accessToken: tokenFor(anna.id), tokenType: 'Bearer', expiresIn: 900 })));
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    givenNoConnectionForLogs();
    await app.user.click(logButton());
    await screen.findByText('1 log waiting to be sent');

    // In another tab Anna logged out and Bob logged in: the cookie all tabs share is Bob's now, and so is the
    // next access token this tab gets.
    givenSomebodyIsSignedIn({ me: bob, dashboard: { today: day({ count: 1, limit: 9, remaining: 8 }), progress: progress() } });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json({ accessToken: tokenFor(bob.id), tokenType: 'Bearer', expiresIn: 900 })));
    const sync = givenLogsAreAccepted();
    await app.services.session.refresh();
    window.dispatchEvent(new Event('online'));

    // The tab is Bob's now: his day, nothing waiting, and nothing of Anna went out.
    await waitFor(() => {
      expect(today()).toHaveTextContent('1 of 9');
    });
    expect(screen.queryByText(/waiting to be sent/)).not.toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(sync.arrived).toEqual([]);

    // Anna is back: her log goes out, with her token.
    givenSomebodyIsSignedIn({ me: signedIn.me });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json({ accessToken: tokenFor(anna.id), tokenType: 'Bearer', expiresIn: 900 })));
    const back = givenLogsAreAccepted();
    await app.services.session.refresh();

    await waitFor(() => {
      expect(back.arrived).toHaveLength(1);
    });
    expect(back.arrived[0]?.authorization).toBe(`Bearer ${tokenFor(anna.id)}`);
  });

  it('NFR-03: a browser that keeps no data says so when a log is made, and logging out still works', async () => {
    vi.spyOn(indexedDB, 'open').mockImplementation(() => {
      throw new DOMException('The operation is insecure.', 'SecurityError');
    });
    const { app } = await open();
    expect(today()).toHaveTextContent('3 of 5');

    await app.user.click(logButton());

    expect(await screen.findByRole('alert')).toHaveTextContent('This browser does not let the app keep your logs. Is it in private mode?');
    // Not counted: what cannot be kept is not shown as logged.
    expect(today()).toHaveTextContent('3 of 5');

    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));
    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
  });

  it('FR-LOG-07: a reason this version does not know is said in general words, not shown raw', async () => {
    const { app } = await open();
    server.use(
      http.post(`${BASE}/logs/sync`, async ({ request }) => {
        const body = (await request.json()) as { items: SentItem[] };

        return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'rejected', reason: 'something_new' })), days: [] });
      }),
    );

    await app.user.click(logButton());

    expect(await screen.findByText('A log was not counted.')).toBeInTheDocument();
    expect(document.body).not.toHaveTextContent('something_new');
    expect(document.body).not.toHaveTextContent('rejection.');
  });

  it('FR-LOG-04: an earlier day that became final meanwhile is taken out of "Still open"', async () => {
    const { app } = await open({ earlierDays: [day({ date: YESTERDAY, count: 6, remaining: 0 })] });
    server.use(http.post(`${BASE}/days/:date/check-in`, () => problem(409, 'day_finalized')));

    await app.user.click(await screen.findByRole('button', { name: 'Check in yesterday' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This day is already closed.');
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Check in yesterday' })).not.toBeInTheDocument();
    });
    expect(screen.queryByRole('region', { name: 'Still open' })).not.toBeInTheDocument();
  });

  it.each(['day_in_future', 'day_before_start'])('FR-LOG-04: %s is said as what it is, not as "try again"', async (type) => {
    const { app } = await open();
    server.use(http.post(`${BASE}/days/:date/check-in`, () => problem(409, type)));

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This day cannot be checked in.');
    expect(document.body).not.toHaveTextContent('Please try again');
  });

  it('FR-PLAN-01: a check-in that says there is no plan leads to the onboarding', async () => {
    const { app } = await open();
    server.use(http.post(`${BASE}/days/:date/check-in`, () => problem(409, 'plan_required')));

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Your plan' })).toBeInTheDocument();
    expect(app.where()).toBe('/onboarding');
  });
});
