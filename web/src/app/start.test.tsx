import { screen, waitFor } from '@testing-library/react';
import { delay, http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenAnAccount, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, problem, renderApp, SESSION } from '@/test/app';
import { server } from '@/test/server';

// The start of the web app (HLD §6.2 "The shell"; NFR-05): who is signed in is found out from the refresh
// cookie before anything is shown, and a screen that needs a user is shown to a user only.

describe('the start of the app', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('NFR-05: shows that it is loading until it knows whether somebody is signed in', async () => {
    givenAnAccount();
    server.use(
      http.post(`${BASE}/auth/refresh`, async () => {
        await delay(50);

        return HttpResponse.json(SESSION);
      }),
    );

    renderApp('/');

    expect(screen.getByRole('status')).toHaveTextContent('Loading');
    expect(screen.queryByRole('heading')).not.toBeInTheDocument();
    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  it('FR-ACC-04: sends somebody who is not signed in to the login', async () => {
    givenNobodyIsSignedIn();

    const app = renderApp('/');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-ACC-04: shows the home screen to somebody who is signed in, also at the login and the registration', async () => {
    givenSomebodyIsSignedIn();

    for (const path of ['/', '/login', '/register']) {
      const app = renderApp(path);

      expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
      expect(app.where()).toBe('/');
      expect(screen.getByRole('button', { name: 'Log out' })).toBeInTheDocument();
      document.body.innerHTML = '';
    }
  });

  it('FR-ACC-04: logging out ends the session on the server and leads to the login', async () => {
    givenSomebodyIsSignedIn();
    let loggedOut = 0;
    server.use(
      http.post(`${BASE}/auth/logout`, () => {
        loggedOut += 1;

        return new HttpResponse(null, { status: 204 });
      }),
    );
    const app = renderApp('/');

    await app.user.click(await screen.findByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(loggedOut).toBe(1);
    expect(app.where()).toBe('/login');
    expect(app.services.session.status()).toBe('signedOut');
  });

  it('FR-ACC-04: a session that ends while the app is open leads to the login', async () => {
    givenSomebodyIsSignedIn();
    const app = renderApp('/');
    await screen.findByRole('button', { name: 'Log out' });

    // The refresh token was revoked on another device: the next renewal fails.
    server.use(http.post(`${BASE}/auth/refresh`, () => problem(401, 'unauthorized')));
    await app.services.session.refresh();

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('without a connection at the start it says so and tries again when asked', async () => {
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.error()));
    renderApp('/');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.queryByRole('heading', { name: 'Log in' })).not.toBeInTheDocument();

    givenSomebodyIsSignedIn();
    await userClick('Try again');

    expect(await screen.findByRole('heading', { level: 1, name: 'Today' })).toBeInTheDocument();
  });

  it('an address that does not exist says so and leads back', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/no/such/page');

    expect(await screen.findByRole('heading', { level: 1, name: 'Page not found' })).toBeInTheDocument();
    await app.user.click(screen.getByRole('link', { name: 'To the start' }));

    await waitFor(() => {
      expect(app.where()).toBe('/login');
    });
  });

  it('FR-I18N-01: speaks German when German is asked for, and says so to the browser', async () => {
    givenNobodyIsSignedIn();

    renderApp('/login', { language: 'de' });

    expect(await screen.findByRole('heading', { level: 1, name: 'Anmelden' })).toBeInTheDocument();
    expect(screen.getByLabelText('E-Mail-Adresse')).toBeInTheDocument();
    expect(screen.getByLabelText('Passwort')).toBeInTheDocument();
    expect(document.documentElement.lang).toBe('de');
  });

  it('FR-I18N-01: says English to the browser when it speaks English', async () => {
    givenNobodyIsSignedIn();

    renderApp('/login');

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    expect(document.documentElement.lang).toBe('en');
  });
});

async function userClick(name: string): Promise<void> {
  const { default: userEvent } = await import('@testing-library/user-event');

  await userEvent.setup().click(screen.getByRole('button', { name }));
}
