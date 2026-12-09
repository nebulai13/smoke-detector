import type { Api } from '@/core/api/api';
import { WrongAccountError } from '@/core/api/errors';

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
//
// Nobody inherits a subscription (LEG-03; decided after the audit of 2026-12-09). The browser has one subscription
// for the site, whoever is signed in. The device remembers whose choice it was: the id of the account that pressed
// the button here, in `localStorage` under `smoke-detector.push-account`. Only this module writes and removes that
// key (so `forgetAccountOnDevice` does not need to know it): `turnOn` writes it right before `POST /devices` leaves
// and takes it back when turning on fails or was overtaken;
// `turnOff`, `leaveOnLogout`, `endSubscription` (the account was deleted), `forgetPushAccount` and every path that
// ends the subscription remove it. A subscription whose remembered account is not the signed-in one (somebody else's
// id, or none at all) is never registered for the signed-in account: the start and the settings end it, without a
// request and without a question.
//
// Everything the start and the settings do in the background is stopped by a logout, turning off, deleting the
// account and ending somebody else's subscription (`stopUnderway`): each of these counts one generation on, and a
// registration that began in an earlier generation, or for an account that is not remembered any more, sends
// nothing. The check is made right before the request leaves, so a key that arrives after a logout registers
// nothing again for the account that left.

/** Where the id of this installation is kept. Not per account, and never forgotten by a logout. */
export const DEVICE_ID_KEY = 'smoke-detector.device-id';

/** Whose choice the subscription of this browser is: the id of the account that turned it on here. */
export const PUSH_ACCOUNT_KEY = 'smoke-detector.push-account';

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

/** The account a browser that keeps nothing remembers for this page. */
let pushAccountOfThisPage: string | null = null;

/** The account whose choice the subscription is (`null`: nobody's). */
function pushAccount(): string | null {
  try {
    return localStorage.getItem(PUSH_ACCOUNT_KEY);
  } catch {
    return pushAccountOfThisPage;
  }
}

function rememberPushAccount(accountId: string): void {
  pushAccountOfThisPage = accountId;
  try {
    localStorage.setItem(PUSH_ACCOUNT_KEY, accountId);
  } catch {
    // Kept for this page only.
  }
}

/** Forgets the remembered account; with `accountId`, only when it is that account. Never throws. */
export function forgetPushAccount(accountId?: string): void {
  if (accountId !== undefined && pushAccount() !== accountId) {
    return;
  }
  pushAccountOfThisPage = null;
  try {
    localStorage.removeItem(PUSH_ACCOUNT_KEY);
  } catch {
    // Nothing kept.
  }
}

/** The subscription may be ended for this account: it is its own, or nobody's (never somebody else's). */
function endableFor(accountId: string): boolean {
  const owner = pushAccount();

  return owner === null || owner === accountId;
}

/** Counts every logout, turning off, deletion and ended subscription of this page (see the top of the file). */
let generation = 0;

/** Stops what the start and the settings are doing in the background: nothing of it registers from now on. */
function stopUnderway(): void {
  generation += 1;
}

/** Whether work begun now for this account may still go on later. */
type Guard = () => boolean;

function guardFor(accountId: string): Guard {
  const begun = generation;

  return () => generation === begun && pushAccount() === accountId;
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

/** The registration of the app's worker; one that is still being made is waited for a moment (`null`: not yet). */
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

/** The 65 bytes of the server's key (base64url without padding). Throws for a key of another shape. */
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

/** A registration that was not sent because a logout, turning off or another account overtook it. */
class Overtaken extends Error {
  constructor() {
    super('The registration was overtaken: nothing was sent.');
    this.name = 'Overtaken';
  }
}

/**
 * The registration of this page for each account (by its bound API): one at a time, and once per subscription. A
 * registration that failed or was overtaken is forgotten, so the next one sends again.
 */
const registered = new WeakMap<Api, { endpoint: string; done: Promise<void> }>();

function register(api: Api, subscription: PushSubscription, again: boolean, may: Guard, onLeaving?: () => void): Promise<void> {
  const known = registered.get(api);
  if (!again && known !== undefined && known.endpoint === subscription.endpoint) {
    return known.done;
  }
  if (!may()) {
    return Promise.reject(new Overtaken());
  }
  const done = Promise.resolve()
    .then(() => {
      // Checked once more right before the request leaves: nothing between here and the check runs.
      if (!may()) {
        throw new Overtaken();
      }
      onLeaving?.();

      return api.POST('/devices', { body: deviceOf(subscription) });
    })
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
 * Ending somebody else's subscription, one at a time: the start and the settings may find it at the same moment, and
 * only one of them ends it.
 */
let ending: Promise<unknown> = Promise.resolve();

/**
 * The subscription of this browser when it is this account's own (`null`: there is none, or there was one of
 * somebody else or of nobody, and it is ended now: no request, no question, the remembered account removed).
 */
function ownSubscription(registration: ServiceWorkerRegistration, accountId: string): Promise<PushSubscription | null> {
  const next = ending.then(async () => {
    const subscription = await registration.pushManager.getSubscription();
    if (subscription === null || pushAccount() === accountId) {
      return subscription;
    }
    stopUnderway();
    forgetPushAccount();
    await subscription.unsubscribe().catch(() => false);

    return null;
  });
  ending = next.catch(() => undefined);

  return next;
}

/**
 * Keeps a subscription the browser has registered for this account: tokens change, and the push service may renew a
 * subscription. A subscription made with another key than the server's now is made anew first (the permission is
 * given already, so nothing is asked).
 */
async function keepRegistered(api: Api, registration: ServiceWorkerRegistration, subscription: PushSubscription, key: string, may: Guard): Promise<void> {
  let current = subscription;
  if (!madeWith(subscription, key)) {
    if (!may()) {
      throw new Overtaken();
    }
    await subscription.unsubscribe();
    if (!may()) {
      throw new Overtaken();
    }
    current = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) });
  }
  await register(api, current, false, may);
}

