import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { explain } from '@/app/problems';
import { useLoaded } from '@/app/useLoaded';
import { pushState, turnOff, turnOn, type PushState } from '@/core/push/webPush';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';

import { LoadedRegion } from './LoadedRegion';

// Notifications in this browser (FR-NOTIF-01; HLD §6.2 "Notifications in this browser"): whether this browser gets
// the app's notifications, with one button to turn them on or off. Opening the screen asks the browser for nothing:
// the permission is asked for on the button only (`core/push/webPush.ts`). Which kinds come is chosen in the region
// "Notifications" above, for every device of the account.

export function PushSection() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const fetch = useCallback(() => pushState(api, me.id), [api, me.id]);
  const loaded = useLoaded(fetch);

  return (
    <LoadedRegion title={t('settings.push.title')} loaded={loaded}>
      {(state) => <PushSwitch state={state} reload={loaded.load} />}
    </LoadedRegion>
  );
}

function PushSwitch({ state: loaded, reload }: { state: PushState; reload: () => Promise<void> }) {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const [state, setState] = useState<PushState>(loaded);
  const [message, setMessage] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const line = useRef<HTMLParagraphElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const working = useBusy();
  const focusWhenFree = useFocusWhenFree(working.busy);

  // A new load ("Try again") replaces what the region shows.
  useEffect(() => {
    setState(loaded);
  }, [loaded]);

  // "On" with a registration in the background that the server did not take: said, not kept quiet.
  useEffect(() => {
    let current = true;
    if (loaded.kind === 'on') {
      void loaded.registered?.then((error) => {
        if (current && error !== null) {
          setMessage(`${t('settings.push.notRegistered')} ${explain(error, t).message ?? ''}`.trim());
        }
      });
    }

    return () => {
      current = false;
    };
  }, [loaded, t]);

  async function toggle() {
    if (state.kind !== 'on' && state.kind !== 'off') {
      return;
    }
    const { registration, key } = state;
    const api = apiFor(me.id);
    await working.run(async () => {
      setMessage(null);
      setNote(null);
      if (state.kind === 'off') {
        try {
          // The permission is asked for first in here, while the click still counts as the user's.
          const answer = await turnOn(api, me.id, registration, key);
          if (answer === 'denied') {
            setState({ kind: 'denied' });
            // The button is gone: the focus goes to the words that say why.
            focusWhenFree(line.current);

            return;
          }
          if (answer === 'granted') {
            setState({ kind: 'on', registration, key });
          } else {
            setNote(t('settings.push.notAnswered'));
          }
          focusWhenFree(button.current);
        } catch (error) {
          setMessage(`${t('settings.push.notOn')} ${explain(error, t).message ?? ''}`.trim());
        }

        return;
      }
      try {
        await turnOff(api, me.id, registration);
        setState({ kind: 'off', registration, key });
        focusWhenFree(button.current);
      } catch (error) {
        setMessage(`${t('settings.push.notOff')} ${explain(error, t).message ?? ''}`.trim());
      }
    });
  }

  const words = {
    unsupported: t('settings.push.unsupported'),
    notReady: t('settings.push.notReady'),
    noKey: t('settings.push.noKey'),
    denied: t('settings.push.denied'),
    off: t('settings.push.off'),
    on: t('settings.push.on'),
  }[state.kind];
  const switchable = state.kind === 'on' || state.kind === 'off';

  return (
    <>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      {/* Read out when it changes: on, off, or not allowed after the browser's question. */}
      <div className="live" aria-live="polite">
        <p ref={line} tabIndex={-1}>
          {words}
        </p>
        {note === null ? null : <p className="settings-note">{note}</p>}
      </div>
      {switchable ? (
        <>
          <p className="muted">{t('settings.push.about')}</p>
          <Button ref={button} variant="secondary" busy={working.busy} onClick={() => void toggle()}>
            {state.kind === 'on' ? t('settings.push.turnOff') : t('settings.push.turnOn')}
          </Button>
        </>
      ) : null}
      {state.kind === 'notReady' ? (
        <Button variant="secondary" busy={working.busy} onClick={() => void working.run(reload)}>
          {t('common.tryAgain')}
        </Button>
      ) : null}
    </>
  );
}
