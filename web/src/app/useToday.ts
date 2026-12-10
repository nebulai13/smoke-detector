import { useCallback, useEffect, useMemo, useReducer, useRef, useState } from 'react';

import type { components } from '@/api/schema';
import { NetworkError, WrongAccountError } from '@/core/api/errors';
import { startAutoSync } from '@/core/logging/autosync';
import type { Logbook, ProductType, Rejected } from '@/core/logging/logbook';

import { useServices } from './context';
import { addDays } from './dates';
import { isProblem } from './problems';

// The state of the dashboard (HLD §6.2 "Counting"): today's day and the progress from the server, the logs of this
// visit that the server has not counted yet, the outbox, the check-in, and who nudged the user today.
//
// A log counts at once (optimistic): it is added on top of the server's day until the server has it. When a sync
// has emptied the outbox, everything written before is in the server's count, and the day the sync answered with
// is shown. A sync that refused logs, or brought nothing about today, makes the dashboard be asked again (so does an
// outbox that another visit of the app emptied meanwhile). An answer
// of the dashboard does not replace a day that a newer answer (of a sync or a check-in) brought meanwhile, nor the
// answer of a dashboard asked after it.
//
// Only the dashboard says which day is the server's today. A day of a sync or a check-in is shown only when its date
// is that one: logs made before midnight and sent after it are answered with yesterday's day, which is not today's
// count. Before the first answer of the dashboard, the days of a sync are not shown at all.

export type Day = components['schemas']['Day'];
export type Progress = components['schemas']['Progress'];
export type DayEvent = components['schemas']['DayEvent'];
export type PublicUser = components['schemas']['PublicUser'];

/** A change of the count that the server's day does not hold yet. `written`: it is in the outbox (or gone from it). */
interface Unsettled {
  delta: number;
  written: boolean;
}

/** The log of this visit that "Undo" takes back. */
interface LastLog {
  key: string;
  id: string;
  count: number;
}

/** How often one sync goes round again while the outbox empties. */
const MAX_ROUNDS = 10;

export interface Today {
  /** Today as the server has it, with the count of this visit on top; `null` until known. */
  today: Day | null;
  progress: Progress | null;
  /** The dashboard could not be loaded (and was never loaded in this visit). */
  loadError: { error: unknown } | null;
  /** Items in the outbox. */
  pending: number;
  rejections: Rejected[];
  /** The earlier days (the two before today) that are open and not checked in. */
  openDays: Day[];
  /** Who nudged the user today, the first one first (FR-SOC-03); none once today is checked in. */
  nudgedBy: PublicUser[];
  canUndo: boolean;
  log: (productType: ProductType) => Promise<void>;
  undo: () => Promise<void>;
  dismiss: (id: string) => Promise<void>;
  /** Loads the dashboard and sends what waits ("Try again"). */
  retry: () => void;
  /** Sends what waits, then checks the day in. Throws NetworkError when something still waits. */
  checkIn: (date: string) => Promise<DayEvent[]>;
  /** Tries to send what waits; answers how many items still wait. */
  sendBeforeLogout: () => Promise<number>;
}

