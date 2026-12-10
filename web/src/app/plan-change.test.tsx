import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, invalid, member, recorded, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// Changing the plan after the onboarding (SRS FR-PLAN-01, FR-PLAN-03; HLD §6.2; contract `PUT /me/plan`): the goal,
// the target, the pace and the product can be changed in the settings. The baseline cannot: it follows the weekly
// update. Nothing is reset by a change.

type Schemas = components['schemas'];
type Plan = NonNullable<Me['plan']>;

const SETTINGS: Schemas['Settings'] = { milestoneSharing: 'from_two_weeks', showInFriendsFeed: true };
const NOTIFICATIONS: Schemas['NotificationSettings'] = {
  checkInReminder: true,
  reminderTime: '20:00',
  streakAtRisk: true,
  duels: true,
  leagues: true,
  reactions: true,
  nudges: true,
  badges: true,
  quietHours: { from: '22:00', until: '08:00' },
};

const plan = (over: Partial<Plan> = {}): Plan => ({ goalMode: 'reduce', target: 4, taperSpeed: 'normal', defaultProduct: 'cigarette', startDate: '2026-11-20', baseline: 7.4, dailyLimit: 5, ...over });

async function open(me: Me = member({ plan: plan() })) {
  givenSomebodyIsSignedIn({ me });
  server.use(
    http.get(`${BASE}/me/settings`, () => HttpResponse.json(SETTINGS)),
    http.get(`${BASE}/me/notification-settings`, () => HttpResponse.json(NOTIFICATIONS)),
  );
  const app = renderApp('/settings');
  const german = me.locale === 'de';
  const region = await screen.findByRole('region', { name: german ? 'Dein Plan' : 'Your plan' });

  return { app, region, me };
}

/** The server takes the plan and answers with the account as it is then. */
function givenThePlanIsSaved(me: Me, answer: (body: Schemas['PlanRequest']) => Partial<Plan> = () => ({})) {
  const sent = recorded<Schemas['PlanRequest']>();
  server.use(
    http.put(`${BASE}/me/plan`, async ({ request }) => {
      await sent.note(request);
      const body = (await request.clone().json()) as Schemas['PlanRequest'];

      return HttpResponse.json({ ...me, plan: { ...me.plan, goalMode: body.goalMode, target: body.target, taperSpeed: body.taperSpeed, defaultProduct: body.defaultProduct, ...answer(body) } });
    }),
  );

  return sent;
}

