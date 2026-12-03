import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenAnAccount, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, problem, recorded, renderApp, SESSION } from '@/test/app';
import { server } from '@/test/server';

// Friends (HLD §6.2, slice 3; SRS FR-FRND-01 to FR-FRND-04): the list with what friends see of each other,
// requests in both directions, the invite code and its link, adding somebody by code, removing and blocking.

type Schemas = components['schemas'];
type Friend = Schemas['Friend'];
type PublicUser = Schemas['PublicUser'];
type FriendOverview = Schemas['FriendOverview'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});

const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');
const DAVE = person(4, 'Dave');
const ERIN = person(5, 'Erin');

const friend = (user: PublicUser, over: Partial<Friend> = {}): Friend => ({
  user,
  since: '2026-11-20T10:00:00Z',
  level: 4,
  xp: 1250,
  checkInStreak: { current: 6, longest: 12 },
  underLimitStreak: { current: 1, longest: 5 },
  badges: ['first_check_in', 'check_in_streak_7'],
  healthMilestones: [],
  ...over,
});

const INVITE = { code: 'K7M2QX9RTB', url: 'https://app.example.org/invite#K7M2QX9RTB' };

interface Given {
  overview?: FriendOverview;
  blocked?: { user: PublicUser; blockedAt: string }[];
}

/** The friends screen's three reads answer. `overview` is what `GET /friends` says until a test changes it. */
function givenFriends(given: Given = {}) {
  let overview = given.overview ?? { friends: [], incoming: [], outgoing: [] };
  let blocked = given.blocked ?? [];
  server.use(
    http.get(`${BASE}/friends`, () => HttpResponse.json(overview)),
    http.get(`${BASE}/me/invite`, () => HttpResponse.json(INVITE)),
    http.get(`${BASE}/friends/blocked`, () => HttpResponse.json({ blocked })),
  );

  return {
    set: (next: FriendOverview) => {
      overview = next;
    },
    setBlocked: (next: { user: PublicUser; blockedAt: string }[]) => {
      blocked = next;
    },
  };
}

/** `POST` to that path answers 204 and notes the body. */
function givenDone(path: string) {
  const sent = recorded<{ userId: string }>();
  server.use(
    http.post(`${BASE}${path}`, async ({ request }) => {
      await sent.note(request);

      return new HttpResponse(null, { status: 204 });
    }),
  );

  return sent;
}

async function open(given: Given = {}) {
  givenSomebodyIsSignedIn();
  const friends = givenFriends(given);
  const app = renderApp('/friends');
  await screen.findByRole('heading', { level: 1, name: 'Friends' });

  return { app, friends };
}

const list = (name: string) => screen.getByRole('region', { name });

/** The cards of the friends: the entries of the list itself, not those of the small lists inside a card (badges, milestones). */
const cardsIn = (region: HTMLElement): HTMLElement[] =>
  within(region)
    .getAllByRole('listitem')
    .filter((item) => item.parentElement?.closest('li') === null || item.parentElement?.closest('li') === undefined);
const friendCards = (): HTMLElement[] => cardsIn(list('Your friends'));

