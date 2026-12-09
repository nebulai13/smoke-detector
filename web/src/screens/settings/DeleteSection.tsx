import { useContext, useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { LoginNoteContext, useAccount, useServices } from '@/app/context';
import { forgetAccountOnDevice } from '@/app/deviceMemory';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { ApiProblem, explain, isProblem, NetworkError } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Checkbox } from '@/ui/Checkbox';
import { Alert } from '@/ui/Notice';
import { TextField } from '@/ui/TextField';

// Deleting the account (FR-ACC-08; HLD §6.2 "Deleting the account"): `DELETE /me` with the password typed again and
// a tick that says the user knows what it means. The server deletes everything at once and ends every session, so
// afterwards the session ends here without a logout (`Session.end()`), the device forgets what it kept for the
// account (its keys in `localStorage` and its logbook database), and the login says what happened, in the language
// the deletion was asked in (the account's language is gone with the account).
//
// The password lives in the field only: the field is not controlled by React (so the password is not mirrored into
// the page as an attribute), it is read when the form is sent, and emptied after a wrong one. It is never put into
// the state of the screen, into storage, into the address or into a log.

interface Errors {
  password?: string | undefined;
  confirm?: string | undefined;
}

export function DeleteSection() {
  const { t, i18n } = useTranslation();
  const { apiFor, session, removeLogbook } = useServices();
  const { me } = useAccount();
  const loginNote = useContext(LoginNoteContext);
  const heading = useId();
  const [confirmed, setConfirmed] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const passwordField = useRef<HTMLInputElement>(null);
  const deleting = useBusy();
  useFocusFirstInvalid(form, checked);

  /** The words for a deletion that did not go through. Only a definite answer of the server says "nothing was deleted". */
  function problemWords(error: unknown): string {
    if (isProblem(error, 'invalid_credentials')) {
      return t('settings.delete.wrongPassword');
    }
    if (error instanceof ApiProblem && (error.status === 429 || error.type === 'rate_limited')) {
      return t('settings.delete.tooMany');
    }
    if (error instanceof NetworkError) {
      return t('settings.delete.noAnswer');
    }
    if (error instanceof ApiProblem && error.status >= 500) {
      return t('settings.delete.serverFailed');
    }

    return explain(error, t).message ?? t('problem.unexpected');
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await deleting.run(async () => {
      // Exactly as typed: nothing is trimmed.
      const password = passwordField.current?.value ?? '';
      const missing: Errors = {};
      if (password === '') {
        missing.password = t('settings.delete.passwordRequired');
      }
      if (!confirmed) {
        missing.confirm = t('settings.delete.confirmRequired');
      }
      setMessage(null);
      setErrors(missing);
      if (Object.keys(missing).length > 0) {
        setChecked((count) => count + 1);

        return;
      }
      try {
        await apiFor(me.id).DELETE('/me', { body: { password } });
      } catch (error) {
        if (isProblem(error, 'invalid_credentials') && passwordField.current !== null) {
          // Empty for the next try; the tick stays.
          passwordField.current.value = '';
        }
        setMessage(problemWords(error));

        return;
      }
      // Deleted. The word for the login is written now, in the account's language, before the account is gone, and
      // before the session ends: the guard of the signed-in area then leads to the login, which takes it.
      loginNote.current = { accountDeleted: t('settings.delete.done'), lang: i18n.language };
      forgetAccountOnDevice(me.id);
      // A database that cannot be deleted (or waits for another tab) stops nothing.
      removeLogbook(me.id).catch(() => undefined);
      session.end();
    });
  }

  return (
    <section className="panel settings-part" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('settings.delete.title')}
      </h2>
      <p>{t('settings.delete.about')}</p>
      <p>{t('settings.delete.keep')}</p>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <form ref={form} className="settings-form" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          ref={passwordField}
          label={t('settings.delete.password')}
          type="password"
          name="password"
          autoComplete="current-password"
          required
          hint={t('settings.delete.passwordHint')}
          error={errors.password}
          onChange={() => {
            setErrors((before) => ({ ...before, password: undefined }));
          }}
        />
        <Checkbox
          label={t('settings.delete.confirm')}
          name="confirm"
          checked={confirmed}
          error={errors.confirm}
          onChange={(event) => {
            setConfirmed(event.target.checked);
            setErrors((before) => ({ ...before, confirm: undefined }));
          }}
        />
        <Button type="submit" variant="secondary" busy={deleting.busy}>
          {t('settings.delete.submit')}
        </Button>
      </form>
    </section>
  );
}
