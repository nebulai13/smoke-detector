// What the service worker does (HLD §6.3), with the browser's caches and network passed in, so that it runs
// under Vitest. sw/sw.ts is the thin glue that calls these with the real ones.

import { BUILD_ASSETS, CACHE_PREFIX, SHELL_FILE, cacheNameOf, pathInScope, routeOf, type AskedFor } from './strategy';

/** The part of the browser's `CacheStorage` the worker uses, by cache name and address. */
export interface WorkerCaches {
  keys(): Promise<string[]>;
  delete(name: string): Promise<boolean>;
  match(name: string, url: string): Promise<Response | undefined>;
  put(name: string, url: string, response: Response): Promise<void>;
}

/**
 * What the worker remembers between requests while it runs. The glue makes one when the worker script starts
 * and passes the same one to every event; the browser stops an idle worker and starts it anew later, which
 * forgets it.
 */
export interface WorkerMemory {
  /** The fill of a thrown-away cache that is running now: every page that finds the cache empty shares it. */
  filling: Promise<void> | null;
  /**
   * A fill failed (a file the server no longer has, a full storage): not tried again at every page until the
   * worker starts anew. Each try fetches the whole app, which on a bad deploy or a full device would happen at
   * every navigation and fail every time.
   */
  fillFailed: boolean;
}

export function newMemory(): WorkerMemory {
  return { filling: null, fillFailed: false };
}

export interface WorkerWorld {
  /** The scope of the registration, ending in "/" (the folder of the app). */
  readonly scope: string;
  /** The version of the build, from its files and the worker's code (build.ts, `versionOf`). */
  readonly version: string;
  /** The files of the build, relative to the scope. */
  readonly files: readonly string[];
  fetch(url: string): Promise<Response>;
  readonly caches: WorkerCaches;
  readonly memory: WorkerMemory;
  /**
   * Work that is a favour to the next start (keeping the page, filling the cache again) and must not hold
   * back the answer: the worker's glue hands it to `event.waitUntil`. Without it, the work is awaited.
   */
  readonly later?: (work: Promise<void>) => void;
}

/**
 * Fetches every file of this version and keeps them, or fails: the browser then throws this version away and
 * the version before it stays in charge. Every answer is checked (see `fill`).
 */
export async function install(world: WorkerWorld): Promise<void> {
  await fill(world, null, world.files, true);
}

/**
 * Removes the caches of older versions of this app, except the one made last before this version's: this
 * version takes over at once, and a page that still runs or is still loading the version before may ask for one
 * of its built files after the server has moved on (answered by `answerEarlier`). One generation is kept; the
 * one before it goes at the next activation. Caches of anybody else are left alone.
 *
 * The browser lists caches in the order they were made. A cache of this app listed after this version's is
 * left alone too: it belongs to a newer version that is installing right now, and removing it would leave that
 * install with a half cache. Should it be a leftover, it is listed before the next version's cache and is dealt
 * with at the next activation.
 */
export async function activate(world: WorkerWorld): Promise<void> {
  const current = cacheNameOf(world.version);
  const names = await world.caches.keys();
  const at = names.indexOf(current);
  const before = (at === -1 ? names : names.slice(0, at)).filter((name) => name.startsWith(CACHE_PREFIX) && name !== current);
  await Promise.all(before.slice(0, -1).map((name) => world.caches.delete(name)));
}

/** The answer to a request, or null when the browser should handle it as if there were no worker. */
export async function answer(request: AskedFor, world: WorkerWorld): Promise<Response | null> {
  switch (routeOf(request, world.scope, world.files)) {
    case 'shell':
      return answerPage(world);
    case 'file':
      return answerFile(request.url, world);
    case 'earlier':
      return answerEarlier(request.url, world);
    case 'network':
      return null;
  }
}

/**
 * Fetches the files given (every file of the build unless told otherwise; the page possibly already fetched: `page`)
 * and keeps them, or fails.
 *
 * - An answer that is not a success, or was redirected, fails it.
 * - An HTML answer where a script, a style sheet, the manifest or an image belongs fails it: a server that
 *   answers every address with its page (a missing file) would otherwise be kept as a script.
 * - The page must be this build's page (`kindOfPage`): a maintenance page or a newer build's index.html would
 *   leave the app blank at the next start without a connection.
 *
 * Everything is fetched and checked before anything is kept, and the page is kept last: a page is never kept
 * without its files. When keeping fails half way (the storage is full):
 * - a cache that was being filled from nothing (`fromNothing`) is removed again, so no half version stays;
 * - a fill of only the missing files leaves the cache as it is: the files it held are this version's files,
 *   and so is any it got now, and its page (kept earlier, with those files) stays. Removing it would throw
 *   away a working offline app because one file could not be added.
 */
