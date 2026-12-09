import { useId, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

import { dayAndMonthAt, periodEnds } from '@/app/dates';
import type { Duel, DuelDetail } from '@/app/useDuels';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';

import { DuelDays } from './DuelDays';
import { nameOf, ownReduction, periodWords, theirReduction } from './words';

// The four lists of the duels screen (FR-COMP-01 to FR-COMP-04, FR-COMP-09; HLD §4.8). Each is there only when it
// has a duel in it. Of the other side the lists say what the server sends and nothing worked out from it: while a
// duel runs, who is ahead and how many of the friend's days are final, never a percentage of the friend.

function DuelSection({ title, children }: { title: string; children: ReactNode }) {
  const heading = useId();

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {title}
      </h2>
      {children}
    </section>
  );
}

/** The name, or general words when the opponent is not known any more (never for a proposal or a running duel). */
function useName() {
  const { t } = useTranslation();

  return (duel: Duel) => nameOf(duel) ?? t('duels.formerFriend');
}

interface IncomingProps {
  duels: Duel[];
  timeZone: string;
  working: string | null;
  /** Something of the screen is on its way: no other action can start. */
  locked: boolean;
  onAccept: (duel: Duel) => void;
  onDecline: (duel: Duel) => void;
}

export function IncomingChallenges({ duels, timeZone, working, locked, onAccept, onDecline }: IncomingProps) {
  const { t, i18n } = useTranslation();
  const nameFor = useName();

  if (duels.length === 0) {
    return null;
  }

  return (
    <DuelSection title={t('duels.incomingTitle')}>
      <ul role="list" className="people">
        {duels.map((duel) => {
          const name = nameFor(duel);

          return (
            <li key={duel.id} className="person">
              <p className="person__line">{t('duels.incoming', { name, period: periodWords(t, duel.periodDays) })}</p>
              <p className="person__line muted">{t('duels.answerUntil', { date: dayAndMonthAt(duel.expiresAt, timeZone, i18n.language as Language) })}</p>
              <div className="person__actions">
                <Button
                  aria-label={t('duels.acceptName', { name })}
                  busy={working === `accept:${duel.id}`}
                  disabled={locked}
                  onClick={() => {
                    onAccept(duel);
                  }}
                >
                  {t('duels.accept')}
                </Button>
                <Button
                  variant="secondary"
                  aria-label={t('duels.declineName', { name })}
                  busy={working === `decline:${duel.id}`}
                  disabled={locked}
                  onClick={() => {
                    onDecline(duel);
                  }}
                >
                  {t('duels.decline')}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </DuelSection>
  );
}

interface OutgoingProps {
  duels: Duel[];
  working: string | null;
  /** Something of the screen is on its way: no other action can start. */
  locked: boolean;
  onWithdraw: (duel: Duel) => void;
}

export function OutgoingChallenges({ duels, working, locked, onWithdraw }: OutgoingProps) {
  const { t } = useTranslation();
  const nameFor = useName();

  if (duels.length === 0) {
    return null;
  }

  return (
    <DuelSection title={t('duels.outgoingTitle')}>
      <ul role="list" className="people">
        {duels.map((duel) => {
          const name = nameFor(duel);

          return (
            <li key={duel.id} className="person">
              <p className="person__line">{t('duels.outgoing', { name })}</p>
              <p className="person__facts">
                <span className="fact">{periodWords(t, duel.periodDays)}</span>
              </p>
              <div className="person__actions">
                <Button
                  variant="secondary"
                  aria-label={t('duels.withdrawName', { name })}
                  busy={working === `withdraw:${duel.id}`}
                  disabled={locked}
                  onClick={() => {
                    onWithdraw(duel);
                  }}
                >
                  {t('duels.withdraw')}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </DuelSection>
  );
}

/** "1 week, 30 November to 6 December 2026", or the period alone before the duel has dates. Both dates, because an
 *  accepted duel starts on the next day: "until …" alone hid that it had not begun yet. With the year as on the
 *  leagues screen (`periodEnds`): a duel may last half a year and run over New Year, and a finished one stays in the
 *  list long after, so a day without its year could be of any year. */
function usePeriodLine() {
  const { t, i18n } = useTranslation();

  return (duel: Duel) => {
    const period = periodWords(t, duel.periodDays);
    if (duel.startsOn === null || duel.endsOn === null) {
      return period;
    }
    const language = i18n.language as Language;

    return t('duels.dates', { period, ...periodEnds(duel.startsOn, duel.endsOn, language) });
  };
}

interface RunningProps {
  duels: Duel[];
  onShow: (duel: Duel) => Promise<DuelDetail | null>;
}

export function RunningDuels({ duels, onShow }: RunningProps) {
  const { t } = useTranslation();
  const nameFor = useName();
  const periodLine = usePeriodLine();

  if (duels.length === 0) {
    return null;
  }

  function standing(duel: Duel, name: string): string {
    switch (duel.standing) {
      case 'ahead':
        return t('duels.ahead');
      case 'behind':
        return t('duels.behind', { name });
      case 'level':
        return t('duels.level');
      case null: {
        const counted = (duel.mine?.countedDays ?? 0) + (duel.theirs?.countedDays ?? 0);

        return counted === 0 ? t('duels.noDayYet') : t('duels.standingLater');
      }
    }
  }

  return (
    <DuelSection title={t('duels.runningTitle')}>
      <p className="muted">{t('duels.runningNote')}</p>
      <ul role="list" className="people">
        {duels.map((duel) => {
          const name = nameFor(duel);
          const own = duel.mine?.reductionPercent ?? null;

          return (
            <li key={duel.id} className="person duel">
              <p className="person__name">{t('duels.against', { name })}</p>
              <p className="person__line">{periodLine(duel)}</p>
              <p className="duel__standing">{standing(duel, name)}</p>
              {own === null && duel.theirs === null ? null : (
                <p className="person__facts">
                  {own === null ? null : <span className="fact fact--duel">{ownReduction(t, own)}</span>}{' '}
                  {duel.theirs === null ? null : <span className="fact">{t('duels.counted', { name, count: duel.theirs.countedDays })}</span>}
                </p>
              )}
              {duel.opponent === null ? null : <DuelDays duel={duel} name={name} onShow={onShow} />}
            </li>
          );
        })}
      </ul>
    </DuelSection>
  );
}

interface FinishedProps {
  duels: Duel[];
  onShow: (duel: Duel) => Promise<DuelDetail | null>;
}

export function FinishedDuels({ duels, onShow }: FinishedProps) {
  const { t } = useTranslation();
  const periodLine = usePeriodLine();

  if (duels.length === 0) {
    return null;
  }

  /** What happened, with the name when it is known. */
  function ending(duel: Duel): string {
    const name = nameOf(duel);
    switch (duel.status) {
      case 'completed':
        if (duel.outcome === 'won') {
          return name === null ? t('duels.wonAnonymous') : t('duels.won', { name });
        }
        if (duel.outcome === 'lost') {
          return name === null ? t('duels.lostAnonymous') : t('duels.lost', { name });
        }

        return name === null ? t('duels.drawAnonymous') : t('duels.draw', { name });
      case 'declined':
        return name === null ? t('duels.declinedAnonymous') : t('duels.declinedByThem', { name });
      case 'expired':
        if (duel.challenger) {
          return name === null ? t('duels.expiredMineAnonymous') : t('duels.expiredMine', { name });
        }

        return name === null ? t('duels.expiredTheirsAnonymous') : t('duels.expiredTheirs', { name });
      case 'cancelled':
        return t('duels.cancelled');
      case 'forfeited':
      default:
        return t('duels.forfeited');
    }
  }

  return (
    <DuelSection title={t('duels.finishedTitle')}>
      <ul role="list" className="people">
        {duels.map((duel) => {
          const name = nameOf(duel);
          const own = duel.mine?.reductionPercent ?? null;
          const theirs = duel.theirs?.reductionPercent ?? null;
          const decided = duel.status === 'completed';
          const xp = duel.xp ?? 0;

          return (
            <li key={duel.id} className="person duel">
              <p className="person__name">{ending(duel)}</p>
              <p className="person__line muted">{periodLine(duel)}</p>
              {decided && (own !== null || (theirs !== null && name !== null) || xp > 0) ? (
                <p className="person__facts">
                  {own === null ? null : <span className="fact fact--duel">{ownReduction(t, own)}</span>}{' '}
                  {theirs === null || name === null ? null : <span className="fact">{theirReduction(t, name, theirs)}</span>}{' '}
                  {/* A reward of 0 is not celebrated (FR-COMP-03): no XP are shown then. */}
                  {xp > 0 ? <span className="fact fact--xp">{t('duels.xp', { xp })}</span> : null}
                </p>
              ) : null}
              {decided && name !== null ? <DuelDays duel={duel} name={name} onShow={onShow} /> : null}
            </li>
          );
        })}
      </ul>
    </DuelSection>
  );
}
