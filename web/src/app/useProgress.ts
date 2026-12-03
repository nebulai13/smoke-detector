import { useCallback, useEffect } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

import { BADGE_KEYS, isKnownBadge, MILESTONE_KEYS, type BadgeKey } from './achievements';
import { NEW_FOR_MS, rememberShownBadges, shownBadges } from './shownBadges';
import { useLoaded, type Loaded } from './useLoaded';

export type { Loaded };

// The state of the progress screen (HLD §6.2 "The progress screen"): the user's badges (`GET /me/badges`) and health
// milestones (`GET /me/health-milestones`). The two are loaded each by itself, so that one that fails does not take
// the other away (`useLoaded`). Nothing is worked out here: what is earned and what is reached is the server's word.

type Schemas = components['schemas'];
export type HealthMilestone = Schemas['HealthMilestone'];

export interface BadgeState {
  /** When each badge this version knows was earned; a badge not in it is not earned yet. */
  earned: ReadonlyMap<BadgeKey, string>;
  /**
   * The badges to celebrate, in `BadgeKey` order: earned in the last 14 days and not shown to this account on this
   * device before.
   */
  fresh: readonly BadgeKey[];
}

/**
 * The badges of the user. A badge this version does not know is left out (and not counted).
 *
 * A badge is new when this device has not shown it to this account and it was awarded in the last 14 days. This is
 * the one place where the app reads the device's clock: a device that has shown nothing yet (a new browser, storage
 * that was cleared) must not celebrate badges of years ago, and the server has no word for "recent". A wrong clock
 * costs a celebration (or brings one back for a badge of a few weeks ago), nothing else.
 *
 * The new ones are remembered as shown only once they were on the screen (FR-GAME-06): after the render that put
 * this answer on it, not when it arrives. An answer that arrives after the user left the screen, or that was thrown
 * away for a newer one, was never shown, and the next visit celebrates them.
 */
export function useBadges(api: Api, userId: string): Loaded<BadgeState> {
  const fetch = useCallback(async (): Promise<BadgeState> => {
    const { badges } = await api.GET('/me/badges');
    const earned = new Map<BadgeKey, string>();
    for (const badge of badges) {
      // Checked as a string: the contract says a later server may send badges this version does not have.
      const key: string = badge.key;
      if (isKnownBadge(key)) {
        earned.set(key, badge.awardedAt);
      }
    }
    const shown = shownBadges(userId);
    const since = Date.now() - NEW_FOR_MS;
    const fresh = BADGE_KEYS.filter((key) => {
      const awardedAt = earned.get(key);

      return awardedAt !== undefined && !shown.has(key) && Date.parse(awardedAt) > since;
    });

    return { earned, fresh };
  }, [api, userId]);
  const loaded = useLoaded(fetch);
  const { value } = loaded;

  useEffect(() => {
    // Runs after the render that showed this answer: only now has the user had a chance to see it.
    if (value !== null) {
      rememberShownBadges(userId, value.fresh);
    }
  }, [value, userId]);

  return loaded;
}

export interface HealthState {
  /** The last logged session; `null` when there is nothing to count from (then there are no milestones). */
  since: string | null;
  vapingOnly: boolean;
  /** The milestones this version knows, in the order of `HealthMilestoneKey`. */
  milestones: HealthMilestone[];
}

/** Where the user stands on the health milestones, as the server worked it out. A milestone this version does not know is left out. */
export function useHealthMilestones(api: Api): Loaded<HealthState> {
  const fetch = useCallback(async (): Promise<HealthState> => {
    const health = await api.GET('/me/health-milestones');
    // In the contract's order, whatever order they come in; a key not in `MILESTONE_KEYS` is never picked.
    const milestones = MILESTONE_KEYS.flatMap((key) => health.milestones.filter((milestone) => milestone.key === key).slice(0, 1));

    return { since: health.since, vapingOnly: health.vapingOnly, milestones };
  }, [api]);

  return useLoaded(fetch);
}
