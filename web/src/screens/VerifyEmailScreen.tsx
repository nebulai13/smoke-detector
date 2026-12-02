import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router';

import { useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid, useLinkToken } from '@/app/hooks';
import { explain, isProblem, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// The page behind the confirmation link (FR-ACC-03). The link alone confirms nothing: the page asks for the
// password of the sign-up and sends it with the token. The answer is a session (the user is signed in). Shown to
// everybody, also to somebody who is signed in: another person's link opened in this browser must not be dropped
// silently, and the session that is open is not used for it.

export function VerifyEmailScreen() {
  const { t } = useTranslation();
  const { session } = useServices();
  const navigate = useNavigate();
  const token = useLinkToken();
  const [password, setPassword] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [expired, setExpired] = useState(false);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const confirm = useBusy();
  useFocusFirstInvalid(form, checked);

  if (token === null || expired) {
    return (
      <Page title={t('verify.title')}>
        <Alert>
          <p>{token === null ? t('common.linkIncomplete') : t('verify.expired')}</p>
        </Alert>
        <nav className="links">
          <Link to="/register">{t('verify.signUpAgain')}</Link>
        </nav>
      </Page>
    );
  }
  const linkToken = token;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (password === '') {
      setFields({ password: t('field.password.required') });
      setChecked((count) => count + 1);

      return;
    }
    await confirm.run(async () => {
      setMessage(null);
      try {
        await session.verifyEmail({ token: linkToken, password });
        void navigate('/', { replace: true });
      } catch (error) {
        if (isProblem(error, 'invalid_token')) {
          setExpired(true);

          return;
        }
        if (isProblem(error, 'invalid_credentials')) {
          setFields({});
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
