import type { TFunction } from 'i18next';
import { useTranslation } from 'react-i18next';

import type { DayEvent } from '@/app/useToday';
import type { Rejected } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';

// What the dashboard has to say besides the numbers: logs the server refused (FR-LOG-07), and what a check-in gives
// (FR-LOG-04; the events are the server's, HLD §6).

/** Refused logs, each until it is dismissed. Kept in the logbook, so they survive a restart. */
export function Rejections({ rejections, onDismiss }: { rejections: Rejected[]; onDismiss: (id: string) => void }) {
  const { t } = useTranslation();

  return (
    <div className="live" aria-live="polite">
      {rejections.length === 0 ? null : (
        <ul role="list" className="rejections">
          {rejections.map((rejection) => (
            <li key={rejection.id} className="notice rejection">
              <p>{rejectionWords(rejection.reason, t)}</p>
              <Button
                variant="quiet"
                onClick={() => {
                  onDismiss(rejection.id);
                }}
              >
                {t('dashboard.ok')}
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** The words for why a log was refused; a reason this version does not know gets the general words. */
export function rejectionWords(reason: string, t: TFunction<'translation'>): string {
  switch (reason) {
    case 'day_finalized':
      return t('rejection.day_finalized');
    case 'in_future':
      return t('rejection.in_future');
    case 'before_start':
      return t('rejection.before_start');
    case 'day_full':
      return t('rejection.day_full');
    case 'not_yours':
      return t('rejection.not_yours');
    default:
      return t('rejection.unknown');
  }
}

/** The words for an event, or `null` for a type this version does not know (the contract: ignore it). */
export function eventWords(event: DayEvent, t: TFunction<'translation'>): string | null {
  const value = event.value ?? 0;
  switch (event.type) {
    case 'checked_in':
      return t('event.checked_in');
    case 'under_limit_day':
      return t('event.under_limit_day', { count: value });
    case 'smoke_free_day':
      return t('event.smoke_free_day');
    case 'streak_extended':
      return t('event.streak_extended', { count: value });
    case 'streak_milestone':
      return t('event.streak_milestone', { count: value });
    case 'freeze_earned':
      return t('event.freeze_earned');
    case 'freeze_used':
      return t('event.freeze_used');
    case 'streak_broken':
      return t('event.streak_broken');
    case 'level_up':
      return t('event.level_up', { level: value });
    default:
      return null;
  }
}

/** The lines of a check-in, for the status region "Checked in". */
export function Celebration({ events }: { events: DayEvent[] }) {
  const { t } = useTranslation();
  const lines = events.map((event) => eventWords(event, t)).filter((line): line is string => line !== null);

  return (
    <ul role="list" className="celebration">
      {lines.map((line, index) => (
        <li key={index}>{line}</li>
      ))}
    </ul>
  );
}
