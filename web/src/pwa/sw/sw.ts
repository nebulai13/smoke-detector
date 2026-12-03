// The service worker itself (HLD §6.3): only the glue between the browser's events and worker.ts. It has its
// own tsconfig.json, because it runs with the types of a worker, not of a page. The build bundles it into
// sw.js and puts the list of files and the version in front of it (plugin.ts, build.ts).
//
// Updating: a new version takes over as soon as it is installed (skipWaiting() after a complete install, then
// clients.claim(), so the next navigation of an open page is answered by it). A worker that waits behind the
// old one until no page is open cannot repair an old one that is broken, and an installed app is rarely closed
// completely, so a broken version could stay for weeks.
//
// This is safe only while the app is ONE script and ONE style sheet with no part loaded later (no dynamic
// import(), no split chunks, no fonts or images fetched by the style sheet from assets/): a page that is
// already running has everything it needs and asks nothing more of the old version's cache, which activating
// removes. The build fails if it ever writes more than one script under assets/ (plugin.ts, checkOneScript).
// A running page keeps its old code until its next navigation or reload; nothing reloads it.

import { routeOf } from '../strategy';
import { activate, answer, install, type WorkerWorld } from '../worker';

declare const self: ServiceWorkerGlobalScope;
declare const SMOKE_DETECTOR_PRECACHE: { version: string; files: string[] };

function world(later?: (work: Promise<void>) => void): WorkerWorld {
  return {
    scope: self.registration.scope,
    version: SMOKE_DETECTOR_PRECACHE.version,
    files: SMOKE_DETECTOR_PRECACHE.files,
    // The worker fetches only the app's static files. 'no-cache': the browser's HTTP cache may hold an
    // index.html of an older build, so the server is asked. 'omit': static files need no cookie, so none is
    // sent and none is set by them.
    fetch: (url) => fetch(url, { cache: 'no-cache', credentials: 'omit' }),
    caches: {
      keys: () => caches.keys(),
      delete: (name) => caches.delete(name),
      // caches.match with a name does not create the cache, unlike caches.open.
      match: (name, url) => caches.match(url, { cacheName: name }),
      put: async (name, url, response) => (await caches.open(name)).put(url, response),
    },
    ...(later === undefined ? {} : { later }),
  };
}

self.addEventListener('install', (event) => {
  // Only a complete install skips waiting; a failed one is thrown away and the running version stays.
  event.waitUntil(install(world()).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  // Take the open pages first: from now on their navigations are answered by this version. Then the old
  // caches go (a running page needs nothing from them, see above). A failure of either changes nothing for
  // the pages: an old cache is removed at the next activation.
  event.waitUntil(
    self.clients
      .claim()
      .catch(() => undefined)
      .then(() => activate(world())),
  );
});

self.addEventListener('fetch', (event) => {
  let here: WorkerWorld;
  try {
    // Keeping the page or filling the cache again is a favour: waitUntil keeps the worker alive for it, and
    // the answer does not wait for it.
    here = world((work) => {
      try {
        event.waitUntil(work);
      } catch {
        // The event is over already: the work runs on without being waited for, the answer is not touched.
      }
    });
    // respondWith must be called at once or not at all; the browser handles what the worker leaves alone.
    if (routeOf(event.request, here.scope, here.files) === 'network') {
      return;
    }
  } catch {
    // Anything wrong with the worker itself: the browser handles the request as if there were none.
    return;
  }
  // Whatever goes wrong inside the worker (a cache, a bug), the request goes to the network as it would without
  // a worker, so a broken worker can never stand between the user and the server. A real network failure
  // without anything kept fails here once more, as it would without a worker.
  event.respondWith(
    answer(event.request, here)
      .then((response) => response ?? fetch(event.request))
      .catch(() => fetch(event.request)),
  );
});
