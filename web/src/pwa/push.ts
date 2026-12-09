// What the service worker does with a push message (HLD §6.3, §4.15; FR-NOTIF-01, FR-NOTIF-02): pure functions,
// so that they are tested under Vitest; `sw/sw.ts` only hands the browser's events to them. They are checked with
// the types of a page and of a worker, so they use nothing that only one of the two has.
//
// The server sends a small JSON text: `title` and `body` (written by the server in the user's language), `type`, and
// at most the ids of a friend or a duel. The notification shows the title and the body, replaces an earlier one of
// the same type, and keeps only the screen a tap leads to. Nothing of the ids is shown or kept: the screen a type
// belongs to is enough, and an id kept with a notification would sit in the browser's notification centre.
//
// Every push shows something, also one that cannot be read: a subscription made with `userVisibleOnly` promises the
// browser that, and a browser takes the permission away from a site whose pushes show nothing.

/** The name shown when a message brings no title of its own. */
export const APP_NAME = 'Smoke Detector';

/**
 * The screens a notification may lead to, by the type of the message. A type not here leads to the start. A Map,
 * not an object: a type named like a part of every object (`constructor`, `__proto__`) finds nothing in it.
 */
const PATHS: ReadonlyMap<string, string> = new Map([
  ['check_in_reminder', ''],
  ['streak_at_risk', ''],
  ['nudge', ''],
  ['duel_invitation', 'duels'],
  ['duel_started', 'duels'],
  ['duel_result', 'duels'],
  ['league_overtaken', 'leagues'],
  ['reaction', 'feed'],
  ['badge_earned', 'progress'],
]);

/** Every path a tap may lead to: nothing else is ever opened, whatever a notification carries. */
const KNOWN_PATHS: ReadonlySet<string> = new Set(PATHS.values());

/** What a tap needs: the screen inside the app, relative to its folder. */
export interface NotificationTarget {
  path: string;
}

export interface ShownNotification {
  title: string;
  options: { body: string; data: NotificationTarget; tag?: string };
}

/** A type as the server writes them (`duel_invitation`): used as the tag, nothing else is. */
const TYPE = /^[a-z][a-z0-9_]{0,63}$/;

function parsed(text: string | null): unknown {
  if (text === null || text === '') {
    return null;
  }
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return null;
  }
}

/** The notification for a push message's text (`null`: a push without data). Never throws. */
export function notificationOf(text: string | null): ShownNotification {
  const message = parsed(text);
  if (typeof message !== 'object' || message === null || Array.isArray(message)) {
    return { title: APP_NAME, options: { body: '', data: { path: '' } } };
  }
  const { title, body, type } = message as Record<string, unknown>;
  if (typeof title !== 'string' || title === '') {
    return { title: APP_NAME, options: { body: '', data: { path: '' } } };
  }
  const known = typeof type === 'string' && TYPE.test(type) ? type : null;
  const options: ShownNotification['options'] = {
    body: typeof body === 'string' ? body : '',
    data: { path: (known === null ? undefined : PATHS.get(known)) ?? '' },
  };
  if (known !== null) {
    // A second message of the same kind replaces the first instead of piling up.
    options.tag = known;
  }

  return { title, options };
}

/**
 * The address a tap opens: the screen of the notification's data inside the app's folder (`scope`), or the start
 * of the app for anything else (no data, another site, a way out of the folder).
 */
export function targetOf(data: unknown, scope: string): string {
  const path = typeof data === 'object' && data !== null && 'path' in data ? data.path : undefined;
  const known = typeof path === 'string' && KNOWN_PATHS.has(path) ? path : '';

  return new URL(known, scope).href;
}
