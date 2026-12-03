import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, recorded, renderApp } from '@/test/app';
import { server } from '@/test/server';

// What an audit of the friends screen found on 2026-12-02 (HLD §6.2 "Changed after the audits"): each test is a
// case that went wrong, or one nobody had pinned down.

type Schemas = components['schemas'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');
const ERIN = person(5, 'Erin');

const friend = (user: PublicUser): Schemas['Friend'] => ({
  user,
  since: '2026-11-20T10:00:00Z',
  level: 4,
  xp: 1250,
  checkInStreak: { current: 6, longest: 12 },
  underLimitStreak: { current: 1, longest: 5 },
  badges: [],
  healthMilestones: [],
});

function givenFriends(overview: Schemas['FriendOverview'] = { friends: [], incoming: [], outgoing: [] }) {
  server.use(
    http.get(`${BASE}/friends`, () => HttpResponse.json(overview)),
    http.get(`${BASE}/me/invite`, () => HttpResponse.json({ code: 'K7M2QX9RTB', url: 'https://app.example.org/invite#K7M2QX9RTB' })),
    http.get(`${BASE}/friends/blocked`, () => HttpResponse.json({ blocked: [] })),
  );
}

async function open(overview?: Schemas['FriendOverview']) {
  givenSomebodyIsSignedIn();
  givenFriends(overview);
  const app = renderApp('/friends');
  await screen.findByRole('heading', { level: 1, name: 'Friends' });

  return app;
}

describe('friends, after the audit', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-FRND-01: the code of an invite link that could not be sent is in the field, to be sent again', async () => {
    givenSomebodyIsSignedIn();
    givenFriends();
    server.use(http.post(`${BASE}/friends/requests`, () => HttpResponse.error()));
    const app = renderApp('/invite#K7M2QX9RTB');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    // The address no longer has it, and a reload would not bring it back: the field is where it survives.
    const code = screen.getByLabelText('Invite code of a friend');
    expect(code).toHaveValue('K7M2QX9RTB');

    const sent = recorded();
    server.use(
      http.post(`${BASE}/friends/requests`, async ({ request }) => {
        await sent.note(request);

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    expect(await screen.findByText('Your request to Erin is on its way. Erin has to accept it.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ code: 'K7M2QX9RTB' }]);
    expect(code).toHaveValue('');
  });

  it('FR-FRND-01: the spaces and dashes a chat program or a careful friend puts into a code are left out', async () => {
    const app = await open();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/friends/requests`, async ({ request }) => {
        await sent.note(request);

        return HttpResponse.json({ status: 'pending', user: ERIN });
      }),
    );

    await app.user.type(screen.getByLabelText('Invite code of a friend'), ' k7m2 qx9-rtb ');
    await app.user.click(screen.getByRole('button', { name: 'Send the request' }));

    await screen.findByText('Your request to Erin is on its way. Erin has to accept it.');
    expect(sent.bodies).toEqual([{ code: 'K7M2QX9RTB' }]);
  });

  it('NFR-09: after a new code the focus is on the button that got it, not lost', async () => {
    const app = await open();
    server.use(http.post(`${BASE}/me/invite`, () => HttpResponse.json({ code: 'Z9Y8X7W6V5', url: 'https://app.example.org/invite#Z9Y8X7W6V5' })));
    const invite = screen.getByRole('region', { name: 'Your invite' });

    await app.user.click(within(invite).getByRole('button', { name: 'Get a new code' }));
    await app.user.click(within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Get a new code' }));

    await waitFor(() => {
      expect(invite).toHaveTextContent('Z9Y8X7W6V5');
    });
    await waitFor(() => {
      expect(within(invite).getByRole('button', { name: 'Get a new code' })).toHaveFocus();
    });
  });

  it('NFR-09: while one answer is on its way, no other action can be started and dropped', async () => {
    const app = await open({ friends: [friend(BOB)], incoming: [{ user: CAROL, requestedAt: '2026-12-01T09:00:00Z' }], outgoing: [{ user: ERIN, requestedAt: '2026-12-01T10:00:00Z' }] });
    let release: () => void = () => undefined;
    server.use(
      http.post(`${BASE}/friends/requests/decline`, async () => {
        await new Promise<void>((resolve) => {
          release = resolve;
        });

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Decline Carol' }));

    // A question that is answered while something else runs would close and do nothing: so it cannot be opened.
    for (const name of ['Remove Bob', 'Block Bob', 'Take back the request to Erin', 'Get a new code', 'Send the request']) {
      expect(screen.getByRole('button', { name })).toBeDisabled();
    }
    release();
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Remove Bob' })).toBeEnabled();
    });
    expect(screen.getByRole('button', { name: 'Send the request' })).toBeEnabled();
  });

  it('NFR-09: a question holds the keyboard also when the focus was clicked away, and the page behind cannot be used', async () => {
    const app = await open({ friends: [friend(BOB)], incoming: [], outgoing: [] });
    const friends = screen.getByRole('region', { name: 'Your friends' });

    await app.user.click(screen.getByRole('button', { name: 'Remove Bob' }));
    const question = await screen.findByRole('alertdialog', { name: 'Remove Bob?' });
    // Everything behind the question is out of reach, for the keyboard and for a screen reader.
    expect(friends.closest('[inert]')).not.toBeNull();
    expect(question.closest('[inert]')).toBeNull();

    // A click beside the question takes the focus off its buttons.
    await app.user.click(document.body);
    await app.user.tab();
    expect(question).toContainElement(document.activeElement as HTMLElement);
    await app.user.click(document.body);
    await app.user.keyboard('{Escape}');

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Your friends' }).closest('[inert]')).toBeNull();
    expect(screen.getByRole('button', { name: 'Remove Bob' })).toHaveFocus();
  });

  it('FR-FRND-02: the question before removing promises only what is true', async () => {
    const app = await open({ friends: [friend(BOB)], incoming: [], outgoing: [] });

    await app.user.click(screen.getByRole('button', { name: 'Remove Bob' }));

    // A running duel of the two ends, which Bob sees: "is not told" would be too much.
    const question = await screen.findByRole('alertdialog', { name: 'Remove Bob?' });
    expect(question).toHaveTextContent('You will not see each other any more. Running duels between you two end. Bob gets no message about it.');
    expect(question).not.toHaveTextContent('is not told');
  });
});
