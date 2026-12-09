import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, member, renderApp } from '@/test/app';
import { server } from '@/test/server';

// What friends see of each other (SRS FR-FRND-03, FR-GAME-09), found missing in the run against the real server:
// the server sends which badges a friend holds and which health milestones the friend lets friends see, and the
// friends screen showed only a number of badges and nothing of the milestones. The screen shows what the server
// sends and nothing more: never when a badge was earned, and no word about what a friend keeps to themself.

type Schemas = components['schemas'];
type Friend = Schemas['Friend'];

const friend = (number: number, displayName: string, over: Partial<Friend> = {}): Friend => ({
  user: { userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`, displayName, avatar: 'avatar-02' },
  since: '2026-11-20T10:00:00Z',
  level: 4,
  xp: 1250,
  checkInStreak: { current: 6, longest: 12 },
  underLimitStreak: { current: 1, longest: 5 },
  badges: [],
  healthMilestones: [],
  ...over,
});

async function open(friends: Friend[], language: 'de' | 'en' = 'en') {
  givenSomebodyIsSignedIn({ me: member({ locale: language }) });
  server.use(
    http.get(`${BASE}/friends`, () => HttpResponse.json({ friends, incoming: [], outgoing: [] })),
    http.get(`${BASE}/friends/blocked`, () => HttpResponse.json({ blocked: [] })),
    http.get(`${BASE}/me/invite`, () => HttpResponse.json({ code: 'K7M2QX9RTB', url: 'https://app.example.org/invite#K7M2QX9RTB' })),
  );
  renderApp('/friends');
  const list = await screen.findByRole('region', { name: language === 'en' ? 'Your friends' : 'Deine Freunde' });
  await within(list).findAllByRole('listitem');

  return list;
}

/** The card of a friend: the list item that holds their name. */
const cardOf = (list: HTMLElement, name: string): HTMLElement => {
  const card = within(list).getByText(name).closest('li');
  if (card === null) {
    throw new Error(`No card for ${name}`);
  }

  return card;
};

describe('what friends see of each other', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-FRND-03: the badges a friend holds are named', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in', 'check_in_streak_7', 'first_duel_won'] })]);

    const badges = within(cardOf(list, 'Bob')).getByRole('list', { name: 'Bob’s badges' });
    expect(within(badges).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['First check-in', '7-day check-in streak', 'First duel won']);
    expect(cardOf(list, 'Bob')).toHaveTextContent('3 badges');
  });

  it('FR-FRND-03: the badges stand in the app’s own order whatever order they arrive in, so that the order can never say which came first', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_duel_won', 'check_in_streak_7', 'first_check_in'] })]);

    const badges = within(cardOf(list, 'Bob')).getByRole('list', { name: 'Bob’s badges' });
    expect(within(badges).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['First check-in', '7-day check-in streak', 'First duel won']);
  });

  it('FR-FRND-03: a badge or a milestone sent twice is shown and counted once', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in', 'first_check_in'], healthMilestones: ['breathing', 'circulation', 'breathing'] })]);

    const card = cardOf(list, 'Bob');
    expect(within(within(card).getByRole('list', { name: 'Bob’s badges' })).getAllByRole('listitem')).toHaveLength(1);
    expect(card).toHaveTextContent('1 badge');
    expect(card).not.toHaveTextContent('2 badges');
    expect(within(within(card).getByRole('list', { name: 'Health milestones Bob reached' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['2 weeks', '30 days']);
  });

  it('FR-FRND-03: never when a badge was earned', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in'] })]);

    expect(cardOf(list, 'Bob').querySelector('time')).toBeNull();
    expect(cardOf(list, 'Bob')).not.toHaveTextContent(/Earned on|2026/);
  });

  it('FR-FRND-03: a friend without a badge has no list of badges', async () => {
    const list = await open([friend(2, 'Bob')]);

    expect(within(cardOf(list, 'Bob')).queryByRole('list', { name: 'Bob’s badges' })).not.toBeInTheDocument();
    expect(cardOf(list, 'Bob')).toHaveTextContent('0 badges');
  });

  it('FR-FRND-03: a badge this version does not know is left out of the names, and the number counts what is named', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in', 'moon_landing' as Friend['badges'][number]] })]);

    const badges = within(cardOf(list, 'Bob')).getByRole('list', { name: 'Bob’s badges' });
    expect(within(badges).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['First check-in']);
    expect(cardOf(list, 'Bob')).toHaveTextContent('1 badge');
    expect(cardOf(list, 'Bob')).not.toHaveTextContent('2 badges');
  });

  it('FR-GAME-09: the health milestones a friend lets friends see are named by their time', async () => {
    const list = await open([friend(2, 'Bob', { healthMilestones: ['circulation', 'breathing'] })]);

    const milestones = within(cardOf(list, 'Bob')).getByRole('list', { name: 'Health milestones Bob reached' });
    expect(within(milestones).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['2 weeks', '30 days']);
  });

  it('FR-GAME-09: without one there is nothing about health milestones: the screen cannot tell "none reached" from "kept private", and says neither', async () => {
    const list = await open([friend(2, 'Bob', { healthMilestones: [] })]);

    expect(within(cardOf(list, 'Bob')).queryByRole('list', { name: 'Health milestones Bob reached' })).not.toBeInTheDocument();
    expect(cardOf(list, 'Bob')).not.toHaveTextContent(/milestone/i);
    expect(cardOf(list, 'Bob')).not.toHaveTextContent(/private/i);
  });

  it('FR-GAME-09: a milestone this version does not know is left out', async () => {
    const list = await open([friend(2, 'Bob', { healthMilestones: ['circulation', 'new_lungs' as Friend['healthMilestones'][number]] })]);

    const milestones = within(cardOf(list, 'Bob')).getByRole('list', { name: 'Health milestones Bob reached' });
    expect(within(milestones).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['2 weeks']);
  });

  it('FR-GAME-09: nothing medical is said about a friend: only the time, no effect and no date', async () => {
    const list = await open([friend(2, 'Bob', { healthMilestones: ['heart_rate', 'carbon_monoxide', 'heart_disease_halved'] })]);

    const card = cardOf(list, 'Bob');
    expect(card).not.toHaveTextContent(/heart|blood|risk|lung|carbon/i);
    expect(within(within(card).getByRole('list', { name: 'Health milestones Bob reached' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '20 minutes',
      '12 hours',
      '1 year',
    ]);
  });

  it('each friend has their own lists', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in'] }), friend(3, 'Carol', { badges: ['cheerleader'], healthMilestones: ['circulation'] })]);

    expect(within(cardOf(list, 'Bob')).queryByText('Cheerleader')).not.toBeInTheDocument();
    expect(within(cardOf(list, 'Carol')).getByText('Cheerleader')).toBeInTheDocument();
    expect(within(cardOf(list, 'Bob')).queryByRole('list', { name: /Health milestones/ })).not.toBeInTheDocument();
  });

  it('FR-I18N-01: in German', async () => {
    const list = await open([friend(2, 'Bob', { badges: ['first_check_in'], healthMilestones: ['circulation'] })], 'de');

    const card = cardOf(list, 'Bob');
    expect(within(within(card).getByRole('list', { name: 'Abzeichen von Bob' })).getByRole('listitem')).toHaveTextContent('Erster Check-in');
    expect(within(within(card).getByRole('list', { name: 'Gesundheits-Meilensteine, die Bob erreicht hat' })).getByRole('listitem')).toHaveTextContent('2 Wochen');
  });
});
