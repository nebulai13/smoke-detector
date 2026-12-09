import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenAnAccount, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, problem, recorded, renderApp, SESSION } from '@/test/app';
import { server } from '@/test/server';

// The page behind the confirmation link (HLD §6.2; FR-ACC-03): the link alone confirms nothing. The page
// asks for the password of the sign-up and sends it with the token.

describe('the page behind the confirmation link', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
    // Whoever gets a session in these tests has an account with a plan and lands on the dashboard.
    givenAnAccount();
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

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
    expect(app.services.session.status()).toBe('signedIn');
    expect(confirmed.bodies).toEqual([expect.objectContaining({ token: 'the-token-of-the-link', password: 'correct horse battery', refreshIn: 'cookie' })]);
  });

  it('FR-ACC-03: a password that is not the one of the sign-up says so, and the user can try again', async () => {
    let attempts = 0;
    const tried = recorded<{ token: string }>();
    server.use(
      http.post(`${BASE}/auth/verify-email`, async ({ request }) => {
        await tried.note(request);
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
    // Somebody else may have signed up with this address since: then only a new sign-up helps.
    expect(screen.getByRole('link', { name: 'Sign up again' })).toHaveAttribute('href', '/register');

    await app.user.clear(screen.getByLabelText('Password'));
    await app.user.type(screen.getByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(attempts).toBe(2);
    // The token left the address bar, not the page: the second try carries it too.
    expect(tried.bodies.map((body) => body.token)).toEqual(['the-token-of-the-link', 'the-token-of-the-link']);
  });

  it('FR-ACC-03: a link that does not work any more says so and offers the login, a new link and a new registration', async () => {
    const resent = recorded();
    server.use(
      http.post(`${BASE}/auth/verify-email`, () => problem(400, 'invalid_token')),
      http.post(`${BASE}/auth/resend-verification`, async ({ request }) => {
        await resent.note(request);

        return HttpResponse.json({ status: 'verification_sent' }, { status: 202 });
      }),
    );
    const app = renderApp('/verify-email?token=an-old-token');

    await app.user.type(await screen.findByLabelText('Password'), 'correct horse battery');
    await app.user.click(screen.getByRole('button', { name: 'Confirm and log in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This link does not work any more. A link works once and for 24 hours, and only the newest one.');
    // Nothing to type a password into any more, and what was typed is forgotten.
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument();
    // A second click may have used the link already: then the account is confirmed, and the login works.
    expect(screen.getByRole('link', { name: 'To the login' })).toHaveAttribute('href', '/login');
    expect(screen.getByRole('link', { name: 'Sign up again' })).toHaveAttribute('href', '/register');

    // Or the registration still waits: a new link, for the address the user names.
    await app.user.type(screen.getByLabelText('E-mail address'), 'anna@example.org');
    await app.user.click(screen.getByRole('button', { name: 'Send the confirmation link again' }));

    expect(await screen.findByRole('status')).toHaveTextContent('If a registration is waiting for this address, a new link is on its way. It can take a minute or two.');
    expect(resent.bodies).toEqual([{ email: 'anna@example.org' }]);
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
    await app.back();
    expect(app.where()).not.toContain('token');
  });

  it('NFR-05: the token is out of the address bar before the app sends its first request', async () => {
    let addressAtTheFirstRequest: string | undefined;
    server.use(
      http.post(`${BASE}/auth/refresh`, () => {
        addressAtTheFirstRequest ??= screen.getByTestId('where').textContent ?? '';

        return problem(401, 'unauthorized');
      }),
    );

    renderApp('/verify-email?token=the-token-of-the-link');

    await screen.findByLabelText('Password');
    expect(addressAtTheFirstRequest).toBe('/verify-email');
  });

  it('NFR-05: the token is out of the address bar also when the app cannot start', async () => {
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.error()));

    const app = renderApp('/verify-email?token=the-token-of-the-link');

    await screen.findByRole('alert');
    expect(app.where()).toBe('/verify-email');
  });

  it('FR-ACC-03: somebody who is signed in already and opens a link is asked all the same', async () => {
    // Another person's link opened in this browser must not be dropped silently, and the session that is
    // open must not be used for it.
    givenSomebodyIsSignedIn();
    renderApp('/verify-email?token=the-token-of-the-link');

    expect(await screen.findByRole('heading', { level: 1, name: 'Confirm your e-mail address' })).toBeInTheDocument();
  });
});
