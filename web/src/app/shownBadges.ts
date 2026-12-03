import { isKnownBadge, type BadgeKey } from './achievements';

// Which badges this account was shown on this device (FR-GAME-06: a badge is celebrated once). Kept like the last
// product (`products.ts`): one `localStorage` entry per account, so that on a shared computer one account's badges
// are never taken for the next one's. A few keys of one account need no database of their own (the logbook's).
// Logging out on the dashboard or the onboarding removes the entry (`forgetShownBadges`, through
// `forgetAccountOnDevice` in `deviceMemory.ts`): what this account earned is not left on the device. A session that
// ends by itself, or a logout in another tab, does not remove it (HLD §6.2, "Known limits").
//
// Without storage (a private window, blocked site data) nothing is remembered and every visit celebrates the badges
// of the last 14 days again, which is better than never celebrating. A key that is gone from the contract is
// dropped when read.

const keyFor = (userId: string): string => `smoke-detector.shown-badges.${userId}`;

/** How long after it was awarded a badge can still be new: a device that has shown nothing yet celebrates no old ones. */
export const NEW_FOR_MS = 14 * 24 * 60 * 60 * 1000;

/** The badges this account was shown on this device; none when nothing is stored or storage is not available. */
export function shownBadges(userId: string): Set<BadgeKey> {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(keyFor(userId)) ?? '[]');

    return new Set(Array.isArray(stored) ? stored.filter((key): key is BadgeKey => typeof key === 'string' && isKnownBadge(key)) : []);
  } catch {
    return new Set();
  }
}

/** Adds badges to those this account was shown on this device. */
export function rememberShownBadges(userId: string, badges: readonly BadgeKey[]): void {
  if (badges.length === 0) {
    return;
  }
  try {
    localStorage.setItem(keyFor(userId), JSON.stringify([...new Set([...shownBadges(userId), ...badges])]));
  } catch {
    // Not remembered: the next visit celebrates them again.
  }
}

/** Forgets which badges this account was shown on this device (at logout, through `forgetAccountOnDevice`). */
export function forgetShownBadges(userId: string): void {
  try {
    localStorage.removeItem(keyFor(userId));
  } catch {
    // Storage that cannot be reached holds nothing to remove.
  }
}
