import { cleanup, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, YESTERDAY, day, givenSomebodyIsSignedIn, progress, renderApp } from '@/test/app';
import { server } from '@/test/server';

// Which day is "today" (SRS FR-LOG-05, NFR-03; HLD §6.2). Found by an audit of the Android port on 2026-12-10 and true
// here as well: logs made before midnight and sent after it are answered with yesterday's day. While the dashboard
// has not said what the server's today is, that day must not be shown as today.

describe('the day a sync brings before the dashboard has answered', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-LOG-05: a day of yesterday that the first sync brings is never shown as today', async () => {
    // A visit without a connection for logs: one log waits.
    const signedIn = givenSomebodyIsSignedIn();
    server.use(http.post(`${BASE}/logs/sync`, () => HttpResponse.error()));
    const first = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    await first.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await screen.findByText('1 log waiting to be sent');
    cleanup();

    // The next visit, after midnight. The dashboard answers late; the sync answers at once, with the day the log
    // belongs to: yesterday, nine of five.
    let answerTheDashboard: () => void = () => undefined;
    const dashboardAsked = new Promise<void>((resolve) => {
      answerTheDashboard = resolve;
    });
    let synced = 0;
    givenSomebodyIsSignedIn({ me: signedIn.me });
    server.use(
      http.get(`${BASE}/me/dashboard`, async () => {
        await dashboardAsked;

        return HttpResponse.json({ today: day({ count: 3, remaining: 2 }), progress: progress() });
      }),
      http.post(`${BASE}/logs/sync`, async ({ request }) => {
        const body = (await request.json()) as { items: { id: string }[] };
        synced += body.items.length;

        return HttpResponse.json({
          results: body.items.map((item) => ({ id: item.id, status: 'accepted' })),
          days: [day({ date: YESTERDAY, count: 9, remaining: 0 })],
        });
      }),
    );
    renderApp('/');

    await waitFor(() => {
      expect(synced).toBe(1);
    });
    // Give the answer of the sync time to be shown, if it were.
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(screen.queryByText('9 of 5')).not.toBeInTheDocument();

    answerTheDashboard();

    expect(await screen.findByText('3 of 5')).toBeInTheDocument();
    expect(screen.queryByText('9 of 5')).not.toBeInTheDocument();
  });
});
