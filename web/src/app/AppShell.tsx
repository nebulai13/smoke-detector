import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactNode } from 'react';
import { I18nextProvider, useTranslation } from 'react-i18next';
import { Navigate, Route, Routes, useLocation, useNavigate } from 'react-router';

import { NetworkError } from '@/core/api/errors';
import { createI18n, type Language } from '@/i18n';
import { DashboardScreen } from '@/screens/DashboardScreen';
import { DuelsScreen } from '@/screens/DuelsScreen';
import { FeedScreen } from '@/screens/FeedScreen';
import { FriendsScreen } from '@/screens/FriendsScreen';
import { ForgotPasswordScreen } from '@/screens/ForgotPasswordScreen';
import { LeaguesScreen } from '@/screens/LeaguesScreen';
import { LoginScreen } from '@/screens/LoginScreen';
import { MoreScreen } from '@/screens/MoreScreen';
import { NotFoundScreen } from '@/screens/NotFoundScreen';
import { OfflineStartScreen } from '@/screens/OfflineStartScreen';
import { OnboardingScreen } from '@/screens/OnboardingScreen';
import { ProgressScreen } from '@/screens/ProgressScreen';
import { RegisterScreen } from '@/screens/RegisterScreen';
import { ResetPasswordScreen } from '@/screens/ResetPasswordScreen';
import { SettingsScreen } from '@/screens/SettingsScreen';
import { VerifyEmailScreen } from '@/screens/VerifyEmailScreen';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';

import { AccountGate } from './AccountGate';
import { LinkTokenContext, LoginNoteContext, ServicesContext, useServices, type HeldLinkToken, type LoginNoteHolder } from './context';
import { codeOfHash, homeOf, InviteContext, useInvites, type HeldInvite, type Invites } from './invite';
import { lastAccount } from './lastAccount';
import { MainLayout } from './MainLayout';
import { explain } from './problems';
import type { Services } from './services';

// The shell of the web app (HLD §6.2): the words of a language, then the token of a mail link out of the address
// bar, then who is signed in (restored from the refresh cookie before anything else is shown), then the routes with
// their guards. It lives under a router of
// react-router, which the caller provides (BrowserRouter in the browser, MemoryRouter in the tests).

export interface AppShellProps {
  services: Services;
  language: Language;
}

export function AppShell({ services, language }: AppShellProps) {
  const i18n = useMemo(() => createI18n(language), [language]);
  const [loginNote] = useState<LoginNoteHolder>(() => ({ current: null }));

  useEffect(() => {
    document.documentElement.lang = language;
  }, [language]);

  return (
    <I18nextProvider i18n={i18n}>
      <ServicesContext.Provider value={services}>
        <LoginNoteContext.Provider value={loginNote}>
          <LinkTokenGate>
            <InviteLinkGate>
              <Start />
            </InviteLinkGate>
          </LinkTokenGate>
        </LoginNoteContext.Provider>
      </ServicesContext.Provider>
    </I18nextProvider>
  );
}

function withoutToken(search: string): string {
  const params = new URLSearchParams(search);
  params.delete('token');
  const rest = params.toString();

  return rest === '' ? '' : `?${rest}`;
}

/**
 * Takes the `token` of a mail link out of the address bar before the app sends anything (NFR-05; the contract's
 * note "Mail links"), and holds it in memory for the page it came with (`useLinkToken`).
 *
 * As long as the address has a token, nothing below this is rendered, so no request can go out while the token is
 * in the address bar (a request carries that address as its referrer wherever the `no-referrer` policy of
 * index.html is not honoured). It does not wait for the start of the session either: whether that succeeds or
 * fails, the token is gone. The address is replaced, not pushed, so the back button does not bring the token back.
 * What this cannot undo: the request that loaded the page had the token in its URL (HLD §6.2).
 */
function LinkTokenGate({ children }: { children: ReactNode }) {
  const { t } = useTranslation();
  const location = useLocation();
  const navigate = useNavigate();
  const [held, setHeld] = useState<HeldLinkToken | null>(null);
  const token = new URLSearchParams(location.search).get('token');

  useEffect(() => {
    if (token !== null) {
      setHeld(token === '' ? null : { pathname: location.pathname, token });
      void navigate({ pathname: location.pathname, search: withoutToken(location.search), hash: location.hash }, { replace: true, state: location.state as unknown });
    }
  }, [token, location, navigate]);

  if (token !== null) {
    return <LoadingPage text={t('common.loading')} />;
  }

  return <LinkTokenContext.Provider value={held}>{children}</LinkTokenContext.Provider>;
}

