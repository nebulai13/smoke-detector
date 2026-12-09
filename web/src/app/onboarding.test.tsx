import { screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenSomebodyIsSignedIn, invalid, member, newcomer, problem, recorded, renderApp, type Me, type RenderedApp } from '@/test/app';
import { server } from '@/test/server';

// The onboarding (HLD §6.2, slice 2; SRS FR-PLAN-01, FR-PLAN-03): somebody without a plan sets one before
// anything else, with `PUT /me/plan`. The baseline is asked once and cannot be changed afterwards.

const planOf = (me: Me): Me => ({
  ...me,
  onboardingComplete: true,
  plan: { goalMode: 'reduce', target: 6, taperSpeed: 'normal', defaultProduct: 'cigarette', startDate: '2026-12-02', baseline: 12, dailyLimit: 9 },
});

/** `PUT /me/plan` answers with the account that now has a plan, and so does `GET /me` from then on. */
function givenThePlanIsSaved(me: Me) {
  const sent = recorded();
  server.use(
    http.put(`${BASE}/me/plan`, async ({ request }) => {
      await sent.note(request);
      givenSomebodyIsSignedIn({ me: planOf(me) });

      return HttpResponse.json(planOf(me));
    }),
  );

  return sent;
}

async function open(): Promise<{ app: RenderedApp; me: Me }> {
  const { me } = givenSomebodyIsSignedIn({ me: newcomer() });
  const app = renderApp('/');
  await screen.findByRole('heading', { level: 1, name: 'Your plan' });

  return { app, me };
}

const baseline = () => screen.getByLabelText('How many do you smoke on a normal day?');
const target = () => screen.getByLabelText('How many a day do you want to get to?');

