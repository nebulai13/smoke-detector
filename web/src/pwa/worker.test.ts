// @vitest-environment node
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

import { precacheOf, versionOf, workerSource } from '@/pwa/build';
import { CACHE_PREFIX, cacheNameOf, routeOf, type AskedFor } from '@/pwa/strategy';
import { activate, answer, install, newMemory, type WorkerWorld } from '@/pwa/worker';

// The service worker (HLD §6.3, slice 5b; SRS FR-LOG-02, NFR-03): the app opens without a connection, so that a
// log can be written anywhere. It keeps the app's own files and nothing else: no answer of the API (personal
// data), and no address of a page (a mail link's token is in it).

const SCOPE = 'https://app.example.org/';
const FILES = ['index.html', 'assets/index-abc123.js', 'assets/index-def456.css', 'manifest.webmanifest', 'icons/icon-192.png'];

/** The app's page as the build writes it: it names the script of this version. */
const pageSaying = (words: string): string => `<!doctype html><html><body><div id="root"></div><script type="module" src="/assets/index-abc123.js"></script><!-- ${words} --></body></html>`;
const FRESH_PAGE = pageSaying('fresh');
const KEPT_PAGE = pageSaying('kept');
const TYPES: Record<string, string> = { html: 'text/html; charset=utf-8', js: 'text/javascript', css: 'text/css', webmanifest: 'application/manifest+json', png: 'image/png' };
const typeOf = (path: string): string => TYPES[path.split('.').pop() ?? ''] ?? 'application/octet-stream';

const asked = (path: string, over: Partial<AskedFor> = {}): AskedFor => ({ method: 'GET', url: new URL(path, SCOPE).href, mode: 'cors', ...over });
const page = (path: string): AskedFor => asked(path, { mode: 'navigate' });

/** A stand-in for the browser's caches and network, with what was put where. */
function world(
  given: {
    online?: boolean;
    caches?: Record<string, Record<string, string>>;
    network?: Record<string, { status: number; body: string; type?: string }>;
    /** The device's storage is full, or broken: writing or reading the cache throws. */
    broken?: ('put' | 'match')[];
  } = {},
) {
  const stores = new Map<string, Map<string, Response>>();
  for (const [name, entries] of Object.entries(given.caches ?? {})) {
    stores.set(name, new Map(Object.entries(entries).map(([url, body]) => [new URL(url, SCOPE).href, new Response(body)])));
  }
  const fetched: string[] = [];
  const self: WorkerWorld = {
    scope: SCOPE,
    version: 'v2',
    files: FILES,
    // What the worker remembers between requests while it runs (the glue makes one when the worker starts).
    memory: newMemory(),
    fetch: (url) => {
      fetched.push(url);
      if (given.online === false) {
        return Promise.reject(new TypeError('Failed to fetch'));
      }
      const path = new URL(url).pathname.slice(1);
      const found = given.network?.[path] ?? (FILES.includes(path) ? { status: 200, body: path === 'index.html' ? FRESH_PAGE : `fresh ${path}` } : { status: 404, body: 'not found' });

      return Promise.resolve(new Response(found.body, { status: found.status, headers: { 'Content-Type': found.type ?? typeOf(path) } }));
    },
    caches: {
      keys: () => Promise.resolve([...stores.keys()]),
      delete: (name) => Promise.resolve(stores.delete(name)),
      match: (name, url) => (given.broken?.includes('match') === true ? Promise.reject(new Error('The cache cannot be read')) : Promise.resolve(stores.get(name)?.get(url)?.clone())),
      put: (name, url, response) => {
        if (given.broken?.includes('put') === true) {
          return Promise.reject(new DOMException('The quota has been exceeded.', 'QuotaExceededError'));
        }
        if (!stores.has(name)) {
          stores.set(name, new Map());
        }
        stores.get(name)?.set(url, response);

        return Promise.resolve();
      },
    },
  };

  return {
    self,
    fetched,
    names: () => [...stores.keys()],
    urlsIn: (name: string) => [...(stores.get(name)?.keys() ?? [])].map((url) => url.slice(SCOPE.length)).sort(),
    textIn: async (name: string, path: string) => (await stores.get(name)?.get(new URL(path, SCOPE).href)?.clone().text()) ?? null,
  };
}

