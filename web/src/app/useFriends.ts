import { useCallback, useEffect, useRef, useState } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

// The state of the friends screen (HLD §6.2 "The friends screen"): the overview (`GET /friends`), the invite code
// (`GET /me/invite`) and the blocks (`GET /friends/blocked`), loaded together. Only the answer of the newest load is
// shown: an older one that arrives late does not replace it. The screen runs every load after the first in its one
// lane of requests, so that a change cannot come while a load is on its way (and throw its answer away).

type Schemas = components['schemas'];
export type Friend = Schemas['Friend'];
export type FriendOverview = Schemas['FriendOverview'];
export type FriendRequest = Schemas['FriendRequest'];
export type PublicUser = Schemas['PublicUser'];
export type Invite = Schemas['Invite'];
export type BlockedUser = Schemas['BlockedUserList']['blocked'][number];

export interface FriendLists {
  overview: FriendOverview;
  invite: Invite;
  blocked: BlockedUser[];
}

export interface FriendsState {
  /** `null` until the first load succeeds. */
  lists: FriendLists | null;
  /** Why the last load failed; `null` after one that succeeded. */
  loadError: unknown;
  /** Loads all three again. */
  load: () => Promise<void>;
  /** Changes the lists shown, after an answer that says what changed. */
  update: (change: (lists: FriendLists) => FriendLists) => void;
}

/** Friends by name, without regard to capitals (as the server sorts them). */
export const byName = (friends: Friend[]): Friend[] =>
  [...friends].sort((a, b) => a.user.displayName.localeCompare(b.user.displayName, undefined, { sensitivity: 'base' }));

/** The lists without anything about that user: no friendship, no request in either direction. */
export function without(lists: FriendLists, userId: string): FriendLists {
  const { friends, incoming, outgoing } = lists.overview;

  return {
    ...lists,
    overview: {
      friends: friends.filter((friend) => friend.user.userId !== userId),
      incoming: incoming.filter((request) => request.user.userId !== userId),
      outgoing: outgoing.filter((request) => request.user.userId !== userId),
    },
  };
}

export function useFriends(api: Api): FriendsState {
  const [lists, setLists] = useState<FriendLists | null>(null);
  const [loadError, setLoadError] = useState<unknown>(null);
  // The number of the newest load, and how many changes were made: a load's answer is shown only when it is the
  // newest and nothing was changed while it was on its way.
  const newest = useRef(0);
  const changes = useRef(0);
  const started = useRef(false);
  const shown = useRef(false);
  shown.current = lists !== null;

  const load = useCallback(async () => {
    newest.current += 1;
    const number = newest.current;
    const changesBefore = changes.current;
    try {
      const [overview, invite, blocked] = await Promise.all([api.GET('/friends'), api.GET('/me/invite'), api.GET('/friends/blocked')]);
      if (number === newest.current) {
        // A change made meanwhile is newer than this answer, which was asked before it: the answer is not shown.
        // But it did load: what failed before is not said any more.
        if (changesBefore === changes.current) {
          setLists({ overview, invite, blocked: blocked.blocked });
        }
        setLoadError(null);
      }
    } catch (error) {
      if (number === newest.current) {
        setLoadError(error);
      }
    }
  }, [api]);

  const update = useCallback((change: (before: FriendLists) => FriendLists) => {
    // A load that is on its way was asked before this change: its answer is not shown (and does not stay "failed").
    // Before the first answer there is nothing to change, and the first answer is still needed.
    if (shown.current) {
      changes.current += 1;
    }
    setLists((before) => (before === null ? before : change(before)));
  }, []);

  useEffect(() => {
    // Once: a second effect of React's strict mode asks nothing again.
    if (!started.current) {
      started.current = true;
      void load();
    }
  }, [load]);

  return { lists, loadError, load, update };
}
