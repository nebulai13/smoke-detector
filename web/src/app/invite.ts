import { createContext, useContext } from 'react';

// The invite code of a friend (FR-FRND-01; HLD §4.7): ten characters out of `23456789ABCDEFGHJKLMNPQRSTUVWXYZ`.
// The link the server builds is `<app>/invite#<code>`: the code is behind a `#`, which a browser never sends.

/**
 * The code as the app sends it: without the spaces a chat program adds and the dashes a careful friend puts in
 * (anywhere in it, of any kind), in capitals.
 */
export const normalizeCode = (typed: string): string => typed.replace(/[\s\-\u2010-\u2015\u2212]/gu, '').toUpperCase();

/** What is wrong with a (normalized) code, or `null` when it can be sent. */
export type CodeProblem = 'required' | 'format' | 'ambiguous';

export function checkCode(code: string): CodeProblem | null {
  if (code === '') {
    return 'required';
  }
  if (!/^[A-Z0-9]{10}$/.test(code)) {
    return 'format';
  }
  if (/[01IO]/.test(code)) {
    return 'ambiguous';
  }

  return null;
}

/**
 * An invite link that was opened, held in memory (never in storage, never in the address after the shell took it
 * out) until the friends screen sends it. `code` is `null` for a link whose code cannot be sent.
 */
export interface HeldInvite {
  code: string | null;
}

/** The code of an invite link's hash (`#K7M2QX9RTB`), or `null` when it holds no code that can be sent. */
export function codeOfHash(hash: string): string | null {
  let text: string;
  try {
    text = decodeURIComponent(hash.replace(/^#/, ''));
  } catch {
    return null;
  }
  const code = normalizeCode(text);

  return checkCode(code) === null ? code : null;
}

export interface Invites {
  /** The invite link waiting to be answered, for what the screens say and where they lead. */
  held: HeldInvite | null;
  /** Hands the waiting invite to the one who sends it, once: a second call gets `null`. */
  take: () => HeldInvite | null;
}

export const InviteContext = createContext<Invites>({ held: null, take: () => null });

export const useInvites = (): Invites => useContext(InviteContext);

/** Where the app goes once somebody is signed in with a plan: the friends screen while an invite link waits. */
export const homeOf = (invites: Invites): string => (invites.held === null ? '/' : '/friends');
