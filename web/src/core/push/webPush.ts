import type { Api } from '@/core/api/api';

// Notifications in this browser (FR-NOTIF-01, FR-NOTIF-03; HLD §6.2 "Notifications in this browser", §4.15): the
// browser's side of Web Push, for the settings, the start of the app, the logout and the deletion of the account.
//
// The browser's permission is the opt-in, and it is asked for only when the user presses the button
// (`turnOn`), never when a screen opens. A subscription of the browser's push manager (made with the server's public
// key, `GET /devices/web-push-key`) is registered as a device with `POST /devices`; turning it off and logging out
// remove the device (`POST /devices/remove`) and end the subscription. Every request goes through the API bound to
// the account (`services.apiFor(me.id)`), so nothing is registered or removed with somebody else's token.
//
// The device id names this installation of the app, not the user: it is made once (`crypto.randomUUID()`) and kept
// in `localStorage` under `smoke-detector.device-id`. Neither a logout nor `forgetAccountOnDevice` removes it: it says
// nothing about an account, and the server moves a device to whoever registers it next (HLD §4.15 "Again").

/** Where the id of this installation is kept. Not per account, and never forgotten by a logout. */
export const DEVICE_ID_KEY = 'smoke-detector.device-id';

/** How long the settings wait for a service worker that is still being registered (the first seconds of a visit). */
const WORKER_WAIT_MS = 5000;

/** The id of this installation, made once. A browser that keeps nothing gets one for this page. */
let idOfThisPage: string | null = null;

export function deviceId(): string {
  try {
    const kept = localStorage.getItem(DEVICE_ID_KEY);
    if (kept !== null && kept !== '') {
      return kept;
    }
    const made = idOfThisPage ?? crypto.randomUUID();
    localStorage.setItem(DEVICE_ID_KEY, made);

    return made;
  } catch {
    idOfThisPage ??= crypto.randomUUID();

    return idOfThisPage;
  }
}

/** The id kept, without making one (`null`: this installation never registered a device). */
function keptDeviceId(): string | null {
  try {
    return localStorage.getItem(DEVICE_ID_KEY) ?? idOfThisPage;
  } catch {
    return idOfThisPage;
  }
}

/** The browser has what Web Push needs: notifications, a service worker and a push manager. */
export function canPush(): boolean {
  return typeof globalThis.Notification !== 'undefined' && typeof navigator !== 'undefined' && 'serviceWorker' in navigator && navigator.serviceWorker !== undefined && typeof globalThis.PushManager !== 'undefined';
}

/** The browser's permission for this site's notifications. */
export function permission(): NotificationPermission {
  return Notification.permission;
}

/** The registration of the app's worker, without waiting (`null`: none yet). */
async function registrationNow(): Promise<ServiceWorkerRegistration | null> {
  return (await navigator.serviceWorker.getRegistration()) ?? null;
}

/** The registration of the app's worker; one that is still being made is waited for a moment. */
async function registrationSoon(): Promise<ServiceWorkerRegistration | null> {
  const now = await registrationNow();
  if (now !== null) {
    return now;
  }
  let timer: ReturnType<typeof setTimeout> | undefined;
  const late = new Promise<null>((resolve) => {
    timer = setTimeout(() => {
      resolve(null);
    }, WORKER_WAIT_MS);
  });
  try {
    return await Promise.race([navigator.serviceWorker.ready, late]);
  } finally {
    clearTimeout(timer);
  }
}

/** The 65 bytes of the server's key (base64url without padding). */
export function keyBytes(key: string): ArrayBuffer {
  const base64 = key.replace(/-/g, '+').replace(/_/g, '/');
  const text = atob(base64.padEnd(Math.ceil(base64.length / 4) * 4, '='));
  if (text.length !== 65) {
    throw new RangeError('The server’s Web Push key is not 65 bytes long.');
  }
  const bytes = new ArrayBuffer(text.length);
  const view = new Uint8Array(bytes);
  for (let index = 0; index < text.length; index += 1) {
    view[index] = text.charCodeAt(index);
  }

  return bytes;
}

