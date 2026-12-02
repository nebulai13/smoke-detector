import { screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenNobodyIsSignedIn, invalid, problem, recorded, renderApp, SESSION } from '@/test/app';
import { server } from '@/test/server';

// The login screen (HLD §6.2; FR-ACC-04, NFR-05).

describe('the login screen', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
  });

  async function fillIn(app: ReturnType<typeof renderApp>, email = 'anna@example.org', password = 'correct horse battery') {
    await app.user.type(await screen.findByLabelText('E-mail address'), email);
    await app.user.type(screen.getByLabelText('Password'), password);
  }

  it('FR-ACC-04: logs in with address and password, asks for the refresh token as a cookie, and shows the home screen', async () => {
    const login = recorded();
    server.use(
      http.post(`${BASE}/auth/login`, async ({ request }) => {
        await login.note(request);

        return HttpResponse.json(SESSION);
      }),
    );
    const app = renderApp('/login');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Detector' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
    // The password as it was typed, nothing trimmed.
    expect(login.bodies).toEqual([expect.objectContaining({ email: 'anna@example.org', password: 'correct horse battery', refreshIn: 'cookie' })]);
    expect(app.services.session.status()).toBe('signedIn');
  });

  it('NFR-05: the fields say what they are to the browser and to a screen reader', async () => {
    renderApp('/login');

    const email = await screen.findByLabelText('E-mail address');
    const password = screen.getByLabelText('Password');
    expect(email).toHaveAttribute('type', 'email');
    expect(email).toHaveAttribute('autocomplete', 'username');
    expect(email).toBeRequired();
    expect(password).toHaveAttribute('type', 'password');
    expect(password).toHaveAttribute('autocomplete', 'current-password');
    expect(password).toBeRequired();
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
  });

  it('FR-ACC-04: a login that does not succeed says the same for every reason and offers the confirmation link again', async () => {
    server.use(http.post(`${BASE}/auth/login`, () => problem(401, 'invalid_credentials')));
    const app = renderApp('/login');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    // An unknown address, a wrong password, a registration that is not confirmed: one answer (the server's rule).
    expect(await screen.findByRole('alert')).toHaveTextContent('The e-mail address or the password is not right.');
    expect(app.where()).toBe('/login');
    // What was typed stays, so that a typo can be corrected.
    expect(screen.getByLabelText('E-mail address')).toHaveValue('anna@example.org');
    expect(screen.getByRole('button', { name: 'Send the confirmation link again' })).toBeInTheDocument();
  });

  it('FR-ACC-03: the confirmation link is asked for again for the address that was typed, and the answer tells nothing', async () => {
    const resend = recorded();
    server.use(
      http.post(`${BASE}/auth/login`, () => problem(401, 'invalid_credentials')),
      http.post(`${BASE}/auth/resend-verification`, async ({ request }) => {
        await resend.note(request);

        return HttpResponse.json({ status: 'verification_sent' }, { status: 202 });
      }),
    );
    const app = renderApp('/login');
    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    await app.user.click(await screen.findByRole('button', { name: 'Send the confirmation link again' }));

    expect(await screen.findByRole('status')).toHaveTextContent('If a registration is waiting for this address, a new link is on its way.');
    expect(resend.bodies).toEqual([{ email: 'anna@example.org' }]);
  });

  it('FR-ACC-04: too many attempts say how long to wait', async () => {
    server.use(http.post(`${BASE}/auth/login`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '540' })));
    const app = renderApp('/login');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Too many attempts. Try again in 9 minutes.');
  });

  it('a connection that fails says so, and the form can be sent again', async () => {
    let attempts = 0;
    server.use(
      http.post(`${BASE}/auth/login`, () => {
        attempts += 1;

        return attempts === 1 ? HttpResponse.error() : HttpResponse.json(SESSION);
      }),
    );
    const app = renderApp('/login');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);

    await app.user.click(screen.getByRole('button', { name: 'Log in' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Detector' })).toBeInTheDocument();
  });

  it('a server that is down says so without any detail', async () => {
    server.use(http.post(`${BASE}/auth/login`, () => problem(503, 'service_unavailable', { detail: 'The database cannot be reached.' })));
    const app = renderApp('/login');

    await fillIn(app);
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('Something went wrong on our side. Please try again in a moment.');
    expect(alert).not.toHaveTextContent('database');
  });

  it('what the server says about a field is shown at that field, in the words of the app', async () => {
    server.use(http.post(`${BASE}/auth/login`, () => invalid({ field: 'email', code: 'invalid_format' })));
    const app = renderApp('/login');

    await fillIn(app, 'anna@example');
    await app.user.click(screen.getByRole('button', { name: 'Log in' }));

    const email = await screen.findByLabelText('E-mail address');
    await waitFor(() => {
      expect(email).toBeInvalid();
    });
    expect(email).toHaveAccessibleDescription('This is not an e-mail address.');
    // Never the developer's text of the server.
    expect(document.body).not.toHaveTextContent('The server says');
  });

  it('nothing is sent twice while the answer is on its way', async () => {
    let attempts = 0;
    server.use(
      http.post(`${BASE}/auth/login`, async () => {
        attempts += 1;
        await delay(50);

        return HttpResponse.json(SESSION);
      }),
    );
    const app = renderApp('/login');
    await fillIn(app);

    const button = screen.getByRole('button', { name: 'Log in' });
    await app.user.click(button);
    expect(button).toBeDisabled();
    await app.user.click(button);

    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Detector' })).toBeInTheDocument();
    expect(attempts).toBe(1);
  });

  it('leads to the registration and to the password reset', async () => {
    const app = renderApp('/login');

    await app.user.click(await screen.findByRole('link', { name: 'Create an account' }));
    expect(app.where()).toBe('/register');
  });

  it('leads to the password reset', async () => {
    const app = renderApp('/login');

    await app.user.click(await screen.findByRole('link', { name: 'Forgot your password?' }));
    expect(app.where()).toBe('/forgot-password');
    expect(await screen.findByRole('heading', { level: 1, name: 'Reset your password' })).toBeInTheDocument();
  });
});
