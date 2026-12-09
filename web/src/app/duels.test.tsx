import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, problem, recorded, renderApp } from '@/test/app';
import { server } from '@/test/server';

// Duels (HLD §6.2, slice 3b; SRS FR-COMP-01 to FR-COMP-05, FR-COMP-09): challenging a friend, answering a
// challenge, the running duels with who is ahead, the days of a duel as levels, and what a finished duel gave.
// Of the other side the app shows what the server gives and nothing it could work out: never a count.

type Schemas = components['schemas'];
type Duel = Schemas['Duel'];
type PublicUser = Schemas['PublicUser'];

const person = (number: number, displayName: string): PublicUser => ({
  userId: `0193b000-0000-7000-8000-${String(number).padStart(12, '0')}`,
  displayName,
  avatar: 'avatar-02',
});
const BOB = person(2, 'Bob');
const CAROL = person(3, 'Carol');
const DAVE = person(4, 'Dave');

const id = (number: number): string => `0193c000-0000-7000-8000-${String(number).padStart(12, '0')}`;

const duel = (number: number, over: Partial<Duel> = {}): Duel => ({
  id: id(number),
  status: 'proposed',
  periodDays: 7,
  challenger: false,
  opponent: BOB,
  createdAt: '2026-12-01T12:00:00Z',
  expiresAt: '2026-12-04T12:00:00Z',
  startsOn: null,
  endsOn: null,
  mine: null,
  theirs: null,
  standing: null,
  outcome: null,
  xp: null,
  provisional: false,
  ...over,
});

const running = (number: number, over: Partial<Duel> = {}): Duel =>
  duel(number, {
    status: 'active',
    challenger: true,
    startsOn: '2026-11-30',
    endsOn: '2026-12-06',
    mine: { reductionPercent: 40, smokeFreeDays: 1, checkIns: 2, countedDays: 2 },
    theirs: { reductionPercent: null, smokeFreeDays: 0, checkIns: 1, countedDays: 1 },
    standing: 'ahead',
    provisional: true,
    ...over,
  });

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

/** `GET /duels` and `GET /friends` answer. What the duels are can be changed later. */
function givenDuels(duels: Duel[] = [], friends: PublicUser[] = [BOB, CAROL]) {
  let list = duels;
  server.use(
    http.get(`${BASE}/duels`, () => HttpResponse.json({ duels: list })),
    http.get(`${BASE}/friends`, () => HttpResponse.json({ friends: friends.map(friendOf), incoming: [], outgoing: [] })),
  );

  return {
    set: (next: Duel[]) => {
      list = next;
    },
  };
}

async function open(duels: Duel[] = [], friends: PublicUser[] = [BOB, CAROL]) {
  givenSomebodyIsSignedIn();
  const server_ = givenDuels(duels, friends);
  const app = renderApp('/duels');
  await screen.findByRole('heading', { level: 1, name: 'Duels' });

  return { app, duels: server_ };
}

const list = (name: string) => screen.getByRole('region', { name });

