import { useId, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusFirstInvalid, useFocusWhenFree } from '@/app/hooks';
import { explain, without, type FieldErrors } from '@/app/problems';
import type { Loaded } from '@/app/useLoaded';
import type { NotificationSettings } from '@/app/useSettings';
import { Button } from '@/ui/Button';
import { Checkbox } from '@/ui/Checkbox';
import { SelectField } from '@/ui/Choice';
import { Alert, LiveStatus } from '@/ui/Notice';

import { LoadedRegion } from './LoadedRegion';

// The notifications (FR-NOTIF-03, FR-ACC-09): a switch for every kind, the time of the daily reminder and the quiet
// hours. `PUT /me/notification-settings` replaces all of them, so all are sent, and the screen then shows what the
// server answered. This browser gets no notifications yet (Web Push is not built): the screen says so, and the
// choices are kept on the server for the apps and for later.

type Kind = 'checkInReminder' | 'streakAtRisk' | 'duels' | 'leagues' | 'reactions' | 'nudges' | 'badges';

/** The switches, in the order the screen shows them. */
const KINDS: readonly Kind[] = ['checkInReminder', 'streakAtRisk', 'duels', 'leagues', 'reactions', 'nudges', 'badges'];

/** Every quarter of an hour of a day, "00:00" to "23:45": the steps the contract allows for the reminder. */
const QUARTERS: readonly string[] = Array.from({ length: 96 }, (_, index) => {
  const minutes = index * 15;

  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`;
});

/**
 * The quarters, and `current` among them when it is not one (quiet hours may be any minute: one set elsewhere is
 * shown as it is, not moved to a quarter).
 */
function timesWith(current: string): { value: string; label: string }[] {
  const times = QUARTERS.includes(current) ? QUARTERS : [...QUARTERS, current].sort();

  return times.map((time) => ({ value: time, label: time }));
}

/** Exactly the members of the contract, every one of them (a member a later server sent is not echoed back). */
function bodyOf(draft: NotificationSettings): NotificationSettings {
  const { checkInReminder, reminderTime, streakAtRisk, duels, leagues, reactions, nudges, badges, quietHours } = draft;

  return { checkInReminder, reminderTime, streakAtRisk, duels, leagues, reactions, nudges, badges, quietHours: { from: quietHours.from, until: quietHours.until } };
}

export function NotificationSection({ loaded }: { loaded: Loaded<NotificationSettings> }) {
  const { t } = useTranslation();

  return (
    <LoadedRegion title={t('settings.notifications.title')} loaded={loaded}>
      {(settings) => <NotificationForm settings={settings} />}
    </LoadedRegion>
  );
}

function NotificationForm({ settings }: { settings: NotificationSettings }) {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const quietId = useId();
  const [draft, setDraft] = useState<NotificationSettings>(settings);
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const saveButton = useRef<HTMLButtonElement>(null);
  const saving = useBusy();
  const focusWhenFree = useFocusWhenFree(saving.busy);
  useFocusFirstInvalid(form, checked);

  function change(next: Partial<NotificationSettings>) {
    setDraft((before) => ({ ...before, ...next }));
    setSaved(false);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await saving.run(async () => {
      setSaved(false);
      setMessage(null);
      try {
        const answer = await apiFor(me.id).PUT('/me/notification-settings', { body: bodyOf(draft) });
        setDraft(answer);
        setFields({});
        setSaved(true);
        focusWhenFree(saveButton.current);
      } catch (error) {
        const explained = explain(error, t, ['reminderTime', 'quietHours.from', 'quietHours.until']);
        setFields(explained.fields);
        setMessage(`${t('settings.notSaved')} ${explained.message ?? ''}`.trim());
        setChecked((count) => count + 1);
      }
    });
  }

  const sameTwice = draft.quietHours.from === draft.quietHours.until;

  return (
    <>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <form ref={form} className="settings-form" noValidate onSubmit={(event) => void submit(event)}>
        <p className="settings-note">{t('settings.notifications.notInBrowser')}</p>
        {KINDS.map((kind) => (
          <div key={kind} className="settings-switch">
            <Checkbox
              name={kind}
              label={t(`settings.notifications.${kind}`)}
              checked={draft[kind]}
              onChange={(event) => {
                change({ [kind]: event.target.checked });
              }}
            />
            {kind === 'checkInReminder' ? (
              <SelectField
                label={t('settings.notifications.reminderTime')}
                name="reminderTime"
                options={timesWith(draft.reminderTime)}
                value={draft.reminderTime}
                error={fields.reminderTime}
                onChange={(reminderTime) => {
                  change({ reminderTime });
                  setFields((errors) => without(errors, 'reminderTime'));
                }}
              />
            ) : null}
          </div>
        ))}
        <fieldset className="settings-quiet" aria-describedby={`${quietId}-note`}>
          <legend className="field__label">{t('settings.notifications.quietHours')}</legend>
          <div className="settings-quiet__times">
            <SelectField
              label={t('settings.notifications.quietFrom')}
              name="quietFrom"
              options={timesWith(draft.quietHours.from)}
              value={draft.quietHours.from}
              error={fields['quietHours.from']}
              onChange={(from) => {
                change({ quietHours: { ...draft.quietHours, from } });
                setFields((errors) => without(errors, 'quietHours.from'));
              }}
            />
            <SelectField
              label={t('settings.notifications.quietUntil')}
              name="quietUntil"
              options={timesWith(draft.quietHours.until)}
              value={draft.quietHours.until}
              error={fields['quietHours.until']}
              onChange={(until) => {
                change({ quietHours: { ...draft.quietHours, until } });
                setFields((errors) => without(errors, 'quietHours.until'));
              }}
            />
          </div>
          <p id={`${quietId}-note`} className="field__hint">
            {t('settings.notifications.quietNote')}
          </p>
          {/* Read out when it appears: the user has just made the two times the same. */}
          <div className="live" aria-live="polite">
            {sameTwice ? <p className="field__hint">{t('settings.notifications.noQuietHours')}</p> : null}
          </div>
        </fieldset>
        <LiveStatus>{saved ? <p>{t('settings.notifications.saved')}</p> : null}</LiveStatus>
        <Button ref={saveButton} type="submit" busy={saving.busy}>
          {t('settings.save')}
        </Button>
      </form>
    </>
  );
}
