import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore, type ReactNode } from 'react';
import { I18nextProvider, useTranslation } from 'react-i18next';
import { Navigate, Route, Routes } from 'react-router';

import { createI18n, type Language } from '@/i18n';
import { ForgotPasswordScreen } from '@/screens/ForgotPasswordScreen';
import { HomeScreen } from '@/screens/HomeScreen';
import { LoginScreen } from '@/screens/LoginScreen';
import { NotFoundScreen } from '@/screens/NotFoundScreen';
import { RegisterScreen } from '@/screens/RegisterScreen';
import { ResetPasswordScreen } from '@/screens/ResetPasswordScreen';
import { VerifyEmailScreen } from '@/screens/VerifyEmailScreen';
import { Button } from '@/ui/Button';
import { Alert, Status } from '@/ui/Notice';
import { Page } from '@/ui/Page';

import { ServicesContext, useServices } from './context';
import { explain } from './problems';
import type { Services } from './services';

// The shell of the web app (HLD §6.2): the words of a language, then who is signed in (restored from the refresh
// cookie before anything else is shown), then the routes with their guards. It lives under a router of
// react-router, which the caller provides (BrowserRouter in the browser, MemoryRouter in the tests).

export interface AppShellProps {
  services: Services;
  language: Language;
}

export function AppShell({ services, language }: AppShellProps) {
  const i18n = useMemo(() => createI18n(language), [language]);

  useEffect(() => {
    document.documentElement.lang = language;
  }, [language]);

  return (
    <I18nextProvider i18n={i18n}>
      <ServicesContext.Provider value={services}>
        <Start />
      </ServicesContext.Provider>
    </I18nextProvider>
  );
}

type StartState = { state: 'restoring' } | { state: 'failed'; error: unknown } | { state: 'ready' };

/** Finds out who is signed in, once per attempt (a second effect of React's strict mode asks nothing again). */
function Start() {
  const { t } = useTranslation();
  const { session } = useServices();
  const [attempt, setAttempt] = useState(0);
  const [start, setStart] = useState<StartState>({ state: 'restoring' });
  const asked = useRef<{ session: Services['session']; attempt: number; restoring: Promise<unknown> } | null>(null);

  useEffect(() => {
    let current = true;
    if (asked.current?.session !== session || asked.current.attempt !== attempt) {
      asked.current = { session, attempt, restoring: session.restore() };
    }
    asked.current.restoring.then(
      () => {
        if (current) {
          setStart({ state: 'ready' });
        }
      },
      (error: unknown) => {
        if (current) {
          setStart({ state: 'failed', error });
        }
      },
    );

    return () => {
      current = false;
    };
  }, [session, attempt]);

  if (start.state === 'restoring') {
    return (
      <main className="page page--loading">
        <Status>
          <p>{t('common.loading')}</p>
        </Status>
      </main>
    );
  }
  if (start.state === 'failed') {
    return (
      <Page title={t('start.failedTitle')}>
        <Alert>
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
  const forUsers = (screen: ReactNode) => (signedIn ? screen : <Navigate to="/login" replace />);
  const forGuests = (screen: ReactNode) => (signedIn ? <Navigate to="/" replace /> : screen);

  return (
    <Routes>
      <Route path="/" element={forUsers(<HomeScreen />)} />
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