export function useToday(userId: string, onPlanRequired: () => void): Today {
  const { apiFor, logbookFor } = useServices();
  // Every request of this account's dashboard refuses to go out with somebody else's token.
  const api = useMemo(() => apiFor(userId), [apiFor, userId]);
  // Asked for each time, not kept: a logbook that could not be opened is tried again at the next use (the services
  // keep the one that opened).
  const openLogbook = useCallback(() => logbookFor(userId), [logbookFor, userId]);
  const [server, setServer] = useState<Day | null>(null);
  const [progress, setProgress] = useState<Progress | null>(null);
  const [loadError, setLoadError] = useState<{ error: unknown } | null>(null);
  const [pending, setPending] = useState(0);
  const [rejections, setRejections] = useState<Rejected[]>([]);
  const [earlier, setEarlier] = useState<Day[]>([]);
  const [nudges, setNudges] = useState<PublicUser[]>([]);
  const [lastLog, setLastLog] = useState<LastLog | null>(null);
  const unsettled = useRef(new Map<string, Unsettled>());
  const [, changed] = useReducer((version: number) => version + 1, 0);
  const serverDay = useRef<Day | null>(null);
  // Raised with every day taken from a sync or a check-in, so that a dashboard asked before does not replace it.
  const stamp = useRef(0);
  // The dashboards asked for, and the newest one whose day is shown: an answer of one asked before it is older.
  const dashboardsAsked = useRef(0);
  const dashboardShown = useRef(0);
  const loadedOnce = useRef(false);
  const alive = useRef(true);
  const syncing = useRef<Promise<void> | null>(null);
  // The one run that follows the run on its way, for whoever asks meanwhile: what they wrote may have missed it.
  const queued = useRef<Promise<void> | null>(null);
  const nextKey = useRef(0);
  const planRequired = useRef(onPlanRequired);
  planRequired.current = onPlanRequired;

  /** Shows a day of the server as today. Only one whose date is the server's today (see the rule at the top). */
  const showDay = useCallback((day: Day) => {
    serverDay.current = day;
    setServer(day);
  }, []);

  /** A day of a sync or a check-in, of the server's today: newer than a dashboard asked before. */
  const takeDay = useCallback(
    (day: Day) => {
      stamp.current += 1;
      showDay(day);
    },
    [showDay],
  );

  /** `since`: the stamp from which a day taken meanwhile is newer than this answer (default: when it is asked). */
  const loadDashboard = useCallback(async (since?: number) => {
    const at = since ?? stamp.current;
    dashboardsAsked.current += 1;
    const number = dashboardsAsked.current;
    try {
      const dashboard = await api.GET('/me/dashboard');
      if (!alive.current) {
        return;
      }
      loadedOnce.current = true;
      setLoadError(null);
      setProgress(dashboard.progress);
      if (stamp.current === at && number > dashboardShown.current) {
        dashboardShown.current = number;
        showDay(dashboard.today);
      }
    } catch (error) {
      if (!alive.current || error instanceof WrongAccountError) {
        // Another account's token: the account gate builds the signed-in area anew for it.
        return;
      }
      if (isProblem(error, 'plan_required')) {
        planRequired.current();
      } else if (!loadedOnce.current) {
        // Once the dashboard is shown, a reload that fails (in the background) changes nothing.
        setLoadError({ error });
      }
    }
  }, [api, showDay]);

  // The number of the newest question for the nudges: only its answer is shown.
  const nudgesAsked = useRef(0);

  /** Who nudged the user today. Silent on failure: a nudge is a hint, and the dashboard works without it. */
  const loadNudges = useCallback(async () => {
    nudgesAsked.current += 1;
    const number = nudgesAsked.current;
    try {
      const answer = await api.GET('/nudges');
      if (alive.current && number === nudgesAsked.current) {
        setNudges(answer.nudges.map((nudge) => nudge.user));
      }
    } catch {
      // What was shown stays; nothing is said.
    }
  }, [api]);

  const refreshRejections = useCallback(async (book: Logbook) => {
    const refused = await book.rejections();
    if (alive.current) {
      setRejections(refused);
      setLastLog((last) => (last !== null && refused.some((rejection) => rejection.id === last.id) ? null : last));
    }
  }, []);

  /** Sends the outbox, then shows what the server answered (see the rule at the top). One at a time. */
  const syncNow = useCallback((): Promise<void> => {
    const running = syncing.current;
    if (running !== null) {
      queued.current ??= running
        .catch(() => undefined)
        .then(() => {
          queued.current = null;

          return syncNow();
        });

      return queued.current;
    }
    const run = async (): Promise<void> => {
      const book = await openLogbook();
      // Items that wait now and are gone afterwards without this run sending them were sent by another visit of the
      // app (another tab, or the one before a reload): the server's day changed all the same.
      const before = await book.pending();
      let day: Day | undefined;
      let sent = false;
      let refused = false;
      let settled = false;
      try {
        for (let round = 1; ; round += 1) {
          if (!alive.current) {
            // The dashboard is gone (logged out, or another visit of the app took over): it sends nothing more.
            return;
          }
          const outcome = await book.sync();
          const done = outcome.accepted + outcome.rejected.length;
          sent ||= done > 0;
          refused ||= outcome.rejected.length > 0;
          // Only the day of the server's today, as the dashboard said it: not the last day of the answer, which may be
          // yesterday's. Without a dashboard answer yet, none (the dashboard asked after the sync brings it).
          const date = serverDay.current?.date;
          day = (date === undefined ? undefined : outcome.days.find((candidate) => candidate.date === date)) ?? day;
          // Written before the outbox is counted: if it is empty then, these are all in the server's count.
          const written = [...unsettled.current].filter(([, change]) => change.written).map(([key]) => key);
          const waiting = await book.pending();
          if (alive.current) {
            setPending(waiting);
          }
          // More than one batch, or a log that was corrected while its batch was on its way.
          if (outcome.status === 'synced' && waiting > 0 && done > 0 && round < MAX_ROUNDS) {
            continue;
          }
          if (outcome.status === 'synced' && waiting === 0) {
            settled = true;
            for (const key of written) {
              unsettled.current.delete(key);
            }
          }
          break;
        }
      } catch (error) {
        const waiting = await book.pending();
        if (alive.current) {
          setPending(waiting);
        }
        throw error;
      } finally {
        await refreshRejections(book);
        if (alive.current) {
          changed();
        }
      }
      if (!alive.current || !settled) {
        return;
      }
      // Asked again here: the dashboard may have said another today while the sync was on its way.
      if (day !== undefined && !refused && day.date === serverDay.current?.date) {
        takeDay(day);
      } else if (sent || before > 0) {
        await loadDashboard();
      }
    };
    const current = run().finally(() => {
      syncing.current = null;
    });
    syncing.current = current;

    return current;
  }, [openLogbook, loadDashboard, refreshRejections, takeDay]);

  const quietSync = useCallback(async () => {
    try {
      await syncNow();
    } catch {
      // The logs wait in the outbox, and "N logs waiting" says so: the next trigger tries again.
    }
  }, [syncNow]);

  useEffect(() => {
    alive.current = true;
    void loadDashboard();
    void loadNudges();
    void openLogbook().then(refreshRejections, () => undefined);
    const stop = startAutoSync({ sync: syncNow });
    // Another device may have logged meanwhile, or a friend nudged: coming back to the app loads both again.
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        void loadDashboard();
        void loadNudges();
      }
    };
    document.addEventListener('visibilitychange', onVisible);

    return () => {
      alive.current = false;
      stop();
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [openLogbook, loadDashboard, loadNudges, refreshRejections, syncNow]);

  const todayDate = server?.date;

  // A nudge belongs to the day it was asked for (FR-SOC-03: "check in today"). When the server's today becomes
  // another date, what was shown is dropped and asked for again; an answer still on its way is not shown (it may be
  // of the day before). If the new question fails, no nudge is shown rather than one of yesterday.
  // Dropped while rendering (React's way to adjust state to a changed value), so that no render shows the new day
  // with the old nudges; asked again in the effect below.
  const [nudgesDate, setNudgesDate] = useState<string | undefined>(undefined);
  if (todayDate !== undefined && todayDate !== nudgesDate) {
    setNudgesDate(todayDate);
    if (nudgesDate !== undefined) {
      setNudges([]);
    }
  }
  const nudgesAskedFor = useRef<string | undefined>(undefined);
  useEffect(() => {
    if (todayDate === undefined) {
      return;
    }
    const before = nudgesAskedFor.current;
    nudgesAskedFor.current = todayDate;
    if (before !== undefined && before !== todayDate) {
      void loadNudges();
    }
  }, [todayDate, loadNudges]);

  // The two days before the server's today, by the date string alone (never the device's clock). Silent on failure.
  useEffect(() => {
    if (todayDate === undefined) {
      return undefined;
    }
    let current = true;
    api.GET('/days', { params: { query: { from: addDays(todayDate, -2), to: addDays(todayDate, -1) } } }).then(
      (list) => {
        if (current) {
          setEarlier(list.days);
        }
      },
      () => undefined,
    );

    return () => {
      current = false;
    };
  }, [api, todayDate]);

  const log = useCallback(
    async (productType: ProductType) => {
      const key = `log-${String((nextKey.current += 1))}`;
      unsettled.current.set(key, { delta: 1, written: false });
      changed();
      const book = await openLogbook().catch((error: unknown) => {
        unsettled.current.delete(key);
        changed();
        throw error;
      });
      let entry;
      try {
        entry = await book.log({ productType });
      } catch (error) {
        unsettled.current.delete(key);
        changed();
        throw error;
      }
      const change = unsettled.current.get(key);
      if (change !== undefined) {
        change.written = true;
      }
      if (alive.current) {
        setLastLog({ key, id: entry.id, count: entry.count });
      }
      // "Waiting" is said once a sync could not send it, not in the moment before the first try.
      await quietSync();
    },
    [openLogbook, quietSync],
  );

  const undo = useCallback(async () => {
    const last = lastLog;
    if (last === null) {
      return;
    }
    setLastLog(null);
    // Not counted by the server yet: only this visit's +1 goes. Counted already: one less on top of its count.
    const key = unsettled.current.has(last.key) ? null : `undo-${last.key}`;
    if (key === null) {
      unsettled.current.delete(last.key);
    } else {
      unsettled.current.set(key, { delta: -last.count, written: false });
    }
    changed();
    const book = await openLogbook();
    await book.remove(last.id);
    const change = key === null ? undefined : unsettled.current.get(key);
    if (change !== undefined) {
      change.written = true;
    }
    if (alive.current) {
      setPending(await book.pending());
    }
    await quietSync();
  }, [lastLog, openLogbook, quietSync]);

  const dismiss = useCallback(
    async (id: string) => {
      const book = await openLogbook();
      await book.dismissRejection(id);
      await refreshRejections(book);
    },
    [openLogbook, refreshRejections],
  );

  const retry = useCallback(() => {
    setLoadError(null);
    // What waits goes first: the day its answer brings is not replaced by the dashboard asked after it.
    const since = stamp.current;
    void quietSync().then(() => loadDashboard(since));
  }, [loadDashboard, quietSync]);

  const checkIn = useCallback(
    async (date: string): Promise<DayEvent[]> => {
      // What waits first: the check-in confirms the count, which must hold every log (FR-LOG-04).
      await syncNow();
      const book = await openLogbook();
      if ((await book.pending()) > 0) {
        throw new NetworkError();
      }
      try {
        const result = await api.POST('/days/{date}/check-in', { params: { path: { date } } });
        if (alive.current) {
          setProgress(result.progress);
          if (serverDay.current?.date === result.day.date) {
            takeDay(result.day);
          }
          setEarlier((days) => days.map((day) => (day.date === result.day.date ? result.day : day)));
        }

        return result.events;
      } catch (error) {
        if (isProblem(error, 'day_finalized')) {
          // Final meanwhile: it cannot be checked in any more, so it is not "still open" either.
          if (alive.current) {
            setEarlier((days) => days.filter((day) => day.date !== date));
          }
          void loadDashboard();
        }
        throw error;
      }
    },
    [api, openLogbook, loadDashboard, syncNow, takeDay],
  );

  const sendBeforeLogout = useCallback(async () => {
    await quietSync();

    return (await openLogbook()).pending();
  }, [openLogbook, quietSync]);

  let delta = 0;
  for (const change of unsettled.current.values()) {
    delta += change.delta;
  }
  const today = server === null ? null : { ...server, count: Math.max(0, server.count + delta), remaining: Math.max(0, server.limit - server.count - delta) };

  return {
    today,
    progress,
    loadError,
    pending,
    rejections,
    openDays: earlier.filter((day) => day.status === 'provisional' && !day.checkedIn && day.date !== server?.date),
    // A nudge is about today's check-in: once the day shown is checked in, there is nothing to nudge about, whatever an
    // earlier answer said (the server's list is empty then too).
    nudgedBy: today === null || today.checkedIn ? [] : nudges,
    canUndo: lastLog !== null,
    log,
    undo,
    dismiss,
    retry,
    checkIn,
    sendBeforeLogout,
  };
}
