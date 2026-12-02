import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, problem, recorded, renderApp, SESSION } from '@/test/app';
import { server } from '@/test/server';

// The page behind the confirmation link (HLD §6.2; FR-ACC-03): the link alone confirms nothing. The page
// asks for the password of the sign-up and sends it with the token.

describe('the page behind the confirmation link', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
  });

  it('FR-ACC-03: confirms the address with the token of the link and the password, and the user is signed in', async () => {
    const confirmed = recorded();
    server.use(
      http.post(`${BASE}/auth/verify-email`, async ({ request }) => {
        await confirmed.note(request);
        // From here on the browser has the refresh cookie of the answer.
        givenSomebodyIsSignedIn();

        return HttpResponse.json(SESSION);
      }),
    );
    const app = renderApp('/verify-email?token=the-token-of-the-link');

    expect(await screen.findByRole('heading', { level: 1, name: 'Confirm your e-mail address' })).toBeInTheDocument();
    const password = screen.getByLabelText('Password');
    expect(password).toHaveAttribute('autocomplete', 'current-password');
    expect(password).toHaveAccessibleDescription('The one you chose when you signed up.');
    await app.user.type(password, 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Detector' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
    expect(app.services.session.status()).toBe('signedIn');
    expect(confirmed.bodies).toEqual([expect.objectContaining({ token: 'the-token-of-the-link', password: 'correct horse battery', refreshIn: 'cookie' })]);
  });

  it('FR-ACC-03: a password that is not the one of the sign-up says so, and the user can try again', async () => {
    let attempts = 0;
    server.use(
      http.post(`${BASE}/auth/verify-email`, () => {
        attempts += 1;
        if (attempts === 1) {
          return problem(401, 'invalid_credentials');
        }
        givenSomebodyIsSignedIn();

        return HttpResponse.json(SESSION);
      }),
    );
    const app = renderApp('/verify-email?token=the-token-of-the-link');

    await app.user.type(await screen.findByLabelText('Password'), 'a wrong password');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This is not the password you chose when you signed up.');
    expect(app.services.session.status()).toBe('signedOut');

    await app.user.clear(screen.getByLabelText('Password'));
    await app.user.type(screen.getByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Smoke Detector' })).toBeInTheDocument();
    expect(attempts).toBe(2);
  });

  it('FR-ACC-03: a link that does not work any more says so and leads to a new registration', async () => {
    server.use(http.post(`${BASE}/auth/verify-email`, () => problem(400, 'invalid_token')));
    const app = renderApp('/verify-email?token=an-old-token');

    await app.user.type(await screen.findByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This link does not work any more. A link works once and for 24 hours, and only the newest one.');
    // Nothing to type a password into any more.
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument();
    await app.user.click(screen.getByRole('link', { name: 'Sign up again' }));
    expect(app.where()).toBe('/register');
  });

  it('FR-ACC-03: too many wrong passwords say how long to wait', async () => {
    server.use(http.post(`${BASE}/auth/verify-email`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '600' })));
    const app = renderApp('/verify-email?token=the-token-of-the-link');

    await app.user.type(await screen.findByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Too many attempts. Try again in 10 minutes.');
  });

  it('FR-ACC-03: without a token in the address there is no form', async () => {
    renderApp('/verify-email');

    expect(await screen.findByRole('alert')).toHaveTextContent('This link is not complete.');
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Sign up again' })).toHaveAttribute('href', '/register');
  });

  it('NFR-05: the token leaves the address bar as soon as the page has read it', async () => {
    const app = renderApp('/verify-email?token=the-token-of-the-link');

    await screen.findByLabelText('Password');

    await waitFor(() => {
      expect(app.where()).toBe('/verify-email');
    });
  });

  it('FR-ACC-03: somebody who is signed in already and opens a link is asked all the same', async () => {
    // Another person's link opened in this browser must not be dropped silently, and the session that is
    // open must not be used for it.
    givenSomebodyIsSignedIn();
    renderApp('/verify-email?token=the-token-of-the-link');

    expect(await screen.findByRole('heading', { level: 1, name: 'Confirm your e-mail address' })).toBeInTheDocument();
  });
});
