import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, problem, recorded, renderApp } from '@/test/app';
import { server } from '@/test/server';

// The feed (HLD §6.2, slice 4a; SRS FR-SOC-01, FR-SOC-02, FR-SOC-04): what the user and the friends reached, without
// a time, and the three preset reactions. The app shows what the server gives: it works out nothing about a friend.

type Schemas = components['schemas'];
type FeedEntry = Schemas['FeedEntry'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const ME = person(1, 'Kim');
const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');

const id = (number: number): string => `0193d000-0000-7000-8000-${String(number).padStart(12, '0')}`;

const entry = (number: number, over: Partial<FeedEntry> = {}): FeedEntry => ({
  id: id(number),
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

const mine = (number: number, over: Partial<FeedEntry> = {}): FeedEntry => entry(number, { user: ME, mine: true, ...over });

/** `GET /feed` answers. What the entries are can be changed later. */
function givenFeed(entries: FeedEntry[] = []) {
  let list = entries;
  let asked = 0;
  server.use(
    http.get(`${BASE}/feed`, () => {
      asked += 1;

      return HttpResponse.json({ entries: list });
    }),
  );

  return {
    set: (next: FeedEntry[]) => {
      list = next;
    },
    requests: () => asked,
  };
}

async function open(entries: FeedEntry[] = [], language: 'de' | 'en' = 'en') {
  givenSomebodyIsSignedIn({ me: member({ locale: language }) });
  const feed = givenFeed(entries);
  const app = renderApp('/feed');
  await screen.findByRole('heading', { level: 1, name: 'Feed' });
  await waitFor(() => {
    expect(screen.queryByText(language === 'en' ? 'Loading…' : 'Lädt…')).not.toBeInTheDocument();
  });

  return { app, feed };
}

const entries = () => within(screen.getByRole('list', { name: 'What you and your friends reached' })).getAllByRole('listitem');
const entryOf = (text: string | RegExp) => {
  const found = entries().find((item) => within(item).queryByText(text) !== null);
  if (found === undefined) {
    throw new Error(`No entry says ${String(text)}`);
  }

  return found;
};

describe('feed', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('the main menu leads to the feed', async () => {
    givenSomebodyIsSignedIn();
    givenFeed();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'More' }));
    await app.user.click(within(await screen.findByRole('main')).getByRole('link', { name: /^Feed/ }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Feed' })).toBeInTheDocument();
    expect(app.where()).toBe('/feed');
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'More' })).toHaveAttribute('aria-current', 'page');
  });

  it('FR-SOC-01: nobody who is signed out sees the feed', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/feed');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-SOC-01: an empty feed says so', async () => {
    await open();

    expect(screen.getByText('Nothing here yet. What you and your friends reach shows up here.')).toBeInTheDocument();
    expect(screen.queryByRole('list', { name: 'What you and your friends reached' })).not.toBeInTheDocument();
  });

  it('FR-SOC-01: every kind of entry is told in words, in the order of the server', async () => {
    await open([
      entry(1, { type: 'level_up', level: 5 }),
      entry(2, { type: 'badge_earned', level: null, badge: 'check_in_streak_7' }),
      entry(3, { type: 'duel_won', level: null, opponent: CAROL }),
      entry(4, { type: 'duel_won', level: null, opponent: null }),
      entry(5, { type: 'duel_draw', level: null, opponent: CAROL }),
      entry(6, { type: 'duel_draw', level: null, opponent: null }),
      entry(7, { type: 'health_milestone', level: null, milestone: 'carbon_monoxide' }),
    ]);

    expect(entries().map((item) => within(item).getByRole('paragraph').textContent)).toEqual([
      'Bob reached level 5.',
      'Bob earned the badge “7-day check-in streak”.',
      'Bob won a duel against Carol.',
      'Bob won a duel.',
      'Bob and Carol drew a duel.',
      'Bob drew a duel.',
      'Bob reached a health milestone: 12 hours since the last session.',
    ]);
  });

  it('FR-SOC-01: the user’s own entries speak to the user', async () => {
    await open([
      mine(1, { type: 'level_up', level: 3 }),
      mine(2, { type: 'badge_earned', level: null, badge: 'first_duel_won' }),
      mine(3, { type: 'duel_won', level: null, opponent: BOB }),
      mine(4, { type: 'duel_draw', level: null, opponent: BOB }),
      mine(5, { type: 'health_milestone', level: null, milestone: 'heart_rate' }),
    ]);

    expect(entries().map((item) => within(item).getByRole('paragraph').textContent)).toEqual([
      'You reached level 3.',
      'You earned the badge “First duel won”.',
      'You won a duel against Bob.',
      'You and Bob drew a duel.',
      'You reached a health milestone: 20 minutes since the last session.',
    ]);
  });

  it('FR-SOC-01: an entry of a kind this version does not know is left out, and so is one whose badge it does not know', async () => {
    await open([
      entry(1, { type: 'league_won' as FeedEntry['type'], level: null }),
      entry(2, { type: 'badge_earned', level: null, badge: 'moon_landing' as NonNullable<FeedEntry['badge']> }),
      entry(3, { type: 'health_milestone', level: null, milestone: 'new_lungs' as NonNullable<FeedEntry['milestone']> }),
      entry(4, { type: 'level_up', level: null }),
      entry(5),
    ]);

    expect(entries()).toHaveLength(1);
    expect(entries()[0]).toHaveTextContent('Bob reached level 5.');
  });

  it('FR-SOC-01: a feed with nothing this version can tell is an empty feed', async () => {
    await open([entry(1, { type: 'league_won' as FeedEntry['type'], level: null })]);

    expect(screen.getByText('Nothing here yet. What you and your friends reach shows up here.')).toBeInTheDocument();
  });

  it('FR-FRND-03: no entry has a time', async () => {
    await open([entry(1), mine(2, { reactions: [{ user: BOB, reaction: 'cheer' }] })]);

    expect(document.querySelector('time')).toBeNull();
  });

  it('FR-SOC-01: in German', async () => {
    await open(
      [
        entry(1),
        entry(2, { type: 'badge_earned', level: null, badge: 'check_in_streak_7' }),
        entry(3, { type: 'duel_won', level: null, opponent: CAROL }),
        mine(4, { type: 'duel_draw', level: null, opponent: BOB }),
      ],
      'de',
    );

    const list = within(screen.getByRole('list', { name: 'Was du und deine Freunde erreicht habt' })).getAllByRole('listitem');
    expect(list.map((item) => within(item).getByRole('paragraph').textContent)).toEqual([
      'Bob hat Level 5 erreicht.',
      'Bob hat das Abzeichen „7 Tage Check-in in Folge“ bekommen.',
      'Bob hat ein Duell gegen Carol gewonnen.',
      'Du und Bob habt ein Duell unentschieden beendet.',
    ]);
    expect(within(list[0]!).getByRole('button', { name: 'Applaus' })).toBeInTheDocument();
  });

  it('FR-SOC-01: a feed that does not load says so and can be asked for again', async () => {
    givenSomebodyIsSignedIn();
    let fail = true;
    server.use(http.get(`${BASE}/feed`, () => (fail ? problem(503, 'service_unavailable') : HttpResponse.json({ entries: [entry(1)] }))));
    const app = renderApp('/feed');

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('The feed could not be loaded.');
    expect(screen.queryByText('Nothing here yet. What you and your friends reach shows up here.')).not.toBeInTheDocument();

    fail = false;
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByText('Bob reached level 5.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  describe('reactions', () => {
    const reactionsOf = (item: HTMLElement) => within(item).getByRole('group', { name: /^Your reaction/ });

    it('FR-SOC-02: an entry of a friend offers the three reactions, none chosen', async () => {
      await open([entry(1)]);

      const buttons = within(reactionsOf(entries()[0]!)).getAllByRole('button');
      expect(buttons.map((button) => button.getAttribute('aria-label') ?? button.textContent)).toEqual(['Cheer', 'Strong', 'Keep going']);
      for (const button of buttons) {
        expect(button).toHaveAttribute('aria-pressed', 'false');
      }
      expect(within(entries()[0]!).queryByRole('textbox')).not.toBeInTheDocument();
    });

    it('FR-SOC-02: the reaction the user gave earlier is marked', async () => {
      await open([entry(1, { myReaction: 'strong' })]);

      const group = reactionsOf(entries()[0]!);
      expect(within(group).getByRole('button', { name: 'Strong' })).toHaveAttribute('aria-pressed', 'true');
      expect(within(group).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'false');
    });

    it('FR-SOC-02: a reaction is sent with the id of the entry, marked, and what it earned is said', async () => {
      const { app } = await open([entry(1), entry(2, { level: 6 })]);
      const sent = recorded();
      server.use(
        http.post(`${BASE}/feed/reactions`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json({ reaction: 'cheer', xp: 2 });
        }),
      );

      const second = entryOf('Bob reached level 6.');
      await app.user.click(within(second).getByRole('button', { name: 'Cheer' }));

      await waitFor(() => {
        expect(within(second).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'true');
      });
      expect(sent.bodies).toEqual([{ entryId: id(2), reaction: 'cheer' }]);
      expect(await within(second).findByRole('status')).toHaveTextContent('+2 XP');
      expect(within(entryOf('Bob reached level 5.')).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'false');
      expect(within(second).getByRole('button', { name: 'Cheer' })).toHaveFocus();
    });

    it('FR-SOC-02: a changed reaction is marked as the server stored it, and earns nothing to tell', async () => {
      const { app } = await open([entry(1, { myReaction: 'cheer' })]);
      const sent = recorded();
      server.use(
        http.post(`${BASE}/feed/reactions`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json({ reaction: 'keep_going', xp: 0 });
        }),
      );

      await app.user.click(within(entries()[0]!).getByRole('button', { name: 'Keep going' }));

      await waitFor(() => {
        expect(within(entries()[0]!).getByRole('button', { name: 'Keep going' })).toHaveAttribute('aria-pressed', 'true');
      });
      expect(within(entries()[0]!).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'false');
      expect(sent.bodies).toEqual([{ entryId: id(1), reaction: 'keep_going' }]);
      expect(within(entries()[0]!).queryByText(/XP/)).not.toBeInTheDocument();
    });

    it('FR-SOC-02: the reaction that is chosen already is not sent again', async () => {
      const { app } = await open([entry(1, { myReaction: 'cheer' })]);
      // No handler for the reaction: asking for it would fail.
      await app.user.click(within(entries()[0]!).getByRole('button', { name: 'Cheer' }));

      expect(within(entries()[0]!).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'true');
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    });

    it('FR-SOC-02: an own entry offers no reaction, and says who reacted', async () => {
      await open([
        mine(1, {
          reactions: [
            { user: BOB, reaction: 'cheer' },
            { user: CAROL, reaction: 'keep_going' },
          ],
        }),
      ]);

      const own = entries()[0]!;
      expect(within(own).queryByRole('group', { name: /^Your reaction/ })).not.toBeInTheDocument();
      expect(within(own).queryByRole('button')).not.toBeInTheDocument();
      const who = within(within(own).getByRole('list', { name: 'Reactions' })).getAllByRole('listitem');
      expect(who.map((item) => item.textContent)).toEqual(['👏 Bob cheers', '🔥 Carol says keep going']);
    });

    it('FR-SOC-02: an own entry nobody reacted to has no list of reactions', async () => {
      await open([mine(1)]);

      expect(within(entries()[0]!).queryByRole('list', { name: 'Reactions' })).not.toBeInTheDocument();
    });

    it('FR-SOC-02: an entry that is gone is said to be gone, and the feed is loaded again', async () => {
      const { app, feed } = await open([entry(1), entry(2, { level: 6 })]);
      server.use(
        http.post(`${BASE}/feed/reactions`, () => {
          feed.set([entry(2, { level: 6 })]);

          return problem(404, 'feed_entry_not_found');
        }),
      );

      await app.user.click(within(entryOf('Bob reached level 5.')).getByRole('button', { name: 'Strong' }));

      expect(await screen.findByRole('alert')).toHaveTextContent('This entry is not in your feed any more.');
      await waitFor(() => {
        expect(entries()).toHaveLength(1);
      });
      expect(entries()[0]).toHaveTextContent('Bob reached level 6.');
    });

    it('FR-SOC-04: at the daily limit it says so, and nothing is marked', async () => {
      const { app } = await open([entry(1)]);
      server.use(http.post(`${BASE}/feed/reactions`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '3600' })));

      await app.user.click(within(entries()[0]!).getByRole('button', { name: 'Cheer' }));

      expect(await screen.findByRole('alert')).toHaveTextContent('That was the last reaction or nudge for today. Tomorrow there are new ones.');
      expect(within(entries()[0]!).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'false');
    });

    it('FR-SOC-02: a reaction that cannot be sent says so, nothing is marked, and it can be tried again', async () => {
      const { app } = await open([entry(1)]);
      let fail = true;
      server.use(http.post(`${BASE}/feed/reactions`, () => (fail ? HttpResponse.error() : HttpResponse.json({ reaction: 'cheer', xp: 0 }))));

      await app.user.click(within(entries()[0]!).getByRole('button', { name: 'Cheer' }));

      expect(await screen.findByRole('alert')).toBeInTheDocument();
      expect(within(entries()[0]!).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'false');

      fail = false;
      await app.user.click(within(entries()[0]!).getByRole('button', { name: 'Cheer' }));

      await waitFor(() => {
        expect(within(entries()[0]!).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'true');
      });
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    });

    it('FR-SOC-02: while a reaction is on its way no other one starts', async () => {
      const { app } = await open([entry(1), entry(2, { level: 6 })]);
      let release: () => void = () => undefined;
      const held = new Promise<void>((resolve) => {
        release = resolve;
      });
      const sent = recorded();
      server.use(
        http.post(`${BASE}/feed/reactions`, async ({ request }) => {
          await sent.note(request);
          await held;

          return HttpResponse.json({ reaction: 'cheer', xp: 0 });
        }),
      );

      await app.user.click(within(entryOf('Bob reached level 5.')).getByRole('button', { name: 'Cheer' }));
      await waitFor(() => {
        expect(sent.bodies).toHaveLength(1);
      });
      // Every reaction of the screen waits, and says so to whoever cannot see a greyed button.
      for (const button of screen.getAllByRole('button', { name: /^(Cheer|Strong|Keep going)$/ })) {
        expect(button).toBeDisabled();
      }
      await app.user.click(within(entryOf('Bob reached level 6.')).getByRole('button', { name: 'Strong' }));
      release();

      await waitFor(() => {
        expect(within(entryOf('Bob reached level 5.')).getByRole('button', { name: 'Cheer' })).toHaveAttribute('aria-pressed', 'true');
      });
      expect(sent.bodies).toHaveLength(1);
      expect(within(entryOf('Bob reached level 6.')).getByRole('button', { name: 'Strong' })).toHaveAttribute('aria-pressed', 'false');
    });
  });
});
