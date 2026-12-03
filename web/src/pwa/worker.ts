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
  /** The version of the build, from the list of its files. */
  readonly version: string;
  /** The files of the build, relative to the scope. */
  readonly files: readonly string[];
  fetch(url: string): Promise<Response>;
  readonly caches: WorkerCaches;
}

/** Vite puts the files it makes (with a hash in the name) into this folder. */
const BUILD_ASSETS = 'assets/';

/** Fetches every file of this version and keeps them, or fails as a whole: a half app is never served. */
export async function install(world: WorkerWorld): Promise<void> {
  // Everything is fetched before anything is kept, so a failed install leaves no files of its own behind.
  const fetched = await Promise.all(
    world.files.map(async (file) => {
      const url = new URL(file, world.scope).href;
      const response = await world.fetch(url);
      if (!response.ok || response.redirected) {
        throw new Error(`The file ${file} could not be fetched (${String(response.status)})`);
      }
      if (file === SHELL_FILE && !(await isPageOfThisVersion(response, world))) {
        // The server has a newer (or a broken) index.html already; this version would not work offline.
        throw new Error(`The ${SHELL_FILE} of the server does not belong to this version`);
      }

      return { url, response };
    }),
  );
  const name = cacheNameOf(world.version);
  for (const { url, response } of fetched) {
    await world.caches.put(name, url, response);
  }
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
 * A page: the app's index.html, never the address of the page (a mail link has a token in it; it is neither
 * sent anywhere new nor used as a key). With a connection the network's index.html is shown and, when it is a
 * good page of this version, kept; without one, or when the server answers badly, the kept one is shown.
 */
async function answerPage(world: WorkerWorld): Promise<Response> {
  const name = cacheNameOf(world.version);
  const url = new URL(SHELL_FILE, world.scope).href;
  let fresh: Response;
  try {
    fresh = await world.fetch(url);
  } catch (error) {
    const kept = await world.caches.match(name, url);
    if (kept !== undefined) {
      return kept;
    }
    // Nothing kept either: the page fails just as it would without a worker.
    throw error;
  }
  if (await isPageOfThisVersion(fresh, world)) {
    await world.caches.put(name, url, fresh.clone());

    return fresh;
  }
  const kept = await world.caches.match(name, url);

  return kept ?? unredirected(fresh);
}

/** A file of this version: from the cache, and from the network only if the cache lost it. */
async function answerFile(url: string, world: WorkerWorld): Promise<Response> {
  const kept = await world.caches.match(cacheNameOf(world.version), url);

  return kept ?? world.fetch(url);
}

/**
 * Whether an answer may be kept as this version's index.html: a success, not redirected (a portal of a hotel
 * network), HTML, and naming only the built files this version has. An index.html of a newer build names
 * files that are not in this version's cache; kept, it would leave the app blank at the next start without
 * a connection.
 */
async function isPageOfThisVersion(response: Response, world: WorkerWorld): Promise<boolean> {
  if (!response.ok || response.redirected || !(response.headers.get('Content-Type') ?? '').includes('text/html')) {
    return false;
  }
  const html = await response.clone().text();
  for (const found of html.matchAll(/<(?:script|link)\b[^>]*?\b(?:src|href)="([^"]+)"/gi)) {
    const reference = found[1];
    if (reference === undefined) {
      continue;
    }
    const path = pathInScope(new URL(reference, new URL(SHELL_FILE, world.scope)), world.scope);
    if (path !== null && path.startsWith(BUILD_ASSETS) && !world.files.includes(path)) {
      return false;
    }
  }

  return true;
}

/**
 * The browser refuses a redirected answer to a navigation from a worker; a copy of it is an ordinary answer.
 * Used only when nothing is kept, so the user sees what the server said, as without a worker.
 */
function unredirected(response: Response): Response {
  if (!response.redirected) {
    return response;
  }

  return new Response(response.body, { status: response.status, statusText: response.statusText, headers: response.headers });
}
