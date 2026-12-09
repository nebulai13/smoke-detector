import { useId, useMemo, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import type { components } from '@/api/schema';
import { useAccount, useServices, type Me } from '@/app/context';
import { useBusy, useFocusFirstInvalid, useFocusWhenFree } from '@/app/hooks';
import { explain, without, type FieldErrors } from '@/app/problems';
import { LANGUAGES, type Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { RadioGroup, SelectField } from '@/ui/Choice';
import { Alert, LiveStatus } from '@/ui/Notice';
import { TextField } from '@/ui/TextField';

// The profile (FR-ACC-09): display name, avatar, language and time zone, saved with `PATCH /me`. Only what was
// changed is sent (the contract changes only the members sent), and the screen then shows the account the server
// answered with (it trims the name, and may store an older zone name under its current one). The account goes to
// the whole app through `setMe`: a changed language switches the app only then, after the server took it, never
// before. The email address is shown, but cannot be changed here.

type Schemas = components['schemas'];
type AvatarKey = Schemas['AvatarKey'];
type UpdateMe = Schemas['UpdateMeRequest'];

/** The presets of the contract, in its order. There is no artwork yet: they are offered by number. */
const AVATARS: readonly AvatarKey[] = [
  'avatar-01',
  'avatar-02',
  'avatar-03',
  'avatar-04',
  'avatar-05',
  'avatar-06',
  'avatar-07',
  'avatar-08',
  'avatar-09',
  'avatar-10',
  'avatar-11',
  'avatar-12',
];

interface Draft {
  displayName: string;
  avatar: AvatarKey;
  locale: Language;
  timeZone: string;
}

const draftOf = (me: Me): Draft => ({ displayName: me.displayName, avatar: me.avatar, locale: me.locale, timeZone: me.timeZone });

/** The members that differ from the account: what `PATCH /me` is sent. The name exactly as typed (the server trims). */
function changes(draft: Draft, me: Me): UpdateMe {
  const body: UpdateMe = {};
  if (draft.displayName !== me.displayName) {
    body.displayName = draft.displayName;
  }
  if (draft.avatar !== me.avatar) {
    body.avatar = draft.avatar;
  }
  if (draft.locale !== me.locale) {
    body.locale = draft.locale;
  }
  if (draft.timeZone !== me.timeZone) {
    body.timeZone = draft.timeZone;
  }

  return body;
}

/** The time zone of this device, or `null` when the browser does not say. */
function deviceTimeZone(): string | null {
  const zone = new Intl.DateTimeFormat().resolvedOptions().timeZone;

  return typeof zone === 'string' && zone !== '' ? zone : null;
}

/**
 * The zones this browser knows, and those of `also` it does not (the account's own, which the server may know
 * under a name this browser does not list, and the device's), sorted. A browser without the list offers only those.
 */
function timeZones(also: readonly (string | null)[]): string[] {
  const listed: readonly string[] = typeof Intl.supportedValuesOf === 'function' ? Intl.supportedValuesOf('timeZone') : [];
  const zones = new Set(listed);
  for (const zone of also) {
    if (zone !== null) {
      zones.add(zone);
    }
  }

  return [...zones].sort();
}

type Said = 'saved' | 'unchanged' | null;

export function ProfileSection() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me, setMe } = useAccount();
  const heading = useId();
  const [draft, setDraft] = useState<Draft>(() => draftOf(me));
  const [fields, setFields] = useState<FieldErrors>({});
  const [message, setMessage] = useState<string | null>(null);
  // A key, not the words: after a change of language the status speaks the new one.
  const [said, setSaid] = useState<Said>(null);
  const [checked, setChecked] = useState(0);
  const form = useRef<HTMLFormElement>(null);
  const zoneSelect = useRef<HTMLSelectElement>(null);
  const saveButton = useRef<HTMLButtonElement>(null);
  const saving = useBusy();
  // The save button is disabled while the answer is on its way, and loses the focus: it gets it back when all went
  // well. After a problem the alert or the field takes it instead.
  const focusWhenFree = useFocusWhenFree(saving.busy);
  useFocusFirstInvalid(form, checked);

  const device = useMemo(deviceTimeZone, []);
  const zones = useMemo(() => timeZones([me.timeZone, device]).map((zone) => ({ value: zone, label: zone })), [me.timeZone, device]);
  const languages = LANGUAGES.map((language) => ({ value: language, label: t(`settings.language.${language}`) }));
  const avatars = AVATARS.map((avatar, index) => ({ value: avatar, label: t('settings.profile.avatarNumber', { number: index + 1 }) }));

  function change(next: Partial<Draft>) {
    setDraft((before) => ({ ...before, ...next }));
    setSaid(null);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    await saving.run(async () => {
      setSaid(null);
      setMessage(null);
      if (draft.displayName.trim() === '') {
        setFields({ displayName: t('settings.profile.nameRequired') });
        setChecked((count) => count + 1);

        return;
      }
      const body = changes(draft, me);
      if (Object.keys(body).length === 0) {
        setFields({});
        setSaid('unchanged');
        focusWhenFree(saveButton.current);

        return;
      }
      try {
        const answer = await apiFor(me.id).PATCH('/me', { body });
        setFields({});
        setDraft(draftOf(answer));
        setSaid('saved');
        focusWhenFree(saveButton.current);
        // Last: with another language, the app speaks it from this render on.
        setMe(answer);
      } catch (error) {
        const explained = explain(error, t, ['displayName', 'timeZone']);
        setFields(explained.fields);
        setMessage(explained.message);
        setChecked((count) => count + 1);
      }
    });
  }

  return (
    <section className="panel settings-part" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('settings.profile.title')}
      </h2>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <form ref={form} className="settings-form" noValidate onSubmit={(event) => void submit(event)}>
        <TextField
          label={t('settings.profile.displayName')}
          name="displayName"
          autoComplete="nickname"
          required
          hint={t('settings.profile.displayNameHint')}
          value={draft.displayName}
          error={fields.displayName}
          onChange={(event) => {
            change({ displayName: event.target.value });
            setFields((errors) => without(errors, 'displayName'));
          }}
        />
        <RadioGroup
          legend={t('settings.profile.avatar')}
          name="avatar"
          options={avatars}
          value={draft.avatar}
          onChange={(avatar) => {
            change({ avatar });
          }}
        />
        <SelectField
          label={t('settings.profile.language')}
          name="locale"
          options={languages}
          value={draft.locale}
          onChange={(locale) => {
            change({ locale });
          }}
        />
        <SelectField
          label={t('settings.profile.timeZone')}
          name="timeZone"
          selectRef={zoneSelect}
          options={zones}
          value={draft.timeZone}
          hint={t('settings.profile.timeZoneHint')}
          error={fields.timeZone}
          onChange={(timeZone) => {
            change({ timeZone });
            setFields((errors) => without(errors, 'timeZone'));
          }}
        />
        {device === null || device === draft.timeZone ? null : (
          <Button
            variant="quiet"
            onClick={() => {
              change({ timeZone: device });
              setFields((errors) => without(errors, 'timeZone'));
              // The button goes away with this choice: the keyboard goes on at the zone it chose (NFR-09).
              zoneSelect.current?.focus();
            }}
          >
            {t('settings.profile.useDeviceZone', { zone: device })}
          </Button>
        )}
        <dl className="settings-fact">
          <dt className="field__label">{t('settings.profile.email')}</dt>
          <dd>{me.email}</dd>
          <dd className="field__hint">{t('settings.profile.emailHint')}</dd>
        </dl>
        {/* In the page from the start, so that "Profile saved." is read out when it appears. */}
        <LiveStatus>{said === null ? null : <p>{t(said === 'saved' ? 'settings.profile.saved' : 'settings.profile.unchanged')}</p>}</LiveStatus>
        <Button ref={saveButton} type="submit" busy={saving.busy}>
          {t('settings.profile.save')}
        </Button>
      </form>
    </section>
  );
}
