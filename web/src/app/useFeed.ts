import { useCallback, useEffect, useRef, useState } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

// The state of the feed screen (HLD §6.2 "The feed screen"): the entries of `GET /feed`, as the server sends them
// (newest first). Only the answer of the newest load is shown: an older one that arrives late does not replace it.
// The screen runs every load after the first in its one lane of requests, so that a reaction cannot come while a
// load is on its way (and throw its answer away).

type Schemas = components['schemas'];
export type FeedEntry = Schemas['FeedEntry'];
export type ReactionKey = Schemas['ReactionKey'];

export interface FeedState {
  /** `null` until the first load succeeds. */
  entries: FeedEntry[] | null;
  /** Why the last load failed; `null` after one that succeeded. */
  loadError: unknown;
  /** Loads the feed again. */
  load: () => Promise<void>;
  /** Changes the entries shown, after an answer that says what changed. */
  update: (change: (entries: FeedEntry[]) => FeedEntry[]) => void;
}

export function useFeed(api: Api): FeedState {
  const [entries, setEntries] = useState<FeedEntry[] | null>(null);
  const [loadError, setLoadError] = useState<unknown>(null);
  // The number of the newest load, and how many changes were made: a load's answer is shown only when it is the
  // newest and nothing was changed while it was on its way.
  const newest = useRef(0);
  const changes = useRef(0);
  const started = useRef(false);
  const shown = useRef(false);
  shown.current = entries !== null;

  const load = useCallback(async () => {
    newest.current += 1;
    const number = newest.current;
    const changesBefore = changes.current;
    try {
      const feed = await api.GET('/feed');
      if (number === newest.current) {
        // A change made meanwhile is newer than this answer, which was asked before it: the answer is not shown.
        // But it did load: what failed before is not said any more.
        if (changesBefore === changes.current) {
          setEntries(feed.entries);
        }
        setLoadError(null);
      }
    } catch (error) {
      if (number === newest.current) {
        setLoadError(error);
      }
    }
  }, [api]);

  const update = useCallback((change: (before: FeedEntry[]) => FeedEntry[]) => {
    // A load that is on its way was asked before this change: its answer is not shown (and does not stay "failed").
    if (shown.current) {
      changes.current += 1;
    }
    setEntries((before) => (before === null ? before : change(before)));
  }, []);

  useEffect(() => {
    // Once: a second effect of React's strict mode asks nothing again.
    if (!started.current) {
      started.current = true;
      void load();
    }
  }, [load]);

  return { entries, loadError, load, update };
}
