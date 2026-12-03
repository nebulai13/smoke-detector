import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import type { components } from '@/api/schema';
import { CONSENT_KEYS, CONSENT_TEXT_VERSIONS, versionsInForce, type ConsentKey } from '@/app/consents';
import { useServices } from '@/app/context';
import { codePoints, PASSWORD_MAX, PASSWORD_MIN, useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { explain, isOutdatedConsent, without, type FieldErrors } from '@/app/problems';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Checkbox } from '@/ui/Checkbox';
import { Alert, LiveStatus, Status } from '@/ui/Notice';
import { Page } from '@/ui/Page';
import { TextField } from '@/ui/TextField';

// Registration (FR-ACC-01, FR-ACC-02, LEG-03). The three consents are given to the texts this build shows, and
// each is sent with the version of its text. When the server has other texts in force, the page offers a reload
// instead of the form: a consent to a text the user has not seen must not be sent.

type AvatarKey = components['schemas']['AvatarKey'];

/** Every new account starts with this preset; the settings screen lets the user choose another (HLD §6.2 "Open points"). */
export const DEFAULT_AVATAR: AvatarKey = 'avatar-01';

type Versions = { state: 'loading' } | { state: 'failed'; error: unknown } | { state: 'outdated' } | { state: 'ready' };

type Consents = Record<ConsentKey, boolean>;

const NONE_GIVEN: Consents = { age18: false, art9: false, privacy: false };

function timeZone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone;
}

export function RegisterScreen() {
  const { t, i18n } = useTranslation();
  const { api } = useServices();
  const [versions, setVersions] = useState<Versions>({ state: 'loading' });
  const [attempt, setAttempt] = useState(0);
  const [sentTo, setSentTo] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    api.GET('/legal/consents').then(
      (answer) => {
        if (current) {
          setVersions(versionsInForce(answer) ? { state: 'ready' } : { state: 'outdated' });
        }
      },
      (error: unknown) => {
        if (current) {
          setVersions({ state: 'failed', error });
        }
      },
    );

    return () => {
      current = false;
    };
  }, [api, attempt]);

  const outdated = useCallback(() => {
    setVersions({ state: 'outdated' });
  }, []);

  if (sentTo !== null) {
    return <Inbox email={sentTo} />;
  }

  return (
    <Page title={t('register.title')}>
      {versions.state === 'loading' ? (
        <Status>
          <p>{t('common.loading')}</p>
        </Status>
      ) : null}
      {versions.state === 'failed' ? (
        <>
          {/* Not the answer to something the user did: the focus stays at the heading. */}
          <Alert takesFocus={false}>
            <p>{explain(versions.error, t).message}</p>
          </Alert>
          <Button
            variant="secondary"
            onClick={() => {
              setVersions({ state: 'loading' });
              setAttempt((count) => count + 1);
            }}
          >
            {t('common.tryAgain')}
          </Button>
        </>
      ) : null}
      {versions.state === 'outdated' ? (
        <>
          <Alert>
            <p>{t('register.outdated')}</p>
          </Alert>
          <Button
            onClick={() => {
              window.location.reload();
            }}
          >
            {t('register.reload')}
          </Button>
        </>
      ) : null}
      {versions.state === 'ready' ? <RegisterForm language={i18n.language as Language} onSent={setSentTo} onOutdated={outdated} /> : null}
      <nav className="links">
        <Link to="/login">{t('register.haveAccount')}</Link>
      </nav>
    </Page>
  );
}

interface RegisterFormProps {
  language: Language;
  onSent: (email: string) => void;
  onOutdated: () => void;
}

