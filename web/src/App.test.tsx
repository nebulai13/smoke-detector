import { render, screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { App } from '@/App';
import { server } from '@/test/server';

// The app as the browser starts it: its own origin, its own address bar, the language of the browser.

describe('App', () => {
  it('starts at the address of the browser, against the API of its own origin', async () => {
    server.use(
      http.post(`${window.location.origin}/api/v1/auth/refresh`, () =>
        HttpResponse.json({ type: 'unauthorized', title: 'Unauthorized', status: 401 }, { status: 401, headers: { 'Content-Type': 'application/problem+json' } }),
      ),
    );

    render(<App />);

    // Nobody is signed in: the login, in German or English as the browser asks.
    expect(await screen.findByRole('heading', { level: 1, name: /^(Log in|Anmelden)$/ })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/login');
  });
});
