// Which requests the service worker answers, and how (HLD §6.3). Pure functions, so the rules can be tested
// without a browser; worker.ts acts on them and sw/sw.ts connects them to the browser.

/** Every cache of this app starts with this, so that activating removes only caches of this app. */
export const CACHE_PREFIX = 'smoke-detector-app-';

/** The page of the app. A navigation to a page of the app is answered with it: the app finds its screen from the address. */
export const SHELL_FILE = 'index.html';

/** Vite puts the files it makes into this folder, each with a hash of its content in its name. */
export const BUILD_ASSETS = 'assets/';

/** The requests below this folder of the scope belong to the server's API and are never touched. */
const API_FOLDER = 'api';

/** What the worker needs to know of a request (a `Request` has all of it). */
export interface AskedFor {
  readonly method: string;
  readonly url: string;
  readonly mode: RequestMode;
}

/**
 * - `shell`: a page of the app, answered with `index.html` (from the network when there is a connection).
 * - `file`: a file of this version of the app, answered from the cache.
 * - `earlier`: a built file (below `assets/`) this version does not have: one of the version before, asked for by
 *   a page that still runs or is still loading it. Answered from what was kept of earlier versions, if anything.
 * - `network`: left to the browser, as if there were no worker.
 */
export type Route = 'shell' | 'file' | 'earlier' | 'network';

export function cacheNameOf(version: string): string {
  return `${CACHE_PREFIX}${version}`;
}

/** The path of an address relative to the scope (without query), or null when it lies outside the scope. */
export function pathInScope(url: URL, scope: string): string | null {
  const base = new URL(scope);
  if (url.origin !== base.origin || !url.pathname.startsWith(base.pathname)) {
    return null;
  }

  return url.pathname.slice(base.pathname.length);
}

/** Whether the last segment of a path has a file ending ("robots.txt"); a dot in a folder ("v1.2/") does not count. */
function namesAFile(path: string): boolean {
  const last = path.slice(path.lastIndexOf('/') + 1);

  return /\.[a-z0-9]+$/i.test(last);
}

export function routeOf(request: AskedFor, scope: string, files: readonly string[]): Route {
  // Only reading is answered from the device; a form that is sent, or a change, always goes to the server.
  if (request.method !== 'GET') {
    return 'network';
  }
  const url = new URL(request.url);
  const path = pathInScope(url, scope);
  // Other sites, and the API: personal data is never answered or kept by the worker (NFR-03).
  if (path === null || path === API_FOLDER || path.startsWith(`${API_FOLDER}/`)) {
    return 'network';
  }
  // A file of the app opened in a tab (an icon, say) is that file; any other page is the app, except an
  // address that names a file the app does not have (sw.js, robots.txt, a download of the server): answered
  // with the app, it would be a blank screen of the router instead of the file or the server's 404.
  if (request.mode === 'navigate' && (path === SHELL_FILE || !files.includes(path))) {
    return path !== SHELL_FILE && namesAFile(path) ? 'network' : 'shell';
  }
  // The build never asks for its files with a query; such an address is not one of the kept files.
  if (url.search === '' && files.includes(path)) {
    return 'file';
  }
  // A built file of another version: the version before took over a page that still runs it, and the server
  // may no longer have it. Never a page: a navigation is answered by this version or the network.
  if (url.search === '' && request.mode !== 'navigate' && path.startsWith(BUILD_ASSETS) && !files.includes(path)) {
    return 'earlier';
  }

  // Anything else this version does not have (the worker itself, an old icon): the browser asks the server.
  return 'network';
}