export type PushState =
  /** The browser cannot do it. */
  | { kind: 'unsupported' }
  /** The app's worker is not there yet (a slow start; always on the dev server): the user may try again. */
  | { kind: 'notReady' }
  /** The server has no Web Push key. */
  | { kind: 'noKey' }
  /** The browser does not allow notifications for this site: the app does not ask again. */
  | { kind: 'denied' }
  | { kind: 'off'; registration: ServiceWorkerRegistration; key: string }
  /**
   * `registered`: the registration again in the background; it answers the error when the server did not take it
   * (`null`: taken, or overtaken by something the user did). It never rejects.
   */
  | { kind: 'on'; registration: ServiceWorkerRegistration; key: string; registered?: Promise<unknown> };

/**
 * What the settings show. Asks the browser for nothing: no permission, no subscription. A subscription of somebody
 * else (or of nobody) is ended, and the settings say "off". The account's own subscription is registered again in
 * the background.
 */
export async function pushState(api: Api, accountId: string): Promise<PushState> {
  if (!canPush()) {
    return { kind: 'unsupported' };
  }
  const now = await registrationNow();
  if (now !== null) {
    await ownSubscription(now, accountId);
  }
  if (permission() === 'denied') {
    return { kind: 'denied' };
  }
  const registration = now ?? (await registrationSoon());
  if (registration === null) {
    return { kind: 'notReady' };
  }
  const may = guardFor(accountId);
  const subscription = await ownSubscription(registration, accountId);
  const { publicKey } = await api.GET('/devices/web-push-key');
  if (publicKey === null) {
    return { kind: 'noKey' };
  }
  if (subscription === null || permission() !== 'granted') {
    return { kind: 'off', registration, key: publicKey };
  }
  const registered = keepRegistered(api, registration, subscription, publicKey, may).then(
    () => null,
    (error: unknown) => (error instanceof Overtaken ? null : error),
  );

  return { kind: 'on', registration, key: publicKey, registered };
}

/**
 * Turns notifications on, from the button only. The server's key is checked first, so that nobody sees the browser's
 * question for something that then fails. Then it asks for the permission (while the click still counts as the
 * user's), subscribes with the server's key and registers the device. Answers the permission: anything but `granted`
 * subscribes nothing.
 *
 * Whose choice it is, is written down right before `POST /devices` leaves (an audit of 2026-12-09): a start of the
 * app in another tab during the request would otherwise find a subscription of nobody and end the fresh opt-in. When
 * the server does not take the device, the account is forgotten again and the subscription is ended (none is left
 * that the server knows nothing of), except when the token is somebody else's by now (`WrongAccountError`: it may be
 * theirs), and the error is thrown.
 *
 * A logout, a turn-off or a deletion in this page overtakes it (`stopUnderway`). The generation is taken only after
 * the browser's question was answered, which can take long. Overtaken before the request, nothing is sent and a
 * subscription made here is ended; overtaken while the request was out, the device is removed again (while the token
 * is this account's) and the subscription is ended. Either way it throws.
 */
export async function turnOn(api: Api, accountId: string, registration: ServiceWorkerRegistration, key: string): Promise<NotificationPermission> {
  const keyAsBytes = keyBytes(key);
  const answer = await Notification.requestPermission();
  if (answer !== 'granted') {
    return answer;
  }
  const begun = generation;
  const may: Guard = () => generation === begun;
  const existing = await registration.pushManager.getSubscription();
  if (existing !== null && !madeWith(existing, key)) {
    if (!may()) {
      throw new Overtaken();
    }
    await existing.unsubscribe();
  }
  if (!may()) {
    throw new Overtaken();
  }
  // Every push shows a notification: the browser asks for that promise.
  const subscription = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyAsBytes });
  try {
    await register(api, subscription, true, may, () => {
      rememberPushAccount(accountId);
    });
  } catch (error) {
    // Refused, or overtaken before the request left (then nothing was sent): nobody is remembered for it.
    const mine = endableFor(accountId);
    forgetPushAccount(accountId);
    if (!(error instanceof WrongAccountError) && mine) {
      await subscription.unsubscribe().catch(() => false);
    }
    throw error;
  }
  if (!may()) {
    // The registration went out, and a logout, a turn-off or a deletion came meanwhile: nothing of it is left.
    await undoOvertaken(api, accountId, subscription);
    throw new Overtaken();
  }

  return answer;
}

