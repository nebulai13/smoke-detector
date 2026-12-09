// The service worker itself (HLD §6.3): only the glue between the browser's events and worker.ts. It has its
// own tsconfig.json, because it runs with the types of a worker, not of a page. The build bundles it into
// sw.js and puts the list of files and the version in front of it (plugin.ts, build.ts).
//
// How a version replaces another: a new version takes over as soon as it is installed (skipWaiting() after a
// complete install, then clients.claim(), so the next navigation of an open page is answered by it). A worker
// that waits behind the old one until no page is open cannot repair an old one that is broken, and an installed
// app is rarely closed completely, so a broken version could stay for weeks.
//
// A page that still runs the version before (or is still loading it) keeps its code until its next navigation
// or reload; nothing reloads it. It may still ask for a built file of its version after the server has moved
// on, so activating keeps the cache of the version before for one generation, and such a file (route
// 'earlier') is answered from it. Built files carry a hash of their content in their name, so whatever version
// kept a file under that name kept that file.
//
// The build fails if it ever writes more than one script under assets/ (plugin.ts, checkOneScript): a running
// page then has all of its code and never depends on the kept cache for code. What the guard does not cover: a
// second style sheet, an image or a font from assets/ loaded later is served from the kept earlier cache (only
// one generation back, and only while the browser has not thrown it away); a changed file in public/ without a
// hash in its name (an icon, the manifest) is answered with the new version's file.
//
// A broken version costs this: the page stays broken until the next version is installed and the page is opened
// once more. Nothing reloads a page by itself.
//
// Push (HLD §6.3 "Notifications", FR-NOTIF-01, FR-NOTIF-02): a push message is shown as a notification, always, also
// one that cannot be read (push.ts says why); a tap closes it and brings a window of the app to the front at the
// screen the message's type belongs to, or opens one.

import { APP_NAME, notificationOf, targetOf } from '../push';
import { routeOf } from '../strategy';
import { activate, answer, install, newMemory, type WorkerWorld } from '../worker';

declare const self: ServiceWorkerGlobalScope;
declare const SMOKE_DETECTOR_PRECACHE: { version: string; files: string[] };

// One memory for as long as this worker runs: made when the script starts, shared by every event. The browser
// stops an idle worker and runs the script anew later, which starts with a fresh one (worker.ts, WorkerMemory).
const memory = newMemory();

function world(later?: (work: Promise<void>) => void): WorkerWorld {
  return {
    scope: self.registration.scope,
    version: SMOKE_DETECTOR_PRECACHE.version,
    files: SMOKE_DETECTOR_PRECACHE.files,
    memory,
    // The worker fetches only the app's static files. 'no-cache': the browser's HTTP cache may hold an
    // index.html of an older build, so the server is asked. Credentials stay at the browser's default
    // (same-origin), as for the page's own requests: a staging host behind HTTP basic auth would otherwise answer
    // the worker with 401 and every install would fail.
    fetch: (url) => fetch(url, { cache: 'no-cache' }),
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

/** Only the message of an error: our own messages name a file of the list at most, never a query or a person. */
function messageOf(error: unknown): string {
  return typeof error === 'object' && error !== null && 'message' in error && typeof error.message === 'string' ? error.message : 'unknown error';
}

self.addEventListener('install', (event) => {
  // Only a complete install skips waiting; a failed one is thrown away and the running version stays.
  event.waitUntil(
    install(world())
      .then(() => self.skipWaiting())
      .catch((error: unknown) => {
        // A deploy that breaks installing breaks it for everybody, and nothing else shows it: one line in the
        // browser's tools, where whoever looks into it can see it.
        console.warn(`Smoke Detector: the new version of the app could not be installed: ${messageOf(error)}`);
        throw error;
      }),
  );
});

self.addEventListener('activate', (event) => {
  // Take the open pages first: from now on their navigations are answered by this version. Then the caches of
  // older versions go, except the one before this (see above). A failure of either changes nothing for the
  // pages: an old cache is removed at the next activation.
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
  // Every other route ('shell', 'file', 'earlier') is answered here. Whatever goes wrong inside the worker (a
  // cache, a bug), and whatever it leaves unanswered (a built file of an earlier version nobody kept: null), goes
  // to the network as it would without a worker, so a broken worker can never stand between the user and the
  // server. A real network failure without anything kept fails here once more, as it would without a worker.
  event.respondWith(
    answer(event.request, here)
      .then((response) => response ?? fetch(event.request))
      .catch(() => fetch(event.request)),
  );
});

/** The app's icon from the manifest, next to the worker in its folder. */
const ICON = 'icons/icon-192.png';

self.addEventListener('push', (event) => {
  let text: string | null = null;
  try {
    text = event.data?.text() ?? null;
  } catch {
    // Unreadable: shown all the same, with the app's name.
  }
  const shown = notificationOf(text);
  const icon = new URL(ICON, self.registration.scope).href;
  // A push must show something: when the browser refuses this notification, once more with only the app's name.
  event.waitUntil(
    self.registration
      .showNotification(shown.title, { ...shown.options, icon })
      .catch(() => self.registration.showNotification(APP_NAME, { icon })),
  );
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const scope = self.registration.scope;
  const target = targetOf(event.notification.data, scope);
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
      const open = windows.find((client) => client.url.startsWith(scope));
      if (open === undefined) {
        await self.clients.openWindow(target);

        return;
      }
      // The focus first: the browser allows it only right after the tap.
      const focused = await open.focus().catch(() => open);
      if (focused.url !== target) {
        // Only a page this worker controls can be navigated; one it does not is at least in front.
        await focused.navigate(target).catch(() => null);
      }
    })().catch(() => undefined),
  );
});
