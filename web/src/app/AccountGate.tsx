import { Fragment, useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from 'react';
import { I18nextProvider, useTranslation } from 'react-i18next';
import { Navigate, Outlet, useLocation } from 'react-router';

import { registerAtStart } from '@/core/push/webPush';
import { createI18n, type Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';

import { AccountContext, useServices, type Account, type Me } from './context';
import { homeOf, useInvites } from './invite';
import { rememberLastAccount } from './lastAccount';
import { explain } from './problems';

// The door to the signed-in area (HLD §6.2 "The account gate"): loads the account (`GET /me`) once, speaks its
// language from then on, and leads somebody without a plan to the onboarding and somebody with one away from it.
//
// The refresh cookie is shared by all tabs: when somebody else logs in in another tab, the next token of this tab is
// theirs. When the session's token names another user than the account shown, the account is loaded again, and the
// whole signed-in area is built anew for it (HLD §6.2 "Another account in the same browser").

/** `askedAs`: whose the session's token was when the account was asked for. */
type Loaded = { state: 'loading' } | { state: 'failed'; error: unknown } | { state: 'ready'; me: Me; askedAs: string | null };

/** Whose the session's token is (`null`: nobody, or cannot tell). */
function useSessionUser(): string | null {
  const { session } = useServices();
  const subscribe = useCallback((changed: () => void) => session.onUserChange(changed), [session]);
  const userId = useCallback(() => session.userId(), [session]);

  return useSyncExternalStore(subscribe, userId);
}

export function AccountGate() {
  const { t } = useTranslation();
  const { api } = useServices();
  const sessionUser = useSessionUser();
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<Loaded>({ state: 'loading' });
  // One request per attempt: a second effect of React's strict mode asks nothing again.
  const asked = useRef<{ attempt: number; loading: Promise<Me>; askedAs: string | null } | null>(null);
  const sessionUserNow = useRef(sessionUser);
  sessionUserNow.current = sessionUser;
  const setMe = useCallback((me: Me) => {
    setLoaded((before) => ({ state: 'ready', me, askedAs: before.state === 'ready' ? before.askedAs : sessionUserNow.current }));
  }, []);
  // The account shown is not the session's: the token is somebody else's now. Asked again once per user of the
  // session (a server that answers for another user than its token names does not make this ask for ever).
  const stale = loaded.state === 'ready' && sessionUser !== null && sessionUser !== loaded.me.id && sessionUser !== loaded.askedAs;

  useEffect(() => {
    if (stale) {
      setLoaded({ state: 'loading' });
      setAttempt((count) => count + 1);
    }
  }, [stale]);

  useEffect(() => {
    let current = true;
    if (asked.current?.attempt !== attempt) {
      asked.current = { attempt, loading: api.GET('/me'), askedAs: sessionUserNow.current };
    }
    const { askedAs } = asked.current;
    asked.current.loading.then(
      (me) => {
        if (current) {
          setLoaded({ state: 'ready', me, askedAs });
        }
      },
      (error: unknown) => {
        if (current) {
          setLoaded({ state: 'failed', error });
        }
      },
    );

    return () => {
      current = false;
    };
  }, [api, attempt]);

  if (loaded.state === 'loading' || stale) {
    return <LoadingPage text={t('common.loading')} />;
  }
  if (loaded.state === 'failed') {
    return (
      <Page title={t('start.failedTitle')}>
        {/* What failed to load is not an answer to something the user did: the focus stays at the heading. */}
        <Alert takesFocus={false}>
          <p>{explain(loaded.error, t).message}</p>
        </Alert>
        <Button
          onClick={() => {
            setLoaded({ state: 'loading' });
            setAttempt((count) => count + 1);
          }}
        >
          {t('common.tryAgain')}
        </Button>
      </Page>
    );
  }

  // Keyed by the account: another account gets a signed-in area of its own, with nothing kept from the one before
  // (its logbook, its last product, what its dashboard was doing).
  return (
    <Fragment key={loaded.me.id}>
      <InLanguageOf me={loaded.me} setMe={setMe} />
    </Fragment>
  );
}

/** The signed-in area in the account's language (not the browser's), with the plan as the guard. */
function InLanguageOf({ me, setMe }: Account) {
  const { i18n: outer } = useTranslation();
  const { apiFor } = useServices();
  const { pathname } = useLocation();
  const invites = useInvites();
  const language: Language = me.locale;
  const i18n = useMemo(() => createI18n(language), [language]);
  const shellLanguage = outer.language;
  const account = useMemo(() => ({ me, setMe }), [me, setMe]);

  useEffect(() => {
    document.documentElement.lang = language;

    return () => {
      // Signed out: the language of the browser again.
      document.documentElement.lang = shellLanguage;
    };
  }, [language, shellLanguage]);

  // The push subscription this browser has (HLD §6.2 "Notifications in this browser"): the account's own is
  // registered again, so that a subscription that changed reaches the server without the settings being opened; one
  // that somebody else (or nobody remembered) turned on here is ended, never taken over. Nothing is asked of the
  // browser, and a browser without a subscription asks nothing. A logout overtakes it (`core/push/webPush.ts`).
  useEffect(() => {
    void registerAtStart(apiFor(me.id), me.id);
  }, [apiFor, me.id]);

  // The device remembers whose it was, for a start without a connection (HLD §6.2 "Starting without a connection"):
  // the id only. Another account signed in here replaces it; the end of the session removes it (`lastAccount.ts`).
  useEffect(() => {
    rememberLastAccount(me.id);
  }, [me.id]);

  // The plan comes first, also before an invite link is answered: that one waits in memory (HLD §6.2).
  if (!me.onboardingComplete && pathname !== '/onboarding') {
    return <Navigate to="/onboarding" replace />;
  }
  if (me.onboardingComplete && pathname === '/onboarding') {
    return <Navigate to={homeOf(invites)} replace />;
  }

  return (
    <I18nextProvider i18n={i18n}>
      <AccountContext.Provider value={account}>
        <Outlet />
      </AccountContext.Provider>
    </I18nextProvider>
  );
}
