import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, day, givenSomebodyIsSignedIn, member, problem, progress, recorded, renderApp, TODAY } from '@/test/app';
import { server } from '@/test/server';

// Nudges (HLD §6.2, slice 4a; SRS FR-SOC-03, FR-SOC-04): a friend is nudged from the friends screen, and the
// dashboard says who nudged the user, until the check-in. The app never says whether a nudge arrived: the server
// does not tell it, on purpose.

type Schemas = components['schemas'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');

const friendOf = (user: PublicUser): Schemas['Friend'] => ({
  user,
  since: '2026-11-20T10:00:00Z',
  level: 1,
  xp: 100,
  checkInStreak: { current: 1, longest: 1 },
  underLimitStreak: { current: 1, longest: 1 },
  badges: [],
  healthMilestones: [],
});

async function openFriends(language: 'de' | 'en' = 'en') {
  givenSomebodyIsSignedIn({ me: member({ locale: language }) });
  server.use(
    http.get(`${BASE}/friends`, () => HttpResponse.json({ friends: [BOB, CAROL].map(friendOf), incoming: [], outgoing: [] })),
    http.get(`${BASE}/friends/blocked`, () => HttpResponse.json({ blocked: [] })),
    http.get(`${BASE}/me/invite`, () => HttpResponse.json({ code: 'K7M2QX9RTB', url: 'https://app.example.org/invite#K7M2QX9RTB' })),
  );
  const app = renderApp('/friends');
  await screen.findByRole('button', { name: language === 'en' ? 'Nudge Bob' : 'Bob anstupsen' });

  return app;
}

describe('nudging a friend', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-SOC-03: every friend can be nudged', async () => {
    await openFriends();

    expect(screen.getByRole('button', { name: 'Nudge Bob' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Nudge Carol' })).toBeEnabled();
  });

  it('FR-SOC-03: a nudge is sent with the id of the friend, and the app says it was sent, not that it arrived', async () => {
    const app = await openFriends();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/friends/nudge`, async ({ request }) => {
        await sent.note(request);

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Nudge Bob' }));

    expect(await screen.findByText('Nudge sent to Bob. Bob sees it only on a day without a check-in.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ userId: BOB.userId }]);
    expect(screen.queryByRole('button', { name: 'Nudge Bob' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Nudge Carol' })).toBeEnabled();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-SOC-03: a friend who was nudged today already: the app says so, and offers no second nudge', async () => {
    const app = await openFriends();
    server.use(http.post(`${BASE}/friends/nudge`, () => problem(409, 'already_nudged')));

    await app.user.click(screen.getByRole('button', { name: 'Nudge Bob' }));

    expect(await screen.findByText('You nudged Bob today already.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Nudge Bob' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Nudge Carol' })).toBeEnabled();
  });

  it('FR-SOC-04: at the daily limit it says so, and the nudge can be tried another day', async () => {
    const app = await openFriends();
    server.use(http.post(`${BASE}/friends/nudge`, () => problem(429, 'too_many_requests', {}, { 'Retry-After': '3600' })));

    await app.user.click(screen.getByRole('button', { name: 'Nudge Bob' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('That was the last reaction or nudge for today. Tomorrow there are new ones.');
    expect(screen.getByRole('button', { name: 'Nudge Bob' })).toBeEnabled();
  });

  it('FR-SOC-03: somebody who is no friend any more: the app says so and loads the friends again', async () => {
    const app = await openFriends();
    server.use(
      http.post(`${BASE}/friends/nudge`, () => {
        server.use(http.get(`${BASE}/friends`, () => HttpResponse.json({ friends: [friendOf(CAROL)], incoming: [], outgoing: [] })));

        return problem(404, 'friend_not_found');
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Nudge Bob' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Nudge Bob' })).not.toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: 'Nudge Carol' })).toBeInTheDocument();
  });

  it('FR-SOC-03: a nudge that cannot be sent says so and can be tried again', async () => {
    const app = await openFriends();
    server.use(http.post(`${BASE}/friends/nudge`, () => HttpResponse.error()));

    await app.user.click(screen.getByRole('button', { name: 'Nudge Bob' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Nudge Bob' })).toBeEnabled();
  });

  it('FR-SOC-03: in German', async () => {
    const app = await openFriends('de');
    server.use(http.post(`${BASE}/friends/nudge`, () => new HttpResponse(null, { status: 204 })));

    await app.user.click(screen.getByRole('button', { name: 'Bob anstupsen' }));

    expect(await screen.findByText('Bob wurde angestupst. Bob sieht das nur an einem Tag ohne Check-in.')).toBeInTheDocument();
  });
});

describe('who nudged the user', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  const givenNudges = (users: PublicUser[]) => {
    let list = users;
    server.use(http.get(`${BASE}/nudges`, () => HttpResponse.json({ nudges: list.map((user) => ({ user })) })));

    return {
      set: (next: PublicUser[]) => {
        list = next;
      },
    };
  };

  it('FR-SOC-03: the dashboard says who nudged, the first one first', async () => {
    givenSomebodyIsSignedIn();
    givenNudges([CAROL, BOB]);
    renderApp('/');

    const nudges = await screen.findByRole('region', { name: 'Nudges' });
    expect(within(nudges).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Carol nudged you to check in.',
      'Bob nudged you to check in.',
    ]);
  });

  it('FR-SOC-03: without a nudge there is nothing about nudges', async () => {
    givenSomebodyIsSignedIn();
    givenNudges([]);
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();
  });

  it('FR-SOC-03: nudges that cannot be loaded cost nothing: the dashboard is there, without a complaint', async () => {
    givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/nudges`, () => problem(503, 'service_unavailable')));
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-SOC-03: after the check-in the nudges are gone', async () => {
    const account = givenSomebodyIsSignedIn();
    givenNudges([BOB]);
    server.use(
      http.post(`${BASE}/days/:date/check-in`, () => {
        const checked = day({ checkedIn: true });
        account.setDashboard({ today: checked, progress: progress() });

        return HttpResponse.json({ day: checked, events: [{ type: 'checked_in' }], progress: progress() });
      }),
    );
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Nudges' });

    await app.user.click(screen.getByRole('button', { name: 'Done for today' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();
    });
  });

  it('FR-SOC-03: a day that is checked in shows no nudge, whatever the server says', async () => {
    givenSomebodyIsSignedIn({ dashboard: { today: day({ date: TODAY, checkedIn: true }), progress: progress() } });
    givenNudges([BOB]);
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();
  });

  it('FR-SOC-03: in German', async () => {
    givenSomebodyIsSignedIn({ me: member({ locale: 'de' }) });
    givenNudges([BOB]);
    renderApp('/');

    const nudges = await screen.findByRole('region', { name: 'Anstupser' });
    expect(within(nudges).getByRole('listitem')).toHaveTextContent('Bob hat dich angestupst: Zeit für den Check-in.');
  });
});
