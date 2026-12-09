import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, member, problem, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// Notifications in the browser (SRS FR-NOTIF-01, FR-NOTIF-03; HLD §6.2, §4.15; approved by the owner on 2026-12-08).
// The permission of the browser is the opt-in. The app asks for it only when the user presses the button, makes a
// push subscription with the server's public key and registers it as a device. Logging out and switching it off
// remove the device from the server and end the subscription.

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

/** A public key as the server gives it: 65 bytes, the first one 4, in base64url (87 characters). */
const KEY = `B${'A'.repeat(86)}`;
const DEVICE_ID_KEY = 'smoke-detector.device-id';
/** Whose choice the subscription of this browser is: the account that pressed the button here. */
const PUSH_ACCOUNT_KEY = 'smoke-detector.push-account';
const ME = '0193a000-0000-7000-8000-00000000a0a0';
const SOMEBODY_ELSE = '0193a000-0000-7000-8000-00000000b0b0';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

interface Browser {
  /** What the browser answers when asked for the permission. */
  answer?: NotificationPermission;
  /** The permission before anybody asks. */
  permission?: NotificationPermission;
  /** A subscription the browser already has for this site. */
  subscribed?: boolean;
  /** The browser tells which key a subscription was made with (not every browser does). */
  tellsKey?: boolean;
}

/** The browser's own parts, which jsdom does not have: the permission, the service worker and its push manager. */
function givenABrowserWithPush(given: Browser = {}) {
  const calls = { asked: 0, subscribedWith: [] as PushSubscriptionOptionsInit[], unsubscribed: 0 };
  let permission: NotificationPermission = given.permission ?? 'default';
  const subscription = {
    endpoint: 'https://push.example.net/send/abc',
    ...(given.tellsKey === true ? { options: { applicationServerKey: Uint8Array.from([4, ...new Array<number>(64).fill(0)]).buffer } } : {}),
    toJSON: () => ({ endpoint: 'https://push.example.net/send/abc', keys: { p256dh: 'made-up-key', auth: 'made-up-auth' } }),
    unsubscribe: () => {
      calls.unsubscribed += 1;
      current = null;

      return Promise.resolve(true);
    },
  };
  let current: typeof subscription | null = given.subscribed === true ? subscription : null;
  vi.stubGlobal('Notification', {
    get permission() {
      return permission;
    },
    requestPermission: () => {
      calls.asked += 1;
      permission = given.answer ?? 'granted';

      return Promise.resolve(permission);
    },
  });
  const registration = {
    pushManager: {
      getSubscription: () => Promise.resolve(current),
      subscribe: (options: PushSubscriptionOptionsInit) => {
        calls.subscribedWith.push(options);
        current = subscription;

        return Promise.resolve(subscription);
      },
    },
  };
  Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: { ready: Promise.resolve(registration), getRegistration: () => Promise.resolve(registration) } });
  vi.stubGlobal('PushManager', class {});

  return calls;
}

/** The server: the key, and what was registered and removed, in the order it came. */
function givenTheServer(given: { key?: string | null; register?: () => Response; keyAfter?: Promise<void> } = {}) {
  const seen: { call: string; body?: unknown }[] = [];
  server.use(
    http.get(`${BASE}/me/settings`, () => HttpResponse.json(SETTINGS)),
    http.get(`${BASE}/me/notification-settings`, () => HttpResponse.json(NOTIFICATIONS)),
    http.get(`${BASE}/devices/web-push-key`, async () => {
      await given.keyAfter;

      return HttpResponse.json({ publicKey: given.key === undefined ? KEY : given.key });
    }),
    http.post(`${BASE}/devices`, async ({ request }) => {
      seen.push({ call: 'register', body: await request.clone().json() });

      return given.register?.() ?? new HttpResponse(null, { status: 204 });
    }),
    http.post(`${BASE}/devices/remove`, async ({ request }) => {
      seen.push({ call: 'remove', body: await request.clone().json() });

      return new HttpResponse(null, { status: 204 });
    }),
    http.post(`${BASE}/auth/logout`, () => {
      seen.push({ call: 'logout' });

      return new HttpResponse(null, { status: 204 });
    }),
  );

  return seen;
}

