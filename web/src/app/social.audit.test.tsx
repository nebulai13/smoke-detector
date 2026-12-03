import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, day, givenSomebodyIsSignedIn, problem, progress, renderApp } from '@/test/app';
import { server } from '@/test/server';

// What the audit of the feed and the nudges found (3 December 2026): reactions that do not say which entry they
// belong to, nudges of yesterday shown on a new day, and values of a newer server.

type Schemas = components['schemas'];
type FeedEntry = Schemas['FeedEntry'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const BOB = person(2, 'Bob');

const entry = (number: number, over: Partial<FeedEntry> = {}): FeedEntry => ({
  id: `0193d000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  type: 'level_up',
  user: BOB,
  mine: false,
  level: 5,
  badge: null,
  milestone: null,
  opponent: null,
  myReaction: null,
  reactions: [],
  ...over,
});

async function openFeed(entries: unknown[]) {
  givenSomebodyIsSignedIn();
  server.use(http.get(`${BASE}/feed`, () => HttpResponse.json({ entries })));
  const app = renderApp('/feed');
  await screen.findByRole('heading', { level: 1, name: 'Feed' });
  await screen.findByRole('list', { name: 'What you and your friends reached' });

  return app;
}

describe('the feed: what the audit found', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('NFR-09: the reactions of an entry say which entry they are for', async () => {
    await openFeed([entry(1), entry(2, { level: 6 })]);

    expect(screen.getByRole('group', { name: 'Your reaction: Bob reached level 5.' })).toBeInTheDocument();
    expect(screen.getByRole('group', { name: 'Your reaction: Bob reached level 6.' })).toBeInTheDocument();
  });

  it('FR-SOC-02: a reaction of the user that this version does not know marks nothing, and another one can be chosen', async () => {
    const app = await openFeed([entry(1, { myReaction: 'high_five' as FeedEntry['myReaction'] })]);
    server.use(http.post(`${BASE}/feed/reactions`, () => HttpResponse.json({ reaction: 'cheer', xp: 0 })));

    for (const button of screen.getAllByRole('button', { name: /^(Cheer|Strong|Keep going)$/ })) {
      expect(button).toHaveAttribute('aria-pressed', 'false');
    }
    await app.user.click(screen.getByRole('button', { name: 'Cheer' }));

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'true');
    });
  });

  it('FR-SOC-02: an answer with a reaction this version does not know marks nothing and breaks nothing', async () => {
    const app = await openFeed([entry(1)]);
    server.use(http.post(`${BASE}/feed/reactions`, () => HttpResponse.json({ reaction: 'high_five', xp: 0 })));

    await app.user.click(screen.getByRole('button', { name: 'Cheer' }));

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Cheer' })).toBeEnabled();
    });
    for (const button of screen.getAllByRole('button', { name: /^(Cheer|Strong|Keep going)$/ })) {
      expect(button).toHaveAttribute('aria-pressed', 'false');
    }
    expect(screen.getByText('Bob reached level 5.')).toBeInTheDocument();
  });

  it('FR-SOC-01: an entry whose value is missing altogether is left out, like one whose value is null', async () => {
    const without = (whole: FeedEntry, field: keyof FeedEntry): object => Object.fromEntries(Object.entries(whole).filter(([name]) => name !== field));
    const withoutLevel = without(entry(1), 'level');
    const withoutBadge = without(entry(2, { type: 'badge_earned', level: null }), 'badge');
    await openFeed([withoutLevel, withoutBadge, entry(3, { level: 7 })]);

    const items = within(screen.getByRole('list', { name: 'What you and your friends reached' })).getAllByRole('listitem');
    expect(items).toHaveLength(1);
    expect(items[0]).toHaveTextContent('Bob reached level 7.');
    expect(document.body).not.toHaveTextContent('undefined');
  });
});

describe('who nudged the user: what the audit found', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-SOC-03: coming back to the app asks for the nudges again', async () => {
    givenSomebodyIsSignedIn();
    let nudges: PublicUser[] = [];
    server.use(http.get(`${BASE}/nudges`, () => HttpResponse.json({ nudges: nudges.map((user) => ({ user })) })));
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();

    nudges = [BOB];
    document.dispatchEvent(new Event('visibilitychange'));

    expect(await screen.findByRole('region', { name: 'Nudges' })).toHaveTextContent('Bob nudged you to check in.');
  });

  it('FR-SOC-03: a nudge of yesterday is not shown on a new day, even when the nudges cannot be asked again', async () => {
    const signedIn = givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/nudges`, () => HttpResponse.json({ nudges: [{ user: BOB }] })));
    renderApp('/');
    await screen.findByRole('region', { name: 'Nudges' });

    // The next day begins while the app is in the background, and the nudges do not answer.
    signedIn.setDashboard({ today: day({ date: '2026-12-03', count: 0, remaining: 5 }), progress: progress() });
    server.use(http.get(`${BASE}/nudges`, () => problem(503, 'service_unavailable')));
    document.dispatchEvent(new Event('visibilitychange'));

    await waitFor(() => {
      expect(screen.getByRole('region', { name: 'Today’s count' })).toHaveTextContent('0 of 5');
    });
    expect(screen.queryByRole('region', { name: 'Nudges' })).not.toBeInTheDocument();
  });
});
