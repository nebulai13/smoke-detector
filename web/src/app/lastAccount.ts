import type { Session } from '@/core/session/session';

// The account last signed in on this device (FR-LOG-02, NFR-03; HLD §6.2 "Starting without a connection"; decided by
// the owner on 2026-12-08 in this narrow form): its id and nothing else, in `localStorage` under
// `smoke-detector.last-account`. Without a connection at the start, the app offers to log for that account only.
//
// Who writes it: the account gate, whenever a signed-in start knows the account (`AccountGate.tsx`), so another
// account that signs in replaces it. Who removes it: one listener on the session (`forgetWhenSignedOut`, installed
// once by `createServices`): every way the session ends here goes through the status `signedOut`, and only those do.
// That is a logout in this tab (`logOutHere`, also with a logout owed), a logout owed by another tab (the session
// module signs this tab out as well), a "signed out" answer of the server at a start or a renewal, a logout still
// owed at the start, and `session.end()` (the account was deleted, the password was reset). A start without a
// connection leaves the status `unknown`, so it keeps the key.

export const LAST_ACCOUNT_KEY = 'smoke-detector.last-account';

/** The id of the account last signed in here (`null`: none, or storage cannot be reached). */
export function lastAccount(): string | null {
  try {
    const kept = localStorage.getItem(LAST_ACCOUNT_KEY);

    return kept === '' ? null : kept;
  } catch {
    return null;
  }
}

export function rememberLastAccount(userId: string): void {
  try {
    localStorage.setItem(LAST_ACCOUNT_KEY, userId);
  } catch {
    // Without storage there is no offline start: the app says it has no connection, as before.
  }
}

function forgetLastAccount(): void {
  try {
    localStorage.removeItem(LAST_ACCOUNT_KEY);
  } catch {
    // Nothing kept.
  }
}

/** Forgets the account whenever the session ends here (see above). Returns the function that stops it. */
export function forgetWhenSignedOut(session: Pick<Session, 'onChange'>): () => void {
  return session.onChange((status) => {
    if (status === 'signedOut') {
      forgetLastAccount();
    }
  });
}