/**
 * Takes the code of an invite link (`/invite#<code>`, FR-FRND-01) out of the address and holds it in memory until the
 * friends screen sends it (`useInvites`). The address becomes `/friends`, replaced and not pushed: a reload or the
 * back button does not send the request again, and the code is not in the history. Signed out, the guards lead on
 * to the login, which says why, and after the login to the friends screen (HLD §6.2 "The invite link").
 *
 * A code that waits belongs to whoever opens it next, never to an account that was signed in before: when the
 * user of the session changes from somebody to nobody (a log out) or to somebody else, it is dropped. (Once the
 * friends screen took it, it goes with that screen, which another account does not share.)
 */
function InviteLinkGate({ children }: { children: ReactNode }) {
  const { t } = useTranslation();
  const { session } = useServices();
  const location = useLocation();
  const navigate = useNavigate();
  const [held, setHeld] = useState<HeldInvite | null>(null);
  const heldNow = useRef<HeldInvite | null>(null);
  const atInvite = location.pathname === '/invite';

  useEffect(() => {
    if (atInvite) {
      const invite = { code: codeOfHash(location.hash) };
      heldNow.current = invite;
      setHeld(invite);
      void navigate('/friends', { replace: true });
    }
  }, [atInvite, location.hash, navigate]);

  useEffect(() => {
    let user = session.userId();

    return session.onUserChange((next) => {
      if (user !== null && next !== user && heldNow.current !== null) {
        heldNow.current = null;
        setHeld(null);
      }
      user = next;
    });
  }, [session]);

  const take = useCallback(() => {
    const invite = heldNow.current;
    heldNow.current = null;
    if (invite !== null) {
      setHeld(null);
    }

    return invite;
  }, []);
  const invites = useMemo<Invites>(() => ({ held, take }), [held, take]);

  if (atInvite) {
    return <LoadingPage text={t('common.loading')} />;
  }

  return <InviteContext.Provider value={invites}>{children}</InviteContext.Provider>;
}

/**
 * `offline`: the session could not be restored for lack of a connection, and the device remembers the account last
 * signed in here (its id); `again`: a retry from there failed for lack of a connection too. While a retry from there
 * is on its way, `restoring` keeps it, so the screen stays.
 */
type StartState = { state: 'restoring'; offline?: string } | { state: 'failed'; error: unknown } | { state: 'offline'; accountId: string; again: boolean } | { state: 'ready' };

/**
 * The pages behind the mail links. Their token is held in memory (`LinkTokenGate`) for the page it came with, so the
 * offline start is never shown at them: it would lead to the start afterwards and swallow the link. Without a
 * connection they get the plain "no connection" page with "Try again", as before.
 */
const MAIL_LINK_PAGES: readonly string[] = ['/verify-email', '/reset-password'];

/**
 * Finds out who is signed in, once per attempt (a second effect of React's strict mode asks nothing again). Without a
 * connection and with an account remembered on this device, the start offers to log for it (`OfflineStartScreen`;
 * HLD §6.2 "Starting without a connection"), except at the pages of the mail links; "Try again" and the browser's
 * `online` event ask once more. When that answer is a signed-in account, the app opens at its start (`/`), whatever
 * address the offline screen was opened at: the dashboard sends the logs that wait. A logout that is still owed never
 * gets there: `restore()` answers `signedOut` then.
 */
