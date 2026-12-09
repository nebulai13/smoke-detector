import { useCallback } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

import { useLoaded, type Loaded } from './useLoaded';

// The state of the settings screen that is loaded (HLD §6.2 "The settings screen"): what friends see
// (`GET /me/settings`) and the notifications (`GET /me/notification-settings`), each by itself, so that one that
// cannot be loaded does not take the other away. The profile needs no load: it is the account (`useAccount()`).

type Schemas = components['schemas'];
export type Settings = Schemas['Settings'];
export type MilestoneSharing = Schemas['MilestoneSharing'];
export type NotificationSettings = Schemas['NotificationSettings'];

/** The choices of `MilestoneSharing` this version has words for, in the order the screen offers them. */
export const MILESTONE_SHARING: readonly MilestoneSharing[] = ['from_two_weeks', 'private', 'all'];

/**
 * The sharing value as this version knows it, or `null` for one it does not know (a later server may have more).
 * Nothing is guessed: a wrong guess would be saved with the next "Save" and change what friends see.
 */
export function knownSharing(value: string): MilestoneSharing | null {
  return MILESTONE_SHARING.find((known) => known === value) ?? null;
}

export function useFriendSettings(api: Api): Loaded<Settings> {
  const fetch = useCallback(() => api.GET('/me/settings'), [api]);

  return useLoaded(fetch);
}

export function useNotificationSettings(api: Api): Loaded<NotificationSettings> {
  const fetch = useCallback(() => api.GET('/me/notification-settings'), [api]);

  return useLoaded(fetch);
}