describe('the onboarding', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('FR-PLAN-01: somebody without a plan is led to the onboarding, whatever page they asked for', async () => {
    for (const path of ['/', '/onboarding']) {
      const signedIn = givenSomebodyIsSignedIn({ me: newcomer() });
      const app = renderApp(path);

      expect(await screen.findByRole('heading', { level: 1, name: 'Your plan' })).toBeInTheDocument();
      expect(app.where()).toBe('/onboarding');
      expect(signedIn.dashboardRequests()).toBe(0);
      document.body.innerHTML = '';
    }
  });

  it('FR-PLAN-01: somebody with a plan is not asked again', async () => {
    givenSomebodyIsSignedIn({ me: member() });
    const app = renderApp('/onboarding');

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
  });

  it('FR-PLAN-01: nobody who is signed out sees the onboarding', async () => {
    server.use(http.post(`${BASE}/auth/refresh`, () => problem(401, 'unauthorized')));
    const app = renderApp('/onboarding');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-PLAN-01: starts with smoking less, the normal pace and cigarettes', async () => {
    await open();

    expect(baseline()).toHaveValue('');
    expect(baseline()).toHaveAttribute('inputmode', 'numeric');
    expect(screen.getByRole('radio', { name: 'Smoke less' })).toBeChecked();
    expect(screen.getByRole('radio', { name: 'Quit completely' })).not.toBeChecked();
    expect(screen.getByRole('radio', { name: 'Normal' })).toBeChecked();
    expect(screen.getByRole('radio', { name: 'Gentle' })).not.toBeChecked();
    expect(screen.getByRole('radio', { name: 'Fast' })).not.toBeChecked();
    expect(screen.getByLabelText('What do you smoke mostly?')).toHaveValue('cigarette');
    // Every product of the contract can be chosen.
    expect(screen.getAllByRole('option').map((option) => option.getAttribute('value'))).toEqual([
      'cigarette',
      'rolled',
      'cigar',
      'pipe',
      'shisha',
      'vape',
      'heated_tobacco',
      'other',
    ]);
  });

  it('FR-PLAN-01: saves a plan to smoke less and shows the dashboard', async () => {
    const { app, me } = await open();
    const sent = givenThePlanIsSaved(me);

    await app.user.type(baseline(), '12');
    await app.user.type(target(), '6');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
    expect(sent.bodies).toEqual([{ startingBaseline: 12, goalMode: 'reduce', target: 6, taperSpeed: 'normal', defaultProduct: 'cigarette' }]);
  });

  it('FR-PLAN-03: saves a plan to quit, with target 0, the pace and the product that were chosen', async () => {
    const { app, me } = await open();
    const sent = givenThePlanIsSaved(me);

    await app.user.type(baseline(), '20');
    await app.user.click(screen.getByRole('radio', { name: 'Quit completely' }));
    // Quitting has no number to choose.
    expect(screen.queryByLabelText('How many a day do you want to get to?')).not.toBeInTheDocument();
    await app.user.click(screen.getByRole('radio', { name: 'Gentle' }));
    await app.user.selectOptions(screen.getByLabelText('What do you smoke mostly?'), 'vape');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(sent.bodies).toEqual([{ startingBaseline: 20, goalMode: 'quit', target: 0, taperSpeed: 'gentle', defaultProduct: 'vape' }]);
  });

  it('FR-PLAN-01: a target typed before choosing to quit is not sent', async () => {
    const { app, me } = await open();
    const sent = givenThePlanIsSaved(me);

    await app.user.type(baseline(), '20');
    await app.user.type(target(), '5');
    await app.user.click(screen.getByRole('radio', { name: 'Quit completely' }));
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    await screen.findByRole('heading', { level: 1, name: 'Today' });
    expect(sent.bodies).toMatchObject([{ goalMode: 'quit', target: 0 }]);
  });

  it('FR-PLAN-01: says that the number cannot be changed later', async () => {
    await open();

    expect(baseline()).toHaveAccessibleDescription(/be honest.*cannot be changed/i);
  });

  it.each([
    ['', 'Please fill in a number.'],
    ['0', 'A whole number from 1 to 80.'],
    ['81', 'A whole number from 1 to 80.'],
    ['7.5', 'A whole number from 1 to 80.'],
    ['ten', 'A whole number from 1 to 80.'],
  ])('FR-PLAN-01: "%s" a day is not sent: %s', async (typed, words) => {
    const { app } = await open();

    if (typed !== '') {
      await app.user.type(baseline(), typed);
    }
    await app.user.type(target(), '1');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    // No handler for PUT /me/plan: a request would fail the test.
    expect(baseline()).toBeInvalid();
    expect(baseline()).toHaveAccessibleDescription(expect.stringContaining(words) as string);
    expect(baseline()).toHaveFocus();
    expect(app.where()).toBe('/onboarding');
  });

  it.each([
    ['', 'Please fill in a number.'],
    ['0', 'At least 1. To stop altogether, choose "Quit completely".'],
    ['12', 'This must be less than you smoke now.'],
    ['15', 'This must be less than you smoke now.'],
    ['3.5', 'A whole number, please.'],
  ])('FR-PLAN-01: with 12 a day now, a target of "%s" is not sent: %s', async (typed, words) => {
    const { app } = await open();

    await app.user.type(baseline(), '12');
    if (typed !== '') {
      await app.user.type(target(), typed);
    }
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(target()).toBeInvalid();
    expect(target()).toHaveAccessibleDescription(expect.stringContaining(words) as string);
    expect(baseline()).toBeValid();
    expect(target()).toHaveFocus();
  });

  it('FR-PLAN-01: a field that is being corrected is no longer marked', async () => {
    const { app } = await open();
    await app.user.click(screen.getByRole('button', { name: 'Start' }));
    expect(baseline()).toBeInvalid();
    expect(target()).toBeInvalid();

    await app.user.type(baseline(), '1');

    expect(baseline()).toBeValid();
    expect(target()).toBeInvalid();
  });

  it('FR-I18N-01: what the server refuses is said at the field, in the words of the app', async () => {
    const { app } = await open();
    server.use(
      http.put(`${BASE}/me/plan`, () =>
        invalid({ field: 'startingBaseline', code: 'out_of_range' }, { field: 'target', code: 'goal_target_mismatch' }),
      ),
    );

    await app.user.type(baseline(), '12');
    await app.user.type(target(), '6');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Please look at the marked fields.');
    expect(baseline()).toHaveAccessibleDescription(expect.stringContaining('A whole number from 1 to 80.') as string);
    expect(target()).toHaveAccessibleDescription(expect.stringContaining('This does not fit the goal you chose.') as string);
    expect(document.body).not.toHaveTextContent('The server says');
    expect(app.where()).toBe('/onboarding');
  });

  it('FR-I18N-01: a refusal about something the form does not show is said in general words', async () => {
    const { app } = await open();
    server.use(http.put(`${BASE}/me/plan`, () => invalid({ field: 'taperSpeed', code: 'invalid_value' })));

    await app.user.type(baseline(), '12');
    await app.user.type(target(), '6');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('That did not work. Please try again.');
  });

  it('without a connection it says so, keeps what was typed, and works at the second try', async () => {
    const { app, me } = await open();
    server.use(http.put(`${BASE}/me/plan`, () => HttpResponse.error()));

    await app.user.type(baseline(), '12');
    await app.user.type(target(), '6');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(baseline()).toHaveValue('12');
    expect(target()).toHaveValue('6');

    const sent = givenThePlanIsSaved(me);
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(sent.bodies).toHaveLength(1);
  });

  it('a second click while the plan is on its way sends nothing', async () => {
    const { app, me } = await open();
    let requests = 0;
    server.use(
      http.put(`${BASE}/me/plan`, async () => {
        requests += 1;
        await delay(50);
        givenSomebodyIsSignedIn({ me: planOf(me) });

        return HttpResponse.json(planOf(me));
      }),
    );

    await app.user.type(baseline(), '12');
    await app.user.type(target(), '6');
    const button = screen.getByRole('button', { name: 'Start' });
    await app.user.click(button);
    expect(button).toBeDisabled();
    await app.user.click(button);

    await screen.findByRole('heading', { level: 1, name: 'Today' });
    expect(requests).toBe(1);
  });

  it('FR-PLAN-01: an account that turns out to have no plan when the dashboard is asked for is led to the onboarding', async () => {
    // The account said "has a plan", the dashboard says `plan_required` (the plan of another device is not there
    // any more, or the two answers do not agree): the onboarding, not an error.
    const me = member();
    givenSomebodyIsSignedIn({ me });
    server.use(http.get(`${BASE}/me/dashboard`, () => problem(409, 'plan_required')));
    const app = renderApp('/');

    expect(await screen.findByRole('heading', { level: 1, name: 'Your plan' })).toBeInTheDocument();
    expect(app.where()).toBe('/onboarding');
  });

  it('the account cannot be loaded: it says so and tries again when asked', async () => {
    givenSomebodyIsSignedIn();
    server.use(http.get(`${BASE}/me`, () => problem(503, 'service_unavailable')));
    const app = renderApp('/');

    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong on our side.');
    expect(screen.queryByRole('heading', { name: 'Today' })).not.toBeInTheDocument();

    givenSomebodyIsSignedIn();
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
  });

  it('the onboarding has a way out: logging out', async () => {
    const { app } = await open();
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    await waitFor(() => {
      expect(app.where()).toBe('/login');
    });
  });

  it('FR-I18N-01: speaks the language of the account, not of the browser', async () => {
    givenSomebodyIsSignedIn({ me: newcomer({ locale: 'de' }) });
    renderApp('/', { language: 'en' });

    expect(await screen.findByRole('heading', { level: 1, name: 'Dein Plan' })).toBeInTheDocument();
    expect(screen.getByLabelText('Wie viele rauchst du an einem normalen Tag?')).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: 'Weniger rauchen' })).toBeChecked();
    expect(screen.getByRole('radio', { name: 'Ganz aufhören' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Los geht’s' })).toBeInTheDocument();
    expect(document.documentElement.lang).toBe('de');
  });
});
