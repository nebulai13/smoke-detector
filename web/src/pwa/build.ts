// What the build puts into the service worker (HLD §6.3). Used by the Vite plugin in plugin.ts at build time;
// plain functions so that they are tested like the rest.

/** The name of the worker at the root of the build output (the registration asks for it by this name). */
export const WORKER_FILE = 'sw.js';

/** The name of the value the build puts in front of the worker's code; sw/sw.ts reads it. */
export const PRECACHE_GLOBAL = 'SMOKE_DETECTOR_PRECACHE';

/** Ordered by code unit, not by locale, so that the same build gives the same list on every machine. */
function sorted(names: readonly string[]): string[] {
  return [...names].sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
}

/**
 * The files the worker keeps: every file of the build except source maps (only for developers, and large)
 * and the worker itself (the browser fetches and compares it on its own; kept, it could never change).
 */
export function precacheOf(fileNames: readonly string[]): string[] {
  return sorted(fileNames.filter((name) => name !== WORKER_FILE && !name.endsWith('.map')));
}

/**
 * The source of sw.js: the list of files and the version, then the bundled worker code. The version is a hash
 * of the sorted list, so the same build gives a byte-identical worker (the browser sees no update) and a
 * build with other files gives another version (the browser installs it next to the old one).
 */
export function workerSource(workerCode: string, files: readonly string[]): string {
  const list = sorted(files);
  const precache = { version: hashOf(list.join('\n')), files: list };

  return `const ${PRECACHE_GLOBAL} = ${JSON.stringify(precache)};\n${workerCode}`;
}

/** A short hash (cyrb53) that needs nothing of Node or the browser; it only has to tell builds apart. */
function hashOf(text: string): string {
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i);
    h1 = Math.imul(h1 ^ code, 2654435761);
    h2 = Math.imul(h2 ^ code, 1597334677);
  }
  h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909);

  return (4294967296 * (2097151 & h2) + (h1 >>> 0)).toString(36);
}