const CURRENT = cacheNameOf('v2');

describe('what the worker does with a request', () => {
  it.each([
    ['a page', page('friends'), 'shell'],
    ['the start page', page(''), 'shell'],
    ['a page behind a mail link', page('verify-email?x=1'), 'shell'],
    ['a file of the app', asked('assets/index-abc123.js'), 'file'],
    ['the manifest', asked('manifest.webmanifest'), 'file'],
    ['a built file this version does not have (of the version before, for a page that still runs it)', asked('assets/old-000.js'), 'earlier'],
    ['something else this version does not have', asked('icons/old.png'), 'network'],
    ['a built file with a query', asked('assets/index-abc123.js?x=1'), 'network'],
    ['the API', asked('api/v1/me'), 'network'],
    ['a page of the API (a link somebody typed)', page('api/v1/me/export'), 'network'],
    ['something that changes something', asked('api/v1/logs/sync', { method: 'POST' }), 'network'],
    ['another site', asked('https://elsewhere.example/assets/index-abc123.js'), 'network'],
    ['the worker itself', asked('sw.js'), 'network'],
    ['the worker itself, opened as a page', page('sw.js'), 'network'],
    ['a file of the server that is not the app’s, opened as a page', page('robots.txt'), 'network'],
    ['a page whose name has a dot only in a folder', page('v1.2/friends'), 'shell'],
  ] as const)('%s: %s → %s', (_name, request, route) => {
    expect(routeOf(request, SCOPE, FILES)).toBe(route);
  });

  it('a page that is sent (a form) goes to the network: only reading is answered from the device', () => {
    expect(routeOf(page('login'), SCOPE, FILES)).toBe('shell');
    expect(routeOf({ ...page('login'), method: 'POST' }, SCOPE, FILES)).toBe('network');
  });

  it('an app below a folder keeps to its folder', () => {
    const scope = 'https://example.org/smoke-detector/';

    expect(routeOf({ method: 'GET', url: 'https://example.org/smoke-detector/friends', mode: 'navigate' }, scope, FILES)).toBe('shell');
    expect(routeOf({ method: 'GET', url: 'https://example.org/smoke-detector/assets/index-abc123.js', mode: 'cors' }, scope, FILES)).toBe('file');
    expect(routeOf({ method: 'GET', url: 'https://example.org/smoke-detector/api/v1/me', mode: 'cors' }, scope, FILES)).toBe('network');
    expect(routeOf({ method: 'GET', url: 'https://example.org/other/', mode: 'navigate' }, scope, FILES)).toBe('network');
  });

  it('the name of the cache carries the version', () => {
    expect(cacheNameOf('v2')).toBe(`${CACHE_PREFIX}v2`);
    expect(cacheNameOf('v2')).not.toBe(cacheNameOf('v3'));
  });
});

describe('installing and activating', () => {
  it('FR-LOG-02: installing fetches every file of the app into the cache of this version', async () => {
    const w = world();

    await install(w.self);

    expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
    expect(await w.textIn(CURRENT, 'index.html')).toBe(FRESH_PAGE);
  });

  it('an install that gets a page where a script should be (a server that answers every address with its page) fails', async () => {
    const w = world({ network: { 'assets/index-abc123.js': { status: 200, body: FRESH_PAGE, type: 'text/html' } } });

    await expect(install(w.self)).rejects.toThrow();
  });

  it('an install that gets some other page for the app’s page (maintenance, a portal) fails', async () => {
    const w = world({ network: { 'index.html': { status: 200, body: '<html><body>Back soon</body></html>', type: 'text/html' } } });

    await expect(install(w.self)).rejects.toThrow();
  });

  it('an install that cannot get a file fails as a whole: a half app is never served', async () => {
    const w = world({ network: { 'assets/index-abc123.js': { status: 500, body: 'oops' } } });

    await expect(install(w.self)).rejects.toThrow();
  });

  it('activating keeps the version before this one (a page may still be running it) and removes the ones before that, and nothing else', async () => {
    // In the order they were made, as the browser lists them.
    const w = world({
      caches: {
        [cacheNameOf('v0')]: { 'index.html': 'older' },
        'somebody-elses-cache': { x: 'y' },
        [cacheNameOf('v1')]: { 'index.html': 'old' },
        [CURRENT]: { 'index.html': 'new' },
      },
    });

    await activate(w.self);

    expect(w.names().sort()).toEqual([cacheNameOf('v1'), CURRENT, 'somebody-elses-cache'].sort());
  });

  it('activating with only this version and the one before removes nothing', async () => {
    const w = world({ caches: { [cacheNameOf('v1')]: { 'index.html': 'old' }, [CURRENT]: { 'index.html': 'new' } } });

    await activate(w.self);

    expect(w.names().sort()).toEqual([cacheNameOf('v1'), CURRENT].sort());
  });
});

