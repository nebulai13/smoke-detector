import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenSomebodyIsSignedIn, member, problem, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// What the audit of the settings screen found (3 December 2026): an alert that outlives its reason, an explanation
// a screen reader does not hear with its switch, an export without tests for its failures, and a logout that left
// more on the device than it said.

type Schemas = components['schemas'];
type Settings = Schemas['Settings'];

const NOTIFICATIONS: Schemas['NotificationSettings'] = {
  checkInReminder: true,
  reminderTime: '20:00',
  streakAtRisk: true,
  duels: true,
  leagues: true,
  reactions: true,
  nudges: true,
  badges: true,
  quietHours: { from: '22:00', until: '08:00' },
};

async function open(settings: Settings = { milestoneSharing: 'from_two_weeks', showInFriendsFeed: true }, me: Me = member()) {
  givenSomebodyIsSignedIn({ me });
  server.use(
    http.get(`${BASE}/me/settings`, () => HttpResponse.json(settings)),
    http.get(`${BASE}/me/notification-settings`, () => HttpResponse.json(NOTIFICATIONS)),
  );
  const app = renderApp('/settings');
  await screen.findByRole('heading', { level: 1, name: 'Settings' });

  return { app, me };
}

/** A part of the screen, once it has loaded what it shows (or has said that it could not). */
async function part(name: string): Promise<HTMLElement> {
  const region = await screen.findByRole('region', { name });
  await waitFor(() => {
    expect(within(region).queryByText(/^(Loading…|Lädt…)$/)).not.toBeInTheDocument();
  });

  return region;
}

describe('settings: what the audit found', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  });

  it('FR-GAME-09: once a choice is made, nothing asks for a choice any more', async () => {
    const { app } = await open({ milestoneSharing: 'friends_of_friends' as Settings['milestoneSharing'], showInFriendsFeed: true });
    const privacy = await part('What friends see');
    await app.user.click(within(privacy).getByRole('button', { name: 'Save' }));
    await screen.findByRole('alert');

    await app.user.click(within(privacy).getByRole('radio', { name: /^None/ }));

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(privacy).not.toHaveTextContent('Please choose what friends see of your health milestones.');
    expect(privacy).not.toHaveTextContent('one this version of the app does not know');
  });

  it('NFR-09: the switch for the friends’ feed is read out with what switching it off does', async () => {
    await open();

    const box = within(await part('What friends see')).getByRole('checkbox', { name: 'Show my achievements in my friends’ feed' });
    expect(box).toHaveAccessibleDescription(/do not appear in your friends’ feed/);
  });

  it('FR-ACC-09: choices not saved yet in another part are still there after the language was changed', async () => {
    const me = member({ locale: 'en' });
    const { app } = await open(undefined, me);
    server.use(http.patch(`${BASE}/me`, () => HttpResponse.json({ ...me, locale: 'de' })));
    const privacy = await part('What friends see');
    await app.user.click(within(privacy).getByRole('radio', { name: /^None/ }));
    const profile = await part('Profile');

    await app.user.selectOptions(within(profile).getByRole('combobox', { name: 'Language' }), 'de');
    await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

    await screen.findByRole('heading', { level: 1, name: 'Einstellungen' });
    const sharing = within(await part('Was Freunde sehen')).getByRole('radiogroup');
    expect(within(sharing).getAllByRole('radio').find((radio) => (radio as HTMLInputElement).checked)).toHaveAttribute('value', 'private');
  });

  describe('the export', () => {
    const givenAFileCanBeHandedOver = () => {
      const made: Blob[] = [];
      Object.assign(URL, { createObjectURL: (blob: Blob) => (made.push(blob), 'blob:export'), revokeObjectURL: vi.fn() });
      const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);

      return { made, click };
    };

    it('FR-ACC-07: an export that fails says so, hands over nothing, and can be asked for again', async () => {
      const { app } = await open();
      const file = givenAFileCanBeHandedOver();
      let fail = true;
      server.use(http.get(`${BASE}/me/export`, () => (fail ? problem(503, 'service_unavailable') : HttpResponse.json({ account: {} }))));
      const data = await part('Your data');

      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));

      expect(await screen.findByRole('alert')).toBeInTheDocument();
      expect(file.click).not.toHaveBeenCalled();
      expect(file.made).toHaveLength(0);
      expect(within(data).queryByRole('status')).not.toBeInTheDocument();

      fail = false;
      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));

      expect(await within(data).findByRole('status')).toHaveTextContent('Your data was downloaded as a file.');
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    });

    it('FR-ACC-07: a second click while the export is on its way asks for nothing more', async () => {
      const { app } = await open();
      const file = givenAFileCanBeHandedOver();
      let release: () => void = () => undefined;
      const held = new Promise<void>((resolve) => {
        release = resolve;
      });
      let asked = 0;
      server.use(
        http.get(`${BASE}/me/export`, async () => {
          asked += 1;
          await held;

          return HttpResponse.json({ account: {} });
        }),
      );
      const data = await part('Your data');

      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));
      await waitFor(() => {
        expect(asked).toBe(1);
      });
      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));
      release();

      await within(data).findByRole('status');
      expect(asked).toBe(1);
      expect(file.click).toHaveBeenCalledTimes(1);
    });

    it('FR-ACC-07: nothing of the export is written to the device’s storage or to the console', async () => {
      const { app } = await open();
      givenAFileCanBeHandedOver();
      const said = [vi.spyOn(console, 'log'), vi.spyOn(console, 'info'), vi.spyOn(console, 'warn'), vi.spyOn(console, 'error'), vi.spyOn(console, 'debug')];
      server.use(http.get(`${BASE}/me/export`, () => HttpResponse.json({ logs: [{ note: 'a-secret-of-the-export' }] })));
      const data = await part('Your data');

      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));
      await within(data).findByRole('status');

      const stored = [...Object.entries(localStorage), ...Object.entries(sessionStorage)].flat().join(' ');
      expect(stored).not.toContain('a-secret-of-the-export');
      expect(JSON.stringify(said.flatMap((spy) => spy.mock.calls))).not.toContain('a-secret-of-the-export');
      expect(document.body).not.toHaveTextContent('a-secret-of-the-export');
    });
  });
});

describe('logging out: what the audit found', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('NFR-03: logging out from the dashboard leaves no key of the account in the device’s storage', async () => {
    const signedIn = givenSomebodyIsSignedIn();
    // What the app keeps per account: the product logged last, and the badges it has shown.
    localStorage.setItem(`smoke-detector.last-product.${signedIn.me.id}`, 'cigarette');
    localStorage.setItem(`smoke-detector.shown-badges.${signedIn.me.id}`, '["first_check_in"]');
    server.use(http.post(`${BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })));
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(screen.getByRole('button', { name: 'Log out' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(Object.keys(localStorage).filter((key) => key.includes(signedIn.me.id))).toEqual([]);
  });
});
