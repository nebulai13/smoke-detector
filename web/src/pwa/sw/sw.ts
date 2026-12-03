// The service worker itself (HLD §6.3): only the glue between the browser's events and worker.ts. It has its
// own tsconfig.json, because it runs with the types of a worker, not of a page. The build bundles it into
// sw.js and puts the list of files in front of it (plugin.ts, build.ts).
//
// Updating: a new sw.js installs next to the running one and waits. It takes over only when no page of the
// app is open any more (the next start of the app), and only then removes the old cache. There is no
// skipWaiting() and no clients.claim(): either would let a page that was loaded from one version get files
// from the cache of another, and a page whose files belong to two builds can break. The price is that an
// update needs one more start of the app.

import { routeOf } from '../strategy';
import { activate, answer, install, type WorkerWorld } from '../worker';

declare const self: ServiceWorkerGlobalScope;
declare const SMOKE_DETECTOR_PRECACHE: { version: string; files: string[] };

function world(): WorkerWorld {
  return {
    scope: self.registration.scope,
    version: SMOKE_DETECTOR_PRECACHE.version,
    files: SMOKE_DETECTOR_PRECACHE.files,
    // 'no-cache': the browser's HTTP cache may hold an index.html of an older build; the server is asked.
    fetch: (url) => fetch(url, { cache: 'no-cache' }),
    caches: {
      keys: () => caches.keys(),
      delete: (name) => caches.delete(name),
      // caches.match with a name does not create the cache, unlike caches.open.
      match: (name, url) => caches.match(url, { cacheName: name }),
      put: async (name, url, response) => (await caches.open(name)).put(url, response),
    },
  };
}

self.addEventListener('install', (event) => {
  event.waitUntil(install(world()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(activate(world()));
});

self.addEventListener('fetch', (event) => {
  const here = world();
  // respondWith must be called at once or not at all; the browser handles what the worker leaves alone.
  if (routeOf(event.request, here.scope, here.files) === 'network') {
    return;
  }
  event.respondWith(answer(event.request, here).then((response) => response ?? fetch(event.request)));
});
