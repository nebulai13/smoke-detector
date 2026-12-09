import { useContext, useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { LoginNoteContext, useAccount, useServices } from '@/app/context';
import { forgetAccountOnDevice } from '@/app/deviceMemory';
import { useBusy, useFocusFirstInvalid } from '@/app/hooks';
import { ApiProblem, explain, isProblem, minutesToWait, NetworkError } from '@/app/problems';
import { endSubscription, forgetPushAccount } from '@/core/push/webPush';
import { Button } from '@/ui/Button';
import { Checkbox } from '@/ui/Checkbox';
import { Alert } from '@/ui/Notice';
import { TextField } from '@/ui/TextField';

// Deleting the account (FR-ACC-08; HLD §6.2 "Deleting the account"): `DELETE /me` with the password typed again and
// a tick that says the user knows what it means. The server deletes everything at once and ends every session, so
// afterwards the session ends here without a logout (`Session.end()`, only while it is still this account's), the device forgets what it kept for the
// account (its keys in `localStorage` and its logbook database), and the login says what happened, in the language
// the deletion was asked in (the account's language is gone with the account).
//
// The password lives in the field only: the field is not controlled by React (so the password is not mirrored into
// the page as an attribute), it is read when the form is sent, and emptied after every answer. It is never put into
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

  /**
   * The words for a deletion that did not go through. Only a definite answer of the server says "nothing was deleted":
   * a wrong password, a limit, and the server's own problem document of a 500. Without an answer, an answer of
   * something between the app and the server (502, 503, 504: a proxy that gave up waiting knows nothing of what the
   * server did meanwhile), or a 500 that is not the server's problem document, the screen does not claim either way.
   */
  function problemWords(error: unknown): string {
    if (isProblem(error, 'invalid_credentials')) {
      return t('settings.delete.wrongPassword');
    }
    if (error instanceof ApiProblem && (error.status === 429 || error.type === 'rate_limited')) {
      // The wait the server asks for, as elsewhere in the app; without it, no number.
      return error.retryAfterSeconds === undefined
        ? t('settings.delete.tooManyLater')
        : t('settings.delete.tooMany', { count: minutesToWait(error.retryAfterSeconds) });
    }
    if (error instanceof NetworkError) {
      return t('settings.delete.noAnswer');
    }
    if (error instanceof ApiProblem && error.status >= 500) {
      const serversOwn = error.status === 500 && error.type !== 'unexpected_response';

      return serversOwn ? t('settings.delete.serverFailed') : t('settings.delete.noAnswer');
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
        setMessage(problemWords(error));

        return;
      } finally {
        // Empty after every answer (and without one): the password does not stay in the page. The tick stays.
        if (passwordField.current !== null) {
          passwordField.current.value = '';
        }
      }
      // Deleted. What the device kept for the account goes in every case: its keys, and its logbook database (one
      // that cannot be deleted, or waits for another tab, stops nothing).
      forgetAccountOnDevice(me.id);
      removeLogbook(me.id).catch(() => undefined);
      // The session ends here only when it is still this account's (or whose it is cannot be told). All tabs share
      // one refresh cookie: when somebody else logged in in another tab meanwhile, the token is theirs now, and their
      // session is not ended. The account gate then builds the signed-in area anew for them, and no word about the
      // deletion is left for a login screen they would see later.
      const owner = session.userId();
      if (owner !== null && owner !== me.id) {
        // The deleted account is not remembered as the owner of the subscription any more: whoever is signed in
        // now ends it at their next start, unless it is theirs.
        forgetPushAccount(me.id);

        return;
      }
      // The server deleted the account's devices with it: only this browser's push subscription ends (no request).
      // Not when somebody else is signed in here now, or the subscription is somebody else's: it may be theirs.
      void endSubscription(me.id);
      // The word for the login is written now, in the account's language, before the session ends: the guard of the
      // signed-in area then leads to the login, which takes it.
      loginNote.current = { accountDeleted: t('settings.delete.done'), lang: i18n.language };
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
