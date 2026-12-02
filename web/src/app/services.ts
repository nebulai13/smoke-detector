import { createApi, type Api } from '@/core/api/api';
import { createLogbook, logbookDatabaseName, openLogbookDatabase, type Logbook } from '@/core/logging/logbook';
import { createSession, type Session } from '@/core/session/session';

/** What the screens work with: the session and the typed API, sharing one session, and the logbook of each user. */
export interface Services {
  session: Session;
  api: Api;
  /** The logbook of the user on this device (HLD §6.1), opened once per user and kept open. */
  logbookFor: (userId: string) => Promise<Logbook>;
}

export interface ServicesOptions {
  /** The API root. Default: `/api/v1` on the origin of the page (HLD AD-9). */
  baseUrl?: string;
}

/**
 * One sync at a time in this page, for a browser without Web Locks (the logbook uses them where they exist, across
 * tabs too): two logbooks of one user (a visit and the one after it, say) must not send the same outbox at once.
 */
let syncTail: Promise<unknown> = Promise.resolve();

function oneAtATime<T>(run: () => Promise<T>): Promise<T> {
  const result = syncTail.then(run, run);
  syncTail = result.catch(() => undefined);

  return result;
}

const withoutWebLocks = (): boolean => typeof navigator === 'undefined' || !('locks' in navigator);

export function createServices(options: ServicesOptions = {}): Services {
  const where = options.baseUrl === undefined ? {} : { baseUrl: options.baseUrl };
  const session = createSession(where);
  const api = createApi({ ...where, session });
  const logbooks = new Map<string, Promise<Logbook>>();

  const logbookFor = (userId: string): Promise<Logbook> => {
    let logbook = logbooks.get(userId);
    if (logbook === undefined) {
      logbook = openLogbookDatabase(logbookDatabaseName(userId)).then((database) => createLogbook({ api, database, ...(withoutWebLocks() ? { exclusive: oneAtATime } : {}) }));
      // A database that could not be opened is tried again next time.
      logbook.catch(() => logbooks.delete(userId));
      logbooks.set(userId, logbook);
    }

    return logbook;
  };

  return { session, api, logbookFor };
}
