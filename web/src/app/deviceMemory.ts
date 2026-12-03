import { forgetProduct } from './products';
import { forgetShownBadges } from './shownBadges';

// Everything the app keeps per account in `localStorage` (NFR-03): the product logged last (`products.ts`) and the
// badges shown (`shownBadges.ts`). One function forgets all of it, so that a new key of an account is added here once
// and every logout forgets it; the logbook (IndexedDB) is emptied by the dashboard itself.
//
// It runs where a logout starts in this tab: the dashboard and the onboarding. A session that ends by itself (a
// refused renewal) or a logout in another tab does not run it, so then the keys stay until the next logout of that
// account here (HLD §6.2, "Known limits"). The session module is deliberately not changed for it.

/** Forgets what this device keeps in `localStorage` for this account. Never throws. */
export function forgetAccountOnDevice(userId: string): void {
  forgetProduct(userId);
  forgetShownBadges(userId);
}
