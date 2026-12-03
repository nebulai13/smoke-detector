import { forwardRef, useId, useState, type FormEvent, type Ref } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import type { DuelPeriod, PublicUser } from '@/app/useDuels';
import { Button } from '@/ui/Button';
import { RadioGroup, SelectField } from '@/ui/Choice';

import { PERIODS, periodWords } from './words';

// Challenging a friend (FR-COMP-01): whom, from the friends by name, and for how long, one of the four periods (a
// week by default). Without friends there is nobody to challenge: the way to the friends screen instead. What the
// server answers is the screen's business (`onChallenge`).

interface NewDuelProps {
  friends: PublicUser[];
  /** The challenge is on its way. */
  busy: boolean;
  /** Something else of the screen is on its way: nobody can be challenged. */
  locked: boolean;
  /** The "Challenge" button: the screen gives the focus back to it after a challenge. */
  submitRef?: Ref<HTMLButtonElement>;
  onChallenge: (friend: PublicUser, periodDays: DuelPeriod) => void;
}

/** The ref is the heading: the focus goes there when the button that had it is gone. */
export const NewDuel = forwardRef<HTMLHeadingElement, NewDuelProps>(function NewDuel({ friends, busy, locked, submitRef, onChallenge }, ref) {
  const { t } = useTranslation();
  const heading = useId();
  const [chosen, setChosen] = useState<string | null>(null);
  const [period, setPeriod] = useState<`${DuelPeriod}`>('7');

  // The friend chosen, or the first one (also when the one chosen is not a friend any more).
  const friend = friends.find((candidate) => candidate.userId === chosen) ?? friends[0];

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const days = PERIODS.find((candidate) => String(candidate) === period);
    if (friend !== undefined && days !== undefined) {
      onChallenge(friend, days);
    }
  }

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 ref={ref} id={heading} className="section-title" tabIndex={-1}>
        {t('duels.newTitle')}
      </h2>
      {friend === undefined ? (
        <>
          <p className="muted">{t('duels.noFriends')}</p>
          <p className="links">
            <Link to="/friends">{t('duels.toFriends')}</Link>
          </p>
        </>
      ) : (
        <form className="form" noValidate onSubmit={submit}>
          <SelectField
            label={t('duels.whom')}
            name="opponent"
            options={friends.map((candidate) => ({ value: candidate.userId, label: candidate.displayName }))}
            value={friend.userId}
            onChange={setChosen}
          />
          <RadioGroup
            legend={t('duels.period')}
            name="period"
            options={PERIODS.map((days) => ({ value: `${days}` as const, label: periodWords(t, days) }))}
            value={period}
            onChange={setPeriod}
          />
          <Button ref={submitRef} type="submit" busy={busy} disabled={locked}>
            {t('duels.challenge')}
          </Button>
        </form>
      )}
    </section>
  );
});
