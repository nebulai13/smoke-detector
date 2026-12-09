import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import type { components } from '@/api/schema';
import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, invalid, member, problem, recorded, renderApp, type Me } from '@/test/app';
import { server } from '@/test/server';

// Settings (HLD §6.2, slice 5a; SRS FR-ACC-07, FR-ACC-09, FR-GAME-09, FR-SOC-01, FR-NOTIF-03): the profile, what
// friends see, the notifications, and the export of the user's data. Every part is saved by itself and says what
// the server answered: the screen never shows a setting as saved that the server did not take.

type Schemas = components['schemas'];
type Settings = Schemas['Settings'];
type NotificationSettings = Schemas['NotificationSettings'];

const SETTINGS: Settings = { milestoneSharing: 'from_two_weeks', showInFriendsFeed: true };

const NOTIFICATIONS: NotificationSettings = {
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

interface Given {
  me?: Me;
  settings?: Settings | Response;
  notifications?: NotificationSettings | Response;
}

function givenSettings(given: Given = {}) {
  const answer = (value: object | Response) => (value instanceof Response ? value.clone() : HttpResponse.json(value));
  let settings = given.settings ?? SETTINGS;
  let notifications = given.notifications ?? NOTIFICATIONS;
  server.use(
    http.get(`${BASE}/me/settings`, () => answer(settings)),
    http.get(`${BASE}/me/notification-settings`, () => answer(notifications)),
  );

  return {
    setSettings: (next: Settings) => {
      settings = next;
    },
    setNotifications: (next: NotificationSettings) => {
      notifications = next;
    },
  };
}

async function open(given: Given = {}) {
  const account = givenSomebodyIsSignedIn({ me: given.me ?? member() });
  const server_ = givenSettings(given);
  const app = renderApp('/settings');
  await screen.findByRole('heading', { level: 1, name: account.me.locale === 'de' ? 'Einstellungen' : 'Settings' });

  return { app, account, server: server_ };
}

/** A part of the screen, once it has loaded what it shows (or has said that it could not). */
async function part(name: string): Promise<HTMLElement> {
  const region = await screen.findByRole('region', { name });
  await waitFor(() => {
    expect(within(region).queryByText(/^(Loading…|Lädt…)$/)).not.toBeInTheDocument();
  });

  return region;
}

describe('settings', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  });

  it('the main menu leads to the settings', async () => {
    givenSomebodyIsSignedIn();
    givenSettings();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'More' }));
    await app.user.click(within(await screen.findByRole('main')).getByRole('link', { name: /^Settings/ }));

    expect(await screen.findByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument();
    expect(app.where()).toBe('/settings');
  });

  it('FR-ACC-09: nobody who is signed out sees the settings', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/settings');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  describe('profile', () => {
    it('FR-ACC-09: the profile shows the account as it is, and the email address as something that cannot be changed here', async () => {
      await open({ me: member({ displayName: 'Kim', avatar: 'avatar-03', locale: 'en', timeZone: 'Europe/Vienna', email: 'kim@example.org' }) });

      const profile = await part('Profile');
      expect(within(profile).getByRole('textbox', { name: 'Display name' })).toHaveValue('Kim');
      expect(within(within(profile).getByRole('radiogroup', { name: 'Avatar' })).getAllByRole('radio')).toHaveLength(12);
      expect(within(profile).getByRole('radio', { name: 'Avatar 3' })).toBeChecked();
      expect(within(profile).getByRole('combobox', { name: 'Language' })).toHaveValue('en');
      expect(within(profile).getByRole('combobox', { name: 'Time zone' })).toHaveValue('Europe/Vienna');
      expect(within(profile).getByText('kim@example.org')).toBeInTheDocument();
      expect(within(profile).queryByRole('textbox', { name: /mail/i })).not.toBeInTheDocument();
    });

    it('FR-ACC-09: only what was changed is sent, and the screen shows the account the server answered with', async () => {
      const me = member({ displayName: 'Kim' });
      const { app } = await open({ me });
      const sent = recorded();
      server.use(
        http.patch(`${BASE}/me`, async ({ request }) => {
          await sent.note(request);

          // The server trims the name.
          return HttpResponse.json({ ...me, displayName: 'Kim B.', avatar: 'avatar-07' });
        }),
      );
      const profile = await part('Profile');

      await app.user.clear(within(profile).getByRole('textbox', { name: 'Display name' }));
      await app.user.type(within(profile).getByRole('textbox', { name: 'Display name' }), ' Kim B. ');
      await app.user.click(within(profile).getByRole('radio', { name: 'Avatar 7' }));
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      expect(await within(profile).findByRole('status')).toHaveTextContent('Profile saved.');
      expect(sent.bodies).toEqual([{ displayName: ' Kim B. ', avatar: 'avatar-07' }]);
      expect(within(profile).getByRole('textbox', { name: 'Display name' })).toHaveValue('Kim B.');
      expect(within(profile).getByRole('radio', { name: 'Avatar 7' })).toBeChecked();
    });

    it('FR-ACC-09: with nothing changed nothing is sent, and it says so', async () => {
      const { app } = await open();
      const profile = await part('Profile');
      // No handler for PATCH /me: asking would fail.

      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      expect(await within(profile).findByRole('status')).toHaveTextContent('Nothing was changed.');
      expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    });

    it('FR-ACC-09, FR-I18N-01: a changed language changes the app at once', async () => {
      const me = member({ locale: 'en' });
      const { app } = await open({ me });
      const sent = recorded();
      server.use(
        http.patch(`${BASE}/me`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json({ ...me, locale: 'de' });
        }),
      );
      const profile = await part('Profile');

      await app.user.selectOptions(within(profile).getByRole('combobox', { name: 'Language' }), 'de');
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      expect(await screen.findByRole('heading', { level: 1, name: 'Einstellungen' })).toBeInTheDocument();
      expect(sent.bodies).toEqual([{ locale: 'de' }]);
      expect(within(screen.getByRole('navigation', { name: 'Hauptmenü' })).getByRole('link', { name: 'Heute' })).toBeInTheDocument();
      expect(document.documentElement.lang).toBe('de');
    });

    it('FR-ACC-09: the language is not changed before the server took it', async () => {
      const { app } = await open({ me: member({ locale: 'en' }) });
      server.use(http.patch(`${BASE}/me`, () => HttpResponse.error()));
      const profile = await part('Profile');

      await app.user.selectOptions(within(profile).getByRole('combobox', { name: 'Language' }), 'de');
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      expect(await screen.findByRole('alert')).toBeInTheDocument();
      expect(screen.getByRole('heading', { level: 1, name: 'Settings' })).toBeInTheDocument();
      // What the user chose is still chosen: the next try sends it again.
      expect(within(profile).getByRole('combobox', { name: 'Language' })).toHaveValue('de');
    });

    it('FR-ACC-09: the time zone can be changed, and the one of this device is offered', async () => {
      vi.spyOn(Intl.DateTimeFormat.prototype, 'resolvedOptions').mockReturnValue({
        ...new Intl.DateTimeFormat().resolvedOptions(),
        timeZone: 'America/New_York',
      });
      const me = member({ timeZone: 'Europe/Vienna' });
      const { app } = await open({ me });
      const sent = recorded();
      server.use(
        http.patch(`${BASE}/me`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json({ ...me, timeZone: 'America/New_York' });
        }),
      );
      const profile = await part('Profile');

      await app.user.click(within(profile).getByRole('button', { name: 'Use this device’s time zone (America/New_York)' }));
      expect(within(profile).getByRole('combobox', { name: 'Time zone' })).toHaveValue('America/New_York');
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      expect(await within(profile).findByRole('status')).toHaveTextContent('Profile saved.');
      expect(sent.bodies).toEqual([{ timeZone: 'America/New_York' }]);
      // The same zone now: nothing to offer.
      expect(within(profile).queryByRole('button', { name: /Use this device’s time zone/ })).not.toBeInTheDocument();
    });

    it('FR-ACC-09: a time zone of the account that this browser does not list is in the list all the same', async () => {
      await open({ me: member({ timeZone: 'Mars/Olympus_Mons' }) });

      const zones = within(await part('Profile')).getByRole('combobox', { name: 'Time zone' });
      expect(zones).toHaveValue('Mars/Olympus_Mons');
      expect(within(zones).getByRole('option', { name: 'Europe/Vienna' })).toBeInTheDocument();
    });

    it('FR-ACC-09: an empty name is caught before it is sent', async () => {
      const { app } = await open();
      const profile = await part('Profile');

      await app.user.clear(within(profile).getByRole('textbox', { name: 'Display name' }));
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      const name = within(profile).getByRole('textbox', { name: 'Display name' });
      expect(name).toBeInvalid();
      expect(name).toHaveAccessibleDescription('Please enter a display name.');
      expect(name).toHaveFocus();
    });

    it('FR-ACC-09: a name the server refuses is said at the field', async () => {
      const { app } = await open();
      server.use(http.patch(`${BASE}/me`, () => invalid({ field: 'displayName', code: 'too_short' })));
      const profile = await part('Profile');

      await app.user.clear(within(profile).getByRole('textbox', { name: 'Display name' }));
      await app.user.type(within(profile).getByRole('textbox', { name: 'Display name' }), 'K');
      await app.user.click(within(profile).getByRole('button', { name: 'Save profile' }));

      const name = within(profile).getByRole('textbox', { name: 'Display name' });
      await waitFor(() => {
        expect(name).toBeInvalid();
      });
      expect(name).toHaveFocus();
      expect(within(profile).queryByRole('status')).not.toBeInTheDocument();
    });
  });

  describe('what friends see', () => {
    it('FR-GAME-09, FR-SOC-01: the settings are shown as the server has them', async () => {
      await open({ settings: { milestoneSharing: 'private', showInFriendsFeed: false } });

      const privacy = await part('What friends see');
      const sharing = within(privacy).getByRole('radiogroup', { name: 'Your health milestones' });
      expect(within(sharing).getAllByRole('radio').map((radio) => radio.getAttribute('value'))).toEqual(['from_two_weeks', 'private', 'all']);
      expect(within(sharing).getByRole('radio', { name: /^None/ })).toBeChecked();
      expect(within(privacy).getByRole('checkbox', { name: 'Show my achievements in my friends’ feed' })).not.toBeChecked();
    });

    it('FR-GAME-09: each choice says what friends see with it', async () => {
      await open();

      const sharing = within(await part('What friends see')).getByRole('radiogroup', { name: 'Your health milestones' });
      expect(within(sharing).getByRole('radio', { name: /^From two weeks on/ })).toBeChecked();
      expect(sharing).toHaveTextContent('Friends see the milestones from two weeks on, not the two short ones.');
      expect(sharing).toHaveTextContent('Friends see none of your health milestones.');
      expect(sharing).toHaveTextContent('Friends also see the two short ones (20 minutes, 12 hours).');
    });

    it('FR-GAME-09, FR-SOC-01: both settings are sent together, and it says that they count at once', async () => {
      const { app } = await open();
      const sent = recorded();
      server.use(
        http.put(`${BASE}/me/settings`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json({ milestoneSharing: 'all', showInFriendsFeed: false });
        }),
      );
      const privacy = await part('What friends see');

      await app.user.click(within(privacy).getByRole('radio', { name: /^All/ }));
      await app.user.click(within(privacy).getByRole('checkbox', { name: 'Show my achievements in my friends’ feed' }));
      await app.user.click(within(privacy).getByRole('button', { name: 'Save' }));

      expect(await within(privacy).findByRole('status')).toHaveTextContent('Saved. It counts from now on.');
      expect(sent.bodies).toEqual([{ milestoneSharing: 'all', showInFriendsFeed: false }]);
      expect(within(privacy).getByRole('radio', { name: /^All/ })).toBeChecked();
    });

    it('FR-GAME-09: settings that could not be saved are not shown as saved, and the choice stays for the next try', async () => {
      const { app } = await open();
      server.use(http.put(`${BASE}/me/settings`, () => problem(503, 'service_unavailable')));
      const privacy = await part('What friends see');

      await app.user.click(within(privacy).getByRole('radio', { name: /^None/ }));
      await app.user.click(within(privacy).getByRole('button', { name: 'Save' }));

      expect(await screen.findByRole('alert')).toBeInTheDocument();
      expect(within(privacy).queryByRole('status')).not.toBeInTheDocument();
      expect(within(privacy).getByRole('radio', { name: /^None/ })).toBeChecked();
    });

    it('FR-GAME-09: a sharing value this version does not know is not replaced by a guess: nothing is chosen, and saving asks for a choice', async () => {
      const { app } = await open({ settings: { milestoneSharing: 'friends_of_friends' as Settings['milestoneSharing'], showInFriendsFeed: true } });
      const privacy = await part('What friends see');
      // No handler for PUT /me/settings: asking would fail.

      for (const radio of within(privacy).getAllByRole('radio')) {
        expect(radio).not.toBeChecked();
      }
      await app.user.click(within(privacy).getByRole('button', { name: 'Save' }));

      expect(await screen.findByRole('alert')).toHaveTextContent('Please choose what friends see of your health milestones.');
    });

    it('FR-GAME-09: settings that cannot be loaded say so and offer no form that would overwrite them', async () => {
      const { app, server: server_ } = await open({ settings: problem(503, 'service_unavailable') });

      expect(await screen.findByRole('alert')).toHaveTextContent('These settings could not be loaded.');
      expect(screen.queryByRole('radiogroup', { name: 'Your health milestones' })).not.toBeInTheDocument();
      // The other parts are there.
      expect(await part('Profile')).toBeInTheDocument();
      expect(await part('Notifications')).toBeInTheDocument();

      server_.setSettings(SETTINGS);
      await app.user.click(screen.getByRole('button', { name: 'Try again' }));

      expect(await screen.findByRole('radiogroup', { name: 'Your health milestones' })).toBeInTheDocument();
    });
  });

  describe('notifications', () => {
    it('FR-NOTIF-03: every kind has its switch, and the times are shown', async () => {
      await open({ notifications: { ...NOTIFICATIONS, leagues: false, reminderTime: '19:45' } });

      const notifications = await part('Notifications');
      const names = within(notifications)
        .getAllByRole('checkbox')
        .map((box) => box.getAttribute('aria-label') ?? (box as HTMLInputElement).labels?.[0]?.textContent);
      expect(names).toEqual([
        'Daily check-in reminder',
        'Streak at risk',
        'Duels: invitation, start and result',
        'Overtaken in a league',
        'Reactions to your entries',
        'Nudges from friends',
        'Badges',
      ]);
      expect(within(notifications).getByRole('checkbox', { name: 'Overtaken in a league' })).not.toBeChecked();
      expect(within(notifications).getByRole('checkbox', { name: 'Badges' })).toBeChecked();
      expect(within(notifications).getByLabelText('Reminder time')).toHaveValue('19:45');
      expect(within(notifications).getByLabelText('Quiet from')).toHaveValue('22:00');
      expect(within(notifications).getByLabelText('Quiet until')).toHaveValue('08:00');
    });

    it('FR-NOTIF-03: everything is sent together, as the contract asks', async () => {
      const { app } = await open();
      const sent = recorded();
      const saved: NotificationSettings = { ...NOTIFICATIONS, nudges: false, reminderTime: '07:15' };
      server.use(
        http.put(`${BASE}/me/notification-settings`, async ({ request }) => {
          await sent.note(request);

          return HttpResponse.json(saved);
        }),
      );
      const notifications = await part('Notifications');

      await app.user.click(within(notifications).getByRole('checkbox', { name: 'Nudges from friends' }));
      await app.user.selectOptions(within(notifications).getByLabelText('Reminder time'), '07:15');
      await app.user.click(within(notifications).getByRole('button', { name: 'Save' }));

      expect(await within(notifications).findByRole('status')).toHaveTextContent('Saved.');
      expect(sent.bodies).toEqual([saved]);
    });

    it('FR-NOTIF-03: the reminder time is offered in steps of a quarter of an hour', async () => {
      await open();

      const time = within(await part('Notifications')).getByLabelText('Reminder time');
      const options = within(time).getAllByRole('option');
      expect(options).toHaveLength(96);
      expect(options.slice(0, 3).map((option) => option.getAttribute('value'))).toEqual(['00:00', '00:15', '00:30']);
    });

    it('FR-NOTIF-03: quiet hours that begin and end at the same time are said to be none', async () => {
      const { app } = await open();
      const notifications = await part('Notifications');

      await app.user.selectOptions(within(notifications).getByLabelText('Quiet until'), '22:00');

      expect(within(notifications).getByText('The same time twice: no quiet hours.')).toBeInTheDocument();
    });

    it('FR-NOTIF-03: it says that the reminder comes at its time also in the quiet hours', async () => {
      await open();

      expect(within(await part('Notifications')).getByText('Quiet hours hold back everything except the check-in reminder: it comes at the time you chose.')).toBeInTheDocument();
    });

    it('FR-NOTIF-03: a time the server refuses is said, and nothing is shown as saved', async () => {
      const { app } = await open();
      server.use(http.put(`${BASE}/me/notification-settings`, () => invalid({ field: 'reminderTime', code: 'invalid_format' })));
      const notifications = await part('Notifications');

      await app.user.click(within(notifications).getByRole('button', { name: 'Save' }));

      await waitFor(() => {
        expect(within(notifications).getByLabelText('Reminder time')).toBeInvalid();
      });
      expect(within(notifications).queryByRole('status')).not.toBeInTheDocument();
    });

    it('FR-NOTIF-01: the settings say that this browser gets no notifications yet', async () => {
      await open();

      expect(within(await part('Notifications')).getByText('Notifications in this browser are not built yet. Your choices are kept for when they are.')).toBeInTheDocument();
    });
  });

  describe('the export', () => {
    it('FR-ACC-07: the data is fetched and handed over as a JSON file', async () => {
      const { app } = await open();
      const document_ = { exportedAt: '2026-12-02T10:00:00Z', account: { displayName: 'Kim' } };
      server.use(http.get(`${BASE}/me/export`, () => HttpResponse.json(document_)));
      const made: Blob[] = [];
      // jsdom has neither: they are put there for this test and taken away after it (see `afterEach`).
      Object.assign(URL, { createObjectURL: (blob: Blob) => (made.push(blob), 'blob:export'), revokeObjectURL: vi.fn() });
      const clicked: { download: string; href: string }[] = [];
      vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function click(this: HTMLAnchorElement) {
        clicked.push({ download: this.download, href: this.href });
      });
      const data = await part('Your data');

      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));

      expect(await within(data).findByRole('status')).toHaveTextContent('Your data was downloaded as a file.');
      expect(clicked).toEqual([{ download: 'smoke-detector-data.json', href: 'blob:export' }]);
      expect(made).toHaveLength(1);
      expect(made[0]!.type).toBe('application/json');
      expect(JSON.parse(await made[0]!.text())).toEqual(document_);
    });

    it('FR-ACC-07: at the limit of exports it says when the next one is possible', async () => {
      const { app } = await open();
      server.use(http.get(`${BASE}/me/export`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '1800' })));
      const data = await part('Your data');

      await app.user.click(within(data).getByRole('button', { name: 'Download my data' }));

      expect(await screen.findByRole('alert')).toHaveTextContent(/30 minutes/);
      expect(within(data).queryByRole('status')).not.toBeInTheDocument();
    });

    it('FR-ACC-07: it says what the file holds and that it is the user’s to keep safe', async () => {
      await open();

      expect(within(await part('Your data')).getByText('Everything we store about you, as one JSON file. It holds your logs: keep it somewhere safe.')).toBeInTheDocument();
    });
  });

  it('FR-I18N-01: in German', async () => {
    await open({ me: member({ locale: 'de' }) });

    expect(await part('Profil')).toBeInTheDocument();
    const privacy = await part('Was Freunde sehen');
    expect(within(privacy).getByRole('checkbox', { name: 'Meine Erfolge im Feed meiner Freunde zeigen' })).toBeChecked();
    const notifications = await part('Benachrichtigungen');
    expect(within(notifications).getByRole('checkbox', { name: 'Tägliche Check-in-Erinnerung' })).toBeChecked();
    expect(await part('Deine Daten')).toBeInTheDocument();
  });
});