/** Whether a subscription was made with this key; `true` when the browser does not say. */
function madeWith(subscription: PushSubscription, key: string): boolean {
  const used = (subscription as Partial<PushSubscription>).options?.applicationServerKey;
  if (used === null || used === undefined) {
    return true;
  }
  const wanted = new Uint8Array(keyBytes(key));
  const had = new Uint8Array(used);

  return had.length === wanted.length && had.every((byte, index) => byte === wanted[index]);
}

/** The device as `POST /devices` takes it. */
function deviceOf(subscription: PushSubscription) {
  const { endpoint, keys } = subscription.toJSON();
  const p256dh = keys?.p256dh;
  const auth = keys?.auth;
  if (endpoint === undefined || p256dh === undefined || auth === undefined) {
    throw new TypeError('The browser’s push subscription has no endpoint or keys.');
  }

  return { deviceId: deviceId(), platform: 'web' as const, subscription: { endpoint, keys: { p256dh, auth } } };
}

/**
 * The registration of this page for each account (by its bound API): one at a time, and once per subscription. A
 * registration that failed is forgotten, so the next one sends again.
 */
const registered = new WeakMap<Api, { endpoint: string; done: Promise<void> }>();

function register(api: Api, subscription: PushSubscription, again: boolean): Promise<void> {
  const known = registered.get(api);
  if (!again && known !== undefined && known.endpoint === subscription.endpoint) {
    return known.done;
  }
  const done = Promise.resolve()
    .then(() => api.POST('/devices', { body: deviceOf(subscription) }))
    .then(() => undefined);
  const entry = { endpoint: subscription.endpoint, done };
  registered.set(api, entry);
  done.catch(() => {
    if (registered.get(api) === entry) {
      registered.delete(api);
    }
  });

  return done;
}

/** Waits for a registration of this account that is on its way, whatever it answers. */
async function registrationSettled(api: Api): Promise<void> {
  await registered.get(api)?.done.catch(() => undefined);
}

/**
 * Keeps a subscription the browser has registered for this account: tokens change, and somebody else may have used
 * this browser before (the server moves the device to whoever registers it). A subscription made with another key
 * than the server's now is made anew first (the permission is given already, so nothing is asked).
 */
async function keepRegistered(api: Api, registration: ServiceWorkerRegistration, subscription: PushSubscription, key: string): Promise<void> {
  let current = subscription;
  if (!madeWith(subscription, key)) {
    await subscription.unsubscribe();
    current = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) });
  }
  await register(api, current, false);
}

export type PushState =
  /** The browser cannot do it (or the app's worker is not there, as on the dev server). */
  | { kind: 'unsupported' }
  /** The server has no Web Push key. */
  | { kind: 'noKey' }
  /** The browser does not allow notifications for this site: the app does not ask again. */
  | { kind: 'denied' }
  | { kind: 'off'; registration: ServiceWorkerRegistration; key: string }
  | { kind: 'on'; registration: ServiceWorkerRegistration; key: string };

/**
 * What the settings show. Asks the browser for nothing: no permission, no subscription. A subscription that is there
 * already is registered again for this account in the background (silent on failure: the next start tries again).
 */
export async function pushState(api: Api): Promise<PushState> {
  if (!canPush()) {
    return { kind: 'unsupported' };
  }
  if (permission() === 'denied') {
    return { kind: 'denied' };
  }
  const registration = await registrationSoon();
  if (registration === null) {
    return { kind: 'unsupported' };
  }
  const { publicKey } = await api.GET('/devices/web-push-key');
  if (publicKey === null) {
    return { kind: 'noKey' };
  }
  const subscription = await registration.pushManager.getSubscription();
  if (subscription === null || permission() !== 'granted') {
    return { kind: 'off', registration, key: publicKey };
  }
  keepRegistered(api, registration, subscription, publicKey).catch(() => undefined);

  return { kind: 'on', registration, key: publicKey };
}

/**
 * Turns notifications on, from the button only: asks for the permission (first, while the click still counts as the
 * user's), subscribes with the server's key and registers the device. When the server does not take the device, the
 * subscription is ended again (none is left that the server knows nothing of) and the error is thrown.
 * Answers the permission: anything but `granted` subscribes nothing.
 */
