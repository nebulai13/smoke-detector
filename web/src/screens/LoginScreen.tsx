import { useContext, useEffect, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { LoginNoteContext, useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { useInvites } from '@/app/invite';
import { explain, isAddressLocked, isProblem, minutesToWait, without, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus, Status } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// Login (FR-ACC-03, FR-ACC-04). A refusal says the same for every reason (the server's rule), and offers the
// confirmation link again next to it. Success changes the session; the shell then leads to the home screen.
// A wait of more than a quarter of an hour means the address is locked for everybody: then the password reset,
// which clears that count, is offered with it (the contract's note "Login limits"). Opened by an invite link, it says
// why the login comes first; the shell answers the invitation after it (HLD §6.2 "The invite link").

interface Problem {
  text: string;
  offerReset: boolean;
}

export function LoginScreen() {
  const { t } = useTranslation();
  const { session, api } = useServices();
  const invites = useInvites();
  // The word another screen left for this one (an account deleted), taken once. It is in the page with the page: the
  // session ended in the same step, so there is no moment before it to put an empty live region in.
  const notes = useContext(LoginNoteContext);
  const [note] = useState(() => notes.current);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<Problem | null>(null);
  const [offerResend, setOfferResend] = useState(false);
  const [resent, setResent] = useState(false);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const login = useBusy();
  const resend = useBusy();
  useFocusFirstInvalid(form, checked);

  useEffect(() => {
    // Said once: the next login screen of this tab does not say it again.
    notes.current = null;
  }, [notes]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const missing: FieldErrors = {};
    if (email.trim() === '') {
      missing.email = t('field.email.required');
    }
    if (password === '') {
      missing.password = t('field.password.required');
    }
    if (Object.keys(missing).length > 0) {
      // The message of the last try is about that try, not about this one.
      setMessage(null);
      setFields(missing);
      setChecked((count) => count + 1);

      return;
    }
    await login.run(async () => {
      setMessage(null);
      setResent(false);
      try {
        // The password exactly as typed: nothing is trimmed.
        await session.logIn({ email, password });
      } catch (error) {
        const explained = explain(error, t, ['email', 'password']);
        setFields(explained.fields);
        if (isAddressLocked(error)) {
          setMessage({ text: t('login.lockedForEverybody', { minutes: minutesToWait(error.retryAfterSeconds) }), offerReset: true });
        } else {
          setMessage(explained.message === null ? null : { text: explained.message, offerReset: false });
        }
        setOfferResend(isProblem(error, 'invalid_credentials'));
        setChecked((count) => count + 1);
      }
    });
  }

  async function resendLink() {
    await resend.run(async () => {
      setMessage(null);
      setResent(false);
      try {
        await api.POST('/auth/resend-verification', { body: { email } });
        setResent(true);
      } catch (error) {
        setMessage({ text: explain(error, t).message ?? t('problem.unexpected'), offerReset: false });
      }
    });
  }

  return (
    <Page title={t('login.title')}>
      <p className="lead">{t('login.intro')}</p>
      {invites.held === null ? null : (
        <Status>
          <p>{t('login.invite')}</p>
        </Status>
      )}
      {message === null ? null : (
        <Alert>
          <p>{message.text}</p>
          {message.offerReset ? (
            <p>
              <Link to="/forgot-password">{t('login.setNewPassword')}</Link>
            </p>
          ) : null}
        </Alert>
      )}
      {/* In the page from the start, so that the words put into it later are read out. */}
      <LiveStatus>
        {resent ? (
          <p>{t('login.resent')}</p>
        ) : note === null ? null : (
          // In the language of the account that was deleted, which may not be the language of this page.
          <p lang={note.lang}>{note.accountDeleted}</p>
        )}
      </LiveStatus>
      {offerResend ? (
        <Button variant="secondary" busy={resend.busy} onClick={() => void resendLink()}>
          {t('login.resend')}
        </Button>
      ) : null}
      <form ref={form} className="form" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          label={t('common.email')}
          type="email"
          name="email"
          autoComplete="username"
          inputMode="email"
          required
          value={email}
          error={fields.email}
          onChange={(event) => {
            setEmail(event.target.value);
            setFields((errors) => without(errors, 'email'));
          }}
        />
        <TextField
          label={t('common.password')}
          type="password"
          name="password"
          autoComplete="current-password"
          required
          value={password}
          error={fields.password}
          onChange={(event) => {
            setPassword(event.target.value);
            setFields((errors) => without(errors, 'password'));
          }}
        />
        <Button type="submit" busy={login.busy}>
          {t('login.submit')}
        </Button>
      </form>
      <nav className="links">
        <Link to="/forgot-password">{t('login.forgot')}</Link>
        <p>
          {t('login.newHere')} <Link to="/register">{t('login.register')}</Link>
        </p>
      </nav>
    </Page>
  );
}