describe('answering', () => {
  const installed = { [CURRENT]: Object.fromEntries(FILES.map((file) => [file, file === 'index.html' ? KEPT_PAGE : `cached ${file}`])) };

  it('a page with a connection comes from the network, and the kept start page is renewed', async () => {
    const w = world({ caches: installed });

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(FRESH_PAGE);
    expect(await w.textIn(CURRENT, 'index.html')).toBe(FRESH_PAGE);
  });

  it('a device whose storage is full still gets the page from the network: keeping it is a favour, not a condition', async () => {
    const w = world({ caches: installed, broken: ['put'] });

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(FRESH_PAGE);
  });

  it('a cache that cannot be read does not stand between the user and the network', async () => {
    const w = world({ caches: installed, broken: ['match'] });

    expect(await (await answer(page('friends'), w.self))?.text()).toBe(FRESH_PAGE);
    expect(await (await answer(asked('assets/index-abc123.js'), w.self))?.text()).toBe('fresh assets/index-abc123.js');
  });

  it('a page of the server that is not the app (maintenance, with status 200) is shown but never kept over the app', async () => {
    const w = world({ caches: installed, network: { 'index.html': { status: 200, body: '<html><body>Back soon</body></html>', type: 'text/html' } } });

    await answer(page(''), w.self);

    expect(await w.textIn(CURRENT, 'index.html')).toBe(KEPT_PAGE);
  });

  it('a cache the browser threw away is filled again, whole, at the next page with a connection', async () => {
    const w = world();

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(FRESH_PAGE);
    expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
  });

  it('a cache that lost a file of the app (and kept its page) is made whole again at the next page with a connection', async () => {
    // Found by an audit on 2026-12-09: with the page still kept, nobody looked whether its files were.
    const w = world({ caches: { [CURRENT]: Object.fromEntries(FILES.filter((file) => file !== 'assets/index-def456.css').map((file) => [file, file === 'index.html' ? KEPT_PAGE : `cached ${file}`])) } });

    await answer(page('friends'), w.self);

    expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
    expect(await w.textIn(CURRENT, 'assets/index-def456.css')).toBe('fresh assets/index-def456.css');
    expect(await w.textIn(CURRENT, 'index.html')).toBe(FRESH_PAGE);
  });

  it('a cache that lost one file and cannot be written keeps the files it has', async () => {
    // Found by an audit on 2026-12-09: the failed try to fetch the one missing file threw the whole cache away.
    const kept = FILES.filter((file) => file !== 'assets/index-def456.css');
    const w = world({ caches: { [CURRENT]: Object.fromEntries(kept.map((file) => [file, file === 'index.html' ? KEPT_PAGE : `cached ${file}`])) }, broken: ['put'] });

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(FRESH_PAGE);
    expect(w.urlsIn(CURRENT)).toEqual([...kept].sort());
    expect(await w.textIn(CURRENT, 'index.html')).toBe(KEPT_PAGE);
  });

  it('a page is never kept alone: when the files cannot be fetched again, nothing is kept', async () => {
    const w = world({ network: { 'assets/index-def456.css': { status: 500, body: 'oops' } } });

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(FRESH_PAGE);
    expect(w.urlsIn(CURRENT)).not.toContain('index.html');
  });

  it('FR-LOG-02: a page without a connection is the app as it was kept', async () => {
    const w = world({ online: false, caches: installed });

    const response = await answer(page('friends'), w.self);

    expect(await response?.text()).toBe(KEPT_PAGE);
  });

  it('the network is asked for the app’s start page, never for the address of the page: a token in it goes nowhere new', async () => {
    const w = world({ caches: installed });

    await answer(page('reset-password?token=SECRET'), w.self);

    expect(w.fetched).toEqual([`${SCOPE}index.html`]);
    expect(w.urlsIn(CURRENT).join(' ')).not.toContain('SECRET');
    expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
  });

  it('an answer for the page that is not a good page (an error of the server) is not kept, and the kept one is shown', async () => {
    const w = world({ caches: installed, network: { 'index.html': { status: 503, body: 'maintenance' } } });

    const response = await answer(page(''), w.self);

    expect(await response?.text()).toBe(KEPT_PAGE);
    expect(await w.textIn(CURRENT, 'index.html')).toBe(KEPT_PAGE);
  });

  it('an answer for the page that is not HTML (a portal of a hotel network) is not kept', async () => {
    const w = world({ caches: installed, network: { 'index.html': { status: 200, body: '{"login":"here"}', type: 'application/json' } } });

    await answer(page(''), w.self);

    expect(await w.textIn(CURRENT, 'index.html')).toBe(KEPT_PAGE);
  });

  it('a file of the app comes from the device without asking the network', async () => {
    const w = world({ caches: installed });

    const response = await answer(asked('assets/index-abc123.js'), w.self);

    expect(await response?.text()).toBe('cached assets/index-abc123.js');
    expect(w.fetched).toEqual([]);
  });

  it('a file of the app that is missing from the cache comes from the network', async () => {
    const w = world({ caches: { [CURRENT]: {} } });

    const response = await answer(asked('assets/index-abc123.js'), w.self);

    expect(await response?.text()).toBe('fresh assets/index-abc123.js');
  });

  it('NFR-03: the API is left to the browser: nothing of it is answered or kept by the worker', async () => {
    const w = world({ caches: installed });

    expect(await answer(asked('api/v1/me'), w.self)).toBeNull();
    expect(await answer(asked('api/v1/logs/sync', { method: 'POST' }), w.self)).toBeNull();
    expect(w.fetched).toEqual([]);
    expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
  });

  describe('a page that still runs the version before', () => {
    const withEarlier = { [cacheNameOf('v1')]: { 'index.html': 'the page of v1', 'assets/old-000.js': 'the script of v1' }, ...installed };

    it('gets its built files from what was kept of that version, without the network', async () => {
      const w = world({ caches: withEarlier });

      const response = await answer(asked('assets/old-000.js'), w.self);

      expect(await response?.text()).toBe('the script of v1');
      expect(w.fetched).toEqual([]);
    });

    it('a built file nobody kept is left to the browser', async () => {
      const w = world({ caches: installed });

      expect(await answer(asked('assets/old-000.js'), w.self)).toBeNull();
      expect(w.fetched).toEqual([]);
    });

    it('never gets a page from the version before: pages come from this version or the network', async () => {
      const w = world({ online: false, caches: { [cacheNameOf('v1')]: { 'index.html': 'the page of v1' } } });

      await expect(answer(page('friends'), w.self)).rejects.toThrow('Failed to fetch');
    });
  });

  describe('filling a cache that was thrown away', () => {
    const count = (fetched: string[], path: string): number => fetched.filter((url) => url === `${SCOPE}${path}`).length;

    it('two pages at the same moment fill it once', async () => {
      const w = world();

      await Promise.all([answer(page('friends'), w.self), answer(page('duels'), w.self)]);

      expect(count(w.fetched, 'assets/index-abc123.js')).toBe(1);
      expect(count(w.fetched, 'assets/index-def456.css')).toBe(1);
      expect(w.urlsIn(CURRENT)).toEqual([...FILES].sort());
    });

    it('a fill that failed is not tried again at every page: the worker tries once while it runs', async () => {
      const w = world({ network: { 'assets/index-def456.css': { status: 500, body: 'oops' } } });

      await answer(page('friends'), w.self);
      await answer(page('duels'), w.self);
      const response = await answer(page('leagues'), w.self);

      expect(await response?.text()).toBe(FRESH_PAGE);
      expect(count(w.fetched, 'assets/index-def456.css')).toBe(1);
      expect(w.urlsIn(CURRENT)).toEqual([]);
    });

    it('a worker that starts anew tries again', async () => {
      const failing = world({ network: { 'assets/index-def456.css': { status: 500, body: 'oops' } } });
      await answer(page('friends'), failing.self);
      const restarted = world();

      await answer(page('friends'), restarted.self);

      expect(restarted.urlsIn(CURRENT)).toEqual([...FILES].sort());
    });
  });

  it('a page without a connection and without anything kept fails as the network failed', async () => {
    const w = world({ online: false });

    await expect(answer(page(''), w.self)).rejects.toThrow('Failed to fetch');
  });
});

