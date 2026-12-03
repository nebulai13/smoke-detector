import { useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { explain } from '@/app/problems';
import { knownSharing, MILESTONE_SHARING, type MilestoneSharing, type Settings } from '@/app/useSettings';
import type { Loaded } from '@/app/useLoaded';
import { Button } from '@/ui/Button';
import { Checkbox } from '@/ui/Checkbox';
import { RadioGroup } from '@/ui/Choice';
import { Alert, LiveStatus } from '@/ui/Notice';

import { LoadedRegion } from './LoadedRegion';

// What friends see (FR-GAME-09, FR-SOC-01): which health milestones friends see, and whether the user's achievements
// are in the friends' feed. Both are sent together (`PUT /me/settings` replaces them) and count at once. This changes
// what other people see, so it is exact: precisely the user's choice is sent, a value this version does not know is
// shown as no choice (never replaced by a guess that the next "Save" would store), the screen then shows what the
// server answered, and after a failure the choice stays on the screen with an alert that says it was not saved.

export function PrivacySection({ loaded }: { loaded: Loaded<Settings> }) {
  const { t } = useTranslation();

  return (
    <LoadedRegion title={t('settings.privacy.title')} loaded={loaded}>
      {(settings) => <PrivacyForm settings={settings} />}
    </LoadedRegion>
  );
}

interface Choice {
  sharing: MilestoneSharing | null;
  showInFriendsFeed: boolean;
}

const choiceOf = (settings: Settings): Choice => ({ sharing: knownSharing(settings.milestoneSharing), showInFriendsFeed: settings.showInFriendsFeed });

function PrivacyForm({ settings }: { settings: Settings }) {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const [choice, setChoice] = useState<Choice>(() => choiceOf(settings));
  // Whether the value the server has is one this version does not know (said until a choice is made or saved).
  const [unknown, setUnknown] = useState(() => knownSharing(settings.milestoneSharing) === null);
  const [message, setMessage] = useState<string | null>(null);
  const [missing, setMissing] = useState(false);
  const [saved, setSaved] = useState(false);
  const saveButton = useRef<HTMLButtonElement>(null);
  const saving = useBusy();
  const focusWhenFree = useFocusWhenFree(saving.busy);

  const options = MILESTONE_SHARING.map((value) => ({
    value,
    label: t(`settings.privacy.${value}`),
    hint: t(`settings.privacy.${value}Hint`),
  }));

  function change(next: Partial<Choice>) {
    setChoice((before) => ({ ...before, ...next }));
    // "Saved" was about the choice before; an alert that says "not saved" stays true until something is saved.
    setSaved(false);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const { sharing, showInFriendsFeed } = choice;
    if (sharing === null) {
      setSaved(false);
      setMissing(true);
      setMessage(t('settings.privacy.choose'));

      return;
    }
    await saving.run(async () => {
      setSaved(false);
      // Gone while the request is on its way, so that a second failure is a new alert that takes the focus again.
      setMessage(null);
      try {
        const answer = await apiFor(me.id).PUT('/me/settings', { body: { milestoneSharing: sharing, showInFriendsFeed } });
        setChoice(choiceOf(answer));
        setUnknown(knownSharing(answer.milestoneSharing) === null);
        setMessage(null);
        setSaved(true);
        focusWhenFree(saveButton.current);
      } catch (error) {
        setMessage(`${t('settings.notSaved')} ${explain(error, t).message ?? ''}`.trim());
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
      <form className="settings-form" noValidate onSubmit={(event) => void submit(event)}>
        {unknown ? <p className="settings-note">{t('settings.privacy.unknown')}</p> : null}
        <RadioGroup
          legend={t('settings.privacy.milestones')}
          name="milestoneSharing"
          options={options}
          value={choice.sharing}
          error={missing && choice.sharing === null ? t('settings.privacy.choose') : undefined}
          onChange={(sharing) => {
            change({ sharing });
            // A choice is made: what asked for one and the note about a value this version does not know are no
            // longer true, so they go now, not at the next save. An alert that says "not saved" is not about the
            // choice and stays (see change()).
            if (missing) {
              setMessage(null);
            }
            setMissing(false);
            setUnknown(false);
          }}
        />
        <div className="field">
          <Checkbox
            name="showInFriendsFeed"
            label={t('settings.privacy.feed')}
            hint={t('settings.privacy.feedHint')}
            checked={choice.showInFriendsFeed}
            onChange={(event) => {
              change({ showInFriendsFeed: event.target.checked });
            }}
          />
        </div>
        <LiveStatus>{saved ? <p>{t('settings.privacy.saved')}</p> : null}</LiveStatus>
        <Button ref={saveButton} type="submit" busy={saving.busy}>
          {t('settings.save')}
        </Button>
      </form>
    </>
  );
}
