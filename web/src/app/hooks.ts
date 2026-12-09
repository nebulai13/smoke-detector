import { useCallback, useContext, useEffect, useRef, useState, type RefObject } from 'react';
import { useLocation } from 'react-router';

import { LinkTokenContext } from './context';

/**
 * One request at a time: `run` does nothing while the one before is on its way (a second click sends nothing).
 * `busy` is for the button, which is disabled meanwhile.
 */
export function useBusy(): { busy: boolean; run: (task: () => Promise<void>) => Promise<void> } {
  const [busy, setBusy] = useState(false);
  const running = useRef(false);

  const run = useCallback(async (task: () => Promise<void>) => {
    if (running.current) {
      return;
    }
    running.current = true;
    setBusy(true);
    try {
      await task();
    } finally {
      running.current = false;
      setBusy(false);
    }
  }, []);

  return { busy, run };
}

/**
 * Focus for something that is disabled while `busy` (a disabled button cannot take the focus): `later(element)`
 * moves the focus to it once `busy` is false again, after the re-render that enabled it. Called while `busy`.
 */
export function useFocusWhenFree(busy: boolean): (target: HTMLElement | null) => void {
  const pending = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const target = pending.current;
    if (!busy && target !== null) {
      pending.current = null;
      if (target.isConnected) {
        target.focus();
      }
    }
  }, [busy]);

  return useCallback((target: HTMLElement | null) => {
    pending.current = target;
  }, []);
}

/**
 * "Try again" of a region that could not be loaded, in a lane of its own (one load at a time). The button is
 * disabled while the load is on its way, and a disabled button loses the focus (NFR-09): afterwards the focus goes
 * back to the button when it is still there (the load failed again), or to `fallback` (the region's heading) when
 * it is gone with the alert (the load succeeded). Never to the top of the page.
 */
export function useRetry(
  load: () => Promise<void>,
  fallback: RefObject<HTMLElement | null>,
): { busy: boolean; retry: (button: HTMLElement) => void } {
  const { busy, run } = useBusy();
  const pending = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const button = pending.current;
    if (!busy && button !== null) {
      pending.current = null;
      (button.isConnected ? button : fallback.current)?.focus();
    }
  }, [busy, fallback]);

  const retry = useCallback(
    (button: HTMLElement) => {
      pending.current = button;
      void run(load);
    },
    [run, load],
  );

  return { busy, retry };
}

/**
 * The `token` of the mail link this page was opened with, or `null` when it came without one.
 *
 * The address bar no longer holds it: the shell took it out before the first request (`LinkTokenGate` in
 * AppShell.tsx, NFR-05) and keeps it in memory for the page it came with, so that a second try (after a wrong
 * password, say) can send it again.
 */
export function useLinkToken(): string | null {
  const held = useContext(LinkTokenContext);
  const { pathname } = useLocation();

  return held !== null && held.pathname === pathname ? held.token : null;
}

/** Moves the focus to the first field marked invalid whenever `version` changes (after a submit). */
export function useFocusFirstInvalid(form: RefObject<HTMLFormElement | null>, version: number): void {
  useEffect(() => {
    if (version > 0) {
      form.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
    }
  }, [form, version]);
}

/** A password's length as the server counts it: in Unicode code points. */
export const codePoints = (text: string): number => [...text].length;

export const PASSWORD_MIN = 10;
export const PASSWORD_MAX = 200;
