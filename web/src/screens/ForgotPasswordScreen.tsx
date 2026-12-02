import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { explain, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, Status } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// Asking for a password reset (FR-ACC-05). The answer is the same whether or not the address has an account,
// and the form goes away after it: sending it again would only use up the limit.

export function ForgotPasswordScreen() {
  const { t } = useTranslation();
  const { api } = useServices();
  const [email, setEmail] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [sent, setSent] = useState(false);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const request = useBusy();
  useFocusFirstInvalid(form, checked);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (email.trim() === '') {
      setFields({ email: t('field.email.required') });
      setChecked((count) => count + 1);

      return;
    }
    await request.run(async () => {
      setMessage(null);
      try {
        await api.POST('/auth/password-reset/request', { body: { email } });
        setSent(true);
      } catch (error) {
        const explained = explain(error, t, ['email']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <Page title={t('forgot.title')}>
      {sent ? (
        <Status>
          <p>{t('forgot.sent')}</p>
        </Status>
      ) : (
        <>
          <p className="lead">{t('forgot.intro')}</p>
          {message === null ? null : (
            <Alert>
              <p>{message}</p>
            </Alert>
          )}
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
            <Button type="submit" busy={request.busy}>
              {t('forgot.submit')}
            </Button>
          </form>
        </>
      )}
      <nav className="links">
        <Link to="/login">{t('forgot.backToLogin')}</Link>
      </nav>
    </Page>
  );
}
