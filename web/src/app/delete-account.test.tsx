import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { logbookDatabaseName, openLogbookDatabase } from '@/core/logging/logbook';
import { LOGOUT_OWED_KEY } from '@/core/session/session';
import { BASE, givenSomebodyIsSignedIn, member, problem, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// Deleting the account in the web client (SRS FR-ACC-08; HLD §6.2; approved by the owner on 2026-12-08): after the
// password is typed again, the server deletes everything at once and ends every session. The device then forgets
// the session without asking the server for a logout (there is nothing left to log out of), and removes what it
// kept for the account.

type Schemas = components['schemas'];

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

interface Asked {
  password: unknown;
  authorization: string | null;
}

/** The server as it answers a deletion; what it was asked is noted. */
function givenDeletionAnswers(answer: () => Response | Promise<Response>) {
  const asked: Asked[] = [];
  const other: string[] = [];
  server.use(
    http.delete(`${BASE}/me`, async ({ request }) => {
      const body = (await request.clone().json()) as { password?: unknown };
      asked.push({ password: body.password, authorization: request.headers.get('Authorization') });

      return answer();
    }),
    http.post(`${BASE}/auth/logout`, () => {
      other.push('logout');

      return new HttpResponse(null, { status: 204 });
    }),
  );

  return { asked, other };
}

async function open(me: Me = member()) {
  const account = givenSomebodyIsSignedIn({ me });
  let refreshes = 0;
  server.use(
    http.get(`${BASE}/me/settings`, () => HttpResponse.json(SETTINGS)),
    http.get(`${BASE}/me/notification-settings`, () => HttpResponse.json(NOTIFICATIONS)),
  );
  server.events.on('request:start', ({ request }) => {
    refreshes += request.url.endsWith('/auth/refresh') ? 1 : 0;
  });
  const app = renderApp('/settings');
  const german = me.locale === 'de';
  await screen.findByRole('heading', { level: 1, name: german ? 'Einstellungen' : 'Settings' });
  const region = await screen.findByRole('region', { name: german ? 'Konto löschen' : 'Delete account' });

  return { app, account, region, refreshes: () => refreshes };
}

async function fillIn(app: ReturnType<typeof renderApp>, region: HTMLElement, password = 'correct horse battery') {
  await app.user.type(within(region).getByLabelText('Your password'), password);
  await app.user.click(within(region).getByRole('checkbox', { name: 'I understand that my account and all my data are deleted for good.' }));
}

const deleteButton = (region: HTMLElement) => within(region).getByRole('button', { name: 'Delete my account' });

describe('deleting the account', () => {
  beforeEach(() => {
    localStorage.clear();
    server.events.removeAllListeners();
  });

  it('FR-ACC-08: the settings say what deleting means before anything can be sent', async () => {
    const { asked } = givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const { app, region } = await open();

    expect(within(region).getByText(/everything stored about you is deleted at once and cannot be restored/i)).toBeInTheDocument();
    expect(within(region).getByText(/running duels end/i)).toBeInTheDocument();
    // The password is a password field, and the browser is told not to offer a new one.
    expect(within(region).getByLabelText('Your password')).toHaveAttribute('type', 'password');
    expect(within(region).getByLabelText('Your password')).toHaveAttribute('autocomplete', 'current-password');

    // Without the password and without the tick nothing is sent, and the screen says what is missing.
    await app.user.click(deleteButton(region));
    expect(within(region).getByText('Enter your password.')).toBeInTheDocument();
    expect(within(region).getByText('Tick the box to confirm.')).toBeInTheDocument();
    expect(within(region).getByLabelText('Your password')).toHaveAccessibleDescription(/Enter your password\./);

    await app.user.type(within(region).getByLabelText('Your password'), 'correct horse battery');
    await app.user.click(deleteButton(region));
    expect(within(region).queryByText('Enter your password.')).not.toBeInTheDocument();
    expect(within(region).getByText('Tick the box to confirm.')).toBeInTheDocument();
    expect(asked).toEqual([]);
  });

  it('FR-ACC-08: with the password and the tick the account is deleted, and the app is at the login with a word about it', async () => {
    const { asked, other } = givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const { app, region, refreshes } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('Your account and everything stored about you is deleted.');
    // The password as typed, with the access token of the session.
    expect(asked).toEqual([{ password: 'correct horse battery', authorization: 'Bearer access-1' }]);
    // The server has ended every session already: no logout is sent, none is owed, and no new token is asked for.
    expect(other).toEqual([]);
    expect(localStorage.getItem(LOGOUT_OWED_KEY)).toBeNull();
    expect(refreshes()).toBe(1);
    expect(app.services.session.status()).toBe('signedOut');
    expect(app.services.session.accessToken()).toBeNull();
  });

  it('FR-ACC-08, NFR-03: what the device kept for the account is removed: its keys and its waiting logs', async () => {
    givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const me = member();
    localStorage.setItem(`smoke-detector.last-product.${me.id}`, 'cigarette');
    localStorage.setItem(`smoke-detector.shown-badges.${me.id}`, '["first_check_in"]');
    // A logbook of the account on this device, as logging offline leaves it.
    (await openLogbookDatabase(logbookDatabaseName(me.id))).close();
    expect((await indexedDB.databases()).map((database) => database.name)).toContain(logbookDatabaseName(me.id));
    const { app, region } = await open(me);
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    expect(Object.keys(localStorage).filter((key) => key.includes(me.id))).toEqual([]);
    await waitFor(async () => {
      expect((await indexedDB.databases()).map((database) => database.name)).not.toContain(logbookDatabaseName(me.id));
    });
  });

  it('FR-ACC-08: a wrong password deletes nothing and says so; the user stays signed in', async () => {
    const { asked, other } = givenDeletionAnswers(() => problem(401, 'invalid_credentials'));
    const { app, region, refreshes } = await open();
    await fillIn(app, region, 'not my password');

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('That is not your password. Nothing was deleted.');
    // A wrong password is no expired session: no new token is asked for, and the request is not sent again.
    expect(asked).toHaveLength(1);
    expect(refreshes()).toBe(1);
    expect(other).toEqual([]);
    expect(app.services.session.status()).toBe('signedIn');
    expect(screen.getByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument();
    // The field is empty again for the next try, and the tick stays.
    expect(within(region).getByLabelText('Your password')).toHaveValue('');
    expect(within(region).getByRole('checkbox')).toBeChecked();
  });

  it('FR-ACC-08: too many wrong passwords: the screen says to wait, and that nothing was deleted', async () => {
    givenDeletionAnswers(() => problem(429, 'rate_limited', {}, { 'Retry-After': '900' }));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('Too many wrong passwords. Nothing was deleted. Wait a quarter of an hour and try again.');
    expect(app.services.session.status()).toBe('signedIn');
  });

  it('FR-ACC-08: without an answer the screen does not claim either way', async () => {
    givenDeletionAnswers(() => HttpResponse.error());
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('No answer from the server. Your account may or may not be deleted. Load the page again to find out.');
    // Nothing is forgotten on a guess.
    expect(app.services.session.status()).toBe('signedIn');
  });

  it('FR-ACC-08: an error of the server says that nothing was deleted', async () => {
    givenDeletionAnswers(() => problem(500, 'internal_error'));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('The server could not delete the account. Nothing was deleted. Try again later.');
  });

  it('FR-ACC-08: a second click while the deletion is on its way sends nothing more', async () => {
    let release: (response: Response) => void = () => undefined;
    const { asked } = givenDeletionAnswers(() => new Promise<Response>((resolve) => (release = resolve)));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));
    await waitFor(() => {
      expect(asked).toHaveLength(1);
    });
    await app.user.click(deleteButton(region));
    release(new HttpResponse(null, { status: 204 }));

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    expect(asked).toHaveLength(1);
  });

  it('FR-ACC-08: the password is not kept anywhere on the device', async () => {
    givenDeletionAnswers(() => problem(401, 'invalid_credentials'));
    const { app, region } = await open();
    await fillIn(app, region, 'a-password-nobody-should-find');

    await app.user.click(deleteButton(region));
    await within(region).findByRole('alert');

    expect(JSON.stringify({ ...localStorage })).not.toContain('a-password-nobody-should-find');
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('a-password-nobody-should-find');
    expect(document.body.innerHTML).not.toContain('a-password-nobody-should-find');
  });

  it('FR-ACC-09: in German', async () => {
    givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const { app, region } = await open(member({ locale: 'de' }));

    await app.user.click(within(region).getByRole('button', { name: 'Mein Konto löschen' }));
    expect(within(region).getByText('Gib dein Passwort ein.')).toBeInTheDocument();
    expect(within(region).getByText('Setze das Häkchen zur Bestätigung.')).toBeInTheDocument();

    await app.user.type(within(region).getByLabelText('Dein Passwort'), 'correct horse battery');
    await app.user.click(within(region).getByRole('checkbox', { name: 'Mir ist klar, dass mein Konto und alle meine Daten endgültig gelöscht werden.' }));
    await app.user.click(within(region).getByRole('button', { name: 'Mein Konto löschen' }));

    // The login screen follows the language of the browser again, here English: the account's language is gone
    // with the account. The word about the deletion is still in the language it was asked in.
    await screen.findByRole('heading', { level: 1 });
    expect(screen.getByRole('status')).toHaveTextContent('Dein Konto und alles, was über dich gespeichert war, ist gelöscht.');
  });
});