/**
 * A turn-on that went to the server and was overtaken meanwhile: the device is removed again and the subscription
 * ends, unless it is somebody else's by now. Never throws.
 */
async function undoOvertaken(api: Api, accountId: string, subscription: PushSubscription): Promise<void> {
  try {
    if (!endableFor(accountId)) {
      return;
    }
    forgetPushAccount(accountId);
    if (await removeDevice(api)) {
      await subscription.unsubscribe().catch(() => false);
    }
  } catch {
    // The next start ends a subscription of nobody.
  }
}

/**
 * Removes the device on the server. Answers `false` when the token is somebody else's by now (a stale tab: somebody
 * else signed in in another tab), so the subscription may be theirs and is not ended; any other failure answers
 * `true` (the subscription ends all the same: the browser gets nothing from then on, and the server deletes a device
 * whose push service says it is gone).
 */
async function removeDevice(api: Api): Promise<boolean> {
  await registrationSettled(api);
  registered.delete(api);
  const id = keptDeviceId();
  if (id === null) {
    return true;
  }
  try {
    await api.POST('/devices/remove', { body: { deviceId: id } });
  } catch (error) {
    return !(error instanceof WrongAccountError);
  }

  return true;
}

/**
 * Turns notifications off: the account is forgotten as the owner (so nothing registers it again, also when the
 * subscription cannot be ended), the device is removed from the server, then the subscription ends. A subscription
 * of somebody else is not touched. Only a subscription that cannot be ended throws.
 */
export async function turnOff(api: Api, accountId: string, registration: ServiceWorkerRegistration): Promise<void> {
  stopUnderway();
  if (!endableFor(accountId)) {
    return;
  }
  forgetPushAccount();
  if (!(await removeDevice(api))) {
    return;
  }
  const subscription = await registration.pushManager.getSubscription();
  if (subscription !== null && !(await subscription.unsubscribe())) {
    throw new Error('The browser did not end the push subscription.');
  }
}

/**
 * At the start of the signed-in app: the account's own subscription is registered again, so that a subscription the
 * push service renewed reaches the server without opening the settings. A subscription of somebody else (or of
 * nobody) is ended instead, without a request. Asks for no permission and makes no subscription; a browser without one
 * asks the server nothing. One the user took the permission back from is removed. Never throws.
 */
export async function registerAtStart(api: Api, accountId: string): Promise<void> {
  try {
    if (!canPush()) {
      return;
    }
    const may = guardFor(accountId);
    const registration = await registrationNow();
    if (registration === null) {
      return;
    }
    const subscription = await ownSubscription(registration, accountId);
    if (subscription === null || !may()) {
      return;
    }
    if (permission() === 'denied') {
      stopUnderway();
      forgetPushAccount();
      if (await removeDevice(api)) {
        await subscription.unsubscribe().catch(() => false);
      }

      return;
    }
    if (permission() !== 'granted') {
      return;
    }
    // The key is asked for only when the browser says which key the subscription was made with.
    if ((subscription as Partial<PushSubscription>).options?.applicationServerKey) {
      const key = (await api.GET('/devices/web-push-key')).publicKey;
      if (key !== null) {
        await keepRegistered(api, registration, subscription, key, may);
      }

      return;
    }
    await register(api, subscription, false, may);
  } catch {
    // Not now, or overtaken by a logout: the settings and the next start try again.
  }
}

/**
 * Before a logout, while the token is still good: the account is forgotten as the owner, and when this browser has a
 * subscription, the device is removed from the server and the subscription ends, so that nobody gets the
 * notifications of who was here before. A subscription of somebody else is not touched, nor one whose removal was
 * refused because the token is somebody else's by now. In a browser without one, nothing about devices is asked.
 * Never throws: nothing here stops the logout.
 */
export async function leaveOnLogout(api: Api, accountId: string): Promise<void> {
  try {
    stopUnderway();
    if (!canPush() || !endableFor(accountId)) {
      return;
    }
    forgetPushAccount();
    const subscription = await (await registrationNow())?.pushManager.getSubscription();
    if (subscription === null || subscription === undefined) {
      return;
    }
    if (await removeDevice(api)) {
      await subscription.unsubscribe().catch(() => false);
    }
  } catch {
    // The logout goes on.
  }
}

/**
 * After the account was deleted: the server deleted its devices with it, so only the browser's subscription ends
 * (no request), unless it is somebody else's. Never throws.
 */
export async function endSubscription(accountId: string): Promise<void> {
  try {
    stopUnderway();
    if (!endableFor(accountId)) {
      return;
    }
    forgetPushAccount();
    if (!canPush()) {
      return;
    }
    const subscription = await (await registrationNow())?.pushManager.getSubscription();
    await subscription?.unsubscribe();
  } catch {
    // Nothing more to do: a push for a deleted account is never sent, and the next start ends a subscription of nobody.
  }
}
