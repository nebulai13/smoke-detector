import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { CONSENT_TEXT_VERSIONS } from '@/app/consents';
import { BASE, givenNobodyIsSignedIn, invalid, problem, recorded, renderApp } from '@/test/app';
import { server } from '@/test/server';

// The registration (HLD §6.2; FR-ACC-01, FR-ACC-02, FR-ACC-03, LEG-03): the three consents are given to
// the texts this build of the app shows, and each is sent with the version of its text.

const sent = () => HttpResponse.json({ status: 'verification_sent' }, { status: 202 });

function givenTheTextsAreInForce(): void {
  server.use(http.get(`${BASE}/legal/consents`, () => HttpResponse.json(CONSENT_TEXT_VERSIONS)));
}

async function fillIn(app: ReturnType<typeof renderApp>, values: { name?: string; email?: string; password?: string; consents?: boolean } = {}) {
  await app.user.type(await screen.findByLabelText('Your name for friends'), values.name ?? 'Anna');
  await app.user.type(screen.getByLabelText('E-mail address'), values.email ?? 'anna@example.org');
  await app.user.type(screen.getByLabelText('Password'), values.password ?? 'correct horse battery');
  if (values.consents !== false) {
    for (const consent of screen.getAllByRole('checkbox')) {
      await app.user.click(consent);
    }
  }
}

