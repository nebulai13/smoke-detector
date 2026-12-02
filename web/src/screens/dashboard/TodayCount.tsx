import { useId } from 'react';
import { useTranslation } from 'react-i18next';

import type { Day } from '@/app/useToday';

// Today's count against the limit, and one line about what is left (FR-LOG-05, FR-LOG-06). Over the limit is
// said neutrally and kindly, never as an alarm (BRAND.md).

export function TodayCount({ today }: { today: Day }) {
  const { t } = useTranslation();
  const heading = useId();

  return (
    <section className="count" aria-labelledby={heading}>
      <h2 id={heading} className="count__title">
        {t('dashboard.countTitle')}
      </h2>
      {/* Read out when it changes, as a whole ("4 of 5", not "4"); the same element all along (NFR-09). */}
      <p className="count__number" aria-live="polite" aria-atomic="true">
        {t('dashboard.count', { smoked: today.count, limit: today.limit })}
      </p>
      <p className="count__words">{wordsFor(today, t)}</p>
    </section>
  );
}

function wordsFor(today: Day, t: ReturnType<typeof useTranslation>['t']): string {
  if (today.count > today.limit) {
    return t('dashboard.over');
  }
  if (today.count < today.limit) {
    return t('dashboard.left', { count: today.limit - today.count });
  }

  return today.limit === 0 ? t('dashboard.smokeFree') : t('dashboard.atLimit');
}
