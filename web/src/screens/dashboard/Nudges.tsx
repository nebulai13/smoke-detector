import { useId } from 'react';
import { useTranslation } from 'react-i18next';

import type { PublicUser } from '@/app/useToday';

// Who nudged the user to check in today (FR-SOC-03), the first one first, as the server sends them. Only while today
// is not checked in (`useToday`); nothing at all without a nudge. A nudge has no time and no text.

export function Nudges({ nudgedBy }: { nudgedBy: PublicUser[] }) {
  const { t } = useTranslation();
  const heading = useId();

  if (nudgedBy.length === 0) {
    return null;
  }

  return (
    <section className="nudges" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('dashboard.nudgesTitle')}
      </h2>
      <ul role="list" className="nudges__list">
        {nudgedBy.map((user) => (
          <li key={user.userId}>{t('dashboard.nudgedBy', { name: user.displayName })}</li>
        ))}
      </ul>
    </section>
  );
}