describe('friends', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('the dashboard and the friends screen lead to each other', async () => {
    givenSomebodyIsSignedIn();
    givenFriends();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    const menu = screen.getByRole('navigation', { name: 'Main' });
    expect(within(menu).getByRole('link', { name: 'Today' })).toHaveAttribute('aria-current', 'page');

    await app.user.click(within(menu).getByRole('link', { name: 'Friends' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Friends' })).toBeInTheDocument();
    expect(app.where()).toBe('/friends');
    expect(document.title).toBe('Friends · Smoke Detector');
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Friends' })).toHaveAttribute('aria-current', 'page');

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Today' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
  });

  it('FR-FRND-02: nobody who is signed out sees the friends screen', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/friends');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-FRND-03: lists the friends with level, XP, streaks and how many badges', async () => {
    await open({ overview: { friends: [friend(BOB), friend(CAROL, { level: 0, xp: 0, checkInStreak: { current: 1, longest: 1 }, badges: ['first_check_in'] })], incoming: [], outgoing: [] } });

    const friends = friendCards();
    expect(friends).toHaveLength(2);
    expect(friends[0]).toHaveTextContent('Bob');
    expect(friends[0]).toHaveTextContent('Level 4');
    expect(friends[0]).toHaveTextContent('1,250 XP');
    expect(friends[0]).toHaveTextContent('Check-in streak: 6 days');
    expect(friends[0]).toHaveTextContent('Under-limit streak: 1 day');
    expect(friends[0]).toHaveTextContent('2 badges');
    expect(friends[1]).toHaveTextContent('Carol');
    expect(friends[1]).toHaveTextContent('Level 0');
    expect(friends[1]).toHaveTextContent('Check-in streak: 1 day');
    expect(friends[1]).toHaveTextContent('1 badge');
    expect(friends[1]).not.toHaveTextContent('1 badges');
  });

  it('FR-FRND-03: without friends it says how to get one', async () => {
    await open();

    expect(list('Your friends')).toHaveTextContent('No friends yet. Send your invite link to somebody, or type in their code.');
    expect(screen.queryByRole('region', { name: 'Requests to you' })).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Your requests' })).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Blocked' })).not.toBeInTheDocument();
  });

  it('FR-FRND-01: a request to the user is accepted, and the two are friends', async () => {
    const { app } = await open({ overview: { friends: [], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    const accepted = recorded();
    server.use(
      http.post(`${BASE}/friends/requests/accept`, async ({ request }) => {
        await accepted.note(request);

        return HttpResponse.json(friend(CAROL, { level: 2 }));
      }),
    );
    const request = within(list('Requests to you')).getByRole('listitem');
    expect(request).toHaveTextContent('Carol wants to be your friend.');

    await app.user.click(within(request).getByRole('button', { name: 'Accept Carol' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Requests to you' })).not.toBeInTheDocument();
    });
    expect(accepted.bodies).toEqual([{ userId: CAROL.userId }]);
    const friends = friendCards();
    expect(friends).toHaveLength(1);
    expect(friends[0]).toHaveTextContent('Carol');
    expect(friends[0]).toHaveTextContent('Level 2');
    expect(await screen.findByRole('status')).toHaveTextContent('You and Carol are friends now.');
  });

  it('FR-FRND-01: a request to the user is declined and leaves no trace', async () => {
    const { app } = await open({ overview: { friends: [], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    const declined = givenDone('/friends/requests/decline');

    await app.user.click(screen.getByRole('button', { name: 'Decline Carol' }));

    await waitFor(() => {
      expect(screen.queryByText('Carol wants to be your friend.')).not.toBeInTheDocument();
    });
    expect(declined.bodies).toEqual([{ userId: CAROL.userId }]);
    expect(list('Your friends')).not.toHaveTextContent('Carol');
  });

  it('FR-FRND-04: accepting with 50 friends says why it does not work, and the request stays', async () => {
    const { app } = await open({ overview: { friends: [], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    server.use(http.post(`${BASE}/friends/requests/accept`, () => problem(409, 'friend_limit_reached')));

    await app.user.click(screen.getByRole('button', { name: 'Accept Carol' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('You have 50 friends and open requests of your own. Remove one, or take a request back.');
    expect(screen.getByRole('button', { name: 'Accept Carol' })).toBeEnabled();
  });

  it('FR-FRND-01: a request that is gone meanwhile says so and the list is loaded again', async () => {
    const { app, friends } = await open({ overview: { friends: [], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    server.use(http.post(`${BASE}/friends/requests/accept`, () => problem(404, 'friend_request_not_found')));
    friends.set({ friends: [], incoming: [], outgoing: [] });

    await app.user.click(screen.getByRole('button', { name: 'Accept Carol' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This request is not there any more.');
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Accept Carol' })).not.toBeInTheDocument();
    });
  });

  it('FR-FRND-01: an own request waits and can be taken back', async () => {
    const { app } = await open({ overview: { friends: [], incoming: [], outgoing: [{ user: DAVE, requestedAt: '2026-12-01T09:00:00Z' }] } });
    const withdrawn = givenDone('/friends/requests/withdraw');
    const request = within(list('Your requests')).getByRole('listitem');
    expect(request).toHaveTextContent('Waiting for Dave.');

    await app.user.click(within(request).getByRole('button', { name: 'Take back the request to Dave' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Your requests' })).not.toBeInTheDocument();
    });
    expect(withdrawn.bodies).toEqual([{ userId: DAVE.userId }]);
  });

  it('FR-FRND-01: shows the invite code and copies the link', async () => {
    const { app } = await open();
    const copied: string[] = [];
    vi.spyOn(navigator.clipboard, 'writeText').mockImplementation((text: string) => {
      copied.push(text);

      return Promise.resolve();
    });
    const invite = list('Your invite');
    expect(invite).toHaveTextContent('K7M2QX9RTB');
    expect(invite).toHaveTextContent('Whoever has this code can ask to be your friend. You still decide.');

    await app.user.click(within(invite).getByRole('button', { name: 'Copy the link' }));

    expect(copied).toEqual([INVITE.url]);
    expect(await within(invite).findByRole('status')).toHaveTextContent('Copied.');
  });

  it('FR-FRND-01: a browser that does not let the app copy shows the link to copy by hand', async () => {
    const { app } = await open();
    vi.spyOn(navigator.clipboard, 'writeText').mockRejectedValue(new DOMException('denied', 'NotAllowedError'));
    const invite = list('Your invite');

    await app.user.click(within(invite).getByRole('button', { name: 'Copy the link' }));

    expect(await within(invite).findByLabelText('Your invite link')).toHaveValue(INVITE.url);
    expect(within(invite).getByLabelText('Your invite link')).toHaveAttribute('readonly');
  });

  it('FR-FRND-01: a new code replaces the old one, after a question', async () => {
    const { app } = await open();
    let renewed = 0;
    server.use(
      http.post(`${BASE}/me/invite`, () => {
        renewed += 1;

        return HttpResponse.json({ code: 'Z9Y8X7W6V5', url: 'https://app.example.org/invite#Z9Y8X7W6V5' });
      }),
    );

    await app.user.click(within(list('Your invite')).getByRole('button', { name: 'Get a new code' }));
    const question = await screen.findByRole('alertdialog', { name: 'Get a new code?' });
    expect(question).toHaveTextContent('The old code and its link stop working at once. Requests that were sent with it stay.');
    await app.user.click(within(question).getByRole('button', { name: 'Keep the code' }));
    expect(renewed).toBe(0);
    expect(list('Your invite')).toHaveTextContent('K7M2QX9RTB');

    await app.user.click(within(list('Your invite')).getByRole('button', { name: 'Get a new code' }));
    await app.user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Get a new code' }));

    await waitFor(() => {
      expect(list('Your invite')).toHaveTextContent('Z9Y8X7W6V5');
    });
    expect(list('Your invite')).not.toHaveTextContent('K7M2QX9RTB');
    expect(renewed).toBe(1);
  });

  it('FR-FRND-01: a code that was typed in sends a request, which then waits', async () => {
    const { app, friends } = await open();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/friends/requests`, async ({ request }) => {
        await sent.note(request);
        friends.set({ friends: [], incoming: [], outgoing: [{ user: ERIN, requestedAt: '2026-12-02T12:00:00Z' }] });

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );
    const code = screen.getByLabelText('Invite code of a friend');
    expect(code).toHaveAttribute('autocapitalize', 'characters');
    expect(code).toHaveAttribute('autocomplete', 'off');

    // Small letters and the spaces a chat program adds are fine.
    await app.user.type(code, ' k7m2qx9rtb ');
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Your request to Erin is on its way. Erin has to accept it.');
    expect(sent.bodies).toEqual([{ code: 'K7M2QX9RTB' }]);
    expect(await within(await screen.findByRole('region', { name: 'Your requests' })).findByRole('listitem')).toHaveTextContent('Waiting for Erin.');
    expect(code).toHaveValue('');
  });

  it('FR-FRND-01: when the other one had asked already, the two are friends at once', async () => {
    const { app, friends } = await open({ overview: { friends: [], incoming: [{ user: ERIN, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    server.use(
      http.post(`${BASE}/friends/requests`, () => {
        friends.set({ friends: [friend(ERIN)], incoming: [], outgoing: [] });

        return HttpResponse.json({ status: 'accepted', user: ERIN });
      }),
    );

    await app.user.type(screen.getByLabelText('Invite code of a friend'), 'K7M2QX9RTB');
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    expect(await screen.findByRole('status')).toHaveTextContent('You and Erin are friends now.');
    await waitFor(() => {
      expect(friendCards()).toHaveLength(1);
      expect(friendCards()[0]).toHaveTextContent('Erin');
    });
    expect(screen.queryByRole('region', { name: 'Requests to you' })).not.toBeInTheDocument();
  });

  it.each([
    ['', 'Please type in a code.'],
    ['K7M2QX9RT', 'A code has 10 letters and digits.'],
    ['K7M2QX9RTBB', 'A code has 10 letters and digits.'],
    ['K7M2QX9RT0', 'A code never has 0, 1, I or O in it: they are too easy to mix up.'],
    ['K7M2-QX9RT', 'A code has 10 letters and digits.'],
  ])('FR-FRND-01: the code "%s" is not sent: %s', async (typed, words) => {
    const { app } = await open();
    const code = screen.getByLabelText('Invite code of a friend');

    if (typed !== '') {
      await app.user.type(code, typed);
    }
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    // No handler for the request: sending it would fail the test.
    expect(code).toBeInvalid();
    expect(code).toHaveAccessibleDescription(expect.stringContaining(words) as string);
    expect(code).toHaveFocus();
  });

  it.each([
    [404, 'invite_not_found', 'Nobody you can ask has this code. Is it typed right? It may also have been replaced by a new one.'],
    [409, 'own_invite', 'That is your own code.'],
    [409, 'already_friends', 'You two are friends already.'],
    [409, 'friend_limit_reached', 'You have 50 friends and open requests of your own. Remove one, or take a request back.'],
  ])('FR-FRND-01: %i %s is said in the words of the app, and the code stays to be corrected', async (status, type, words) => {
    const { app } = await open();
    server.use(http.post(`${BASE}/friends/requests`, () => problem(status, type)));

    await app.user.type(screen.getByLabelText('Invite code of a friend'), 'K7M2QX9RTB');
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(words);
    expect(screen.getByLabelText('Invite code of a friend')).toHaveValue('K7M2QX9RTB');
  });

  it('FR-FRND-02: a friend is removed after a question', async () => {
    const { app } = await open({ overview: { friends: [friend(BOB), friend(CAROL)], incoming: [], outgoing: [] } });
    const removed = givenDone('/friends/remove');

    await app.user.click(screen.getByRole('button', { name: 'Remove Bob' }));
    const question = await screen.findByRole('alertdialog', { name: 'Remove Bob?' });
    expect(question).toHaveTextContent('You will not see each other any more. Running duels between you two end. Bob gets no message about it.');
    await app.user.click(within(question).getByRole('button', { name: 'Keep Bob' }));
    expect(removed.bodies).toEqual([]);
    expect(friendCards()).toHaveLength(2);

    await app.user.click(screen.getByRole('button', { name: 'Remove Bob' }));
    await app.user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }));

    await waitFor(() => {
      expect(friendCards()).toHaveLength(1);
    });
    expect(removed.bodies).toEqual([{ userId: BOB.userId }]);
    expect(list('Your friends')).not.toHaveTextContent('Bob');
    expect(list('Your friends')).toHaveTextContent('Carol');
  });

  it('FR-FRND-02: a friend is blocked after a question, and is listed as blocked', async () => {
    const { app, friends } = await open({ overview: { friends: [friend(BOB)], incoming: [], outgoing: [] } });
    const blocked = recorded();
    server.use(
      http.post(`${BASE}/friends/block`, async ({ request }) => {
        await blocked.note(request);
        friends.set({ friends: [], incoming: [], outgoing: [] });
        friends.setBlocked([{ user: BOB, blockedAt: '2026-12-02T12:00:00Z' }]);

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Block Bob' }));
    const question = await screen.findByRole('alertdialog', { name: 'Block Bob?' });
    expect(question).toHaveTextContent('Bob cannot ask you to be friends again, also not with a new code of yours. Bob is not told.');
    await app.user.click(within(question).getByRole('button', { name: 'Block' }));

    expect(await within(await screen.findByRole('region', { name: 'Blocked' })).findByRole('listitem')).toHaveTextContent('Bob');
    expect(blocked.bodies).toEqual([{ userId: BOB.userId }]);
    expect(list('Your friends')).not.toHaveTextContent('Bob');
  });

  it('FR-FRND-02: somebody who only asked can be blocked too', async () => {
    const { app } = await open({ overview: { friends: [], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    const blocked = givenDone('/friends/block');

    await app.user.click(screen.getByRole('button', { name: 'Block Carol' }));
    await app.user.click(within(await screen.findByRole('alertdialog', { name: 'Block Carol?' })).getByRole('button', { name: 'Block' }));

    await waitFor(() => {
      expect(blocked.bodies).toEqual([{ userId: CAROL.userId }]);
    });
  });

  it('FR-FRND-02: a block is lifted, which does not make the two friends again', async () => {
    const { app } = await open({ blocked: [{ user: BOB, blockedAt: '2026-12-01T12:00:00Z' }] });
    const unblocked = givenDone('/friends/unblock');
    const blockedList = list('Blocked');
    expect(blockedList).toHaveTextContent('Lifting a block does not make you friends again: one of you has to ask.');

    await app.user.click(within(blockedList).getByRole('button', { name: 'Unblock Bob' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Blocked' })).not.toBeInTheDocument();
    });
    expect(unblocked.bodies).toEqual([{ userId: BOB.userId }]);
    expect(list('Your friends')).not.toHaveTextContent('Bob');
  });

  it('FR-FRND-02: a friend who is gone meanwhile says so and the list is loaded again', async () => {
    const { app, friends } = await open({ overview: { friends: [friend(BOB)], incoming: [], outgoing: [] } });
    server.use(http.post(`${BASE}/friends/remove`, () => problem(404, 'friend_not_found')));
    friends.set({ friends: [], incoming: [], outgoing: [] });

    await app.user.click(screen.getByRole('button', { name: 'Remove Bob' }));
    await app.user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Bob is not among your friends any more.');
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Remove Bob' })).not.toBeInTheDocument();
    });
  });

  it('the friends cannot be loaded: it says so and tries again when asked', async () => {
    givenSomebodyIsSignedIn();
    server.use(
      http.get(`${BASE}/friends`, () => HttpResponse.error()),
      http.get(`${BASE}/me/invite`, () => HttpResponse.error()),
      http.get(`${BASE}/friends/blocked`, () => HttpResponse.error()),
    );
    const app = renderApp('/friends');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('heading', { level: 1, name: 'Friends' })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Your friends' })).not.toBeInTheDocument();

    givenFriends({ overview: { friends: [friend(BOB)], incoming: [], outgoing: [] } });
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('region', { name: 'Your friends' })).toHaveTextContent('Bob');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-FRND-01: the invite link asks its owner as soon as it is opened by somebody who is signed in', async () => {
    givenSomebodyIsSignedIn();
    givenFriends();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/friends/requests`, async ({ request }) => {
        await sent.note(request);

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );
    const app = renderApp('/invite#K7M2QX9RTB');

    // By its words: while the session is restored, "Loading" is a status too.
    expect(await screen.findByText('Your request to Erin is on its way. Erin has to accept it.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ code: 'K7M2QX9RTB' }]);
    // The screen it ends on is the friends screen, and a reload asks nobody a second time.
    await waitFor(() => {
      expect(app.where()).toBe('/friends');
    });
    expect(screen.getByRole('heading', { level: 1, name: 'Friends' })).toBeInTheDocument();
  });

  it('FR-FRND-01: the invite link of somebody who is signed out leads through the login and then asks', async () => {
    givenNobodyIsSignedIn();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/auth/login`, () => HttpResponse.json(SESSION)),
      http.post(`${BASE}/friends/requests`, async ({ request }) => {
        await sent.note(request);

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );
    const app = renderApp('/invite#K7M2QX9RTB');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('Log in to answer the invitation. No account yet? Sign up first, then open the link again.');
    expect(sent.bodies).toEqual([]);

    givenAnAccount({ me: member() });
    givenFriends();
    await app.user.type(screen.getByLabelText('E-mail address'), 'anna@example.org');
    await app.user.type(screen.getByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Friends' })).toBeInTheDocument();
    expect(await screen.findByText('Your request to Erin is on its way. Erin has to accept it.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ code: 'K7M2QX9RTB' }]);
  });

  it('FR-FRND-01: the address no longer holds the code once the link was read, and the back button asks nobody again', async () => {
    givenSomebodyIsSignedIn();
    givenFriends();
    let requests = 0;
    server.use(
      http.post(`${BASE}/friends/requests`, () => {
        requests += 1;

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );
    const app = renderApp('/invite#K7M2QX9RTB');
    await screen.findByText('Your request to Erin is on its way. Erin has to accept it.');

    await app.back();

    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(requests).toBe(1);
    expect(app.where()).not.toContain('invite');
  });

  it('FR-FRND-01: an invite link without a usable code says so and sends nothing', async () => {
    givenSomebodyIsSignedIn();
    givenFriends();
    renderApp('/invite#not-a-code');

    expect(await screen.findByRole('alert')).toHaveTextContent('This invite link is not complete. Ask for it again, or type the code in below.');
    expect(screen.getByRole('heading', { level: 1, name: 'Friends' })).toBeInTheDocument();
  });

  it('FR-I18N-01: the friends screen in German', async () => {
    givenSomebodyIsSignedIn({ me: member({ locale: 'de' }) });
    givenFriends({ overview: { friends: [friend(BOB)], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [] } });
    renderApp('/friends');

    expect(await screen.findByRole('heading', { level: 1, name: 'Freunde' })).toBeInTheDocument();
    const [friends] = cardsIn(await screen.findByRole('region', { name: 'Deine Freunde' }));
    expect(friends).toHaveTextContent('Level 4');
    expect(friends).toHaveTextContent('1.250 XP');
    expect(friends).toHaveTextContent('Check-in-Serie: 6 Tage');
    expect(screen.getByRole('button', { name: 'Carol annehmen' })).toBeInTheDocument();
    expect(within(screen.getByRole('navigation', { name: 'Hauptmenü' })).getByRole('link', { name: 'Heute' })).toBeInTheDocument();
  });
});
