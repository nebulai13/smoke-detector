import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { createServices } from '@/app/services';
import { LOGOUT_OWED_KEY } from '@/core/session/session';
import { BASE, givenAnAccount, givenSomebodyIsSignedIn, member, problem, renderApp, tokenFor } from '@/test/app';
import { server } from '@/test/server';

// Starting without a connection (SRS FR-LOG-02; HLD §6.2; decided by the owner on 2026-12-08 in this narrow form):
// the device remembers which account was last signed in here, and without a connection the app offers one thing:
// to log a session for that account, and to undo a log made in this visit. Nothing stored is shown: no name, no
// count, no history, not even how many logs were waiting before. The logs are sent only once the server has
// confirmed the session for the same account.

const LAST_ACCOUNT_KEY = 'smoke-detector.last-account';
const BOB = '0193a000-0000-7000-8000-00000000b0b0';
const session = (userId: string) => ({ accessToken: tokenFor(userId), tokenType: 'Bearer', expiresIn: 900 });

const noConnection = () => server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.error()));
const pendingOf = async (userId: string) => (await createServices({ baseUrl: BASE }).logbookFor(userId)).pending();

/** What `POST /logs/sync` was sent, and with whose token. */
function givenLogsAreAccepted() {
  const sent: { authorization: string | null; ids: string[] }[] = [];
  server.use(
    http.post(`${BASE}/logs/sync`, async ({ request }) => {
      const body = (await request.json()) as { items: { id: string }[] };
      sent.push({ authorization: request.headers.get('Authorization'), ids: body.items.map((item) => item.id) });

      return HttpResponse.json({ results: body.items.map((item) => ({ id: item.id, status: 'accepted' })), days: [] });
    }),
  );

  return sent;
}