function RegisterForm({ language, onSent, onOutdated }: RegisterFormProps) {
  const { t } = useTranslation();
  const { api } = useServices();
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [consents, setConsents] = useState<Consents>(NONE_GIVEN);
  const [fields, setFields] = useState<FieldErrors>({});
  const [missingConsents, setMissingConsents] = useState<ConsentKey[]>([]);
  const [message, setMessage] = useState<string | null>(null);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const register = useBusy();
  useFocusFirstInvalid(form, checked);

  function check(): boolean {
    const errors: FieldErrors = {};
    if (displayName.trim() === '') {
      errors.displayName = t('field.displayName.required');
    }
    if (email.trim() === '') {
      errors.email = t('field.email.required');
    }
    if (password === '') {
      errors.password = t('field.password.required');
    } else if (codePoints(password) < PASSWORD_MIN) {
      errors.password = t('common.passwordTooShort');
    } else if (codePoints(password) > PASSWORD_MAX) {
      errors.password = t('common.passwordTooLong');
    }
    const missing = CONSENT_KEYS.filter((key) => !consents[key]);
    setFields(errors);
    setMissingConsents(missing);

    return Object.keys(errors).length === 0 && missing.length === 0;
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!check()) {
      setMessage(null);
      setChecked((count) => count + 1);

      return;
    }
    await register.run(async () => {
      setMessage(null);
      try {
        await api.POST('/auth/register', {
          body: {
            email,
            // Exactly as typed: nothing is trimmed.
            password,
            displayName,
            avatar: DEFAULT_AVATAR,
            locale: language,
            timeZone: timeZone(),
            consents: {
              age18: { accepted: true, version: CONSENT_TEXT_VERSIONS.age18 },
              art9: { accepted: true, version: CONSENT_TEXT_VERSIONS.art9 },
              privacy: { accepted: true, version: CONSENT_TEXT_VERSIONS.privacy },
            },
          },
        });
        onSent(email);
      } catch (error) {
        if (isOutdatedConsent(error)) {
          onOutdated();

          return;
        }
        const explained = explain(error, t, ['displayName', 'email', 'password']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <form ref={form} className="form" noValidate aria-label={t('register.title')} onSubmit={(event) => void submit(event)}>
        <p className="lead">{t('register.intro')}</p>
        <TextField
          label={t('register.displayName')}
          name="displayName"
          autoComplete="nickname"
          required
          hint={t('register.displayNameHint')}
          value={displayName}
          error={fields.displayName}
          onChange={(event) => {
            setDisplayName(event.target.value);
            setFields((errors) => without(errors, 'displayName'));
          }}
        />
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
            setFields((errors) => without(errors, 'email'));
          }}
        />
        <TextField
          label={t('common.password')}
          type="password"
          name="password"
          autoComplete="new-password"
          required
          hint={t('common.passwordHint')}
          value={password}
          error={fields.password}
          onChange={(event) => {
            setPassword(event.target.value);
            setFields((errors) => without(errors, 'password'));
          }}
        />
        <fieldset className="consents">
          <legend className="consents__title">{t('register.consentsTitle')}</legend>
          {CONSENT_KEYS.map((key) => (
            <Checkbox
              key={key}
              name={`consent-${key}`}
              required
              checked={consents[key]}
              label={t(`consent.${key}`)}
              error={missingConsents.includes(key) ? t('register.consentMissing') : undefined}
              onChange={(event) => {
                const given = event.target.checked;
                setConsents((before) => ({ ...before, [key]: given }));
                if (given) {
                  setMissingConsents((before) => before.filter((other) => other !== key));
                }
              }}
            />
          ))}
          {/* DRAFT: until the legal pages exist (step 11) the privacy policy cannot be linked. */}
          <p className="consents__note">{t('register.privacyPending')}</p>
        </fieldset>
        <Button type="submit" busy={register.busy}>
          {t('register.submit')}
        </Button>
      </form>
    </>
  );
}

/**
 * After the registration: a mail is on its way (queued, it goes out a minute or two later; the contract's note
 * "Mails take a minute or two"). Whether or not the address had an account already: the same words (the server's
 * rule). Sending again is not the first thing offered about an empty inbox: it is behind "Nothing arrived?", which
 * first says what a new link costs.
 */
function Inbox({ email }: { email: string }) {
  const { t } = useTranslation();
  const { api } = useServices();
  const [open, setOpen] = useState(false);
  const [resent, setResent] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const resend = useBusy();
  const panel = useId();

  async function resendLink() {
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
    <Page title={t('inbox.title')}>
      <p className="lead">{t('inbox.sentTo', { email })}</p>
      <p>{t('inbox.validity')}</p>
      <p>{t('inbox.password')}</p>
      {/* In the page from the start, so that the words put into it later are read out. */}
      <LiveStatus>{resent ? <p>{t('inbox.resent')}</p> : null}</LiveStatus>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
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
            <Button variant="secondary" busy={resend.busy} onClick={() => void resendLink()}>
              {t('inbox.resend')}
            </Button>
          </>
        ) : null}
      </div>
    </Page>
  );
}
