import { useCallback, useEffect, useRef, useState, type RefObject } from 'react';
import { useLocation, useNavigate } from 'react-router';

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
 * The `token` of a mail link, read once when the page opens. It leaves the address bar at once (replace, not
 * push): not in the history, not in a screenshot, not in what the browser offers to complete (NFR-05).
 * `null` when the address has none.
 */
export function useLinkToken(): string | null {
  const location = useLocation();
  const navigate = useNavigate();
  const [token] = useState(() => {
    const value = new URLSearchParams(location.search).get('token');

    return value === null || value === '' ? null : value;
  });

  useEffect(() => {
    const params = new URLSearchParams(location.search);
    if (params.has('token')) {
      params.delete('token');
      const search = params.toString();
      void navigate({ pathname: location.pathname, search: search === '' ? '' : `?${search}`, hash: location.hash }, { replace: true });
    }
  }, [location, navigate]);

  return token;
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