export async function turnOn(api: Api, registration: ServiceWorkerRegistration, key: string): Promise<NotificationPermission> {
  const answer = await Notification.requestPermission();
  if (answer !== 'granted') {
    return answer;
  }
  const existing = await registration.pushManager.getSubscription();
  if (existing !== null && !madeWith(existing, key)) {
    await existing.unsubscribe();
  }
  // Every push shows a notification: the browser asks for that promise.
  const subscription = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) });
  try {
    await register(api, subscription, true);
  } catch (error) {
    await subscription.unsubscribe().catch(() => false);
    throw error;
  }

  return answer;
}

/**
 * Turns notifications off: removes the device from the server, then ends the subscription. The subscription ends
 * also when the server cannot be told (the browser gets nothing from then on, and the server deletes a device whose
 * push service says it is gone); only a subscription that cannot be ended throws.
 */
export async function turnOff(api: Api, registration: ServiceWorkerRegistration): Promise<void> {
  await registrationSettled(api);
  registered.delete(api);
  const id = keptDeviceId();
  if (id !== null) {
    await api.POST('/devices/remove', { body: { deviceId: id } }).catch(() => undefined);
  }
  const subscription = await registration.pushManager.getSubscription();
  if (subscription !== null && !(await subscription.unsubscribe())) {
    throw new Error('The browser did not end the push subscription.');
  }
}

/**
 * At the start of the signed-in app: a subscription the browser has is registered for this account, so that a
 * subscription that changed, or a browser somebody else used before, reaches the server without opening the
 * settings. Asks for no permission and makes no subscription; a browser without one asks the server nothing. One the
 * user took the permission back from is removed. Never throws.
 */
export async function registerAtStart(api: Api): Promise<void> {
  try {
    if (!canPush()) {
      return;
    }
    const registration = await registrationNow();
    const subscription = await registration?.pushManager.getSubscription();
    if (registration === null || registration === undefined || subscription === null || subscription === undefined) {
      return;
    }
    if (permission() === 'denied') {
      await leave(api, subscription);

      return;
    }
    if (permission() !== 'granted') {
      return;
    }
    // The key is asked for only when the browser says which key the subscription was made with.
    let key: string | null = null;
    if ((subscription as Partial<PushSubscription>).options?.applicationServerKey) {
      key = (await api.GET('/devices/web-push-key')).publicKey;
      if (key === null) {
        return;
      }
    }
    if (key === null) {
      await register(api, subscription, false);
    } else {
      await keepRegistered(api, registration, subscription, key);
    }
  } catch {
    // Not now: the settings and the next start try again.
  }
}

/** Removes the device, then ends the subscription; neither failure stops anything. */
async function leave(api: Api, subscription: PushSubscription): Promise<void> {
  await registrationSettled(api);
  registered.delete(api);
  const id = keptDeviceId();
  if (id !== null) {
    await api.POST('/devices/remove', { body: { deviceId: id } }).catch(() => undefined);
  }
  await subscription.unsubscribe().catch(() => false);
}

/**
 * Before a logout, while the token is still good: when this browser has a subscription, the device is removed from
 * the server and the subscription ends, so that nobody gets the notifications of who was here before. In a browser
 * without one, nothing about devices is asked. Never throws: nothing here stops the logout.
 */
export async function leaveOnLogout(api: Api): Promise<void> {
  try {
    if (!canPush()) {
      return;
    }
    const subscription = await (await registrationNow())?.pushManager.getSubscription();
    if (subscription !== null && subscription !== undefined) {
      await leave(api, subscription);
    }
  } catch {
    // The logout goes on.
  }
}

/**
 * After the account was deleted: the server deleted its devices with it, so only the browser's subscription ends
 * (no request). Never throws.
 */
export async function endSubscription(): Promise<void> {
  try {
    if (!canPush()) {
      return;
    }
    const subscription = await (await registrationNow())?.pushManager.getSubscription();
    await subscription?.unsubscribe();
  } catch {
    // Nothing more to do: a push for a deleted account is never sent.
  }
}
