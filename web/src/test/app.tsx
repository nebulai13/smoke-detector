import { render } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { MemoryRouter, useLocation, useNavigate } from 'react-router';

import { AppShell } from '@/app/AppShell';
import { createServices, type Services } from '@/app/services';
import { server } from '@/test/server';

// What the screen tests share: the app at a path of its own, against the mocked server.

export const BASE = 'http://api.test/api/v1';
export const SESSION = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 };

export const problem = (status: number, type: string, extra: object = {}, headers: Record<string, string> = {}) =>
  HttpResponse.json({ type, title: type, status, ...extra }, { status, headers: { 'Content-Type': 'application/problem+json', ...headers } });

export const invalid = (...errors: { field: string; code: string }[]) =>
  problem(422, 'validation_failed', { errors: errors.map((error) => ({ ...error, message: `The server says: ${error.code}` })) });

/** Nobody is signed in: the refresh cookie is missing or no good. */
export function givenNobodyIsSignedIn(): void {
  server.use(http.post(`${BASE}/auth/refresh`, () => problem(401, 'unauthorized')));
}

/** Somebody is signed in: the refresh cookie is good. */
export function givenSomebodyIsSignedIn(): void {
  server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(SESSION)));
}

/** The bodies of the requests a handler got, in order, as the server would read them. */
export function recorded<T = unknown>(): { bodies: T[]; note: (request: Request) => Promise<void> } {
  const bodies: T[] = [];

  return {
    bodies,
    note: async (request) => {
      bodies.push((await request.clone().json()) as T);
    },
  };
}

function Where() {
  const location = useLocation();
  const navigate = useNavigate();

  // A div, not an output: an output has the role "status" and would be found by the tests that look for one.
  // Hidden from the tests' queries by role, like the back button of the browser, which is not in the page.
  return (
    <div aria-hidden="true">
      <div data-testid="where">{`${location.pathname}${location.search}`}</div>
      <span
        data-testid="back"
        onClick={() => {
          void navigate(-1);
        }}
      />
    </div>
  );
}

export interface RenderedApp {
  user: ReturnType<typeof userEvent.setup>;
  services: Services;
  /** The path and query the app is at now. */
  where: () => string;
  /** The back button of the browser. */
  back: () => Promise<void>;
}

export function renderApp(path: string, options: { language?: 'de' | 'en' } = {}): RenderedApp {
  const services = createServices({ baseUrl: BASE });
  const view = render(
    <MemoryRouter initialEntries={[path]}>
      <AppShell services={services} language={options.language ?? 'en'} />
      <Where />
    </MemoryRouter>,
  );

  const user = userEvent.setup();

  return {
    user,
    services,
    where: () => view.getByTestId('where').textContent ?? '',
    back: () => user.click(view.getByTestId('back')),
  };
}
