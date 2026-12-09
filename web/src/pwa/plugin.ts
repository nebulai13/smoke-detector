// The Vite plugin that writes sw.js at the root of the build output (HLD §6.3). It runs at build time in
// Node, never in the browser: vite.config.ts imports it, the app does not.

import { readFile, readdir, writeFile } from 'node:fs/promises';
import { join, relative, resolve, sep } from 'node:path';
import { build, type Plugin } from 'vite';

import { WORKER_FILE, precacheOf, versionOf, workerSource, type FileContent } from './build.js';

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

/**
 * Part of what makes taking over at once safe (sw/sw.ts, HLD §6.3): the app is one script, so a running page
 * has all of its code and never needs code of its version again. A second script under assets/ (a dynamic
 * import(), a split chunk) would be loaded later: a page of the version before could ask for it after a new
 * version took over and the server no longer has it. The worker keeps the version before for such requests,
 * but only one generation back and only while the browser does not throw the cache away, which is not enough to
 * rest the app's code on. The build stops instead. Style sheets, images and fonts are not checked (HLD §6.3).
 */
function checkOneScript(files: readonly string[]): void {
  const scripts = files.filter((file) => file.startsWith('assets/') && file.endsWith('.js'));
  if (scripts.length > 1) {
    throw new Error(
      `The service worker takes over a running page at once, which is safe only while the app is one script. ` +
        `The build has ${String(scripts.length)} scripts under assets/ (${scripts.join(', ')}). ` +
        `Remove the dynamic import() or chunk splitting, or change the worker's update rule (HLD §6.3) first.`,
    );
  }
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
      checkOneScript(files);
      // The version follows the bytes of every file as written (binary files too) and the worker's code.
      const contents: Record<string, FileContent> = {};
      for (const file of files) {
        contents[file] = new Uint8Array(await readFile(join(outDir, file)));
      }
      const code = await bundledWorker(root);
      await writeFile(join(outDir, WORKER_FILE), workerSource(code, files, versionOf(code, contents)));
    },
  };
}
