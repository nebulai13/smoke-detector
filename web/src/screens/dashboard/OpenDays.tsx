import { useId } from 'react';
import { useTranslation } from 'react-i18next';

import { addDays, dayAndMonth } from '@/app/dates';
import type { Day } from '@/app/useToday';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';

// The days before today that are not final and not checked in (FR-LOG-04): they can still be checked in.

interface OpenDaysProps {
  today: string;
  days: Day[];
  busy: boolean;
  onCheckIn: (date: string) => void;
}

export function OpenDays({ today, days, busy, onCheckIn }: OpenDaysProps) {
  const { t, i18n } = useTranslation();
  const heading = useId();
  if (days.length === 0) {
    return null;
  }
  const yesterday = addDays(today, -1);

  return (
    <section className="open-days" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('dashboard.openTitle')}
      </h2>
      <ul role="list" className="open-days__list">
        {days.map((day) => {
          const named = day.date === yesterday ? null : dayAndMonth(day.date, i18n.language as Language);

          return (
            <li key={day.date} className="open-days__day">
              <span>
                {named === null
                  ? t('dashboard.openYesterday', { smoked: day.count, limit: day.limit })
                  : t('dashboard.openDay', { day: named, smoked: day.count, limit: day.limit })}
              </span>
              <Button
                variant="secondary"
                busy={busy}
                onClick={() => {
                  onCheckIn(day.date);
                }}
              >
                {named === null ? t('dashboard.checkInYesterday') : t('dashboard.checkInDay', { day: named })}
              </Button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
