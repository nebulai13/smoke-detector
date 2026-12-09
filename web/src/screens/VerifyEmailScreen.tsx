import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router';

import { useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid, useLinkToken } from '@/app/hooks';
import { explain, isDeadLink, isProblem, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// The page behind the confirmation link (FR-ACC-03). The link alone confirms nothing: the page asks for the
// password of the sign-up and sends it with the token. The answer is a session (the user is signed in). Shown to
// everybody, also to somebody who is signed in: another person's link opened in this browser must not be dropped
// silently, and the session that is open is not used for it.
//
// What the contract's notes ask for ("Confirmation page", "Used links"):
// - A wrong password: say so, let the user try again (with the same token, held in memory), and offer "Sign up
//   again" next to it: somebody may have registered the address since, and only a new sign-up brings it back.
// - `invalid_token` (unknown, expired or used; also after the fifth wrong password), and the answers that say the
//   token itself cannot be read (`isDeadLink`): not only "link invalid". A
//   second click may have used the link already, so offer the login, a new confirmation link for an address the
//   user types, and a new sign-up. The password typed before is forgotten.

type State = 'form' | 'expired';

export function VerifyEmailScreen() {
  const { t } = useTranslation();
  const { session } = useServices();
  const navigate = useNavigate();
  const token = useLinkToken();
  const [password, setPassword] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [wrongPassword, setWrongPassword] = useState(false);
  const [state, setState] = useState<State>('form');
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const confirm = useBusy();
  useFocusFirstInvalid(form, checked);

  if (token === null || state === 'expired') {
    return <LinkDoesNotWork incomplete={token === null} />;
  }
  const linkToken = token;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (password === '') {
      // The message of the last try is about that try, not about this one.
      setMessage(null);
      setWrongPassword(false);
      setFields({ password: t('field.password.required') });
      setChecked((count) => count + 1);

      return;
    }
    await confirm.run(async () => {
      setMessage(null);
      setWrongPassword(false);
      try {
        await session.verifyEmail({ token: linkToken, password });
        void navigate('/', { replace: true });
      } catch (error) {
        if (isDeadLink(error)) {
          setPassword('');
          setState('expired');

          return;
        }
        if (isProblem(error, 'invalid_credentials')) {
          setFields({});
          setWrongPassword(true);
          setMessage(t('verify.wrongPassword'));

          return;
        }
        const explained = explain(error, t, ['password']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <Page title={t('verify.title')}>
      <p className="lead">{t('verify.intro')}</p>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
          {wrongPassword ? (
            <p>
              {t('verify.replaced')} <Link to="/register">{t('verify.signUpAgain')}</Link>
            </p>
          ) : null}
        </Alert>
      )}
      <form ref={form} className="form" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          label={t('common.password')}
          type="password"
          name="password"
          autoComplete="current-password"
          required
          hint={t('verify.passwordHint')}
          value={password}
          error={fields.password}
          onChange={(event) => {
            setPassword(event.target.value);
            setFields({});
          }}
        />
        <Button type="submit" busy={confirm.busy}>
          {t('verify.submit')}
        </Button>
      </form>
    </Page>
  );
}

/** The link is incomplete or does not work any more: the login, a new confirmation link, or a new sign-up. */
function LinkDoesNotWork({ incomplete }: { incomplete: boolean }) {
  const { t } = useTranslation();
  const { api } = useServices();
  const [email, setEmail] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [resent, setResent] = useState(false);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const resend = useBusy();
  useFocusFirstInvalid(form, checked);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (email.trim() === '') {
      setMessage(null);
      setResent(false);
      setFields({ email: t('field.email.required') });
      setChecked((count) => count + 1);

      return;
    }
    await resend.run(async () => {
      setMessage(null);
      setResent(false);
      try {
        await api.POST('/auth/resend-verification', { body: { email } });
        setResent(true);
      } catch (error) {
        const explained = explain(error, t, ['email']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <Page title={t('verify.title')}>
      {/* A link without a token is nothing the user did on this page: the focus stays at the heading. */}
      <Alert takesFocus={!incomplete}>
        <p>{incomplete ? t('common.linkIncomplete') : t('verify.expired')}</p>
        {incomplete ? null : <p>{t('verify.used')}</p>}
      </Alert>
      <nav className="links">
        <Link to="/login">{t('verify.toLogin')}</Link>
      </nav>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      {/* In the page from the start, so that the words put into it later are read out. */}
      <LiveStatus>{resent ? <p>{t('login.resent')}</p> : null}</LiveStatus>
      <form ref={form} className="form" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          label={t('common.email')}
          type="email"
          name="email"
          autoComplete="email"
          inputMode="email"
          required
          value={email}
          error={fields.email}
          onChange={(event) => {
            setEmail(event.target.value);
            setFields({});
          }}
        />
        <Button type="submit" variant="secondary" busy={resend.busy}>
          {t('login.resend')}
        </Button>
      </form>
      <nav className="links">
        <Link to="/register">{t('verify.signUpAgain')}</Link>
      </nav>
    </Page>
  );
}