async function openSettings(me: Me = member({ id: ME })) {
  givenSomebodyIsSignedIn({ me });
  const app = renderApp('/settings');
  const german = me.locale === 'de';
  const region = await screen.findByRole('region', { name: german ? 'Mitteilungen in diesem Browser' : 'Notifications in this browser' });
  await waitFor(() => {
    expect(within(region).queryByText(/^(Loading…|Lädt…)$/)).not.toBeInTheDocument();
  });

  return { app, region };
}

describe('notifications in the browser', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    Reflect.deleteProperty(navigator, 'serviceWorker');
  });

  it('FR-NOTIF-01: a browser that cannot do it is told so, and nothing is asked', async () => {
    const seen = givenTheServer();

    const { region } = await openSettings();

    expect(region).toHaveTextContent('This browser cannot show notifications of the app.');
    expect(within(region).queryByRole('button')).not.toBeInTheDocument();
    expect(seen).toEqual([]);
  });

  it('FR-NOTIF-01: a server without a key for it says so, and nothing is asked of the browser', async () => {
    const calls = givenABrowserWithPush();
    givenTheServer({ key: null });

    const { region } = await openSettings();

    expect(region).toHaveTextContent('Notifications in the browser are not set up on this server.');
    expect(within(region).queryByRole('button')).not.toBeInTheDocument();
    expect(calls.asked).toBe(0);
  });

  it('FR-NOTIF-01: opening the settings asks the browser for nothing: the permission is asked on the button only', async () => {
    const calls = givenABrowserWithPush();
    const seen = givenTheServer();

    const { region } = await openSettings();

    expect(within(region).getByRole('button', { name: 'Turn on notifications in this browser' })).toBeInTheDocument();
    expect(region).toHaveTextContent('Notifications are off in this browser.');
    expect(calls).toEqual({ asked: 0, subscribedWith: [], unsubscribed: 0 });
    expect(seen).toEqual([]);
  });

  it('FR-NOTIF-01: turning them on asks for the permission, subscribes with the server’s key and registers the device', async () => {
    const calls = givenABrowserWithPush();
    let ownerWhenRegistered: string | null = 'not asked';
    const seen = givenTheServer({
      register: () => {
        ownerWhenRegistered = localStorage.getItem(PUSH_ACCOUNT_KEY);

        return new HttpResponse(null, { status: 204 });
      },
    });
    const { app, region } = await openSettings();

    await app.user.click(within(region).getByRole('button', { name: 'Turn on notifications in this browser' }));

    expect(await within(region).findByText('Notifications are on in this browser.')).toBeInTheDocument();
    expect(calls.asked).toBe(1);
    // Whose choice it is, is written down before the server is asked (an audit of 2026-12-09): a start of the app in
    // another tab in that moment would otherwise find a subscription of nobody and end it.
    expect(ownerWhenRegistered).toBe(ME);
    // Every push shows a notification (a browser asks for that promise), with the 65 bytes of the server's key.
    expect(calls.subscribedWith).toHaveLength(1);
    expect(calls.subscribedWith[0]?.userVisibleOnly).toBe(true);
    const key = new Uint8Array(calls.subscribedWith[0]?.applicationServerKey as ArrayBuffer);
    expect([key.length, key[0], key[64]]).toEqual([65, 4, 0]);
    // The device is this installation of the app, named by an id the app made up once.
    const deviceId = localStorage.getItem(DEVICE_ID_KEY);
    expect(deviceId).toMatch(UUID);
    expect(seen).toEqual([
      { call: 'register', body: { deviceId, platform: 'web', subscription: { endpoint: 'https://push.example.net/send/abc', keys: { p256dh: 'made-up-key', auth: 'made-up-auth' } } } },
    ]);
    expect(within(region).getByRole('button', { name: 'Turn off notifications in this browser' })).toBeInTheDocument();
    // The device remembers whose choice this was (an id, nothing else): nobody else inherits it.
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBe(ME);
  });

  it('FR-NOTIF-01: when the browser does not allow it, nothing is subscribed or registered, and the screen says where to change it', async () => {
    const calls = givenABrowserWithPush({ answer: 'denied' });
    const seen = givenTheServer();
    const { app, region } = await openSettings();

    await app.user.click(within(region).getByRole('button', { name: 'Turn on notifications in this browser' }));

    expect(await within(region).findByText('The browser does not allow notifications for this site. You can change that in the browser’s settings for this site.')).toBeInTheDocument();
    expect(calls.subscribedWith).toEqual([]);
    expect(seen).toEqual([]);
    // A browser that said no is not asked again by the app: the button is gone.
    expect(within(region).queryByRole('button', { name: 'Turn on notifications in this browser' })).not.toBeInTheDocument();
  });

  it('FR-NOTIF-01: a browser that said no before is not asked at all', async () => {
    const calls = givenABrowserWithPush({ permission: 'denied' });
    givenTheServer();

    const { region } = await openSettings();

    expect(region).toHaveTextContent('The browser does not allow notifications for this site.');
    expect(within(region).queryByRole('button')).not.toBeInTheDocument();
    expect(calls.asked).toBe(0);
  });

  it('FR-NOTIF-01: when the server does not take the device, the subscription is ended again and the screen says it did not work', async () => {
    const calls = givenABrowserWithPush();
    givenTheServer({ register: () => problem(503, 'service_unavailable') });
    const { app, region } = await openSettings();

    await app.user.click(within(region).getByRole('button', { name: 'Turn on notifications in this browser' }));

    expect(await within(region).findByRole('alert')).toBeInTheDocument();
    // No subscription is left that the server knows nothing of, and nobody is remembered for it.
    expect(calls.unsubscribed).toBe(1);
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBeNull();
    expect(region).toHaveTextContent('Notifications are off in this browser.');
    expect(within(region).getByRole('button', { name: 'Turn on notifications in this browser' })).toBeInTheDocument();
  });

  it('FR-NOTIF-01: a browser that is subscribed already shows it, and the device is registered again for this account', async () => {
    // Tokens change, and somebody else may have used this browser: whoever is signed in gets the notifications.
    givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    const seen = givenTheServer();

    const { region } = await openSettings();

    expect(await within(region).findByText('Notifications are on in this browser.')).toBeInTheDocument();
    await waitFor(() => {
      expect(seen.map((entry) => entry.call)).toEqual(['register']);
    });
    expect(seen[0]?.body).toMatchObject({ deviceId: '0193a000-0000-7000-8000-0000000000d1', platform: 'web' });
  });

  it('FR-NOTIF-01: turning them off removes the device from the server and ends the subscription', async () => {
    const calls = givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    const seen = givenTheServer();
    const { app, region } = await openSettings();
    await within(region).findByText('Notifications are on in this browser.');

    await app.user.click(within(region).getByRole('button', { name: 'Turn off notifications in this browser' }));

    expect(await within(region).findByText('Notifications are off in this browser.')).toBeInTheDocument();
    expect(seen.at(-1)).toEqual({ call: 'remove', body: { deviceId: '0193a000-0000-7000-8000-0000000000d1' } });
    expect(calls.unsubscribed).toBe(1);
    // The id names the installation: it stays for the next time.
    expect(localStorage.getItem(DEVICE_ID_KEY)).toBe('0193a000-0000-7000-8000-0000000000d1');
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBeNull();
  });

  it('FR-NOTIF-01, NFR-03: logging out removes the device first, so that nobody gets the notifications of who was here before', async () => {
    const calls = givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    const seen = givenTheServer();
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    // While the token is still good: the device, then the logout.
    expect(seen.filter((entry) => entry.call !== 'register')).toEqual([{ call: 'remove', body: { deviceId: '0193a000-0000-7000-8000-0000000000d1' } }, { call: 'logout' }]);
    expect(calls.unsubscribed).toBe(1);
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBeNull();
  });

  it('FR-NOTIF-01: logging out works all the same when the device cannot be removed, and the subscription is ended', async () => {
    const calls = givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    givenTheServer();
    server.use(http.post(`${BASE}/devices/remove`, () => HttpResponse.error()));
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    // The browser gets nothing more, whatever the server still has.
    expect(calls.unsubscribed).toBe(1);
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBeNull();
  });

  it('LEG-03, FR-NOTIF-01: a subscription that somebody else turned on in this browser is not taken over: it is ended', async () => {
    // Decided after an audit on 2026-12-09. The session of the one before ended without a logout here (it ran out).
    // Whoever signs in next has not allowed anything: they get no notifications until they press the button, and
    // the browser stops showing the notifications of the one before.
    const calls = givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, SOMEBODY_ELSE);
    const seen = givenTheServer();
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await waitFor(() => {
      expect(calls.unsubscribed).toBe(1);
    });
    expect(seen).toEqual([]);
    expect(calls.asked).toBe(0);
    expect(localStorage.getItem(PUSH_ACCOUNT_KEY)).toBeNull();
  });

  it('LEG-03, FR-NOTIF-01: a subscription nobody is remembered for is not taken over either', async () => {
    const calls = givenABrowserWithPush({ permission: 'granted', subscribed: true });
    const seen = givenTheServer();

    const { region } = await openSettings();

    expect(await within(region).findByText('Notifications are off in this browser.')).toBeInTheDocument();
    expect(calls.unsubscribed).toBe(1);
    expect(seen).toEqual([]);
  });

  it('FR-NOTIF-01: at the start of the app the own subscription is registered again, without opening the settings', async () => {
    givenABrowserWithPush({ permission: 'granted', subscribed: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    const seen = givenTheServer();
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await waitFor(() => {
      expect(seen.map((entry) => entry.call)).toEqual(['register']);
    });
  });

  it('NFR-03: a logout that overtakes the registration of the start is not undone by it', async () => {
    // Found by an audit on 2026-12-09: the start was still asking for the server's key when the logout removed the
    // device, and registered it again afterwards for the account that had just logged out.
    let release: () => void = () => undefined;
    givenABrowserWithPush({ permission: 'granted', subscribed: true, tellsKey: true });
    localStorage.setItem(DEVICE_ID_KEY, '0193a000-0000-7000-8000-0000000000d1');
    localStorage.setItem(PUSH_ACCOUNT_KEY, ME);
    const seen = givenTheServer({ keyAfter: new Promise<void>((resolve) => (release = resolve)) });
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));
    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    release();
    await new Promise((resolve) => setTimeout(resolve, 50));

    const calls = seen.map((entry) => entry.call);
    expect(calls).toContain('logout');
    expect(calls.slice(calls.lastIndexOf('remove') + 1)).not.toContain('register');
    expect(calls.slice(calls.indexOf('logout') + 1)).not.toContain('register');
  });

  it('FR-NOTIF-01: logging out in a browser without notifications asks the server for nothing about devices', async () => {
    const seen = givenTheServer();
    givenSomebodyIsSignedIn({ me: member({ id: ME }) });
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    await screen.findByRole('heading', { level: 1, name: 'Log in' });
    expect(seen).toEqual([{ call: 'logout' }]);
  });

  it('FR-ACC-09: in German', async () => {
    givenABrowserWithPush();
    givenTheServer();
    const { app, region } = await openSettings(member({ locale: 'de' }));

    expect(region).toHaveTextContent('Mitteilungen sind in diesem Browser aus.');
    await app.user.click(within(region).getByRole('button', { name: 'Mitteilungen in diesem Browser einschalten' }));

    expect(await within(region).findByText('Mitteilungen sind in diesem Browser an.')).toBeInTheDocument();
    expect(within(region).getByRole('button', { name: 'Mitteilungen in diesem Browser ausschalten' })).toBeInTheDocument();
  });
});