async function fill(world: WorkerWorld, page: Response | null, files: readonly string[], fromNothing: boolean): Promise<void> {
  const fetched = await Promise.all(
    files.map(async (file) => {
      const url = new URL(file, world.scope).href;
      const response = file === SHELL_FILE && page !== null ? page : await world.fetch(url);
      if (!response.ok || response.redirected) {
        throw new Error(`The file ${file} could not be fetched (${String(response.status)})`);
      }
      if (file === SHELL_FILE) {
        if ((await kindOfPage(response, world)) !== 'this build') {
          throw new Error(`The ${SHELL_FILE} of the server is not the page of this version`);
        }
      } else if (isHtml(response)) {
        throw new Error(`The server answered ${file} with a page`);
      }

      return { file, url, response };
    }),
  );
  const name = cacheNameOf(world.version);
  const inOrder = [...fetched.filter((one) => one.file !== SHELL_FILE), ...fetched.filter((one) => one.file === SHELL_FILE)];
  try {
    for (const { url, response } of inOrder) {
      await world.caches.put(name, url, response);
    }
  } catch (error) {
    if (fromNothing) {
      await world.caches.delete(name).catch(() => false);
    }
    throw error;
  }
}

/**
 * A page: the app's index.html, never the address of the page (a mail link has a token in it; it is neither
 * sent anywhere new nor used as a key).
 *
 * - Without a connection: the kept page; with nothing kept, the page fails as without a worker.
 * - This build's page from the network: shown. It replaces the kept one when every file of the build is kept too;
 *   when files are missing (the browser threw the cache away, it was never filled, or it lost single files), the
 *   missing ones are fetched and kept again with the page, never the page alone.
 * - The page of another build (it names built files this version does not have; a deploy happened, and the
 *   worker of that build has not taken over yet): the kept page, whose files are all on the device; with
 *   nothing kept, the network's.
 * - An error of the server: the kept page, or with nothing kept the server's answer.
 * - Any other success (a maintenance page, a portal of a hotel network): shown as without a worker, never kept.
 *
 * The cache is only ever a favour: a cache that cannot be read counts as empty, one that cannot be written
 * changes nothing for the answer.
 */
async function answerPage(world: WorkerWorld): Promise<Response> {
  const url = new URL(SHELL_FILE, world.scope).href;
  let fresh: Response;
  try {
    fresh = await world.fetch(url);
  } catch (error) {
    const kept = await keptPage(world, url);
    if (kept !== undefined) {
      return kept;
    }
    // Nothing kept either: the page fails just as it would without a worker.
    throw error;
  }
  const kind = await kindOfPage(fresh, world);
  if (kind === 'this build') {
    const copy = fresh.clone();
    await favour(world, renew(world, url, copy));

    return fresh;
  }
  if (kind === 'another build' || !fresh.ok) {
    const kept = await keptPage(world, url);
    if (kept !== undefined) {
      return kept;
    }
  }

  return unredirected(fresh);
}

/**
 * Keeps this build's page over the kept one when every other file of the build is kept as well. A kept page alone
 * does not prove that: the browser may have lost single files. Otherwise the cache is made whole: the files that are
 * missing (a cache that cannot be read misses all of them) are fetched and kept, the page last. One fill at a time,
 * shared by every page that finds the cache incomplete meanwhile, and none after a fill failed while this worker runs
 * (`WorkerMemory`). The page itself has been answered from the network already.
 */
async function renew(world: WorkerWorld, url: string, page: Response): Promise<void> {
  const missing = await missingFiles(world);
  if (missing.length === 0) {
    await world.caches.put(cacheNameOf(world.version), url, page);

    return;
  }
  const { memory } = world;
  if (memory.filling !== null) {
    await memory.filling;

    return;
  }
  if (memory.fillFailed) {
    return;
  }
  // Decided and recorded without waiting in between, so a second page cannot start a fill of its own.
  // The page goes with the missing files every time: the fresh page replaces the kept one.
  const missingWithPage = missing.includes(SHELL_FILE) ? missing : [...missing, SHELL_FILE];
  // Every file missing: the cache is filled from nothing, and a fill that fails half way removes it again.
  const fromNothing = missing.length === world.files.length;
  const filling = fill(world, page, missingWithPage, fromNothing).catch((error: unknown) => {
    memory.fillFailed = true;
    throw error;
  });
  memory.filling = filling;
  try {
    await filling;
  } finally {
    memory.filling = null;
  }
}