describe('what the build puts into the worker', () => {
  it('the files of the build are listed, without source maps and without the worker itself', () => {
    expect(precacheOf(['index.html', 'assets/index-abc.js', 'assets/index-abc.js.map', 'assets/index-def.css', 'sw.js', 'manifest.webmanifest', 'icons/icon-192.png'])).toEqual([
      'assets/index-abc.js',
      'assets/index-def.css',
      'icons/icon-192.png',
      'index.html',
      'manifest.webmanifest',
    ]);
  });

  it('files a web server does not hand out are not listed', () => {
    expect(precacheOf(['index.html', '.htaccess', 'icons/.DS_Store', 'assets/a-1.js'])).toEqual(['assets/a-1.js', 'index.html']);
  });

  it('the version follows what the files hold and the worker’s own code, not only the names', () => {
    const contents = { 'index.html': 'page', 'manifest.webmanifest': '{"name":"A"}' };
    const one = versionOf('/* worker */', contents);

    expect(versionOf('/* worker */', { 'manifest.webmanifest': '{"name":"A"}', 'index.html': 'page' })).toBe(one);
    expect(versionOf('/* worker */', { ...contents, 'manifest.webmanifest': '{"name":"B"}' })).not.toBe(one);
    expect(versionOf('/* worker, corrected */', contents)).not.toBe(one);
    expect(one).toMatch(/^[a-z0-9]{6,}$/);
  });

  it('the worker’s source carries the version it is given, the files and the code', () => {
    const one = workerSource('/* worker */', ['index.html', 'assets/a-1.js'], 'abc123');
    const same = workerSource('/* worker */', ['assets/a-1.js', 'index.html'], 'abc123');

    expect(same).toBe(one);
    expect(workerSource('/* worker */', ['index.html', 'assets/a-1.js'], 'def456')).not.toBe(one);
    expect(one).toContain('assets/a-1.js');
    expect(one).toContain('"abc123"');
    expect(one).toContain('/* worker */');
  });
});

