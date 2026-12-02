import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { I18nextProvider, useTranslation } from 'react-i18next';
import { Navigate, Outlet, useLocation } from 'react-router';

import { createI18n, type Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';

import { AccountContext, useServices, type Account, type Me } from './context';
import { explain } from './problems';

// The door to the signed-in area (HLD §6.2 "The account gate"): loads the account (`GET /me`) once, speaks its
// language from then on, and leads somebody without a plan to the onboarding and somebody with one away from it.

type Loaded = { state: 'loading' } | { state: 'failed'; error: unknown } | { state: 'ready'; me: Me };

export function AccountGate() {
  const { t } = useTranslation();
  const { api } = useServices();
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<Loaded>({ state: 'loading' });
  // One request per attempt: a second effect of React's strict mode asks nothing again.
  const asked = useRef<{ attempt: number; loading: Promise<Me> } | null>(null);
  const setMe = useCallback((me: Me) => {
    setLoaded({ state: 'ready', me });
  }, []);

  useEffect(() => {
    let current = true;
    if (asked.current?.attempt !== attempt) {
      asked.current = { attempt, loading: api.GET('/me') };
    }
    asked.current.loading.then(
      (me) => {
        if (current) {
          setLoaded({ state: 'ready', me });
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

  if (loaded.state === 'loading') {
    return <LoadingPage text={t('common.loading')} />;
  }
  if (loaded.state === 'failed') {
    return (
      <Page title={t('start.failedTitle')}>
        <Alert>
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

  return <InLanguageOf me={loaded.me} setMe={setMe} />;
}

/** The signed-in area in the account's language (not the browser's), with the plan as the guard. */
function InLanguageOf({ me, setMe }: Account) {
  const { i18n: outer } = useTranslation();
  const { pathname } = useLocation();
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

  if (!me.onboardingComplete && pathname !== '/onboarding') {
    return <Navigate to="/onboarding" replace />;
  }
  if (me.onboardingComplete && pathname === '/onboarding') {
    return <Navigate to="/" replace />;
  }

  return (
    <I18nextProvider i18n={i18n}>
      <AccountContext.Provider value={account}>
        <Outlet />
      </AccountContext.Provider>
    </I18nextProvider>
  );
}