describe('the registration', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
  });

  it('FR-ACC-01: registers with name, address, password and the three consents, and says to look into the inbox', async () => {
    givenTheTextsAreInForce();
    const registered = recorded<Record<string, unknown>>();
    server.use(
      http.post(`${BASE}/auth/register`, async ({ request }) => {
        await registered.note(request);

        return sent();
      }),
    );
    const app = renderApp('/register');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Look into your inbox' })).toBeInTheDocument();
    // Whether or not the address had an account already: the same words (the server's rule).
    // Not "we have sent": the mail is queued and goes out a minute or two later.
    expect(screen.getByText('A mail to anna@example.org is on its way. It can take a minute or two.')).toBeInTheDocument();
    expect(screen.getByText(/link is valid for 24 hours/i)).toBeInTheDocument();
    expect(screen.getByText(/asks for the password you just chose/i)).toBeInTheDocument();
    // Sending again is not the first thing to do about an empty inbox: it is not on the screen yet.
    expect(screen.queryByRole('button', { name: 'Send the link again' })).not.toBeInTheDocument();
    expect(registered.bodies).toHaveLength(1);
    expect(registered.bodies[0]).toEqual({
      email: 'anna@example.org',
      password: 'correct horse battery',
      displayName: 'Anna',
      avatar: expect.stringMatching(/^avatar-(0[1-9]|1[0-2])$/) as unknown,
      locale: 'en',
      timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      consents: {
        age18: { accepted: true, version: CONSENT_TEXT_VERSIONS.age18 },
        art9: { accepted: true, version: CONSENT_TEXT_VERSIONS.art9 },
        privacy: { accepted: true, version: CONSENT_TEXT_VERSIONS.privacy },
      },
    });
  });

  it('FR-ACC-02: shows the three consents, each with its text, and none is ticked for the user', async () => {
    givenTheTextsAreInForce();
    renderApp('/register');

    const consents = await screen.findAllByRole('checkbox');
    expect(consents).toHaveLength(3);
    expect(screen.getByRole('checkbox', { name: /18 or older/i })).not.toBeChecked();
    expect(screen.getByRole('checkbox', { name: /smoking data/i })).not.toBeChecked();
    expect(screen.getByRole('checkbox', { name: /privacy policy/i })).not.toBeChecked();
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    const password = screen.getByLabelText('Password');
    expect(password).toHaveAttribute('autocomplete', 'new-password');
    expect(password).toHaveAccessibleDescription('At least 10 characters.');
    expect(screen.getByLabelText('E-mail address')).toHaveAttribute('autocomplete', 'email');
  });

  it('FR-ACC-02: without all three consents nothing is sent, and each missing one says so', async () => {
    givenTheTextsAreInForce();
    const app = renderApp('/register');
    await fillIn(app, { consents: false });
    await app.user.click(screen.getByRole('checkbox', { name: /18 or older/i }));

    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    expect(screen.getByRole('checkbox', { name: /18 or older/i })).toBeValid();
    for (const name of [/smoking data/i, /privacy policy/i]) {
      const consent = screen.getByRole('checkbox', { name });
      expect(consent).toBeInvalid();
      expect(consent).toHaveAccessibleDescription('Without this the app cannot be used.');
    }
    expect(screen.queryByRole('heading', { name: 'Look into your inbox' })).not.toBeInTheDocument();
    // No request went out: an unexpected one would fail this test.
  });

  it('LEG-03: when the texts in force are newer than the ones this page has, it offers no form but a reload', async () => {
    server.use(http.get(`${BASE}/legal/consents`, () => HttpResponse.json({ ...CONSENT_TEXT_VERSIONS, art9: 'a-newer-version' })));
    renderApp('/register');

    expect(await screen.findByRole('alert')).toHaveTextContent('This page is out of date. Load it again to register.');
    expect(screen.getByRole('button', { name: 'Load the page again' })).toBeInTheDocument();
    expect(screen.queryByLabelText('E-mail address')).not.toBeInTheDocument();
  });

  it('LEG-03: texts that changed between the look and the registration lead to the same reload', async () => {
    givenTheTextsAreInForce();
    server.use(http.post(`${BASE}/auth/register`, () => invalid({ field: 'consents.privacy.version', code: 'outdated_version' })));
    const app = renderApp('/register');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This page is out of date. Load it again to register.');
    expect(screen.getByRole('button', { name: 'Load the page again' })).toBeInTheDocument();
  });

  it('the versions cannot be read: it says so and tries again when asked', async () => {
    server.use(http.get(`${BASE}/legal/consents`, () => problem(503, 'service_unavailable')));
    const app = renderApp('/register');

    expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong on our side. Please try again in a moment.');
    expect(screen.queryByLabelText('E-mail address')).not.toBeInTheDocument();

    givenTheTextsAreInForce();
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByLabelText('E-mail address')).toBeInTheDocument();
  });

  it('FR-ACC-01: a password under ten characters is said at the field before anything is sent', async () => {
    givenTheTextsAreInForce();
    const app = renderApp('/register');

    await fillIn(app, { password: 'too short' });
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    const password = screen.getByLabelText('Password');
    expect(password).toBeInvalid();
    expect(password).toHaveAccessibleDescription(/must have at least 10 characters/i);
  });

  it('FR-ACC-01: what the server says about each field is shown at that field, in the words of the app', async () => {
    givenTheTextsAreInForce();
    server.use(
      http.post(`${BASE}/auth/register`, () =>
        invalid({ field: 'displayName', code: 'too_short' }, { field: 'email', code: 'invalid_format' }, { field: 'password', code: 'too_long' }),
      ),
    );
    const app = renderApp('/register');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    expect(await screen.findByLabelText('Your name for friends')).toHaveAccessibleDescription(/at least 2 visible characters/i);
    expect(screen.getByLabelText('E-mail address')).toHaveAccessibleDescription('This is not an e-mail address.');
    expect(screen.getByLabelText('Password')).toHaveAccessibleDescription(/too long/i);
    expect(document.body).not.toHaveTextContent('The server says');
    // What was typed stays.
    expect(screen.getByLabelText('Your name for friends')).toHaveValue('Anna');
  });

  it('FR-ACC-01: too many registrations say how long to wait', async () => {
    givenTheTextsAreInForce();
    server.use(http.post(`${BASE}/auth/register`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '90' })));
    const app = renderApp('/register');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Too many attempts. Try again in 2 minutes.');
  });

  it('FR-ACC-03: from the inbox screen the link can be asked for again', async () => {
    givenTheTextsAreInForce();
    const resent = recorded();
    server.use(
      http.post(`${BASE}/auth/register`, () => sent()),
      http.post(`${BASE}/auth/resend-verification`, async ({ request }) => {
        await resent.note(request);

        return sent();
      }),
    );
    const app = renderApp('/register');
    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Create my account' }));

    await app.user.click(await screen.findByRole('button', { name: 'Nothing arrived?' }));
    // What it costs, before it is done.
    expect(screen.getByText(/every new link makes the earlier one stop working/i)).toBeInTheDocument();
    await app.user.click(screen.getByRole('button', { name: 'Send the link again' }));

    expect(await screen.findByRole('status')).toHaveTextContent('A new link is on its way. It can take a minute or two. The earlier one does not work any more.');
    expect(resent.bodies).toEqual([{ email: 'anna@example.org' }]);
  });

  it('FR-I18N-01: registers in the language the app speaks', async () => {
    givenTheTextsAreInForce();
    const registered = recorded<{ locale: string }>();
    server.use(
      http.post(`${BASE}/auth/register`, async ({ request }) => {
        await registered.note(request);

        return sent();
      }),
    );
    const app = renderApp('/register', { language: 'de' });

    await app.user.type(await screen.findByLabelText('Dein Name für Freunde'), 'Anna');
    await app.user.type(screen.getByLabelText('E-Mail-Adresse'), 'anna@example.org');
    await app.user.type(screen.getByLabelText('Passwort'), 'correct horse battery');
    for (const consent of screen.getAllByRole('checkbox')) {
      await app.user.click(consent);
    }
    await app.user.click(screen.getByRole('button', { name: 'Konto anlegen' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Schau in dein Postfach' })).toBeInTheDocument();
    expect(registered.bodies[0]?.locale).toBe('de');
  });

  it('leads to the login for somebody who has an account', async () => {
    givenTheTextsAreInForce();
    const app = renderApp('/register');

    const form = await screen.findByRole('form', { name: 'Create an account' });
    expect(within(form).getAllByRole('textbox').length).toBeGreaterThan(1);
    await app.user.click(screen.getByRole('link', { name: 'I already have an account' }));

    expect(app.where()).toBe('/login');
  });
});
