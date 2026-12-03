// Registers the service worker (HLD §6.3). Only in a production build: the dev server has no sw.js, and the
// tests must never get a worker that keeps files between runs.

import { WORKER_FILE } from './build';

/** At most this often the browser is asked to look for a new sw.js when the app comes back to the front. */
const UPDATE_EVERY_MS = 60 * 60 * 1000;

export function registerWorker(): void {
  if (!import.meta.env.PROD || !('serviceWorker' in navigator)) {
    return;
  }
  // After the page has loaded, so that fetching the files for the cache does not slow down the first start.
  // BASE_URL is the folder the app is served from, so the worker's scope is that folder and nothing above it.
  const register = (): void => {
    navigator.serviceWorker
      // 'none': the browser always asks the server for sw.js itself, so a long cache of the server cannot
      // hold back an update.
      .register(`${import.meta.env.BASE_URL}${WORKER_FILE}`, { scope: import.meta.env.BASE_URL, updateViaCache: 'none' })
      .then(lookForUpdatesWhenVisible)
      .catch(() => {
        // Without a worker the app works as before, only not offline; there is nothing to tell the user.
      });
  };
  if (document.readyState === 'complete') {
    register();
  } else {
    window.addEventListener('load', register, { once: true });
  }
}

/**
 * An installed app is rarely started anew, and the browser looks for a new sw.js mostly at a navigation. So
 * when the app comes back to the front, it asks, at most once an hour: a fixed version (a repaired deploy)
 * reaches a device that keeps the app open for days. A failure (no connection) is silent and is not counted as
 * asked: the next time the app comes to the front asks again.
 */
function lookForUpdatesWhenVisible(registration: ServiceWorkerRegistration): void {
  // The registration itself fetched sw.js, so it counts as the first successful check.
  let lastAsked = Date.now();
  let asking = false;
  document.addEventListener('visibilitychange', () => {
    const now = Date.now();
    // A clock that went backwards (set by hand, or corrected) would otherwise hold back every check until it
    // has caught up again; it counts as "ask now".
    const recently = now >= lastAsked && now - lastAsked < UPDATE_EVERY_MS;
    if (document.visibilityState !== 'visible' || recently || asking) {
      return;
    }
    asking = true;
    registration
      .update()
      .then(() => {
        // Only a check that succeeded counts: a failed one is tried again at the next return to the front.
        lastAsked = Date.now();
      })
      .catch(() => {
        // No connection, or the server answered badly: nothing changes, the next time asks again.
      })
      .finally(() => {
        asking = false;
      });
  });
}
