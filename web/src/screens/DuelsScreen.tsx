import { useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { dayAndMonth } from '@/app/dates';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { explain, explainDuels, isStaleDuels } from '@/app/problems';
import { useDuels, type Duel, type DuelDetail, type DuelPeriod, type PublicUser } from '@/app/useDuels';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';

import { FinishedDuels, IncomingChallenges, OutgoingChallenges, RunningDuels } from './duels/DuelLists';
import { NewDuel } from './duels/NewDuel';
import { nameOf } from './duels/words';

// Duels (FR-COMP-01 to FR-COMP-05, FR-COMP-09; HLD §4.8, §6.2 "The duels screen"): the challenges in both
// directions, the running duels with who is ahead, the finished ones with what they gave, and challenging a friend.
//
// Every request about a duel names it in its body, never in its URL (HLD §4.8). Words come from the app
// (`explainDuels`), never from the server. Of the other side the screen shows what the server sends and nothing it
// could work out.
//
// One request at a time, for the whole screen (HLD §6.2): while one change is on its way (with the load of the
// lists it asks for), every other is disabled. Showing the days of a duel is a read and not part of it.

export function DuelsScreen() {
  const { t, i18n } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const duels = useDuels(api);
  const [message, setMessage] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [working, setWorking] = useState<string | null>(null);
  const acting = useBusy();
  const locked = acting.busy;
  const focusWhenFree = useFocusWhenFree(acting.busy);
  const newDuelHeading = useRef<HTMLHeadingElement>(null);
  const challengeButton = useRef<HTMLButtonElement>(null);

  /** One request at a time, for the whole screen; its button is busy meanwhile, the others are disabled. */
  async function act(key: string, task: () => Promise<void>, { quiet = false } = {}) {
    await acting.run(async () => {
      setWorking(key);
      if (!quiet) {
        setMessage(null);
        setStatus(null);
      }
      try {
        await task();
      } finally {
        setWorking(null);
      }
    });
  }

  /** A refusal in the words of the app. When the lists were out of date, they are loaded again (in the lane). */
  async function refused(error: unknown) {
    setMessage(explainDuels(error, t));
    if (isStaleDuels(error)) {
      await duels.load();
    }
  }

  /**
   * What went wrong when the days of a duel were asked for (a read, outside the lane). When the lists were out of
   * date, they are loaded again in the lane (not while a change is on its way: then they are not loaded again).
   */
  function failedToShow(error: unknown) {
    setMessage(explainDuels(error, t));
    if (isStaleDuels(error)) {
      void act('load', duels.load, { quiet: true });
    }
  }

  const nameFor = (duel: Duel) => nameOf(duel) ?? t('duels.formerFriend');

  async function challenge(friend: PublicUser, periodDays: DuelPeriod) {
    await act('challenge', async () => {
      try {
        await api.POST('/duels', { body: { opponentId: friend.userId, periodDays } });
        setStatus(t('duels.challenged', { name: friend.displayName }));
        // The button is disabled until the lane is free.
        focusWhenFree(challengeButton.current);
        await duels.load();
      } catch (error) {
        await refused(error);
      }
    });
  }

  async function accept(duel: Duel) {
    const name = nameFor(duel);
    await act(`accept:${duel.id}`, async () => {
      try {
        const active = await api.POST('/duels/accept', { body: { duelId: duel.id } });
        duels.update((lists) => ({ ...lists, duels: lists.duels.map((each) => (each.id === active.id ? active : each)) }));
        setStatus(
          active.startsOn === null
            ? t('duels.acceptedNoDate', { name })
            : t('duels.accepted', { name, date: dayAndMonth(active.startsOn, i18n.language as Language) }),
        );
        newDuelHeading.current?.focus();
        await duels.load();
      } catch (error) {
        await refused(error);
      }
    });
  }

  /** Declining and taking back answer 204: the duel goes from the lists, and the status says what happened. */
  async function close(key: 'decline' | 'withdraw', duel: Duel) {
    const name = nameFor(duel);
    const path = { decline: '/duels/decline', withdraw: '/duels/cancel' } as const;
    const words = { decline: t('duels.declined', { name }), withdraw: t('duels.withdrawn', { name }) };
    await act(`${key}:${duel.id}`, async () => {
      try {
        await api.POST(path[key], { body: { duelId: duel.id } });
        duels.update((lists) => ({ ...lists, duels: lists.duels.filter((each) => each.id !== duel.id) }));
        setStatus(words[key]);
        newDuelHeading.current?.focus();
      } catch (error) {
        await refused(error);
      }
    });
  }

  async function show(duel: Duel): Promise<DuelDetail | null> {
    setMessage(null);
    try {
      return await api.POST('/duels/show', { body: { duelId: duel.id } });
    } catch (error) {
      failedToShow(error);

      return null;
    }
  }

  const { lists, loadError } = duels;

  // The screen opens with its lists, or with the reason why they could not be loaded.
  if (lists === null && loadError === null) {
    return <LoadingPage text={t('common.loading')} />;
  }

  const all = lists?.duels ?? [];
  const incoming = all.filter((duel) => duel.status === 'proposed' && !duel.challenger);
  const outgoing = all.filter((duel) => duel.status === 'proposed' && duel.challenger);
  const running = all.filter((duel) => duel.status === 'active');
  // What the user declined themself is nothing to list.
  const finished = all.filter((duel) => duel.status !== 'proposed' && duel.status !== 'active' && !(duel.status === 'declined' && !duel.challenger));
  const nothing = incoming.length + outgoing.length + running.length + finished.length === 0;

  return (
    <Page title={t('duels.title')}>
      {loadError === null ? null : (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>{explain(loadError, t).message}</p>
          </Alert>
          <Button variant="secondary" busy={working === 'load'} disabled={locked} onClick={() => void act('load', duels.load, { quiet: true })}>
            {t('common.tryAgain')}
          </Button>
        </>
      )}
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <LiveStatus>{status === null ? null : <p>{status}</p>}</LiveStatus>
      {lists === null ? null : (
        <>
          {nothing ? <p className="lead">{t('duels.none')}</p> : null}
          <IncomingChallenges
            duels={incoming}
            timeZone={me.timeZone}
            working={working}
            locked={locked}
            onAccept={(duel) => void accept(duel)}
            onDecline={(duel) => void close('decline', duel)}
          />
          <OutgoingChallenges duels={outgoing} working={working} locked={locked} onWithdraw={(duel) => void close('withdraw', duel)} />
          <RunningDuels duels={running} onShow={show} />
          <NewDuel
            ref={newDuelHeading}
            submitRef={challengeButton}
            friends={lists.friends}
            busy={working === 'challenge'}
            locked={locked}
            onChallenge={(friend, days) => void challenge(friend, days)} />
          <FinishedDuels duels={finished} onShow={show} />
        </>
      )}
    </Page>
  );
}