describe('the app as something that can be installed', () => {
  const root = fileURLToPath(new URL('../..', import.meta.url));
  const read = (path: string): string => readFileSync(`${root}/${path}`, 'utf8');

  it('the manifest names the app, opens it by itself and has the two icons a browser asks for', () => {
    const manifest = JSON.parse(read('public/manifest.webmanifest')) as {
      name: string;
      short_name: string;
      start_url: string;
      scope: string;
      display: string;
      icons: { src: string; sizes: string; type: string }[];
    };

    expect(manifest.name).toBe('Smoke Detector');
    expect(manifest.short_name.length).toBeLessThanOrEqual(12);
    expect(manifest.display).toBe('standalone');
    // Relative, so that the app also works below a folder.
    expect(manifest.start_url).toBe('.');
    expect(manifest.scope).toBe('.');
    expect(manifest.icons.map((icon) => icon.sizes).sort()).toEqual(['192x192', '512x512']);
    for (const icon of manifest.icons) {
      expect(icon.type).toBe('image/png');
      expect(readFileSync(`${root}/public/${icon.src}`).subarray(1, 4).toString()).toBe('PNG');
    }
  });

  it('the page names the manifest and a colour for the browser’s frame', () => {
    const html = read('index.html');

    expect(html).toMatch(/<link rel="manifest" href="[^"]*manifest\.webmanifest"/);
    // Without it a browser asks for /favicon.ico, which the app does not have (found with the real server).
    expect(html).toMatch(/<link rel="icon" type="image\/png" href="[^"]*icons\/icon-192\.png"/);
    // One for each colour scheme: the frame of the browser follows the app's.
    expect(html).toMatch(/<meta name="theme-color" media="\(prefers-color-scheme: light\)" content="#[0-9a-fA-F]{6}"/);
    expect(html).toMatch(/<meta name="theme-color" media="\(prefers-color-scheme: dark\)" content="#[0-9a-fA-F]{6}"/);
  });
});
