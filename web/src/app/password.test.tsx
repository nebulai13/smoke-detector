import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';

import { LOGOUT_OWED_KEY } from '@/core/session/session';
import { BASE, SESSION, givenAnAccount, givenNobodyIsSignedIn, invalid, problem, recorded, renderApp } from '@/test/app';
import { server } from '@/test/server';

// Resetting a forgotten password (HLD §6.2; FR-ACC-05): asking for the link, and the page behind the link.

describe('asking for a password reset', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
  });

  it('FR-ACC-05: asks for the link and answers the same whether or not the address has an account', async () => {
    const asked = recorded();
    server.use(
      http.post(`${BASE}/auth/password-reset/request`, async ({ request }) => {
        await asked.note(request);

        return HttpResponse.json({ status: 'reset_requested' }, { status: 202 });
      }),
    );
    const app = renderApp('/forgot-password');

    await app.user.type(await screen.findByLabelText('E-mail address'), 'anna@example.org');
    await app.user.click(screen.getByRole('button', { name: 'Send the link' }));

    // Not "we have sent": the mail is queued, and for an address without an account there is none.
    expect(await screen.findByRole('status')).toHaveTextContent(
      'If this address has an account, a mail with a link to set a new password is on its way. It can take a minute or two. The link is valid for one hour.',
    );
    expect(asked.bodies).toEqual([{ email: 'anna@example.org' }]);
    // The form is gone: asking again is not the first thing to do about an empty inbox.
    expect(screen.queryByRole('button', { name: 'Send the link' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Back to the login' })).toHaveAttribute('href', '/login');

    // It is offered all the same, with what it costs, and the address is still there.
    await app.user.click(screen.getByRole('button', { name: 'Nothing arrived?' }));
    expect(screen.getByText(/every new link makes the earlier one stop working/i)).toBeInTheDocument();
    await app.user.click(screen.getByRole('button', { name: 'Ask again' }));
    expect(screen.getByLabelText('E-mail address')).toHaveValue('anna@example.org');
    expect(screen.getByRole('button', { name: 'Send the link' })).toBeInTheDocument();
  });

  it('FR-ACC-05: too many requests say how long to wait', async () => {
    server.use(http.post(`${BASE}/auth/password-reset/request`, () => problem(429, 'rate_limited', {}, { 'Retry-After': '3600' })));
    const app = renderApp('/forgot-password');

    await app.user.type(await screen.findByLabelText('E-mail address'), 'anna@example.org');
    await app.user.click(screen.getByRole('button', { name: 'Send the link' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Too many attempts. Try again in 60 minutes.');
  });
});

describe('the page behind the reset link', () => {
  beforeEach(() => {
    localStorage.clear();
    givenNobodyIsSignedIn();
  });

  it('FR-ACC-05: sets the new password with the token of the link and leads to the login', async () => {
    const confirmed = recorded();
    server.use(
      http.post(`${BASE}/auth/password-reset/confirm`, async ({ request }) => {
        await confirmed.note(request);

        return HttpResponse.json({ status: 'password_reset' });
      }),
    );
    const app = renderApp('/reset-password?token=the-token-of-the-link');

    const password = await screen.findByLabelText('New password');
    expect(password).toHaveAttribute('type', 'password');
    expect(password).toHaveAttribute('autocomplete', 'new-password');
    expect(password).toHaveAccessibleDescription('At least 10 characters.');
    await app.user.type(password, ' a new long password ');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Your new password is set. You are logged out on every device.');
    expect(confirmed.bodies).toEqual([{ token: 'the-token-of-the-link', password: ' a new long password ' }]);
    await app.user.click(screen.getByRole('link', { name: 'To the login' }));
    expect(app.where()).toBe('/login');
  });

  it('FR-ACC-05: in a tab that was signed in, the reset ends the session here at once, also without a connection afterwards', async () => {
    // Found by an audit on 2026-12-09: the app asked for a new token to find out, and an answer that never came
    // left the tab looking signed in with a token the server refuses.
    let refreshes = 0;
    server.use(
      http.post(`${BASE}/auth/refresh`, () => {
        refreshes += 1;

        return refreshes === 1 ? HttpResponse.json(SESSION) : HttpResponse.error();
      }),
      http.post(`${BASE}/auth/password-reset/confirm`, () => HttpResponse.json({ status: 'password_reset' })),
    );
    givenAnAccount();
    const app = renderApp('/reset-password?token=the-token-of-the-link');

    await app.user.type(await screen.findByLabelText('New password'), 'a new long password');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Your new password is set. You are logged out on every device.');
    expect(app.services.session.status()).toBe('signedOut');
    expect(app.services.session.accessToken()).toBeNull();
    // The server has ended every session: there is nothing to ask and nothing to log out of.
    expect(refreshes).toBe(1);
    expect(localStorage.getItem(LOGOUT_OWED_KEY)).toBeNull();
    await app.user.click(screen.getByRole('link', { name: 'To the login' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Log in' })).toBeInTheDocument();
  });

  it('FR-ACC-05: a password that is too short is said at the field before anything is sent', async () => {
    const app = renderApp('/reset-password?token=the-token-of-the-link');

    const password = await screen.findByLabelText('New password');
    await app.user.type(password, 'too short');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    expect(password).toBeInvalid();
    expect(password).toHaveAccessibleDescription(/must have at least 10 characters/i);
    // No request went out: an unexpected one would fail this test.
  });

  it('FR-ACC-05: what the server says about the password is shown at the field', async () => {
    server.use(http.post(`${BASE}/auth/password-reset/confirm`, () => invalid({ field: 'password', code: 'too_long' })));
    const app = renderApp('/reset-password?token=the-token-of-the-link');

    const password = await screen.findByLabelText('New password');
    await app.user.type(password, 'long enough for the app');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    expect(await screen.findByLabelText('New password')).toHaveAccessibleDescription(/too long/i);
  });

  it('FR-ACC-05: a link that does not work any more says so and offers a new one', async () => {
    server.use(http.post(`${BASE}/auth/password-reset/confirm`, () => problem(400, 'invalid_token')));
    const app = renderApp('/reset-password?token=an-old-token');

    await app.user.type(await screen.findByLabelText('New password'), 'a new long password');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('This link does not work any more. A link works once and for one hour.');
    await app.user.click(screen.getByRole('link', { name: 'Ask for a new link' }));
    expect(app.where()).toBe('/forgot-password');
  });

  it.each([
    ['a token the server calls too long (a mail program added something to the link)', () => invalid({ field: 'token', code: 'too_long' })],
    ['a body the server cannot read', () => problem(400, 'malformed_json')],
  ])('FR-ACC-05: %s is a link that does not work, with the way to a new one', async (_what, answer) => {
    server.use(http.post(`${BASE}/auth/password-reset/confirm`, answer));
    const app = renderApp('/reset-password?token=a-mangled-token');

    await app.user.type(await screen.findByLabelText('New password'), 'a new long password');
    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    // Trying again cannot help: the same token would be sent.
    expect(await screen.findByRole('alert')).toHaveTextContent('This link does not work any more. A link works once and for one hour.');
    expect(screen.getByRole('link', { name: 'Ask for a new link' })).toHaveAttribute('href', '/forgot-password');
    expect(screen.queryByRole('button', { name: 'Set the new password' })).not.toBeInTheDocument();
  });

  it('NFR-09: after the new password is set, the focus is on the heading, not lost with the form', async () => {
    server.use(http.post(`${BASE}/auth/password-reset/confirm`, () => HttpResponse.json({ status: 'password_reset' })));
    const app = renderApp('/reset-password?token=the-token-of-the-link');
    await app.user.type(await screen.findByLabelText('New password'), 'a new long password');

    await app.user.click(screen.getByRole('button', { name: 'Set the new password' }));

    await screen.findByRole('link', { name: 'To the login' });
    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 1 })).toHaveFocus();
    });
  });

  it('NFR-09: after asking for the link, the focus is on the heading, not lost with the form', async () => {
    server.use(http.post(`${BASE}/auth/password-reset/request`, () => HttpResponse.json({ status: 'reset_requested' }, { status: 202 })));
    const app = renderApp('/forgot-password');
    await app.user.type(await screen.findByLabelText('E-mail address'), 'anna@example.org');

    await app.user.click(screen.getByRole('button', { name: 'Send the link' }));

    // Sending again is never the first thing offered: it waits behind "Nothing arrived?".
    await screen.findByText('Nothing arrived?');
    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 1 })).toHaveFocus();
    });
  });

  it('NFR-09: a link without a token says so without taking the focus from the heading', async () => {
    renderApp('/reset-password');

    // Nothing the user did went wrong: the page opens like any other, and the alert is read after the heading.
    await screen.findByRole('alert');
    expect(screen.getByRole('heading', { level: 1 })).toHaveFocus();
  });

  it('FR-ACC-05: without a token in the address there is no form', async () => {
    renderApp('/reset-password');

    expect(await screen.findByRole('alert')).toHaveTextContent('This link is not complete.');
    expect(screen.queryByLabelText('New password')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Ask for a new link' })).toHaveAttribute('href', '/forgot-password');
  });

  it('NFR-05: the token leaves the address bar as soon as the page has read it', async () => {
    const app = renderApp('/reset-password?token=the-token-of-the-link');

    await screen.findByLabelText('New password');

    await waitFor(() => {
      expect(app.where()).toBe('/reset-password');
    });
    // Replaced, not added: the back button does not bring the token back.
    await app.back();
    expect(app.where()).not.toContain('token');
  });

  it('NFR-05: the token is out of the address bar before the app sends its first request', async () => {
    let addressAtTheFirstRequest: string | undefined;
    server.use(
      http.post(`${BASE}/auth/refresh`, () => {
        // The address of the page goes out with a request as its referrer, and into the log of a server.
        addressAtTheFirstRequest ??= screen.getByTestId('where').textContent ?? '';

        return problem(401, 'unauthorized');
      }),
    );

    renderApp('/reset-password?token=the-token-of-the-link');

    await screen.findByLabelText('New password');
    expect(addressAtTheFirstRequest).toBe('/reset-password');
  });
});
