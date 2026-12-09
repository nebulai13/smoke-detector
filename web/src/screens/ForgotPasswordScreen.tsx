import { useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { explain, type FieldErrors } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// Asking for a password reset (FR-ACC-05). The answer is the same whether or not the address has an account, and
// says that a mail is on its way, not that it has arrived: it is queued and goes out a minute or two later (the
// contract's note "Mails take a minute or two"). The form goes away after it, because asking again is not the
// first thing to do about an empty inbox: every new link makes the earlier one stop working, and it counts towards
// the mail limits. "Nothing arrived?" says so, and then leads back to the form with the address kept. It also
// offers the confirmation link: a registration that is not confirmed yet gets no reset mail.

export function ForgotPasswordScreen() {
  const { t } = useTranslation();
  const { api } = useServices();
  const [email, setEmail] = useState('');
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [sent, setSent] = useState(false);
  const [checked, setChecked] = useState(0);
  const [askedAgain, setAskedAgain] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const emailField = useRef<HTMLInputElement>(null);
  const request = useBusy();
  useFocusFirstInvalid(form, checked);

  // Back at the form: the keyboard goes on at the address (the button that led here is gone).
  useEffect(() => {
    if (askedAgain > 0) {
      emailField.current?.focus();
    }
  }, [askedAgain]);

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
    <Page title={t('forgot.title')} view={sent ? 'sent' : 'form'}>
      {/* In the page from the start, so that the words put into it later are read out. */}
      <LiveStatus>{sent ? <p>{t('forgot.sent')}</p> : null}</LiveStatus>
      {sent ? (
        <NothingArrived
          email={email}
          onAskAgain={() => {
            setSent(false);
            setAskedAgain((count) => count + 1);
          }}
        />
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
              ref={emailField}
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

/** Behind "Nothing arrived?": what a new link costs, then asking again; and the confirmation link instead. */
function NothingArrived({ email, onAskAgain }: { email: string; onAskAgain: () => void }) {
  const { t } = useTranslation();
  const { api } = useServices();
  const [open, setOpen] = useState(false);
  const [resent, setResent] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const resend = useBusy();
  const panel = useId();

  async function resendConfirmation() {
    await resend.run(async () => {
      setMessage(null);
      setResent(false);
      try {
        await api.POST('/auth/resend-verification', { body: { email } });
        setResent(true);
      } catch (error) {
        setMessage(explain(error, t).message);
      }
    });
  }

  return (
    <div className="stack">
      <Button
        variant="quiet"
        aria-expanded={open}
        aria-controls={panel}
        onClick={() => {
          setOpen((before) => !before);
        }}
      >
        {t('mail.nothingArrived')}
      </Button>
      <div id={panel} className="stack">
        {open ? (
          <>
            <p className="muted">{t('mail.spam')}</p>
            <p className="muted">{t('mail.newLinkCost')}</p>
            <Button variant="secondary" onClick={onAskAgain}>
              {t('forgot.askAgain')}
            </Button>
            <p className="muted">{t('forgot.notConfirmed')}</p>
            {message === null ? null : (
              <Alert>
                <p>{message}</p>
              </Alert>
            )}
            <LiveStatus>{resent ? <p>{t('login.resent')}</p> : null}</LiveStatus>
            <Button variant="secondary" busy={resend.busy} onClick={() => void resendConfirmation()}>
              {t('login.resend')}
            </Button>
          </>
        ) : null}
      </div>
    </div>
  );
}
