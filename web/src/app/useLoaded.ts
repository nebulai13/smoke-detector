import { useCallback, useEffect, useRef, useState } from 'react';

// Something a region of a screen loads by itself (the progress screen's badges and milestones, the settings of the
// settings screen): so that one that fails does not take the others away. Only the answer of the newest load is
// shown: an older one that arrives late does not replace it.

export interface Loaded<T> {
  /** `null` until the first load succeeds. */
  value: T | null;
  /** Why the last load failed; `null` after one that succeeded. */
  error: unknown;
  /** Loads it again ("Try again"). */
  load: () => Promise<void>;
}

/** Loads once when the screen opens, and again on `load`; `fetch` must not change between renders. */
export function useLoaded<T>(fetch: () => Promise<T>): Loaded<T> {
  const [value, setValue] = useState<T | null>(null);
  const [error, setError] = useState<unknown>(null);
  const newest = useRef(0);
  const started = useRef(false);

  const load = useCallback(async () => {
    newest.current += 1;
    const number = newest.current;
    try {
      const answer = await fetch();
      if (number === newest.current) {
        setValue(answer);
        setError(null);
      }
    } catch (failure) {
      if (number === newest.current) {
        setError(failure);
      }
    }
  }, [fetch]);

  useEffect(() => {
    // Once: a second effect of React's strict mode asks nothing again.
    if (!started.current) {
      started.current = true;
      void load();
    }
  }, [load]);

  return { value, error, load };
}