/** A file of this version: from the cache, and from the network if the cache lost it or cannot be read. */
async function answerFile(url: string, world: WorkerWorld): Promise<Response> {
  const kept = await world.caches.match(cacheNameOf(world.version), url).catch(() => undefined);

  return kept ?? world.fetch(url);
}

/**
 * A built file this version does not have, for a page that still runs or is still loading an earlier version:
 * from the kept caches of this app other than this version's, or null (the browser asks the network). Files
 * below `assets/` carry a hash of their content in their name, so a file kept under that name is that file,
 * whichever version kept it. A cache that cannot be read counts as empty.
 */
async function answerEarlier(url: string, world: WorkerWorld): Promise<Response | null> {
  const current = cacheNameOf(world.version);
  try {
    const names = (await world.caches.keys()).filter((name) => name.startsWith(CACHE_PREFIX) && name !== current);
    // The latest first: the version a running page was most likely loaded from.
    for (const name of names.reverse()) {
      const kept = await world.caches.match(name, url);
      if (kept !== undefined) {
        return kept;
      }
    }
  } catch {
    // Not readable: as if nothing were kept.
  }

  return null;
}

/** The files of the build the cache of this version does not hold; a file that cannot be read counts as missing. */
async function missingFiles(world: WorkerWorld): Promise<string[]> {
  const name = cacheNameOf(world.version);
  const kept = await Promise.all(
    world.files.map(async (file) => (await world.caches.match(name, new URL(file, world.scope).href).catch(() => undefined)) !== undefined),
  );

  return world.files.filter((_file, at) => kept[at] !== true);
}

function keptPage(world: WorkerWorld, url: string): Promise<Response | undefined> {
  return world.caches.match(cacheNameOf(world.version), url).catch(() => undefined);
}

/** Runs work whose failure must not reach the answer: handed to `later` when there is one, else awaited. */
async function favour(world: WorkerWorld, work: Promise<void>): Promise<void> {
  const quiet = work.catch(() => {
    // Not kept this time; the next page with a connection tries again (a whole fill only once while the
    // worker runs, see `renew`).
  });
  if (world.later === undefined) {
    await quiet;
  } else {
    world.later(quiet);
  }
}

function isHtml(response: Response): boolean {
  return (response.headers.get('Content-Type') ?? '').toLowerCase().includes('text/html');
}

/**
 * What an answer for index.html is:
 * - `this build`: a success, not redirected, HTML, that names at least one script of this version's list and
 *   no built file (below `assets/`) that is not in it. A positive check: a page that names nothing of the
 *   build (a maintenance page, a portal) is not this build's page.
 * - `another build`: an HTML success that names a built file this version does not have.
 * - `other`: anything else.
 */
async function kindOfPage(response: Response, world: WorkerWorld): Promise<'this build' | 'another build' | 'other'> {
  if (!response.ok || response.redirected || !isHtml(response)) {
    return 'other';
  }
  const html = await response.clone().text();
  const base = new URL(SHELL_FILE, world.scope);
  let namesOurScript = false;
  for (const found of html.matchAll(/<(script|link)\b[^>]*?\b(?:src|href)\s*=\s*["']([^"']+)["']/gi)) {
    const [, tag, reference] = found;
    if (reference === undefined) {
      continue;
    }
    let path: string | null;
    try {
      path = pathInScope(new URL(reference, base), world.scope);
    } catch {
      continue;
    }
    if (path === null || !path.startsWith(BUILD_ASSETS)) {
      continue;
    }
    if (!world.files.includes(path)) {
      return 'another build';
    }
    if (tag?.toLowerCase() === 'script' && path.endsWith('.js')) {
      namesOurScript = true;
    }
  }

  return namesOurScript ? 'this build' : 'other';
}

/**
 * The browser refuses a redirected answer to a navigation from a worker; a copy of it is an ordinary answer.
 * Used only for what the server said when nothing better is kept, so the user sees it as without a worker.
 */
function unredirected(response: Response): Response {
  if (!response.redirected) {
    return response;
  }

  return new Response(response.body, { status: response.status, statusText: response.statusText, headers: response.headers });
}
