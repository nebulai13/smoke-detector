import { createApi, type Api } from '@/core/api/api';
import { deleteDB } from 'idb';

import { createLogbook, logbookDatabaseName, openLogbookDatabase, type Logbook, type LogbookDatabase } from '@/core/logging/logbook';
import { createSession, type Session } from '@/core/session/session';

import { forgetWhenSignedOut } from './lastAccount';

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
   * LogbookUnavailable when the browser keeps no data (IndexedDB cannot be opened); the next call tries again. A
   * connection that let itself go (another tab deletes or upgrades the database) is forgotten: the next call opens a
   * fresh one. For an account whose logbook was removed in this page, it rejects with LogbookUnavailable and opens
   * nothing: the deleted account's database is not made again.
   */
  logbookFor: (userId: string) => Promise<Logbook>;
  /**
   * Removes the logbook of the user from this device (its account was deleted, FR-ACC-08): from then on nothing in this
   * page opens it again; empties and closes the one this page has open, then deletes its database. Connections of
   * other tabs of this app close themselves when asked (`openLogbookDatabase`). Resolves when the database is gone;
   * while a connection that does not close itself (a tab with an older version of the app) still holds it, the
   * deletion waits, and is given up by the browser if this page goes first. Rejects when the database cannot be
   * deleted.
   */
  removeLogbook: (userId: string) => Promise<void>;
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
  // The one place that forgets the account last signed in here: every end of the session (`lastAccount.ts`).
  forgetWhenSignedOut(session);
  const api = createApi({ ...where, session });
  const apis = new Map<string, Api>();
  const logbooks = new Map<string, Promise<Logbook>>();
  // The databases behind the logbooks, to close them before a database is deleted.
  const databases = new Map<string, LogbookDatabase>();
  // The accounts whose logbook was removed in this page (their account was deleted): never opened again.
  const removed = new Set<string>();

  const apiFor = (userId: string): Api => {
    let bound = apis.get(userId);
    if (bound === undefined) {
      bound = createApi({ ...where, session, asUser: userId });
      apis.set(userId, bound);
    }

    return bound;
  };


  const logbookFor = (userId: string): Promise<Logbook> => {
    if (removed.has(userId)) {
      return Promise.reject(new LogbookUnavailable());
    }
    let logbook = logbooks.get(userId);
    if (logbook === undefined) {
      const opening: Promise<Logbook> = Promise.resolve()
        // `indexedDB.open` may throw at once (and `indexedDB` may be missing): a rejection all the same.
        .then(async () => {
          const database = await openLogbookDatabase(logbookDatabaseName(userId), {
            // Let go for another tab: forgotten, so that the next call opens a fresh connection, not this closed one.
            onLetGo: () => {
              if (logbooks.get(userId) === opening) {
                logbooks.delete(userId);
              }
              if (databases.get(userId) === database) {
                databases.delete(userId);
              }
            },
          });
          databases.set(userId, database);

          return database;
        })
        .catch((error: unknown) => {
          throw new LogbookUnavailable({ cause: error });
        })
        .then((database) => createLogbook({ api: apiFor(userId), database, ...(withoutWebLocks() ? { exclusive: oneAtATime } : {}) }));
      // A database that could not be opened is tried again next time.
      opening.catch(() => {
        if (logbooks.get(userId) === opening) {
          logbooks.delete(userId);
        }
      });
      logbooks.set(userId, opening);
      logbook = opening;
    }

    return logbook;
  };

  const removeLogbook = async (userId: string): Promise<void> => {
    // First, before anything is awaited: from now on nothing in this page opens this database again.
    removed.add(userId);
    const open = logbooks.get(userId);
    logbooks.delete(userId);
    if (open !== undefined) {
      // Emptied first: should the deletion have to wait for another tab, nothing of the account waits here meanwhile.
      await open.then((logbook) => logbook.clear()).catch(() => undefined);
    }
    databases.get(userId)?.close();
    databases.delete(userId);
    await deleteDB(logbookDatabaseName(userId));
  };

  return { session, api, apiFor, logbookFor, removeLogbook };
}
