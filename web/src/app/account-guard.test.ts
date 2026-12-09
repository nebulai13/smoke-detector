import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { createServices } from '@/app/services';
import { WrongAccountError } from '@/core/api/errors';
import { userIdOfToken } from '@/core/session/session';
import { BASE, day, progress, tokenFor } from '@/test/app';
import { server } from '@/test/server';

// Whose token the session holds, and the guard that keeps one account's requests from going out with
// another account's token (HLD §6.2 "Changed after the audits of 2026-12-02"; NFR-03).

const ANNA = '0193a000-0000-7000-8000-00000000000a';
const BOB = '0193a000-0000-7000-8000-00000000000b';

const session = (userId: string) => ({ accessToken: tokenFor(userId), tokenType: 'Bearer', expiresIn: 900 });

describe('whose token it is', () => {
  it('NFR-03: reads the user from the payload of the token', () => {
    expect(userIdOfToken(tokenFor(ANNA))).toBe(ANNA);
  });

  it.each([
    ['no token', null],
    ['an empty token', ''],
    ['a token that is no JWT', 'access-1'],
    ['a payload that is no base64url', 'a.%%%.c'],
    ['a payload that is no JSON', `a.${btoa('not json')}.c`],
    ['a payload that is no object', `a.${btoa('"text"')}.c`],
    ['a payload without a subject', `a.${btoa('{"iat":1}')}.c`],
    ['a subject that is no text', `a.${btoa('{"sub":7}')}.c`],
    ['an empty subject', `a.${btoa('{"sub":""}')}.c`],
  ])('NFR-03: %s names nobody', (_what, token) => {
    expect(userIdOfToken(token)).toBeNull();
  });

  it('NFR-03: a payload with characters outside ASCII is read as UTF-8', () => {
    const payload = btoa(String.fromCharCode(...new TextEncoder().encode('{"sub":"ä-1","name":"Zoë"}')))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');

    expect(userIdOfToken(`a.${payload}.c`)).toBe('ä-1');
  });

  it('NFR-03: the session says whose token it holds, and tells when that changes', async () => {
    const services = createServices({ baseUrl: BASE });
    const heard: (string | null)[] = [];
    services.session.onUserChange((userId) => heard.push(userId));
    expect(services.session.userId()).toBeNull();

    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(ANNA))));
    await services.session.restore();
    expect(services.session.userId()).toBe(ANNA);

    // The same user again is no change.
    await services.session.refresh();
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(BOB))));
    await services.session.refresh();

    expect(services.session.userId()).toBe(BOB);
    expect(heard).toEqual([ANNA, BOB]);
  });
});

describe('the API of one account', () => {
  it('NFR-03: sends with the token of that account', async () => {
    const services = createServices({ baseUrl: BASE });
    let authorization: string | null = null;
    server.use(
      http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(ANNA))),
      http.get(`${BASE}/me/dashboard`, ({ request }) => {
        authorization = request.headers.get('Authorization');

        return HttpResponse.json({ today: day(), progress: progress() });
      }),
    );
    await services.session.restore();

    await services.apiFor(ANNA).GET('/me/dashboard');

    expect(authorization).toBe(`Bearer ${tokenFor(ANNA)}`);
  });

  it('NFR-03: sends nothing with the token of somebody else', async () => {
    const services = createServices({ baseUrl: BASE });
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(BOB))));
    await services.session.restore();

    // No handler for the dashboard: a request would fail the test in another way.
    await expect(services.apiFor(ANNA).GET('/me/dashboard')).rejects.toBeInstanceOf(WrongAccountError);
  });

  it('NFR-03: a token that becomes somebody else\'s while a request is renewed is not used for the second try', async () => {
    const services = createServices({ baseUrl: BASE });
    const seen: (string | null)[] = [];
    server.use(
      http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(ANNA))),
      http.post(`${BASE}/logs/sync`, ({ request }) => {
        seen.push(request.headers.get('Authorization'));

        // Anna's token is not good any more (it ran out, or she logged out in another tab).
        return HttpResponse.json({ type: 'unauthorized', title: 'Unauthorized', status: 401 }, { status: 401, headers: { 'Content-Type': 'application/problem+json' } });
      }),
    );
    await services.session.restore();
    // The renewal answers with Bob's token: he logged in in another tab meanwhile.
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(BOB))));

    const sending = services.apiFor(ANNA).POST('/logs/sync', {
      body: { items: [{ id: '0193a000-0000-7000-8000-0000000000aa', smokedAt: '2026-12-02T08:00:00Z', productType: 'cigarette', count: 1 }] },
    });

    await expect(sending).rejects.toBeInstanceOf(WrongAccountError);
    // Once, with Anna's token. Never with Bob's.
    expect(seen).toEqual([`Bearer ${tokenFor(ANNA)}`]);
  });

  it('NFR-03: a token that names nobody is not held back', async () => {
    const services = createServices({ baseUrl: BASE });
    let asked = 0;
    server.use(
      http.post(`${BASE}/auth/refresh`, () => HttpResponse.json({ accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 })),
      http.get(`${BASE}/me/dashboard`, () => {
        asked += 1;

        return HttpResponse.json({ today: day(), progress: progress() });
      }),
    );
    await services.session.restore();

    await services.apiFor(ANNA).GET('/me/dashboard');

    expect(asked).toBe(1);
  });
});
