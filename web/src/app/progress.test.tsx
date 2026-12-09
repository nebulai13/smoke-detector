import { cleanup, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, problem, renderApp } from '@/test/app';
import { server } from '@/test/server';

// Badges and health milestones (HLD §6.2, slice 4b; SRS FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04): the badges
// the user holds and those still to earn, and where the user stands on the health milestones, with the source and
// the disclaimer. Both are for the user alone. The app works out no milestone: the server says what is reached.

type Schemas = components['schemas'];
type Badge = Schemas['Badge'];
type HealthMilestones = Schemas['HealthMilestones'];
type HealthMilestone = Schemas['HealthMilestone'];

const milestone = (key: HealthMilestone['key'], reachedAt: string, reached: boolean): HealthMilestone => ({ key, reachedAt, reached });

/** Somebody whose last session was on 1 December 2026 at 08:00 in Vienna (07:00 UTC). */
const HEALTH: HealthMilestones = {
  since: '2026-12-01T07:00:00Z',
  vapingOnly: false,
  milestones: [
    milestone('heart_rate', '2026-12-01T07:20:00Z', true),
    milestone('carbon_monoxide', '2026-12-01T19:00:00Z', true),
    milestone('circulation', '2026-12-15T07:00:00Z', false),
    milestone('breathing', '2026-12-31T07:00:00Z', false),
    milestone('heart_disease_halved', '2027-12-01T07:00:00Z', false),
    milestone('stroke', '2031-11-30T07:00:00Z', false),
    milestone('lung_cancer_halved', '2036-11-28T07:00:00Z', false),
    milestone('heart_disease_gone', '2041-11-27T07:00:00Z', false),
  ],
};

interface Given {
  badges?: Badge[] | Response;
  health?: HealthMilestones | Response;
  language?: 'de' | 'en';
}

function givenProgress(given: Given = {}) {
  let badges = given.badges ?? [];
  server.use(
    http.get(`${BASE}/me/badges`, () => (badges instanceof Response ? badges.clone() : HttpResponse.json({ badges }))),
    http.get(`${BASE}/me/health-milestones`, () => {
      const health = given.health ?? HEALTH;

      return health instanceof Response ? health.clone() : HttpResponse.json(health);
    }),
  );

  return {
    setBadges: (next: Badge[]) => {
      badges = next;
    },
  };
}

async function open(given: Given = {}) {
  const account = givenSomebodyIsSignedIn({ me: member({ locale: given.language ?? 'en' }) });
  const server_ = givenProgress(given);
  const app = renderApp('/progress');
  await screen.findByRole('heading', { level: 1, name: given.language === 'de' ? 'Fortschritt' : 'Progress' });

  return { app, account, server: server_ };
}

const region = (name: string) => screen.findByRole('region', { name });
const items = (within_: HTMLElement) => within(within_).getAllByRole('listitem');