describe('duels', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('the main menu leads to the duels', async () => {
    givenSomebodyIsSignedIn();
    givenDuels();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Duels' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Duels' })).toBeInTheDocument();
    expect(app.where()).toBe('/duels');
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Duels' })).toHaveAttribute('aria-current', 'page');
  });

  it('FR-COMP-01: nobody who is signed out sees the duels', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/duels');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-COMP-01: without a duel it says so, and only the form to start one is there', async () => {
    await open();

    expect(screen.getByText('No duel yet. Challenge a friend: who reduces more wins.')).toBeInTheDocument();
    for (const name of ['Challenges to you', 'Your challenges', 'Running', 'Finished']) {
      expect(screen.queryByRole('region', { name })).not.toBeInTheDocument();
    }
    expect(list('New duel')).toBeInTheDocument();
  });

  it('FR-COMP-01: a friend is challenged for one of the four periods', async () => {
    const { app, duels } = await open();
    const sent = recorded();
    server.use(
      http.post(`${BASE}/duels`, async ({ request }) => {
        await sent.note(request);
        const proposed = duel(1, { challenger: true, opponent: CAROL, periodDays: 30 });
        duels.set([proposed]);

        return HttpResponse.json(proposed, { status: 201 });
      }),
    );
    const form = list('New duel');
    expect(within(form).getAllByRole('option').map((option) => option.textContent)).toEqual(['Bob', 'Carol']);
    expect(within(form).getAllByRole('radio').map((radio) => (radio as HTMLInputElement).value)).toEqual(['7', '30', '90', '180']);
    expect(within(form).getByRole('radio', { name: '1 week' })).toBeChecked();
    expect(within(form).getByRole('radio', { name: '6 months' })).not.toBeChecked();

    await app.user.selectOptions(within(form).getByLabelText('Whom do you challenge?'), CAROL.userId);
    await app.user.click(within(form).getByRole('radio', { name: '1 month' }));
    await app.user.click(within(form).getByRole('button', { name: 'Challenge' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Carol is challenged and has 72 hours to answer.');
    expect(sent.bodies).toEqual([{ opponentId: CAROL.userId, periodDays: 30 }]);
    const waiting = within(await screen.findByRole('region', { name: 'Your challenges' })).getByRole('listitem');
    expect(waiting).toHaveTextContent('Waiting for Carol.');
    expect(waiting).toHaveTextContent('1 month');
  });

  it('FR-COMP-01: without friends there is nobody to challenge, and the way to the friends', async () => {
    await open([], []);

    const form = list('New duel');
    expect(form).toHaveTextContent('You need a friend to duel with.');
    expect(within(form).getByRole('link', { name: 'To your friends' })).toHaveAttribute('href', '/friends');
    expect(within(form).queryByRole('button', { name: 'Challenge' })).not.toBeInTheDocument();
  });

  it.each([
    [409, 'duel_exists', 'You two have an open duel already.'],
    [409, 'duel_limit_reached', 'You have 5 open duels already. One has to end first.'],
    [404, 'friend_not_found', 'You two are not friends any more.'],
  ])('FR-COMP-05: %i %s is said in the words of the app', async (status, type, words) => {
    const { app } = await open();
    server.use(http.post(`${BASE}/duels`, () => problem(status, type)));

    await app.user.click(within(list('New duel')).getByRole('button', { name: 'Challenge' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(words);
  });

  it('FR-COMP-02: a challenge is accepted, and the duel starts tomorrow', async () => {
    const { app, duels } = await open([duel(1, { periodDays: 7 })]);
    const accepted = recorded();
    server.use(
      http.post(`${BASE}/duels/accept`, async ({ request }) => {
        await accepted.note(request);
        const active = duel(1, { status: 'active', startsOn: '2026-12-03', endsOn: '2026-12-09', provisional: true });
        duels.set([active]);

        return HttpResponse.json(active);
      }),
    );
    const challenge = within(list('Challenges to you')).getByRole('listitem');
    expect(challenge).toHaveTextContent('Bob challenges you to a duel over 1 week.');
    expect(challenge).toHaveTextContent('You can answer until 4 December.');

    await app.user.click(within(challenge).getByRole('button', { name: 'Accept the duel with Bob' }));

    expect(await screen.findByRole('status')).toHaveTextContent('The duel with Bob is on. It starts on 3 December.');
    expect(accepted.bodies).toEqual([{ duelId: id(1) }]);
    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Challenges to you' })).not.toBeInTheDocument();
    });
    expect(within(list('Running')).getByRole('listitem')).toHaveTextContent('Bob');
  });

  it('FR-COMP-01: a challenge is declined', async () => {
    const { app } = await open([duel(1)]);
    const declined = recorded();
    server.use(
      http.post(`${BASE}/duels/decline`, async ({ request }) => {
        await declined.note(request);

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Decline the duel with Bob' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Challenges to you' })).not.toBeInTheDocument();
    });
    expect(declined.bodies).toEqual([{ duelId: id(1) }]);
  });

  it('FR-COMP-01: an own challenge is taken back', async () => {
    const { app } = await open([duel(1, { challenger: true })]);
    const cancelled = recorded();
    server.use(
      http.post(`${BASE}/duels/cancel`, async ({ request }) => {
        await cancelled.note(request);

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Take back the challenge to Bob' }));

    await waitFor(() => {
      expect(screen.queryByRole('region', { name: 'Your challenges' })).not.toBeInTheDocument();
    });
    expect(cancelled.bodies).toEqual([{ duelId: id(1) }]);
  });

  it.each([
    ['duel_not_open', 'This challenge is not open any more.'],
    ['duel_limit_reached', 'You have 5 open duels already. One has to end first.'],
  ])('FR-COMP-05: accepting that is refused with %s says why and loads the duels again', async (type, words) => {
    const { app, duels } = await open([duel(1)]);
    server.use(http.post(`${BASE}/duels/accept`, () => problem(409, type)));
    duels.set([]);

    await app.user.click(screen.getByRole('button', { name: 'Accept the duel with Bob' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(words);
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Accept the duel with Bob' })).not.toBeInTheDocument();
    });
  });

  it('FR-COMP-09: a running duel shows the own reduction, who is ahead, and of the friend no percentage', async () => {
    await open([running(1), running(2, { opponent: CAROL, standing: 'behind' }), running(3, { opponent: DAVE, standing: 'level' }), running(4, { opponent: person(5, 'Erin'), standing: null, mine: null, theirs: null })]);

    const items = within(list('Running')).getAllByRole('listitem');
    expect(items[0]).toHaveTextContent('Against Bob');
    expect(items[0]).toHaveTextContent('1 week, 30 November to 6 December 2026');
    expect(items[0]).toHaveTextContent('You: 40 % less');
    expect(items[0]).toHaveTextContent('You are ahead.');
    // Of Bob: days, never a percentage.
    expect(items[0]).toHaveTextContent('Bob: 1 day counted');
    expect(items[0]).not.toHaveTextContent('null');
    expect(items[0]).not.toHaveTextContent(/Bob:[^.]*%/);
    expect(items[1]).toHaveTextContent('Carol is ahead.');
    expect(items[2]).toHaveTextContent('You two are level.');
    expect(items[3]).toHaveTextContent('No day counts yet.');
    // What moves is said to move.
    expect(list('Running')).toHaveTextContent('Open days can still change. Of your friend only final days count.');
  });

  it('FR-COMP-09: more smoked than the baseline is said without a minus sign and without blame', async () => {
    await open([running(1, { mine: { reductionPercent: -12, smokeFreeDays: 0, checkIns: 2, countedDays: 2 } })]);

    const item = within(list('Running')).getByRole('listitem');
    expect(item).toHaveTextContent('You: 12 % more');
    expect(item).not.toHaveTextContent('-12');
  });

  it('FR-COMP-09: the days of a duel are shown as levels, on request', async () => {
    const { app } = await open([running(1)]);
    const asked = recorded();
    server.use(
      http.post(`${BASE}/duels/show`, async ({ request }) => {
        await asked.note(request);

        return HttpResponse.json({
          duel: running(1),
          days: [
            { day: 1, mine: 'smoke_free', theirs: 'under' },
            { day: 2, mine: 'well_under', theirs: null },
            { day: 3, mine: null, theirs: null },
          ],
        });
      }),
    );
    const show = screen.getByRole('button', { name: 'Show the days of the duel with Bob' });
    expect(show).toHaveAttribute('aria-expanded', 'false');

    await app.user.click(show);

    const days = await screen.findByRole('table', { name: 'The days of the duel with Bob' });
    expect(show).toHaveAttribute('aria-expanded', 'true');
    expect(asked.bodies).toEqual([{ duelId: id(1) }]);
    const rows = within(days).getAllByRole('row');
    expect(within(rows[0] as HTMLElement).getAllByRole('columnheader').map((cell) => cell.textContent)).toEqual(['Day', 'You', 'Bob']);
    // The day names its row, for a screen reader that reads a cell with its headers.
    expect(within(rows[1] as HTMLElement).getByRole('rowheader')).toHaveTextContent('1');
    expect(within(rows[1] as HTMLElement).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['Smoke-free', 'Under']);
    expect(within(rows[2] as HTMLElement).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['Well under', 'Not final yet']);
    expect(within(rows[3] as HTMLElement).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['Still open', 'Not final yet']);
    // The button was disabled while the days were loaded: the focus is back on it, not lost.
    expect(show).toHaveFocus();

    await app.user.click(show);
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('FR-COMP-09: a day at or over the baseline has a neutral name', async () => {
    const { app } = await open([running(1)]);
    server.use(http.post(`${BASE}/duels/show`, () => HttpResponse.json({ duel: running(1), days: [{ day: 1, mine: 'not_under', theirs: 'not_under' }] })));

    await app.user.click(screen.getByRole('button', { name: 'Show the days of the duel with Bob' }));

    const cells = within(await screen.findByRole('table')).getAllByRole('cell');
    expect(cells.map((cell) => cell.textContent)).toEqual(['Not under', 'Not under']);
  });

  it.each([
    ['won', 100, 'You won against Bob.', 'You: 55 % less', 'Bob: 30 % less', '+100 XP'],
    ['lost', 20, 'Bob won this one.', 'You: 30 % less', 'Bob: 55 % less', '+20 XP'],
    ['draw', 20, 'A draw with Bob.', 'You: 30 % less', 'Bob: 30 % less', '+20 XP'],
  ] as const)('FR-COMP-04: a decided duel that was %s shows both results and the XP', async (outcome, xp, words, mine, theirs, reward) => {
    const percent = { won: [55, 30], lost: [30, 55], draw: [30, 30] }[outcome];
    await open([
      duel(1, {
        status: 'completed',
        challenger: true,
        startsOn: '2026-11-16',
        endsOn: '2026-11-22',
        mine: { reductionPercent: percent[0] ?? 0, smokeFreeDays: 2, checkIns: 7, countedDays: 7 },
        theirs: { reductionPercent: percent[1] ?? 0, smokeFreeDays: 1, checkIns: 6, countedDays: 7 },
        outcome,
        xp,
      }),
    ]);

    const item = within(list('Finished')).getByRole('listitem');
    expect(item).toHaveTextContent(words);
    expect(item).toHaveTextContent(mine);
    expect(item).toHaveTextContent(theirs);
    expect(item).toHaveTextContent(reward);
  });

  it('FR-COMP-03: a duel that was won without a reduction shows no reward to celebrate', async () => {
    await open([
      duel(1, {
        status: 'completed',
        mine: { reductionPercent: 0, smokeFreeDays: 0, checkIns: 7, countedDays: 7 },
        theirs: { reductionPercent: -5, smokeFreeDays: 0, checkIns: 7, countedDays: 7 },
        outcome: 'won',
        xp: 0,
      }),
    ]);

    const item = within(list('Finished')).getByRole('listitem');
    expect(item).not.toHaveTextContent('XP');
    expect(item).toHaveTextContent('Bob: 5 % more');
  });

  it.each([
    ['declined', false, 'Bob declined your challenge.'],
    ['declined', true, 'Bob declined your challenge.'],
    ['expired', true, 'Your challenge to Bob ran out without an answer.'],
    ['expired', false, 'Bob’s challenge ran out without an answer.'],
    ['cancelled', true, 'This duel ended because you two are not friends any more.'],
    ['forfeited', true, 'This duel ended because the other account was deleted.'],
  ] as const)('FR-COMP-01: a duel that is %s (own challenge: %s) is listed as finished with what happened', async (status, challenger, words) => {
    await open([duel(1, { status, challenger, opponent: status === 'cancelled' || status === 'forfeited' ? null : BOB })]);

    if (status === 'declined' && !challenger) {
      // What the user declined themself is nothing to list.
      expect(screen.queryByRole('region', { name: 'Finished' })).not.toBeInTheDocument();

      return;
    }
    expect(within(list('Finished')).getByRole('listitem')).toHaveTextContent(words);
  });

  it('the duels cannot be loaded: it says so and tries again when asked', async () => {
    givenSomebodyIsSignedIn();
    server.use(
      http.get(`${BASE}/duels`, () => HttpResponse.error()),
      http.get(`${BASE}/friends`, () => HttpResponse.error()),
    );
    const app = renderApp('/duels');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.getByRole('heading', { level: 1, name: 'Duels' })).toBeInTheDocument();

    givenDuels([running(1)]);
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('region', { name: 'Running' })).toHaveTextContent('Bob');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('FR-I18N-01: the duels in German', async () => {
    givenSomebodyIsSignedIn({ me: member({ locale: 'de' }) });
    givenDuels([running(1), duel(2, { opponent: CAROL })]);
    renderApp('/duels');

    expect(await screen.findByRole('heading', { level: 1, name: 'Duelle' })).toBeInTheDocument();
    const item = within(await screen.findByRole('region', { name: 'Laufend' })).getByRole('listitem');
    expect(item).toHaveTextContent('Gegen Bob');
    expect(item).toHaveTextContent('1 Woche, 30. November bis 6. Dezember 2026');
    expect(item).toHaveTextContent('Du: 40 % weniger');
    expect(item).toHaveTextContent('Du liegst vorn.');
    expect(screen.getByRole('button', { name: 'Duell mit Carol annehmen' })).toBeInTheDocument();
    // What is written on a button is part of its name (for somebody who speaks to the device).
    expect(screen.getByRole('button', { name: 'Tage zeigen: Duell mit Bob' })).toHaveTextContent('Tage zeigen');
  });

  it('NFR-09: while one answer is on its way, no other action can be started and dropped', async () => {
    const { app } = await open([duel(1), duel(2, { opponent: CAROL }), duel(3, { challenger: true, opponent: DAVE })]);
    let release: () => void = () => undefined;
    server.use(
      http.post(`${BASE}/duels/decline`, async () => {
        await new Promise<void>((resolve) => {
          release = resolve;
        });

        return new HttpResponse(null, { status: 204 });
      }),
    );

    await app.user.click(screen.getByRole('button', { name: 'Decline the duel with Bob' }));

    for (const name of ['Accept the duel with Carol', 'Decline the duel with Carol', 'Take back the challenge to Dave', 'Challenge']) {
      expect(screen.getByRole('button', { name })).toBeDisabled();
    }
    release();
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Accept the duel with Carol' })).toBeEnabled();
    });
    expect(screen.getByRole('button', { name: 'Challenge' })).toBeEnabled();
  });
});

describe('duels: the dates of a duel (found in an audit)', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-COMP-01: a duel over the turn of the year says both years, and a finished one says its year', async () => {
    await open([
      running(1, { periodDays: 180, startsOn: '2026-12-01', endsOn: '2027-05-29' }),
      duel(2, { status: 'completed', opponent: CAROL, periodDays: 7, startsOn: '2025-11-03', endsOn: '2025-11-09', outcome: 'won', xp: 100 }),
    ]);

    expect(within(list('Running')).getByRole('listitem')).toHaveTextContent('1 December 2026 to 29 May 2027');
    expect(list('Finished')).toHaveTextContent('3 November to 9 November 2025');
  });
});
