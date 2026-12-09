import { useId, useRef } from 'react';
import { useTranslation } from 'react-i18next';

import { BADGE_KEYS } from '@/app/achievements';
import { dayMonthAndYearAt } from '@/app/dates';
import { useRetry } from '@/app/hooks';
import { explain } from '@/app/problems';
import type { BadgeState, Loaded } from '@/app/useProgress';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus, Status } from '@/ui/Notice';

// The badges (FR-GAME-08): all seventeen of this version, each with what it is for and either the day it was earned
// or "Not yet" in words (never by colour alone). A badge of the last 14 days that this account was not shown on this
// device yet is celebrated once (FR-GAME-06): in words and with a quiet look, without a sound and without moving
// anything.

interface BadgeSectionProps {
  badges: Loaded<BadgeState>;
  timeZone: string;
  language: Language;
}

export function BadgeSection({ badges, timeZone, language }: BadgeSectionProps) {
  const { t } = useTranslation();
  const heading = useId();
  const title = useRef<HTMLHeadingElement>(null);
  // The region's own lane: "Try again" sends nothing while its load is on its way.
  const lane = useRetry(badges.load, title);
  const { value, error } = badges;
  const fresh = value?.fresh ?? [];

  return (
    <section className="panel progress-badges" aria-labelledby={heading}>
      <h2 id={heading} ref={title} tabIndex={-1} className="section-title">
        {t('progressScreen.badges')}
      </h2>
      {/* A badge comes only when what earns it is final, not right after a check-in: said here so that nobody waits
          for one that cannot come yet. */}
      <p className="muted">{t('progressScreen.whenAwarded')}</p>
      {/* In the page from the start, so that the celebration is read out when the badges arrive. */}
      <LiveStatus label={t('progressScreen.newBadgeLabel')} className="badge-celebration">
        {fresh.length === 0 ? null : fresh.map((key) => <p key={key}>{t('progressScreen.newBadge', { badge: t(`badges.name.${key}`) })}</p>)}
      </LiveStatus>
      {error === null ? null : (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>
              {t('progressScreen.badgesFailed')} {explain(error, t).message}
            </p>
          </Alert>
          <Button
            variant="secondary"
            busy={lane.busy}
            onClick={(event) => {
              lane.retry(event.currentTarget);
            }}
          >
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
      ) : (
        <>
          {/* Only the badges this version knows are counted (the server may know more). */}
          <p className="muted">{t('progressScreen.earnedCount', { earned: value.earned.size, total: BADGE_KEYS.length })}</p>
          <ul role="list" className="badges">
            {BADGE_KEYS.map((key) => {
              const awardedAt = value.earned.get(key);
              const isNew = fresh.includes(key);

              return (
                <li key={key} className={awardedAt === undefined ? 'badge' : 'badge badge--earned'}>
                  <div className="badge__head">
                    <h3 className="badge__name">{t(`badges.name.${key}`)}</h3>
                    {isNew ? <span className="badge__new">{t('progressScreen.new')}</span> : null}
                  </div>
                  <p className="badge__about">{t(`badges.about.${key}`)}</p>
                  <p className="badge__state">
                    {awardedAt === undefined
                      ? t('progressScreen.notYet')
                      : t('progressScreen.earnedOn', { date: dayMonthAndYearAt(awardedAt, timeZone, language) })}
                  </p>
                </li>
              );
            })}
          </ul>
        </>
      )}
    </section>
  );
}
