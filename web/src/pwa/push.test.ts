// @vitest-environment node
import { describe, expect, it } from 'vitest';

import { notificationOf, targetOf } from '@/pwa/push';

// What the service worker does with a push message (HLD §6.3, §4.15; SRS FR-NOTIF-01, FR-NOTIF-02; approved by the
// owner on 2026-12-08). The server sends a small JSON text: `title`, `body`, `type` and at most the ids of a friend
// or a duel. The worker shows it and, when it is tapped, opens the app at the screen the type belongs to.

const SCOPE = 'https://app.example.org/';

const message = (over: object = {}) => JSON.stringify({ title: 'Bob challenged you', body: 'A duel over 7 days.', type: 'duel_invitation', duelId: '0193a000-0000-7000-8000-00000000d0e1', ...over });

describe('a push message as a notification', () => {
  it('FR-NOTIF-01: shows the title and the body the server sent', () => {
    const shown = notificationOf(message());

    expect(shown.title).toBe('Bob challenged you');
    expect(shown.options.body).toBe('A duel over 7 days.');
  });

  it.each([
    ['check_in_reminder', ''],
    ['streak_at_risk', ''],
    ['nudge', ''],
    ['duel_invitation', 'duels'],
    ['duel_started', 'duels'],
    ['duel_result', 'duels'],
    ['league_overtaken', 'leagues'],
    ['reaction', 'feed'],
    ['badge_earned', 'progress'],
  ])('FR-NOTIF-02: a tap on "%s" leads to "%s"', (type, path) => {
    expect(notificationOf(message({ type })).options.data).toEqual({ path });
  });

  it('a type this version does not know leads to the start of the app', () => {
    expect(notificationOf(message({ type: 'something_new' })).options.data).toEqual({ path: '' });
  });

  it.each(['constructor', 'toString', '__proto__', 'hasOwnProperty'])('a type named like a part of every object ("%s") is a type this version does not know', (type) => {
    // Found by an audit on 2026-12-09: the path became a function, and the browser refused to show the notification.
    const shown = notificationOf(message({ type }));

    expect(shown.options.data).toEqual({ path: '' });
    expect(() => structuredClone(shown.options.data)).not.toThrow();
  });

  it('a second message of the same kind replaces the first instead of piling up', () => {
    expect(notificationOf(message()).options.tag).toBe('duel_invitation');
    expect(notificationOf(message({ type: 'nudge' })).options.tag).toBe('nudge');
  });

  it('nothing of the ids in the message is shown or kept with the notification', () => {
    const shown = notificationOf(message({ friendId: '0193a000-0000-7000-8000-00000000b0b0' }));

    expect(JSON.stringify(shown)).not.toContain('0193a000');
  });

  it.each([
    ['no text at all', null],
    ['an empty text', ''],
    ['a text that is no JSON', 'hello'],
    ['JSON that is no object', '[1,2]'],
    ['an object without a title', JSON.stringify({ body: 'x', type: 'nudge' })],
    ['a title that is no text', JSON.stringify({ title: 5, body: 'x', type: 'nudge' })],
  ])('%s still shows something: a browser takes the permission away from a site whose pushes show nothing', (_name, text) => {
    const shown = notificationOf(text);

    expect(shown.title).toBe('Smoke Detector');
    expect(shown.options.body).toBe('');
    expect(shown.options.data).toEqual({ path: '' });
  });

  it('a body that is missing or no text is shown as an empty one', () => {
    expect(notificationOf(JSON.stringify({ title: 'Hello', type: 'nudge' })).options.body).toBe('');
    expect(notificationOf(JSON.stringify({ title: 'Hello', body: { a: 1 }, type: 'nudge' })).options.body).toBe('');
  });
});

describe('where a tap leads', () => {
  it('to the screen inside the app, also for an app below a folder', () => {
    expect(targetOf({ path: 'duels' }, SCOPE)).toBe('https://app.example.org/duels');
    expect(targetOf({ path: '' }, SCOPE)).toBe('https://app.example.org/');
    expect(targetOf({ path: 'feed' }, 'https://example.org/smoke-detector/')).toBe('https://example.org/smoke-detector/feed');
  });

  it.each([
    ['nothing', undefined],
    ['no object', 'duels'],
    ['a path that is no text', { path: 5 }],
    ['another site', { path: 'https://elsewhere.example/duels' }],
    ['another site without a scheme', { path: '//elsewhere.example/duels' }],
    ['a way out of the folder', { path: '../other' }],
  ])('%s leads to the start of the app and nowhere else', (_name, data) => {
    expect(targetOf(data, 'https://example.org/smoke-detector/')).toBe('https://example.org/smoke-detector/');
  });
});