describe('starting without a connection', () => {
  let me = member({ displayName: 'Anna Example' });

  beforeEach(() => {
    me = member({ displayName: 'Anna Example' });
    localStorage.clear();
  });

  it('FR-LOG-02: a device that was signed in remembers whose it was, and nothing else about them', async () => {
    givenAnAccount({ me });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))));
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await waitFor(() => {
      expect(localStorage.getItem(LAST_ACCOUNT_KEY)).toBe(me.id);
    });
    expect(JSON.stringify({ ...localStorage })).not.toContain('Anna');
  });

  it('FR-LOG-02: without a connection and without a remembered account the app only says so, as before', async () => {
    noConnection();
    renderApp('/');

    expect(await screen.findByRole('alert')).toHaveTextContent(/no connection/i);
    expect(screen.queryByRole('button', { name: /^\+1 / })).not.toBeInTheDocument();
  });

  it('FR-LOG-02: with a remembered account it offers to log, and shows nothing that is stored', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    localStorage.setItem(`smoke-detector.last-product.${me.id}`, 'vape');
    // Two logs were waiting from before.
    const before = await createServices({ baseUrl: BASE }).logbookFor(me.id);
    await before.log({ productType: 'cigarette' });
    await before.log({ productType: 'cigarette' });
    noConnection();

    renderApp('/');

    expect(await screen.findByRole('heading', { level: 1, name: 'No connection' })).toBeInTheDocument();
    expect(screen.getByText('You can log now. It is sent when the connection is back.')).toBeInTheDocument();
    // Not even the product the account logged last (decided after an audit on 2026-12-09: it says what somebody
    // smokes): the first product is offered, and the others can be chosen.
    expect(screen.getByRole('button', { name: '+1 Cigarette' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '+1 Vape' })).not.toBeInTheDocument();
    expect(screen.getByLabelText('What do you log?')).toHaveValue('cigarette');
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument();
    // Nothing of the account: no name, no menu, no count of today, no number of logs waiting from before.
    expect(document.body).not.toHaveTextContent('Anna');
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Today’s count' })).not.toBeInTheDocument();
    expect(document.body).not.toHaveTextContent(/\b2\b/);
    expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
  });

  it('FR-LOG-02: a log made there waits on the device, is counted for this visit only, and can be undone', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    const before = await createServices({ baseUrl: BASE }).logbookFor(me.id);
    await before.log({ productType: 'cigarette' });
    noConnection();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });

    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Logged in this visit: 1. It waits on this device.');
    expect(await pendingOf(me.id)).toBe(2);

    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Logged in this visit: 2. They wait on this device.');
    });

    // Undo takes back the last one of this visit, and never one from before.
    await app.user.click(screen.getByRole('button', { name: 'Undo' }));
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('Logged in this visit: 1.');
    });
    await app.user.click(screen.getByRole('button', { name: 'Undo' }));
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: 'Undo' })).not.toBeInTheDocument();
    });
    expect(await pendingOf(me.id)).toBe(1);
  });

  it('FR-LOG-02: another product can be chosen for the log, and nothing remembers the choice', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });

    await app.user.selectOptions(screen.getByLabelText('What do you log?'), 'vape');
    await app.user.click(screen.getByRole('button', { name: '+1 Vape' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Logged in this visit: 1.');
    expect(await pendingOf(me.id)).toBe(1);
    expect(Object.keys(localStorage).filter((key) => key.includes('last-product'))).toEqual([]);
  });

  it('NFR-09: trying again while there is still no connection says so', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });

    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByText('Still no connection.')).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 1, name: 'No connection' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Try again' })).toBeEnabled();
  });

  it('FR-LOG-02: when the browser says the connection is back, the app tries by itself', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });

    givenAnAccount({ me });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))));
    window.dispatchEvent(new Event('online'));

    expect(await screen.findByRole('region', { name: 'Today’s count' })).toBeInTheDocument();
  });

  it('FR-LOG-02: after the connection is back the app opens at its start, where the waiting logs are sent', async () => {
    // An audit of 2026-12-09: the logs are sent by the start screen; opened at another address they would have waited.
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const sent = givenLogsAreAccepted();
    const app = renderApp('/settings');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });
    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await screen.findByRole('status');

    givenAnAccount({ me });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))));
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('region', { name: 'Today’s count' })).toBeInTheDocument();
    expect(app.where()).toBe('/');
    await waitFor(() => {
      expect(sent).toHaveLength(1);
    });
  });

  it('FR-LOG-02: when the connection is back and the session is the same account’s, the app opens and the logs go out', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const sent = givenLogsAreAccepted();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });
    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await screen.findByRole('status');
    expect(sent).toEqual([]);

    givenAnAccount({ me });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))));
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('region', { name: 'Today’s count' })).toBeInTheDocument();
    await waitFor(() => {
      expect(sent).toHaveLength(1);
    });
    expect(sent[0]?.authorization).toBe(`Bearer ${tokenFor(me.id)}`);
    expect(sent[0]?.ids).toHaveLength(1);
    expect(await pendingOf(me.id)).toBe(0);
  });

  it('NFR-03: when the server says the session is over, the login comes, the device forgets whose it was, and nothing is sent', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const sent = givenLogsAreAccepted();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });
    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await screen.findByRole('status');

    server.use(http.post(`${BASE}/auth/refresh`, () => problem(401, 'unauthorized')));
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(localStorage.getItem(LAST_ACCOUNT_KEY)).toBeNull();
    expect(sent).toEqual([]);
    // The log is not lost: it waits for that account's next login on this device.
    expect(await pendingOf(me.id)).toBe(1);
  });

  it('NFR-03: when the session turns out to be somebody else’s, their app opens and the logs are not sent as theirs', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const sent = givenLogsAreAccepted();
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'No connection' });
    await app.user.click(screen.getByRole('button', { name: '+1 Cigarette' }));
    await screen.findByRole('status');

    givenAnAccount({ me: member({ id: BOB, displayName: 'Bob' }) });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(BOB))));
    await app.user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('region', { name: 'Today’s count' })).toBeInTheDocument();
    await waitFor(() => {
      expect(localStorage.getItem(LAST_ACCOUNT_KEY)).toBe(BOB);
    });
    expect(sent).toEqual([]);
    expect(await pendingOf(me.id)).toBe(1);
    expect(await pendingOf(BOB)).toBe(0);
  });

  it('NFR-03: logging out makes the device forget whose it was', async () => {
    givenSomebodyIsSignedIn({ me });
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });
    await waitFor(() => {
      expect(localStorage.getItem(LAST_ACCOUNT_KEY)).toBe(me.id);
    });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    expect(localStorage.getItem(LAST_ACCOUNT_KEY)).toBeNull();
  });

  it('NFR-03: while a logout is still owed to the server, nothing can be logged without a connection', async () => {
    // Should the two ever be there together: the logout wins.
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    localStorage.setItem(LOGOUT_OWED_KEY, '1');
    server.use(http.post(`${BASE}/auth/logout`, () => HttpResponse.error()), http.post(`${BASE}/auth/refresh`, () => HttpResponse.error()));

    renderApp('/');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^\+1 / })).not.toBeInTheDocument();
  });

  it('FR-ACC-09: in German (the language of the browser: the account’s is not known without a connection)', async () => {
    localStorage.setItem(LAST_ACCOUNT_KEY, me.id);
    noConnection();
    const app = renderApp('/', { language: 'de' });

    expect(await screen.findByRole('heading', { level: 1, name: 'Keine Verbindung' })).toBeInTheDocument();
    expect(screen.getByText('Du kannst jetzt eintragen. Es wird gesendet, sobald die Verbindung wieder da ist.')).toBeInTheDocument();
    await app.user.click(screen.getByRole('button', { name: '+1 Zigarette' }));

    expect(await screen.findByRole('status')).toHaveTextContent('In diesem Besuch eingetragen: 1. Der Eintrag wartet auf diesem Gerät.');
    expect(screen.getByRole('button', { name: 'Rückgängig' })).toBeInTheDocument();
  });
});
