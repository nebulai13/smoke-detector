import { isKnownBadge, type BadgeKey } from './achievements';

// Which badges this account was shown on this device (FR-GAME-06: a badge is celebrated once). Kept like the last
// product (`products.ts`): one `localStorage` entry per account, so that on a shared computer one account's badges
// are never taken for the next one's. A few keys of one account need no database of their own (the logbook's).
//
// Without storage (a private window, blocked site data) nothing is remembered and every visit celebrates again,
// which is better than never celebrating. A key that is gone from the contract is dropped when read.

const keyFor = (userId: string): string => `smoke-detector.shown-badges.${userId}`;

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
  try {
    localStorage.setItem(keyFor(userId), JSON.stringify([...new Set([...shownBadges(userId), ...badges])]));
  } catch {
    // Not remembered: the next visit celebrates them again.
  }
}