describe('changing the plan in the settings', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-PLAN-01: the settings show the plan as it is, and the baseline as something that follows the logs', async () => {
    const { region } = await open(member({ plan: plan({ goalMode: 'reduce', target: 4, taperSpeed: 'gentle', defaultProduct: 'vape', baseline: 7.4, dailyLimit: 6 }) }));

    expect(within(region).getByRole('radio', { name: 'Smoke less' })).toBeChecked();
    expect(within(region).getByLabelText('How many a day do you want to get to?')).toHaveValue('4');
    expect(within(region).getByRole('radio', { name: 'Gentle' })).toBeChecked();
    expect(within(region).getByLabelText('What do you smoke mostly?')).toHaveValue('vape');
    // The baseline and the limit of today are shown, not asked: nobody types a baseline after the onboarding.
    expect(region).toHaveTextContent('Your baseline now: 7.4 a day. It follows what you log, week by week.');
    expect(region).toHaveTextContent('Your limit today: 6.');
    expect(within(region).queryByLabelText('How many do you smoke on a normal day?')).not.toBeInTheDocument();
  });

  it('FR-PLAN-01: a change is sent without a baseline, and the screen shows the plan the server answered with', async () => {
    const { app, region, me } = await open();
    const sent = givenThePlanIsSaved(me, () => ({ dailyLimit: 4 }));

    await app.user.clear(within(region).getByLabelText('How many a day do you want to get to?'));
    await app.user.type(within(region).getByLabelText('How many a day do you want to get to?'), '3');
    await app.user.click(within(region).getByRole('radio', { name: 'Fast' }));
    await app.user.selectOptions(within(region).getByLabelText('What do you smoke mostly?'), 'shisha');
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    expect(await within(region).findByText('Plan saved. Nothing you reached is reset.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ goalMode: 'reduce', target: 3, taperSpeed: 'fast', defaultProduct: 'shisha' }]);
    expect(region).toHaveTextContent('Your limit today: 4.');
  });

  it('FR-PLAN-03: switching to quitting sends target 0 and asks for no number', async () => {
    const { app, region, me } = await open();
    const sent = givenThePlanIsSaved(me, () => ({ dailyLimit: 5 }));

    await app.user.click(within(region).getByRole('radio', { name: 'Quit completely' }));
    expect(within(region).queryByLabelText('How many a day do you want to get to?')).not.toBeInTheDocument();
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(sent.bodies).toEqual([{ goalMode: 'quit', target: 0, taperSpeed: 'normal', defaultProduct: 'cigarette' }]);
    expect(within(region).getByRole('radio', { name: 'Quit completely' })).toBeChecked();
  });

  it('FR-GAME-09: the day of the last session before joining is sent along as it was: leaving it out would take it away', async () => {
    const me = member({ plan: plan({ lastSessionBefore: '2026-11-01' }) });
    const { app, region } = await open(me);
    const sent = givenThePlanIsSaved(me);

    await app.user.click(within(region).getByRole('radio', { name: 'Fast' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(sent.bodies).toEqual([{ goalMode: 'reduce', target: 4, taperSpeed: 'fast', defaultProduct: 'cigarette', lastSessionBefore: '2026-11-01' }]);
  });

  it('FR-PLAN-01: a target that is not below the baseline is said at the field before anything is sent', async () => {
    const { app, region, me } = await open();
    const sent = givenThePlanIsSaved(me);

    // The baseline is 7.4: 8 is not below it, 7 is.
    await app.user.clear(within(region).getByLabelText('How many a day do you want to get to?'));
    await app.user.type(within(region).getByLabelText('How many a day do you want to get to?'), '8');
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    expect(within(region).getByLabelText('How many a day do you want to get to?')).toHaveAccessibleDescription(/must be less than you smoke now/i);
    expect(sent.bodies).toEqual([]);
  });

  it('FR-PLAN-01: what the server refuses is said at its field, and the plan stays as it was', async () => {
    const { app, region } = await open();
    server.use(http.put(`${BASE}/me/plan`, () => invalid({ field: 'target', code: 'must_be_below_baseline' })));

    await app.user.clear(within(region).getByLabelText('How many a day do you want to get to?'));
    await app.user.type(within(region).getByLabelText('How many a day do you want to get to?'), '7');
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await waitFor(() => {
      expect(within(region).getByLabelText('How many a day do you want to get to?')).toHaveAccessibleDescription(/must be less than you smoke now/i);
    });
    expect(within(region).queryByText('Plan saved. Nothing you reached is reset.')).not.toBeInTheDocument();
  });

  it('FR-PLAN-01: a server that cannot save says so, and nothing is shown as saved', async () => {
    const { app, region } = await open();
    server.use(http.put(`${BASE}/me/plan`, () => HttpResponse.error()));

    await app.user.click(within(region).getByRole('radio', { name: 'Fast' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    expect(await within(region).findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(within(region).queryByText('Plan saved. Nothing you reached is reset.')).not.toBeInTheDocument();
  });

  it('FR-PLAN-01: a baseline that fell below the target that is kept does not stop a change of the pace', async () => {
    // Asked for by an audit on 2026-12-10. The weekly update took the baseline to 3.2, below the target of 4 from
    // before. The server judges a target only when the goal or the target changes: so does the screen.
    const me = member({ plan: plan({ target: 4, baseline: 3.2, dailyLimit: 4 }) });
    const { app, region } = await open(me);
    const sent = givenThePlanIsSaved(me);

    await app.user.click(within(region).getByRole('radio', { name: 'Gentle' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(sent.bodies).toEqual([{ goalMode: 'reduce', target: 4, taperSpeed: 'gentle', defaultProduct: 'cigarette' }]);
  });

  it('FR-PLAN-01: the same target typed another way is still the same target', async () => {
    const me = member({ plan: plan({ target: 4, baseline: 3.2, dailyLimit: 4 }) });
    const { app, region } = await open(me);
    const sent = givenThePlanIsSaved(me);

    await app.user.clear(within(region).getByLabelText('How many a day do you want to get to?'));
    await app.user.type(within(region).getByLabelText('How many a day do you want to get to?'), ' 04 ');
    await app.user.click(within(region).getByRole('radio', { name: 'Gentle' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(sent.bodies).toEqual([{ goalMode: 'reduce', target: 4, taperSpeed: 'gentle', defaultProduct: 'cigarette' }]);
  });

  it('FR-PLAN-03: back from quitting to smoking less asks for a number below the baseline', async () => {
    const me = member({ plan: plan({ goalMode: 'quit', target: 0 }) });
    const { app, region } = await open(me);
    const sent = givenThePlanIsSaved(me);

    await app.user.click(within(region).getByRole('radio', { name: 'Smoke less' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));
    expect(sent.bodies).toEqual([]);

    await app.user.type(within(region).getByLabelText('How many a day do you want to get to?'), '5');
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(sent.bodies).toEqual([{ goalMode: 'reduce', target: 5, taperSpeed: 'normal', defaultProduct: 'cigarette' }]);
  });

  it('FR-PLAN-01: saving with nothing changed sends nothing and says so', async () => {
    const { app, region, me } = await open();
    const sent = givenThePlanIsSaved(me);

    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    expect(await within(region).findByText('Nothing was changed.')).toBeInTheDocument();
    expect(sent.bodies).toEqual([]);
  });

  it('FR-PLAN-01: a change that counts from a later day says from which day', async () => {
    const { app, region, me } = await open();
    givenThePlanIsSaved(me, () => ({ pendingFrom: '2026-12-03' }));

    await app.user.click(within(region).getByRole('radio', { name: 'Fast' }));
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));

    await within(region).findByText('Plan saved. Nothing you reached is reset.');
    expect(region).toHaveTextContent('Your change counts from 3 December 2026. Until then your limit follows the plan as it was.');
  });

  it('FR-PLAN-01: the saved plan is the account’s plan everywhere in the app, not only in this part', async () => {
    const { app, region, me } = await open();
    givenThePlanIsSaved(me);
    await app.user.click(within(region).getByRole('radio', { name: 'Fast' }));
    await app.user.selectOptions(within(region).getByLabelText('What do you smoke mostly?'), 'vape');
    await app.user.click(within(region).getByRole('button', { name: 'Save the plan' }));
    await within(region).findByText('Plan saved. Nothing you reached is reset.');

    // Away and back: the part is built again from the account the app holds (no request for the account is made).
    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Today' }));
    await screen.findByRole('region', { name: 'Today’s count' });
    await app.back();
    const again = await screen.findByRole('region', { name: 'Your plan' });

    expect(within(again).getByRole('radio', { name: 'Fast' })).toBeChecked();
    expect(within(again).getByLabelText('What do you smoke mostly?')).toHaveValue('vape');
  });

  it('FR-PLAN-01: a plan that changed elsewhere meanwhile is what the form shows, not what it showed before', async () => {
    // An audit of 2026-12-10: the form kept its first values, and saving it would have undone the other change
    // without a word.
    const me = member({ plan: plan() });
    const { app, region } = await open(me);
    const sent = givenThePlanIsSaved(me);
    // The profile is saved in the same screen, and the server answers with a plan that another device changed.
    const changed = { ...me, plan: { ...me.plan, taperSpeed: 'gentle' as const, target: 2 } };
    server.use(http.patch(`${BASE}/me`, () => HttpResponse.json(changed)));
    const profile = await screen.findByRole('region', { name: 'Profile' });
    await app.user.clear(within(profile).getByRole('textbox', { name: 'Display name' }));
    await app.user.type(within(profile).getByRole('textbox', { name: 'Display name' }), 'Kim B.');
    await app.user.click(within(profile).getByRole('button', { name: /save/i }));

    await waitFor(() => {
      expect(within(region).getByRole('radio', { name: 'Gentle' })).toBeChecked();
    });
    expect(within(region).getByLabelText('How many a day do you want to get to?')).toHaveValue('2');
    expect(sent.bodies).toEqual([]);
  });

  it('FR-ACC-09: in German', async () => {
    const me = member({ locale: 'de', plan: plan() });
    const { app, region } = await open(me);
    givenThePlanIsSaved(me);

    expect(region).toHaveTextContent('Deine Basis jetzt: 7,4 am Tag.');
    await app.user.click(within(region).getByRole('radio', { name: 'Schnell' }));
    await app.user.click(within(region).getByRole('button', { name: 'Plan speichern' }));

    expect(await within(region).findByText('Plan gespeichert. Nichts von dem, was du erreicht hast, wird zurückgesetzt.')).toBeInTheDocument();
  });
});
