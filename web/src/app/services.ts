import { createApi, type Api } from '@/core/api/api';
import { createLogbook, logbookDatabaseName, openLogbookDatabase, type Logbook } from '@/core/logging/logbook';
import { createSession, type Session } from '@/core/session/session';

/** What the screens work with: the session and the typed API, sharing one session, and the logbook of each user. */
export interface Services {
  session: Session;
  api: Api;
  /**
   * The API for what belongs to one account (its dashboard, its days, its logbook): a request is not sent when the
   * session's token is somebody else's (`WrongAccountError`; HLD §6.2 "Another account in the same browser").
   */
  apiFor: (userId: string) => Api;
  /**
   * The logbook of the user on this device (HLD §6.1), opened once per user and kept open. Rejects with
   * LogbookUnavailable when the browser keeps no data (IndexedDB cannot be opened); the next call tries again.
   */
  logbookFor: (userId: string) => Promise<Logbook>;
}

/** The browser does not let the app keep data (a private window, blocked site data): no logbook. */
export class LogbookUnavailable extends Error {
  constructor(options?: { cause?: unknown }) {
    super('The logbook cannot be opened in this browser.', options);
    this.name = 'LogbookUnavailable';
  }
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
  const apis = new Map<string, Api>();
  const logbooks = new Map<string, Promise<Logbook>>();

  const apiFor = (userId: string): Api => {
    let bound = apis.get(userId);
    if (bound === undefined) {
      bound = createApi({ ...where, session, asUser: userId });
      apis.set(userId, bound);
    }

    return bound;
  };

  const logbookFor = (userId: string): Promise<Logbook> => {
    let logbook = logbooks.get(userId);
    if (logbook === undefined) {
      // `indexedDB.open` may throw at once (and `indexedDB` may be missing): a rejection all the same.
      logbook = Promise.resolve()
        .then(() => openLogbookDatabase(logbookDatabaseName(userId)))
        .catch((error: unknown) => {
          throw new LogbookUnavailable({ cause: error });
        })
        .then((database) => createLogbook({ api: apiFor(userId), database, ...(withoutWebLocks() ? { exclusive: oneAtATime } : {}) }));
      // A database that could not be opened is tried again next time.
      logbook.catch(() => logbooks.delete(userId));
      logbooks.set(userId, logbook);
    }

    return logbook;
  };

  return { session, api, apiFor, logbookFor };
}
