import { useCallback, useEffect, useRef, useState } from 'react';

import type { components } from '@/api/schema';
import type { Api } from '@/core/api/api';

import type { PeriodType } from './periods';
import { isProblem } from './problems';

// The state of the leagues screen (HLD §6.2 "The leagues screen"): one league at a time, the one asked for last.
// `GET /leagues?type=…&period=…` for a league of a period (`current` or the key of a period), `GET /leagues/xp` for
// the XP of the week. Only the answer to the newest question is shown: an older one that arrives late is thrown
// away. `league_not_found` (a period that has not begun for the user) is an answer, not a failure.

type Schemas = components['schemas'];
export type League = Schemas['League'];
export type LeagueEntry = Schemas['LeagueEntry'];
export type LeagueAward = Schemas['LeagueAward'];
export type XpLeague = Schemas['XpLeague'];
export type XpEntry = XpLeague['entries'][number];

/** What is asked for: a league of a period type, `current` or a period by its key, or the XP of the week. */
export type LeagueView = { kind: PeriodType; period: string } | { kind: 'xp' };

export type LeagueAnswer = { kind: 'league'; league: League } | { kind: 'xp'; xp: XpLeague } | { kind: 'notFound' };

export interface LeagueState {
  /** What was asked for last: the pressed button follows it at once. */
  view: LeagueView;
  /** The answer to it; `null` while it is on its way, or when it failed. */
  answer: LeagueAnswer | null;
  /** Why it failed; `null` otherwise. */
  loadError: unknown;
  /** Asks for another league (or the same again). */
  show: (view: LeagueView) => void;
  /** Asks for the one shown last again. */
  retry: () => void;
}

export const FIRST_VIEW: LeagueView = { kind: 'week', period: 'current' };

export function useLeague(api: Api): LeagueState {
  const [view, setView] = useState<LeagueView>(FIRST_VIEW);
  const [answer, setAnswer] = useState<LeagueAnswer | null>(null);
  const [loadError, setLoadError] = useState<unknown>(null);
  const newest = useRef(0);
  const current = useRef<LeagueView>(FIRST_VIEW);
  const started = useRef(false);

  const show = useCallback(
    (next: LeagueView) => {
      newest.current += 1;
      const number = newest.current;
      current.current = next;
      setView(next);
      setAnswer(null);
      setLoadError(null);

      const request: Promise<LeagueAnswer> =
        next.kind === 'xp'
          ? api.GET('/leagues/xp').then((xp) => ({ kind: 'xp', xp }))
          : api
              .GET('/leagues', { params: { query: { type: next.kind, period: next.period } } })
              .then((league): LeagueAnswer => ({ kind: 'league', league }))
              .catch((error: unknown): LeagueAnswer => {
                if (isProblem(error, 'league_not_found')) {
                  return { kind: 'notFound' };
                }
                throw error;
              });

      request.then(
        (result) => {
          if (number === newest.current) {
            setAnswer(result);
          }
        },
        (error: unknown) => {
          if (number === newest.current) {
            setLoadError(error);
          }
        },
      );
    },
    [api],
  );

  const retry = useCallback(() => {
    show(current.current);
  }, [show]);

  useEffect(() => {
    // Once: a second effect of React's strict mode asks nothing again.
    if (!started.current) {
      started.current = true;
      show(FIRST_VIEW);
    }
  }, [show]);

  return { view, answer, loadError, show, retry };
}
