import { useId } from 'react';
import { useTranslation } from 'react-i18next';

import { dayMonthAndYearAt, timeAt } from '@/app/dates';
import { useBusy } from '@/app/hooks';
import { explain } from '@/app/problems';
import type { HealthState, Loaded } from '@/app/useProgress';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert, Status } from '@/ui/Notice';

// The health milestones (FR-GAME-09, LEG-04): the eight of SRS Appendix C, each reached or with the day it is due if
// no session is logged before. What is reached and when is the server's word (`reached`, `reachedAt`): the app works
// out nothing and reads no clock of the device. Nothing here is celebrated or sent anywhere.
//
// The disclaimer and the sources belong to the screen whatever else it shows: while loading, after a failure, and
// with nothing to count from.

interface HealthSectionProps {
  health: Loaded<HealthState>;
  timeZone: string;
  language: Language;
}

export function HealthSection({ health, timeZone, language }: HealthSectionProps) {
  const { t } = useTranslation();
  const heading = useId();
  const lane = useBusy();
  const { value, error } = health;
  const date = (instant: string) => dayMonthAndYearAt(instant, timeZone, language);

  return (
    <section className="panel" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('progressScreen.health')}
      </h2>
      {error === null ? null : (
        <>
          <Alert takesFocus={false}>
            <p>
              {t('progressScreen.healthFailed')} {explain(error, t).message}
            </p>
          </Alert>
          <Button variant="secondary" busy={lane.busy} onClick={() => void lane.run(health.load)}>
            {t('common.tryAgain')}
          </Button>
        </>
      )}
      {value === null ? (
        error === null ? (
          <Status>
            <p>{t('common.loading')}</p>
          </Status>
        ) : null
      ) : value.since === null ? (
        <p className="muted">{t('progressScreen.nothingYet')}</p>
      ) : (
        <>
          <p className="muted">{t('progressScreen.since', { date: date(value.since), time: timeAt(value.since, timeZone, language) })}</p>
          {value.vapingOnly ? <p className="milestones__note">{t('progressScreen.vaping')}</p> : null}
          <ul className="milestones">
            {value.milestones.map((milestone) => (
              <li key={milestone.key} className={milestone.reached ? 'milestone milestone--reached' : 'milestone'}>
                <h3 className="milestone__when">{t(`milestones.after.${milestone.key}`)}</h3>
                <p className="milestone__text">{t(`milestones.summary.${milestone.key}`)}</p>
                <p className="milestone__state">
                  {milestone.reached ? t('progressScreen.reached') : t('progressScreen.due', { date: date(milestone.reachedAt) })}
                </p>
              </li>
            ))}
          </ul>
        </>
      )}
      <p className="milestones__fine">{t('progressScreen.disclaimer')}</p>
      <p className="milestones__fine">{t('progressScreen.sources')}</p>
    </section>
  );
}
