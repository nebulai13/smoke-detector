import { leaveOnLogout } from '@/core/push/webPush';

import { forgetProduct } from './products';
import type { Services } from './services';
import { forgetShownBadges } from './shownBadges';

// Everything the app keeps per account on the device (NFR-03): in `localStorage` the product logged last
// (`products.ts`) and the badges shown (`shownBadges.ts`), and in IndexedDB the logbook. One function forgets the keys,
// so that a new key of an account is added here once and every logout forgets it; `logOutHere` is the one way a
// logout started in this tab (the dashboard, the onboarding) empties the logbook too. Deleting the account
// (`screens/settings/DeleteSection.tsx`) forgets the keys here as well and deletes the logbook's database.
//
// A session that ends by itself (a refused renewal) or a logout in another tab does not run it, so then the keys stay
// until the next logout of that account here (HLD §6.2, "Known limits"). The session module is deliberately not
// changed for it.
//
// The device id of Web Push (`smoke-detector.device-id`, `core/push/webPush.ts`) is not the account's: it names this
// installation of the app, so neither function here removes it. A logout removes the device from the server instead
// (`logOutHere`), and the next account that turns notifications on registers the same id for itself. Whose choice
// the subscription is (`smoke-detector.push-account`) is not forgotten here either: `core/push/webPush.ts` alone
// writes and removes it (at a logout in `leaveOnLogout`, at turning off, at a deletion in `endSubscription`, and
// whenever it ends the subscription).

/** Forgets what this device keeps in `localStorage` for this account. Never throws. */
export function forgetAccountOnDevice(userId: string): void {
  forgetProduct(userId);
  forgetShownBadges(userId);
}

/**
 * Logs out in this tab. First, while the token is still good: when this browser has a push subscription, the device
 * is removed from the server and the subscription ends (FR-NOTIF-01; nobody gets the notifications of who was here
 * before); a browser without one asks nothing about devices, and a failure there never stops the logout. Then it
 * empties the account's logbook (nothing of it waits on the device), forgets its keys and ends the session. A logbook
 * that cannot be opened (a browser that keeps no data) holds nothing to empty: it does not stop the logout.
 */
export async function logOutHere(services: Pick<Services, 'session' | 'logbookFor' | 'apiFor'>, userId: string): Promise<void> {
  await leaveOnLogout(services.apiFor(userId), userId);
  try {
    await (await services.logbookFor(userId)).clear();
  } catch {
    // Nothing to empty, or it cannot be emptied: the logout goes on.
  }
  forgetAccountOnDevice(userId);
  await services.session.logOut();
}
