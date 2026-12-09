import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { useServices } from '@/app/context';
import { codePoints, PASSWORD_MAX, PASSWORD_MIN, useBusy, useFocusFirstInvalid, useLinkToken } from '@/app/hooks';
import { explain, isDeadLink, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// The page behind the reset link (FR-ACC-05). A successful reset ends every session of the account on the server;
// when this tab was signed in, its session ends here at once (`Session.end()`), without asking the server again: an
// answer that never came would leave the tab looking signed in with a token the server refuses.

type State = 'form' | 'done' | 'expired';

export function ResetPasswordScreen() {
  const { t } = useTranslation();
  const { api, session } = useServices();
  const token = useLinkToken();
  const [password, setPassword] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [state, setState] = useState<State>('form');
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const reset = useBusy();
  useFocusFirstInvalid(form, checked);

  if (token === null || state === 'expired') {
    return (
      <Page title={t('reset.title')}>
        {/* A link without a token is nothing the user did on this page: the focus stays at the heading. */}
        <Alert takesFocus={token !== null}>
          <p>{token === null ? t('common.linkIncomplete') : t('reset.expired')}</p>
        </Alert>
        <nav className="links">
          <Link to="/forgot-password">{t('reset.askAgain')}</Link>
        </nav>
      </Page>
    );
  }
  const linkToken = token;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const length = codePoints(password);
    if (length === 0 || length < PASSWORD_MIN || length > PASSWORD_MAX) {
      setFields({
        password: length === 0 ? t('field.password.required') : length < PASSWORD_MIN ? t('common.passwordTooShort') : t('common.passwordTooLong'),
      });
      setChecked((count) => count + 1);

      return;
    }
    await reset.run(async () => {
      setMessage(null);
      try {
        // Exactly as typed: nothing is trimmed.
        await api.POST('/auth/password-reset/confirm', { body: { token: linkToken, password } });
        setState('done');
        if (session.status() === 'signedIn') {
          // The reset ended this session on the server too: there is nothing to renew and nothing to log out of.
          session.end();
        }
      } catch (error) {
        if (isDeadLink(error)) {
          setState('expired');

          return;
        }
        const explained = explain(error, t, ['password']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  // One frame for the form and for "done": the live region is in the page before its words arrive, so that they
  // are read out.
  return (
    <Page title={t('reset.title')} view={state}>
      <LiveStatus>{state === 'done' ? <p>{t('reset.done')}</p> : null}</LiveStatus>
      {state === 'done' ? (
        <nav className="links">
          <Link to="/login">{t('reset.toLogin')}</Link>
        </nav>
      ) : null}
      {state === 'done' || message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      {state === 'done' ? null : (
        <form ref={form} className="form" noValidate onSubmit={(event) => void submit(event)}>
          <TextField
            label={t('reset.password')}
            type="password"
            name="password"
            autoComplete="new-password"
            required
            hint={t('common.passwordHint')}
            value={password}
            error={fields.password}
            onChange={(event) => {
              setPassword(event.target.value);
              setFields({});
            }}
          />
          <Button type="submit" busy={reset.busy}>
            {t('reset.submit')}
          </Button>
        </form>
      )}
    </Page>
  );
}
