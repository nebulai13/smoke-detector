// What the service worker does (HLD §6.3), with the browser's caches and network passed in, so that it runs
// under Vitest. sw/sw.ts is the thin glue that calls these with the real ones.

import { CACHE_PREFIX, SHELL_FILE, cacheNameOf, pathInScope, routeOf, type AskedFor } from './strategy';

/** The part of the browser's `CacheStorage` the worker uses, by cache name and address. */
export interface WorkerCaches {
  keys(): Promise<string[]>;
  delete(name: string): Promise<boolean>;
  match(name: string, url: string): Promise<Response | undefined>;
  put(name: string, url: string, response: Response): Promise<void>;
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
  /**
   * Work that is a favour to the next start (keeping the page, filling the cache again) and must not hold
   * back the answer: the worker's glue hands it to `event.waitUntil`. Without it, the work is awaited.
   */
  readonly later?: (work: Promise<void>) => void;
}

/** Vite puts the files it makes (with a hash in the name) into this folder. */
const BUILD_ASSETS = 'assets/';

/**
 * Fetches every file of this version and keeps them, or fails: the browser then throws this version away and
 * the version before it stays in charge. Every answer is checked (see `fill`).
 */
export async function install(world: WorkerWorld): Promise<void> {
  await fill(world, null);
}

/** Removes the caches of older versions of this app. Caches of anybody else are left alone. */
export async function activate(world: WorkerWorld): Promise<void> {
  const current = cacheNameOf(world.version);
  const names = await world.caches.keys();
  await Promise.all(names.filter((name) => name.startsWith(CACHE_PREFIX) && name !== current).map((name) => world.caches.delete(name)));
}

/** The answer to a request, or null when the browser should handle it as if there were no worker. */
export async function answer(request: AskedFor, world: WorkerWorld): Promise<Response | null> {
  switch (routeOf(request, world.scope, world.files)) {
    case 'shell':
      return answerPage(world);
    case 'file':
      return answerFile(request.url, world);
    case 'network':
      return null;
  }
}

/**
 * Fetches every file of the list (the page possibly already fetched: `page`) and keeps them, or fails.
 *
 * - An answer that is not a success, or was redirected, fails it.
 * - An HTML answer where a script, a style sheet, the manifest or an image belongs fails it: a server that
 *   answers every address with its page (a missing file) would otherwise be kept as a script.
 * - The page must be this build's page (`kindOfPage`): a maintenance page or a newer build's index.html would
 *   leave the app blank at the next start without a connection.
 *
 * Everything is fetched and checked before anything is kept, and the page is kept last: a page is never kept
 * without its files. When keeping fails half way (the storage is full), what was kept of this version is
 * removed again.
 */
async function fill(world: WorkerWorld, page: Response | null): Promise<void> {
  const fetched = await Promise.all(
    world.files.map(async (file) => {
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
    await world.caches.delete(name).catch(() => false);
    throw error;
  }
}

/**
 * A page: the app's index.html, never the address of the page (a mail link has a token in it; it is neither
 * sent anywhere new nor used as a key).
 *
 * - Without a connection: the kept page; with nothing kept, the page fails as without a worker.
 * - This build's page from the network: shown. It replaces the kept one; when none is kept (the browser threw
 *   the cache away, or it was never filled), the whole version is fetched and kept again, never the page alone.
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

/** Keeps this build's page over the kept one, or, when none is kept, fills the whole cache again. */
async function renew(world: WorkerWorld, url: string, page: Response): Promise<void> {
  if ((await keptPage(world, url)) === undefined) {
    await fill(world, page);
  } else {
    await world.caches.put(cacheNameOf(world.version), url, page);
  }
}

/** A file of this version: from the cache, and from the network if the cache lost it or cannot be read. */
async function answerFile(url: string, world: WorkerWorld): Promise<Response> {
  const kept = await world.caches.match(cacheNameOf(world.version), url).catch(() => undefined);

  return kept ?? world.fetch(url);
}

function keptPage(world: WorkerWorld, url: string): Promise<Response | undefined> {
  return world.caches.match(cacheNameOf(world.version), url).catch(() => undefined);
}

/** Runs work whose failure must not reach the answer: handed to `later` when there is one, else awaited. */
async function favour(world: WorkerWorld, work: Promise<void>): Promise<void> {
  const quiet = work.catch(() => {
    // Not kept this time; the next page with a connection tries again.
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
