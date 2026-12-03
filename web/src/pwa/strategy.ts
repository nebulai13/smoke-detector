// Which requests the service worker answers, and how (HLD §6.3). Pure functions, so the rules can be tested
// without a browser; worker.ts acts on them and sw/sw.ts connects them to the browser.

/** Every cache of this app starts with this, so that activating removes only caches of this app. */
export const CACHE_PREFIX = 'smoke-detector-app-';

/** The page of the app. Every navigation is answered with it: the app finds its screen from the address. */
export const SHELL_FILE = 'index.html';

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
 * - `network`: left to the browser, as if there were no worker.
 */
export type Route = 'shell' | 'file' | 'network';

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
  // A file of the app opened in a tab (an icon, say) is that file; any other page is the app.
  if (request.mode === 'navigate' && (path === SHELL_FILE || !files.includes(path))) {
    return 'shell';
  }
  // The build never asks for its files with a query; such an address is not one of the kept files.
  if (url.search === '' && files.includes(path)) {
    return 'file';
  }

  // A file this version does not have (an old one, the worker itself): the browser asks the server.
  return 'network';
}
