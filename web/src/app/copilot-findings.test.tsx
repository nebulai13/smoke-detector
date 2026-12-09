import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { createServices } from '@/app/services';
import { BASE, givenAnAccount, newcomer, problem, renderApp, tokenFor } from '@/test/app';
import { server } from '@/test/server';

// Findings of the Copilot audits of the step 8 pull requests (2026-12-09) that were accepted.

const BOB = '0193a000-0000-7000-8000-00000000b0b0';
const session = (userId: string) => ({ accessToken: tokenFor(userId), tokenType: 'Bearer', expiresIn: 900 });

describe('the onboarding belongs to one account', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('NFR-03: a plan is never saved with the token of somebody who logged in in another tab meanwhile', async () => {
    const me = newcomer();
    givenAnAccount({ me });
    const seen: (string | null)[] = [];
    server.use(
      http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))),
      http.put(`${BASE}/me/plan`, ({ request }) => {
        seen.push(request.headers.get('Authorization'));

        // Her token is not good any more.
        return problem(401, 'unauthorized');
      }),
    );
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'Your plan' });
    // The renewal answers with Bob's token: he logged in in another tab.
    server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(BOB))));

    await app.user.type(screen.getByLabelText('How many do you smoke on a normal day?'), '12');
    await app.user.type(screen.getByLabelText('How many a day do you want to get to?'), '6');
    await app.user.click(screen.getByRole('button', { name: 'Start' }));

    await waitFor(() => {
      expect(app.services.session.userId()).toBe(BOB);
    });
    // Once, with her token. Her plan never goes to his account.
    expect(seen).toEqual([`Bearer ${tokenFor(me.id)}`]);
  });

  it('NFR-03: logging out of the onboarding leaves no waiting log of the account on the device', async () => {
    const me = newcomer();
    givenAnAccount({ me });
    server.use(
      http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(session(me.id))),
      http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })),
    );
    const app = renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'Your plan' });
    // A log from before (the plan can be missing for an account that has logged: the dashboard then leads here).
    await (await app.services.logbookFor(me.id)).log({ productType: 'cigarette' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    await waitFor(() => {
      expect(app.where()).toBe('/login');
    });
    await waitFor(async () => {
      expect(await (await createServices({ baseUrl: BASE }).logbookFor(me.id)).pending()).toBe(0);
    });
  });
});

describe('lists', () => {
  // Safari with VoiceOver drops the list (and its number of entries) when the markers are styled away, unless the
  // role is written out. Every list of the app is styled, so every list says its role.
  const sources = (directory: string): string[] =>
    readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
      const path = join(directory, entry.name);
      if (entry.isDirectory()) {
        return sources(path);
      }

      return /\.tsx$/.test(entry.name) && !/\.test\.tsx$/.test(entry.name) ? [path] : [];
    });

  it('NFR-09: every list names its role', () => {
    const without = sources(join(process.cwd(), 'src')).flatMap((path) =>
      [...readFileSync(path, 'utf8').matchAll(/<(?:ul|ol)\b[^>]*>/g)].filter(([tag]) => !/\brole="list"/.test(tag)).map(([tag]) => `${path}: ${tag}`),
    );

    expect(without).toEqual([]);
  });
});
