// The Vite plugin that writes sw.js at the root of the build output (HLD §6.3). It runs at build time in
// Node, never in the browser: vite.config.ts imports it, the app does not.

import { readdir, writeFile } from 'node:fs/promises';
import { join, relative, resolve, sep } from 'node:path';
import { build, type Plugin } from 'vite';

import { WORKER_FILE, precacheOf, workerSource } from './build.js';

/** Every file below a folder, as paths relative to it with "/" (the form of an address). */
async function filesIn(folder: string): Promise<string[]> {
  const entries = await readdir(folder, { recursive: true, withFileTypes: true });

  return entries.filter((entry) => entry.isFile()).map((entry) => relative(folder, join(entry.parentPath, entry.name)).split(sep).join('/'));
}

/** The worker glue (sw/sw.ts with what it imports) as one classic script: a worker script cannot import. */
async function bundledWorker(root: string): Promise<string> {
  const result = await build({
    configFile: false,
    root,
    logLevel: 'warn',
    publicDir: false,
    build: {
      write: false,
      emptyOutDir: false,
      sourcemap: false,
      lib: { entry: resolve(root, 'src/pwa/sw/sw.ts'), formats: ['iife'], name: 'smokeDetectorWorker' },
    },
  });
  const outputs = Array.isArray(result) ? result : [result];
  for (const output of outputs) {
    if ('output' in output) {
      const chunk = output.output.find((item) => item.type === 'chunk');
      if (chunk !== undefined) {
        return chunk.code;
      }
    }
  }
  throw new Error('The service worker could not be bundled');
}

export function serviceWorker(): Plugin {
  let root = '';
  let outDir = '';

  return {
    name: 'smoke-detector-service-worker',
    // Only a build has a sw.js; the dev server and the tests have none (and register none).
    apply: 'build',
    configResolved(config) {
      root = config.root;
      outDir = resolve(config.root, config.build.outDir);
    },
    // After everything is written, the public files included, so the list is the list of what is deployed.
    async closeBundle(error?: Error) {
      if (error !== undefined) {
        return;
      }
      const files = precacheOf(await filesIn(outDir));
      await writeFile(join(outDir, WORKER_FILE), workerSource(await bundledWorker(root), files));
    },
  };
}
