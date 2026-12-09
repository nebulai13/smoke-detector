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
 * The files the worker keeps: every file of the build except source maps (only for developers, and large),
 * the worker itself (the browser fetches and compares it on its own; kept, it could never change) and files
 * or folders whose name begins with a dot (`.htaccess`, `.DS_Store`): a web server does not hand them out, so
 * listed, they would make every install fail.
 */
export function precacheOf(fileNames: readonly string[]): string[] {
  return sorted(fileNames.filter((name) => name !== WORKER_FILE && !name.endsWith('.map') && !name.split('/').some((part) => part.startsWith('.'))));
}

/** What a file of the build holds: text, or the bytes of a binary file (an icon). */
export type FileContent = string | Uint8Array;

/**
 * The version of a build: a hash of the worker's own code and of every file's name and content, in the order
 * of the names (so the order they are given in does not matter). Any change that reaches the device, also to
 * the manifest or an icon (whose names carry no hash) or to the worker alone, gives another version, so the
 * browser installs it; the same build gives the same version and a byte-identical sw.js (no update).
 */
export function versionOf(workerCode: string, contents: Readonly<Record<string, FileContent>>): string {
  const hash = newHash();
  feed(hash, 'worker');
  feed(hash, workerCode);
  for (const name of sorted(Object.keys(contents))) {
    const content = contents[name] ?? '';
    // Name, kind and length before the content: no two different lists can feed the same sequence.
    feed(hash, `file:${name}:${typeof content === 'string' ? 'text' : 'bytes'}:${String(content.length)}`);
    feed(hash, content);
  }

  return digest(hash);
}

/**
 * The source of sw.js: the list of files and the version (from `versionOf`), then the bundled worker code.
 * The same arguments give a byte-identical worker, whatever the order of the files.
 */
export function workerSource(workerCode: string, files: readonly string[], version: string): string {
  const precache = { version, files: sorted(files) };

  return `const ${PRECACHE_GLOBAL} = ${JSON.stringify(precache)};\n${workerCode}`;
}

/**
 * Two cyrb53 hashes with different seeds, run side by side (about 106 bits): needs nothing of Node or the
 * browser (register.ts brings this module into the app), and only has to tell builds apart.
 */
interface Hash {
  a1: number;
  a2: number;
  b1: number;
  b2: number;
}

function newHash(): Hash {
  return { a1: 0xdeadbeef, a2: 0x41c6ce57, b1: 0x9e3779b9 ^ 0x5bd1e995, b2: 0x85ebca6b };
}

function step(hash: Hash, unit: number): void {
  hash.a1 = Math.imul(hash.a1 ^ unit, 2654435761);
  hash.a2 = Math.imul(hash.a2 ^ unit, 1597334677);
  hash.b1 = Math.imul(hash.b1 ^ unit, 2246822519);
  hash.b2 = Math.imul(hash.b2 ^ unit, 3266489917);
}

/** A text by its code units, bytes by their values; each part ends with a unit no byte or char code has. */
function feed(hash: Hash, part: FileContent): void {
  if (typeof part === 'string') {
    for (let i = 0; i < part.length; i++) {
      step(hash, part.charCodeAt(i));
    }
  } else {
    for (const byte of part) {
      step(hash, byte);
    }
  }
  step(hash, 0x10000);
}

function finish(h1: number, h2: number): string {
  const x1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  const x2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(x1 ^ (x1 >>> 13), 3266489909);

  return (4294967296 * (2097151 & x2) + (x1 >>> 0)).toString(36).padStart(11, '0');
}

function digest(hash: Hash): string {
  return finish(hash.a1, hash.a2) + finish(hash.b1, hash.b2);
}
