import { useId } from 'react';
import { useTranslation } from 'react-i18next';

import type { Progress } from '@/app/useToday';

// Streaks, freezes, level and XP as the server has them (FR-GAME-06): the client never works out XP itself.

export function ProgressPanel({ progress }: { progress: Progress }) {
  const { t, i18n } = useTranslation();
  const heading = useId();
  const barLabel = useId();
  const number = new Intl.NumberFormat(i18n.language);
  const { level } = progress;
  const share = Math.min(100, Math.max(0, (level.xpIntoLevel / level.xpForNextLevel) * 100));

  return (
    <section className="progress" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('progress.title')}
      </h2>
      <dl className="stats">
        <div className="stat stat--streak">
          <dt>{t('progress.checkInStreak')}</dt>
          <dd>{t('progress.days', { count: progress.checkInStreak.current })}</dd>
        </div>
        <div className="stat stat--streak">
          <dt>{t('progress.underLimitStreak')}</dt>
          <dd>{t('progress.days', { count: progress.underLimitStreak.current })}</dd>
        </div>
        <div className="stat">
          <dt>{t('progress.freezes')}</dt>
          <dd>{number.format(progress.freezes)}</dd>
        </div>
        <div className="stat stat--xp">
          <dt>{t('progress.level')}</dt>
          <dd>{number.format(level.number)}</dd>
        </div>
        <div className="stat stat--xp">
          <dt>{t('progress.xp')}</dt>
          <dd>{number.format(progress.xp)}</dd>
        </div>
      </dl>
      <div className="xp">
        <p id={barLabel} className="xp__label">
          {t('progress.toNextLevel')}
        </p>
        <div
          className="xp__bar"
          role="progressbar"
          aria-labelledby={barLabel}
          aria-valuemin={0}
          aria-valuenow={level.xpIntoLevel}
          aria-valuemax={level.xpForNextLevel}
          aria-valuetext={t('progress.toNextLevelValue', { into: number.format(level.xpIntoLevel), needed: number.format(level.xpForNextLevel) })}
        >
          <div className="xp__fill" style={{ width: `${String(share)}%` }} />
        </div>
        <p className="xp__value" aria-hidden="true">
          {t('progress.toNextLevelValue', { into: number.format(level.xpIntoLevel), needed: number.format(level.xpForNextLevel) })}
        </p>
      </div>
      {progress.provisional ? <p className="muted">{t('progress.provisional')}</p> : null}
    </section>
  );
}