describe('badges and health milestones', () => {
  beforeEach(() => {
    localStorage.clear();
    // Only the date is faked (the timers run): "new" is a badge of the last 14 days by the clock of the device.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-02T12:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('the main menu leads to the progress screen', async () => {
    givenSomebodyIsSignedIn();
    givenProgress();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'More' }));
    await app.user.click(within(await screen.findByRole('main')).getByRole('link', { name: /^Progress/ }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Progress' })).toBeInTheDocument();
    expect(app.where()).toBe('/progress');
  });

  it('FR-GAME-08: nobody who is signed out sees the badges', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/progress');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  describe('badges', () => {
    it('FR-GAME-08: all seventeen badges are there, by name, and before the first one none is earned', async () => {
      await open();

      const badges = await region('Badges');
      expect(items(badges).map((item) => within(item).getByRole('heading', { level: 3 }).textContent)).toEqual([
        'First check-in',
        'First smoke-free day',
        '7-day check-in streak',
        '30-day check-in streak',
        '100-day check-in streak',
        '365-day check-in streak',
        '7 days under the limit',
        '30 days under the limit',
        'Limit halved',
        'Target reached',
        'First duel won',
        'Five duels won',
        'League champion of the week',
        'League champion of the month',
        'League champion of the quarter',
        'League champion of the half-year',
        'Cheerleader',
      ]);
      expect(within(badges).getByText('0 of 17 earned')).toBeInTheDocument();
      for (const item of items(badges)) {
        expect(item).toHaveTextContent('Not yet');
      }
    });

    it('FR-GAME-08: a badge the user holds says when it was earned, in the time zone of the account', async () => {
      // 23:30 UTC on 30 November is 1 December in Vienna.
      await open({
        badges: [
          { key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' },
          { key: 'check_in_streak_7', awardedAt: '2026-11-30T23:30:00Z' },
        ],
      });

      const badges = await region('Badges');
      expect(within(badges).getByText('2 of 17 earned')).toBeInTheDocument();
      const first = items(badges)[0]!;
      expect(first).toHaveTextContent('Earned on 22 November 2026');
      expect(first).not.toHaveTextContent('Not yet');
      expect(items(badges)[2]).toHaveTextContent('Earned on 1 December 2026');
      expect(items(badges)[1]).toHaveTextContent('Not yet');
    });

    it('FR-GAME-08: it says when a badge is awarded, so that nobody waits for one right after a check-in (found with the real server)', async () => {
      await open();

      expect(within(await region('Badges')).getByText('A badge is awarded when what earns it is final: a day 48 hours after it ended, a duel when it is decided, a league when its ranks are stored.')).toBeInTheDocument();
    });

    it('FR-GAME-08: every badge says what it is for', async () => {
      await open();

      const badges = await region('Badges');
      expect(items(badges)[0]).toHaveTextContent('Your first day checked in.');
      expect(items(badges)[8]).toHaveTextContent('A checked-in day kept at half of your first limit, or less.');
      expect(items(badges)[16]).toHaveTextContent('50 reactions sent to friends.');
    });

    it('FR-GAME-08: a badge this version does not know is left out, and not counted', async () => {
      await open({
        badges: [
          { key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' },
          { key: 'moon_landing' as Badge['key'], awardedAt: '2026-11-23T10:00:00Z' },
        ],
      });

      const badges = await region('Badges');
      expect(items(badges)).toHaveLength(17);
      expect(within(badges).getByText('1 of 17 earned')).toBeInTheDocument();
    });

    it('FR-GAME-06: a badge that was not shown before is celebrated and marked as new', async () => {
      await open({ badges: [{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }] });

      const celebration = await screen.findByRole('status', { name: 'New badge' });
      expect(celebration).toHaveTextContent('New badge: First check-in');
      expect(within(items(await region('Badges'))[0]!).getByText('New')).toBeInTheDocument();
      expect(within(items(await region('Badges'))[1]!).queryByText('New')).not.toBeInTheDocument();
    });

    it('FR-GAME-06: on the next visit a badge that was shown is not celebrated again, and a new one is', async () => {
      const me = member();
      const visit = async (badges: Badge[]) => {
        givenSomebodyIsSignedIn({ me });
        givenProgress({ badges });
        const app = renderApp('/progress');
        await region('Badges');
        await waitFor(() => {
          expect(screen.queryByText('Loading…')).not.toBeInTheDocument();
        });

        return app;
      };

      const leave = cleanup;
      await visit([{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }]);
      await screen.findByRole('status', { name: 'New badge' });
      leave();

      await visit([{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }]);
      expect(screen.queryByRole('status', { name: 'New badge' })).not.toBeInTheDocument();
      leave();

      await visit([
        { key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' },
        { key: 'first_duel_won', awardedAt: '2026-12-01T10:00:00Z' },
      ]);
      const celebration = await screen.findByRole('status', { name: 'New badge' });
      expect(celebration).toHaveTextContent('New badge: First duel won');
      expect(celebration).not.toHaveTextContent('First check-in');
    });

    it('FR-GAME-06: on a device that has shown nothing yet, only the badges of the last 14 days are new', async () => {
      await open({
        badges: [
          { key: 'first_check_in', awardedAt: '2026-10-01T10:00:00Z' },
          { key: 'check_in_streak_7', awardedAt: '2026-11-18T11:59:00Z' },
          { key: 'first_duel_won', awardedAt: '2026-11-18T12:01:00Z' },
        ],
      });

      const celebration = await screen.findByRole('status', { name: 'New badge' });
      expect(celebration).toHaveTextContent('New badge: First duel won');
      expect(celebration).not.toHaveTextContent('First check-in');
      expect(celebration).not.toHaveTextContent('7-day check-in streak');
      const badges = await region('Badges');
      expect(within(items(badges)[0]!).queryByText('New')).not.toBeInTheDocument();
      expect(within(items(badges)[10]!).getByText('New')).toBeInTheDocument();
    });

    it('FR-GAME-06: a badge whose answer arrived after the user left the screen was not shown, and is celebrated at the next visit', async () => {
      const me = member();
      let release: () => void = () => undefined;
      const held = new Promise<void>((resolve) => {
        release = resolve;
      });
      const badges: Badge[] = [{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }];
      givenSomebodyIsSignedIn({ me });
      givenProgress();
      server.use(
        http.get(`${BASE}/me/badges`, async () => {
          await held;

          return HttpResponse.json({ badges });
        }),
      );
      renderApp('/progress');
      await screen.findByRole('heading', { level: 1, name: 'Progress' });
      cleanup();
      release();
      await new Promise((resolve) => setTimeout(resolve, 50));

      givenSomebodyIsSignedIn({ me });
      givenProgress({ badges });
      renderApp('/progress');

      expect(await screen.findByRole('status', { name: 'New badge' })).toHaveTextContent('New badge: First check-in');
    });

    it('NFR-03: logging out leaves nothing about the account’s badges on the device', async () => {
      const { app, account } = await open({ badges: [{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }] });
      await screen.findByRole('status', { name: 'New badge' });
      server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));

      await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Today' }));
      await app.user.click(await screen.findByRole('button', { name: 'Log out' }));

      expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
      const left = Object.keys(localStorage).filter((key) => key.includes('badge') || (localStorage.getItem(key) ?? '').includes('first_check_in'));
      expect(left).toEqual([]);
      expect(Object.keys(localStorage).filter((key) => key.includes(account.me.id) && key.includes('badge'))).toEqual([]);
    });

    it('NFR-09: "Try again" that fails again does not drop the keyboard to the top of the page', async () => {
      const { app } = await open({ badges: problem(503, 'service_unavailable') });
      await screen.findByRole('alert');

      await app.user.click(screen.getByRole('button', { name: 'Try again' }));
      await new Promise((resolve) => setTimeout(resolve, 100));

      expect(await screen.findByRole('alert')).toHaveTextContent('The badges could not be loaded.');
      expect(document.body).not.toHaveFocus();
      expect(document.activeElement).not.toBeNull();
    });

    it('FR-GAME-06: what was shown is remembered for each account by itself', async () => {
      const badges: Badge[] = [{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }];
      for (const me of [member(), member()]) {
        givenSomebodyIsSignedIn({ me });
        givenProgress({ badges });
        renderApp('/progress');

        expect(await screen.findByRole('status', { name: 'New badge' })).toBeInTheDocument();
        cleanup();
      }
    });

    it('FR-GAME-08: badges that cannot be loaded say so, and the health milestones are there all the same', async () => {
      const { app, server: server_ } = await open({ badges: problem(503, 'service_unavailable') });

      expect(await screen.findByRole('alert')).toHaveTextContent('The badges could not be loaded.');
      expect(await region('Health milestones')).toBeInTheDocument();

      // From now on the badges answer.
      server_.setBadges([]);
      await app.user.click(screen.getByRole('button', { name: 'Try again' }));

      expect(await region('Badges')).toBeInTheDocument();
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    });
  });

  describe('health milestones', () => {
    it('FR-GAME-09: all eight are there, the reached ones as reached and the others with the day they are due', async () => {
      await open();

      const health = await region('Health milestones');
      const list = items(health);
      expect(list.map((item) => within(item).getByRole('heading', { level: 3 }).textContent)).toEqual([
        'After 20 minutes',
        'After 12 hours',
        'After 2 weeks',
        'After 30 days',
        'After 1 year',
        'After 5 years',
        'After 10 years',
        'After 15 years',
      ]);
      expect(list[0]).toHaveTextContent('Heart rate and blood pressure drop.');
      expect(list[0]).toHaveTextContent('Time reached');
      expect(list[1]).toHaveTextContent('Time reached');
      expect(list[2]).toHaveTextContent('Circulation improves and lung function increases.');
      expect(list[2]).toHaveTextContent('This time is reached on 15 December 2026, if no session is logged before then.');
      expect(list[2]).not.toHaveTextContent('Time reached');
      expect(list[7]).toHaveTextContent('This time is reached on 27 November 2041, if no session is logged before then.');
    });

    it('FR-GAME-09: it says from when it counts, in the time zone of the account', async () => {
      await open();

      const health = await region('Health milestones');
      expect(within(health).getByText('Counted from 1 December 2026, 08:00.')).toBeInTheDocument();
    });

    it('LEG-04: the source and the disclaimer are on the screen', async () => {
      await open();

      const health = await region('Health milestones');
      expect(within(health).getByText('This is general information, not medical advice. It says nothing about your own health.')).toBeInTheDocument();
      expect(within(health).getByText(/^Sources: /)).toHaveTextContent('World Health Organization');
    });

    it('LEG-04: the disclaimer stands before the milestones, and they are told as what studies found, not as the user’s own body', async () => {
      await open();

      const health = await region('Health milestones');
      const disclaimer = within(health).getByText('This is general information, not medical advice. It says nothing about your own health.');
      const lead = within(health).getByText('What studies found for people who stopped smoking, by the time since the last cigarette:');
      const first = items(health)[0]!;
      expect(disclaimer.compareDocumentPosition(first) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(lead.compareDocumentPosition(first) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(health).not.toHaveTextContent(/your (heart|blood|lung|circulation|risk)/i);
    });

    it('FR-GAME-09: for somebody who only vapes it says that the evidence differs', async () => {
      await open({ health: { ...HEALTH, vapingOnly: true } });

      const health = await region('Health milestones');
      expect(
        within(health).getByText('These milestones were worked out for smoking. For vaping the evidence base differs.'),
      ).toBeInTheDocument();
    });

    it('FR-GAME-09: for somebody who smokes nothing is said about vaping', async () => {
      await open();

      const health = await region('Health milestones');
      expect(within(health).queryByText(/vaping/)).not.toBeInTheDocument();
    });

    it('FR-GAME-09: without a logged session there is nothing to count from, and no milestone is shown', async () => {
      await open({ health: { since: null, vapingOnly: false, milestones: [] } });

      const health = await region('Health milestones');
      expect(within(health).getByText('Nothing to count from yet. The milestones start with your first logged session.')).toBeInTheDocument();
      expect(within(health).queryByRole('listitem')).not.toBeInTheDocument();
      // The disclaimer belongs to the screen, with or without milestones.
      expect(within(health).getByText('This is general information, not medical advice. It says nothing about your own health.')).toBeInTheDocument();
    });

    it('FR-GAME-09: a milestone this version does not know is left out', async () => {
      await open({
        health: { ...HEALTH, milestones: [...HEALTH.milestones, milestone('new_lungs' as HealthMilestone['key'], '2050-01-01T00:00:00Z', false)] },
      });

      expect(items(await region('Health milestones'))).toHaveLength(8);
    });

    it('FR-GAME-09: milestones that cannot be loaded say so, and the badges are there all the same', async () => {
      await open({ health: problem(503, 'service_unavailable') });

      expect(await screen.findByRole('alert')).toHaveTextContent('The health milestones could not be loaded.');
      expect(await region('Badges')).toBeInTheDocument();
    });

    it('FR-GAME-09: no health milestone is celebrated or sent anywhere from this screen', async () => {
      await open();
      await region('Health milestones');

      expect(screen.queryByRole('status', { name: 'New badge' })).not.toBeInTheDocument();
      expect(within(await region('Health milestones')).queryByRole('button')).not.toBeInTheDocument();
    });
  });

  it('FR-I18N-01: in German', async () => {
    await open({ language: 'de', badges: [{ key: 'first_check_in', awardedAt: '2026-11-22T10:00:00Z' }] });

    const badges = await region('Abzeichen');
    expect(within(badges).getByText('1 von 17 erreicht')).toBeInTheDocument();
    expect(items(badges)[0]).toHaveTextContent('Erster Check-in');
    expect(items(badges)[0]).toHaveTextContent('Erreicht am 22. November 2026');
    expect(items(badges)[2]).toHaveTextContent('7 Tage Check-in in Folge');
    const health = await region('Gesundheits-Meilensteine');
    expect(items(health)[0]).toHaveTextContent('Nach 20 Minuten');
    expect(items(health)[2]).toHaveTextContent('Diese Zeit ist am 15. Dezember 2026 erreicht, wenn bis dahin kein Eintrag dazukommt.');
    expect(within(health).getByText('Das sind allgemeine Informationen, kein medizinischer Rat. Sie sagen nichts über deine eigene Gesundheit.')).toBeInTheDocument();
  });
});
