import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import type { components } from '@/api/schema';
import { logbookDatabaseName, openLogbookDatabase } from '@/core/logging/logbook';
import { LOGOUT_OWED_KEY } from '@/core/session/session';
import { BASE, givenSomebodyIsSignedIn, member, problem, renderApp, tokenFor, type Me } from '@/test/app';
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
    // The word comes a moment after the screen (into a region that was there before it).
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Your account and everything stored about you is deleted.');
    });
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

  it.each([
    [900, 'Too many attempts. Nothing was deleted. Try again in 15 minutes.'],
    [120, 'Too many attempts. Nothing was deleted. Try again in 2 minutes.'],
  ])('FR-ACC-08: too many attempts: the screen says how long the server asks to wait (%i s), and that nothing was deleted', async (seconds, words) => {
    // An audit of 2026-12-09: the wait was a fixed "quarter of an hour", whatever the server said, and "wrong
    // passwords" also for a limit that has nothing to do with passwords.
    givenDeletionAnswers(() => problem(429, 'rate_limited', {}, { 'Retry-After': String(seconds) }));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent(words);
    expect(app.services.session.status()).toBe('signedIn');
    // The password does not stay in the field after any answer.
    expect(within(region).getByLabelText('Your password')).toHaveValue('');
  });

  it('FR-ACC-08: without an answer the screen does not claim either way', async () => {
    givenDeletionAnswers(() => HttpResponse.error());
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('No answer from the server. Your account may or may not be deleted. Load the page again to find out.');
    // Nothing is forgotten on a guess.
    expect(app.services.session.status()).toBe('signedIn');
    expect(within(region).getByLabelText('Your password')).toHaveValue('');
  });

  it.each([502, 503, 504])('FR-ACC-08: an answer %i of something between the app and the server does not claim either way', async (status) => {
    // An audit of 2026-12-09: a proxy that gave up waiting says nothing about what the server did meanwhile.
    givenDeletionAnswers(() => new HttpResponse('<html><body>Gateway</body></html>', { status, headers: { 'Content-Type': 'text/html' } }));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('No answer from the server. Your account may or may not be deleted. Load the page again to find out.');
    expect(app.services.session.status()).toBe('signedIn');
  });

  it('FR-ACC-08: a 500 that is not the server’s own word does not claim either way', async () => {
    givenDeletionAnswers(() => new HttpResponse('<html><body>Error</body></html>', { status: 500, headers: { 'Content-Type': 'text/html' } }));
    const { app, region } = await open();
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    expect(await within(region).findByRole('alert')).toHaveTextContent('No answer from the server. Your account may or may not be deleted. Load the page again to find out.');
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

  it('NFR-03: when somebody else signed in in another tab meanwhile, the answer does not end their session', async () => {
    // An audit of 2026-12-09. All tabs share one refresh cookie: while the deletion is on its way, Bob logs in in
    // another tab, and this tab's next token is his.
    const BOB = '0193a000-0000-7000-8000-00000000b0b0';
    const me = member();
    const tokens = (userId: string) => ({ accessToken: tokenFor(userId), tokenType: 'Bearer', expiresIn: 900 });
    let release: (response: Response) => void = () => undefined;
    const { asked } = givenDeletionAnswers(() => new Promise<Response>((resolve) => (release = resolve)));
    localStorage.setItem(`smoke-detector.last-product.${me.id}`, 'cigarette');
    const { app, region } = await open(me);
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(tokens(me.id))));
    await app.services.session.refresh();
    await fillIn(app, region);
    await app.user.click(deleteButton(region));
    await waitFor(() => {
      expect(asked).toHaveLength(1);
    });
    expect(asked[0]?.authorization).toBe(`Bearer ${tokenFor(me.id)}`);

    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(tokens(BOB))));
    await app.services.session.refresh();
    release(new HttpResponse(null, { status: 204 }));

    // Her account is deleted and her keys are gone from the device. His session is his.
    await waitFor(() => {
      expect(Object.keys(localStorage).filter((key) => key.includes(me.id))).toEqual([]);
    });
    expect(app.services.session.status()).toBe('signedIn');
    expect(app.services.session.userId()).toBe(BOB);
    expect(app.services.session.accessToken()).toBe(tokenFor(BOB));
  });

  it('NFR-03: a logbook that another tab holds open is let go and removed all the same', async () => {
    // An audit of 2026-12-09: the other tab's connection kept the database, and the deleted account's logs, on the
    // device for as long as that tab lived.
    givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const me = member();
    const otherTab = await openLogbookDatabase(logbookDatabaseName(me.id));
    const { app, region } = await open(me);
    await fillIn(app, region);

    await app.user.click(deleteButton(region));

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    await waitFor(async () => {
      expect((await indexedDB.databases()).map((database) => database.name)).not.toContain(logbookDatabaseName(me.id));
    });
    // The other tab's connection was closed for it: it cannot write into a database that is going away.
    expect(() => otherTab.transaction('outbox')).toThrow();
  });

  it('NFR-09: the word about the deletion comes into a region that was there before it, so that it is read out', async () => {
    givenDeletionAnswers(() => new HttpResponse(null, { status: 204 }));
    const { app, region } = await open();
    await fillIn(app, region);
    const seen: string[] = [];
    // What the status regions of the login screen held, at each change of the page.
    const watch = new MutationObserver(() => {
      if (document.querySelector('h1')?.textContent === 'Log in') {
        seen.push([...document.querySelectorAll('[role="status"]')].map((status) => status.textContent ?? '').join('|'));
      }
    });
    watch.observe(document.body, { childList: true, subtree: true, characterData: true });

    await app.user.click(deleteButton(region));
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Your account and everything stored about you is deleted.');
    });
    watch.disconnect();

    // First an empty region on the login screen, then the word in it: a region that arrives filled is passed over
    // by several screen readers.
    const first = seen.findIndex((text) => text.includes('is deleted.'));
    expect(first).toBeGreaterThan(0);
    expect(seen.slice(0, first).every((text) => text === '')).toBe(true);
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
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Dein Konto und alles, was über dich gespeichert war, ist gelöscht.');
    });
  });
});
