import { render } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { MemoryRouter, useLocation, useNavigate } from 'react-router';

import { AppShell } from '@/app/AppShell';
import { createServices, type Services } from '@/app/services';
import type { components } from '@/api/schema';
import { server } from '@/test/server';

// What the screen tests share: the app at a path of its own, against the mocked server.

export const BASE = 'http://api.test/api/v1';
export const SESSION = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 };

const base64Url = (value: object): string => btoa(JSON.stringify(value)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

/** An access token as the server makes it, for that user (its signature is none of the app's business). */
export const tokenFor = (userId: string): string => `${base64Url({ typ: 'JWT', alg: 'HS256' })}.${base64Url({ sub: userId, iat: 1, exp: 2 })}.signature`;

export const problem = (status: number, type: string, extra: object = {}, headers: Record<string, string> = {}) =>
  HttpResponse.json({ type, title: type, status, ...extra }, { status, headers: { 'Content-Type': 'application/problem+json', ...headers } });

export const invalid = (...errors: { field: string; code: string }[]) =>
  problem(422, 'validation_failed', { errors: errors.map((error) => ({ ...error, message: `The server says: ${error.code}` })) });

/** Nobody is signed in: the refresh cookie is missing or no good. */
export function givenNobodyIsSignedIn(): void {
  server.use(http.post(`${BASE}/auth/refresh`, () => problem(401, 'unauthorized')));
}

type Schemas = components['schemas'];
export type Me = Schemas['Me'];
export type Day = Schemas['Day'];
export type Progress = Schemas['Progress'];
export type Dashboard = Schemas['Dashboard'];

/** The local day the mocked server calls today. */
export const TODAY = '2026-12-02';
export const YESTERDAY = '2026-12-01';
export const TWO_DAYS_AGO = '2026-11-30';

export const day = (over: Partial<Day> = {}): Day => ({ date: TODAY, count: 3, limit: 5, remaining: 2, checkedIn: false, status: 'provisional', ...over });

export const progress = (over: Partial<Progress> = {}): Progress => ({
  checkInStreak: { current: 3, longest: 9 },
  underLimitStreak: { current: 2, longest: 4 },
  freezes: 1,
  xp: 140,
  level: { number: 2, xpIntoLevel: 40, xpForNextLevel: 150 },
  provisional: false,
  ...over,
});

/** An account that has not done the onboarding. Every call makes a user of its own, with a logbook of its own. */
export const newcomer = (over: Partial<Me> = {}): Me => ({
  id: crypto.randomUUID(),
  email: 'kim@example.org',
  displayName: 'Kim',
  avatar: 'avatar-01',
  locale: 'en',
  timeZone: 'Europe/Vienna',
  onboardingComplete: false,
  ...over,
});

/** An account with a plan. */
export const member = (over: Partial<Me> = {}): Me => ({
  ...newcomer(),
  onboardingComplete: true,
  plan: { goalMode: 'reduce', target: 4, taperSpeed: 'normal', defaultProduct: 'cigarette', startDate: '2026-11-20', baseline: 7.4, dailyLimit: 5 },
  ...over,
});

export interface SignedIn {
  me: Me;
  /** What `GET /me/dashboard` answers from now on. */
  setDashboard: (dashboard: Dashboard) => void;
  /** How often the dashboard was asked for. */
  dashboardRequests: () => number;
}

export interface Given {
  me?: Me;
  dashboard?: Dashboard;
  earlierDays?: Day[];
}

/**
 * Somebody is signed in: the refresh cookie is good, and the account answers (`givenAnAccount`).
 */
export function givenSomebodyIsSignedIn(given: Given = {}): SignedIn {
  server.use(http.post(`${BASE}/auth/refresh`, () => HttpResponse.json(SESSION)));

  return givenAnAccount(given);
}

/**
 * The account, the dashboard and the earlier days answer (to whoever has a session: after a login, say).
 * Default: an account with a plan, three of five today, no earlier day open, no nudge. Nothing else answers: a test that
 * logs or checks in registers that itself.
 */
export function givenAnAccount(given: Given = {}): SignedIn {
  const me = given.me ?? member();
  let dashboard = given.dashboard ?? { today: day(), progress: progress() };
  let asked = 0;
  server.use(
    http.get(`${BASE}/me`, () => HttpResponse.json(me)),
    http.get(`${BASE}/me/dashboard`, () => {
      asked += 1;

      return me.onboardingComplete ? HttpResponse.json(dashboard) : problem(409, 'plan_required');
    }),
    http.get(`${BASE}/days`, () => HttpResponse.json({ days: given.earlierDays ?? [] })),
    // Nobody nudged the user: a test about nudges registers its own answer.
    http.get(`${BASE}/nudges`, () => HttpResponse.json({ nudges: [] })),
  );

  return {
    me,
    setDashboard: (next) => {
      dashboard = next;
    },
    dashboardRequests: () => asked,
  };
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
      <div data-testid="where">{`${location.pathname}${location.search}${location.hash}`}</div>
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
  /** The path, query and fragment the app is at now. */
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
