import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { BASE, givenNobodyIsSignedIn, givenSomebodyIsSignedIn, member, renderApp } from '@/test/app';
import { server } from '@/test/server';

// A proposal for the main menu (not decided by the owner): seven entries took three rows on a phone. Five stay
// in the menu, the fifth is "More", a page of its own that leads to the feed, the progress and the settings.
// A page and not a pop-up: it has an address, the back button works, and nothing has to be opened to be read.

const menu = () => screen.getByRole('navigation', { name: 'Main' });

function givenEverythingAnswers(): void {
  server.use(
    http.get(`${BASE}/feed`, () => HttpResponse.json({ entries: [] })),
    http.get(`${BASE}/me/badges`, () => HttpResponse.json({ badges: [] })),
    http.get(`${BASE}/me/health-milestones`, () => HttpResponse.json({ since: null, vapingOnly: false, milestones: [] })),
    http.get(`${BASE}/me/settings`, () => HttpResponse.json({ milestoneSharing: 'from_two_weeks', showInFriendsFeed: true })),
    http.get(`${BASE}/me/notification-settings`, () =>
      HttpResponse.json({ checkInReminder: true, reminderTime: '20:00', streakAtRisk: true, duels: true, leagues: true, reactions: true, nudges: true, badges: true, quietHours: { from: '22:00', until: '08:00' } }),
    ),
  );
}

describe('the main menu with "More"', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('the menu has five entries, in this order', async () => {
    givenSomebodyIsSignedIn();
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    expect(within(menu()).getAllByRole('link').map((link) => link.textContent)).toEqual(['Today', 'Friends', 'Duels', 'Leagues', 'More']);
  });

  it('"More" is a page that leads to the feed, the progress and the settings, each with a word on what is there', async () => {
    givenSomebodyIsSignedIn();
    const app = renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    await app.user.click(within(menu()).getByRole('link', { name: 'More' }));

    expect(await screen.findByRole('heading', { level: 1, name: 'More' })).toBeInTheDocument();
    expect(app.where()).toBe('/more');
    expect(within(menu()).getByRole('link', { name: 'More' })).toHaveAttribute('aria-current', 'page');
    const links = within(screen.getByRole('main')).getAllByRole('link');
    expect(links.map((link) => link.getAttribute('href'))).toEqual(['/feed', '/progress', '/settings']);
    expect(links[0]).toHaveTextContent('Feed');
    expect(links[0]).toHaveTextContent('What you and your friends reached.');
    expect(links[1]).toHaveTextContent('Progress');
    expect(links[1]).toHaveTextContent('Your badges and health milestones.');
    expect(links[2]).toHaveTextContent('Settings');
    expect(links[2]).toHaveTextContent('Your profile, what friends see, notifications and your data.');
  });

  it.each([
    ['/feed', 'Feed'],
    ['/progress', 'Progress'],
    ['/settings', 'Settings'],
    // An address with a slash at its end is the same page.
    ['/feed/', 'Feed'],
    ['/more/', 'More'],
  ])('on %s the menu marks "More", and nothing else', async (path, heading) => {
    givenSomebodyIsSignedIn();
    givenEverythingAnswers();
    renderApp(path);
    await screen.findByRole('heading', { level: 1, name: heading });

    const current = within(menu())
      .getAllByRole('link')
      .filter((link) => link.getAttribute('aria-current') === 'page');
    expect(current.map((link) => link.textContent)).toEqual(['More']);
  });

  it('on the dashboard the menu marks "Today" and not "More"', async () => {
    givenSomebodyIsSignedIn();
    renderApp('/');
    await screen.findByRole('region', { name: 'Today’s count' });

    expect(within(menu()).getByRole('link', { name: 'Today' })).toHaveAttribute('aria-current', 'page');
    expect(within(menu()).getByRole('link', { name: 'More' })).not.toHaveAttribute('aria-current');
  });

  it('the back button leads from a page behind "More" back to "More"', async () => {
    givenSomebodyIsSignedIn();
    givenEverythingAnswers();
    const app = renderApp('/more');
    await screen.findByRole('heading', { level: 1, name: 'More' });

    await app.user.click(within(screen.getByRole('main')).getByRole('link', { name: /^Feed/ }));
    await screen.findByRole('heading', { level: 1, name: 'Feed' });
    await app.back();

    expect(await screen.findByRole('heading', { level: 1, name: 'More' })).toBeInTheDocument();
  });

  it('nobody who is signed out sees "More"', async () => {
    givenNobodyIsSignedIn();
    const app = renderApp('/more');

    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
    expect(app.where()).toBe('/login');
  });

  it('FR-I18N-01: in German', async () => {
    givenSomebodyIsSignedIn({ me: member({ locale: 'de' }) });
    renderApp('/more');

    expect(await screen.findByRole('heading', { level: 1, name: 'Mehr' })).toBeInTheDocument();
    expect(within(screen.getByRole('navigation', { name: 'Hauptmenü' })).getAllByRole('link').map((link) => link.textContent)).toEqual(['Heute', 'Freunde', 'Duelle', 'Ligen', 'Mehr']);
    const links = within(screen.getByRole('main')).getAllByRole('link');
    expect(links).toHaveLength(3);
    expect(links[0]).toHaveTextContent('Feed');
    expect(links[1]).toHaveTextContent('Fortschritt');
    expect(links[2]).toHaveTextContent('Einstellungen');
  });
});