function Start() {
  const { t } = useTranslation();
  const { session } = useServices();
  const location = useLocation();
  const navigate = useNavigate();
  const [attempt, setAttempt] = useState(0);
  const [start, setStart] = useState<StartState>({ state: 'restoring' });
  const asked = useRef<{ session: Services['session']; attempt: number; restoring: Promise<unknown> } | null>(null);
  // Read when the answer comes, so that a change of the address does not ask again: the address, how to leave it, and
  // whether the attempt was a retry of the offline screen.
  const pathname = useRef(location.pathname);
  pathname.current = location.pathname;
  const goTo = useRef(navigate);
  goTo.current = navigate;
  const fromOffline = useRef(false);

  useEffect(() => {
    let current = true;
    if (asked.current?.session !== session || asked.current.attempt !== attempt) {
      asked.current = { session, attempt, restoring: session.restore() };
    }
    asked.current.restoring.then(
      () => {
        if (!current) {
          return;
        }
        if (fromOffline.current && session.status() === 'signedIn') {
          void goTo.current('/', { replace: true });
        }
        fromOffline.current = false;
        setStart({ state: 'ready' });
      },
      (error: unknown) => {
        if (!current) {
          return;
        }
        const again = fromOffline.current;
        fromOffline.current = false;
        const accountId = error instanceof NetworkError && !MAIL_LINK_PAGES.includes(pathname.current) ? lastAccount() : null;
        setStart(accountId === null ? { state: 'failed', error } : { state: 'offline', accountId, again });
      },
    );

    return () => {
      current = false;
    };
  }, [session, attempt]);

  const offlineAccount = start.state === 'offline' ? start.accountId : start.state === 'restoring' ? start.offline : undefined;
  const retryOffline = useCallback(() => {
    fromOffline.current = true;
    setStart((before) => (before.state === 'offline' ? { state: 'restoring', offline: before.accountId } : before));
    setAttempt((count) => count + 1);
  }, []);

  // The connection is back: ask again by itself, as "Try again" does.
  const waitingOffline = start.state === 'offline';
  useEffect(() => {
    if (!waitingOffline) {
      return;
    }
    window.addEventListener('online', retryOffline);

    return () => {
      window.removeEventListener('online', retryOffline);
    };
  }, [waitingOffline, retryOffline]);

  if (offlineAccount !== undefined) {
    // Keyed by the account: the logs of this visit, and their Undo, belong to it alone.
    return <OfflineStartScreen key={offlineAccount} accountId={offlineAccount} retry={retryOffline} retrying={start.state === 'restoring'} stillOffline={start.state === 'offline' && start.again} />;
  }
  if (start.state === 'restoring') {
    return <LoadingPage text={t('common.loading')} />;
  }
  if (start.state === 'failed') {
    return (
      <Page title={t('start.failedTitle')}>
        {/* What failed to load is not an answer to something the user did: the focus stays at the heading. */}
        <Alert takesFocus={false}>
          <p>{explain(start.error, t).message}</p>
        </Alert>
        <Button
          onClick={() => {
            setStart({ state: 'restoring' });
            setAttempt((count) => count + 1);
          }}
        >
          {t('common.tryAgain')}
        </Button>
      </Page>
    );
  }

  return <AppRoutes />;
}

function useSignedIn(): boolean {
  const { session } = useServices();
  const subscribe = useCallback((changed: () => void) => session.onChange(changed), [session]);
  const status = useCallback(() => session.status(), [session]);

  return useSyncExternalStore(subscribe, status) === 'signedIn';
}

/** The routes and their guards. Follows the session: a session that ends while the app is open leads to the login. */
function AppRoutes() {
  const signedIn = useSignedIn();
  const invites = useInvites();
  const forUsers = (screen: ReactNode) => (signedIn ? screen : <Navigate to="/login" replace />);
  // An invite link that waits is answered right after the login (the account gate puts the onboarding first).
  const forGuests = (screen: ReactNode) => (signedIn ? <Navigate to={homeOf(invites)} replace /> : screen);

  return (
    <Routes>
      {/* The signed-in area: the account is loaded once for all of it (AccountGate). */}
      <Route element={forUsers(<AccountGate />)}>
        {/* The screens of the main navigation; the onboarding has none. */}
        <Route element={<MainLayout />}>
          <Route path="/" element={<DashboardScreen />} />
          <Route path="/friends" element={<FriendsScreen />} />
          <Route path="/duels" element={<DuelsScreen />} />
          <Route path="/leagues" element={<LeaguesScreen />} />
          <Route path="/more" element={<MoreScreen />} />
          <Route path="/feed" element={<FeedScreen />} />
          <Route path="/progress" element={<ProgressScreen />} />
          <Route path="/settings" element={<SettingsScreen />} />
        </Route>
        <Route path="/onboarding" element={<OnboardingScreen />} />
      </Route>
      <Route path="/login" element={forGuests(<LoginScreen />)} />
      <Route path="/register" element={forGuests(<RegisterScreen />)} />
      {/* Shown to everybody: the pages behind the mail links, and asking for a reset link. */}
      <Route path="/verify-email" element={<VerifyEmailScreen />} />
      <Route path="/forgot-password" element={<ForgotPasswordScreen />} />
      <Route path="/reset-password" element={<ResetPasswordScreen />} />
      <Route path="*" element={<NotFoundScreen />} />
    </Routes>
  );
}
