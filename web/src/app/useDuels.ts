import { useCallback, useEffect, useRef, useState } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

// The state of the duels screen (HLD §6.2 "The duels screen"): the duels (`GET /duels`) and, for whom to challenge,
// the friends (`GET /friends`), loaded together. Only the answer of the newest load is shown: an older one that
// arrives late does not replace it. The screen runs every load after the first in its one lane of requests, so that
// a change cannot come while a load is on its way (and throw its answer away).

type Schemas = components['schemas'];
export type Duel = Schemas['Duel'];
export type DuelDetail = Schemas['DuelDetail'];
export type DuelDayLevel = Schemas['DuelDayLevel'];
export type DuelPeriod = Schemas['DuelPeriod'];
export type DuelSide = Schemas['DuelSide'];
export type PublicUser = Schemas['PublicUser'];

export interface DuelLists {
  /** As the server sends them: newest first. */
  duels: Duel[];
  /** The friends, by name: whom the user can challenge. */
  friends: PublicUser[];
}

export interface DuelsState {
  /** `null` until the first load succeeds. */
  lists: DuelLists | null;
  /** Why the last load failed; `null` after one that succeeded. */
  loadError: unknown;
  /** Loads both again. */
  load: () => Promise<void>;
  /** Changes the lists shown, after an answer that says what changed. */
  update: (change: (lists: DuelLists) => DuelLists) => void;
}

/** People by name, without regard to capitals (as the server sorts the friends). */
const byName = (people: PublicUser[]): PublicUser[] =>
  [...people].sort((a, b) => a.displayName.localeCompare(b.displayName, undefined, { sensitivity: 'base' }));

export function useDuels(api: Api): DuelsState {
  const [lists, setLists] = useState<DuelLists | null>(null);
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
      const [duels, overview] = await Promise.all([api.GET('/duels'), api.GET('/friends')]);
      if (number === newest.current) {
        // A change made meanwhile is newer than this answer, which was asked before it: the answer is not shown.
        // But it did load: what failed before is not said any more.
        if (changesBefore === changes.current) {
          setLists({ duels: duels.duels, friends: byName(overview.friends.map((friend) => friend.user)) });
        }
        setLoadError(null);
      }
    } catch (error) {
      if (number === newest.current) {
        setLoadError(error);
      }
    }
  }, [api]);

  const update = useCallback((change: (before: DuelLists) => DuelLists) => {
    // A load that is on its way was asked before this change: its answer is not shown (and does not stay "failed").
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
