import { useId, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useFocusWhenFree } from '@/app/hooks';
import type { Duel, DuelDayLevel, DuelDetail } from '@/app/useDuels';
import { Button } from '@/ui/Button';

// The days of a duel as levels, on request (FR-COMP-09; HLD §4.8): `POST /duels/show` with the id in the body. A
// day is never a number. Of the user's own side a day that does not count yet is "Still open"; of the opponent only
// final days have a level, the others are "Not final yet". A second click hides the days again. The button is
// disabled while the days are loaded: the focus goes back to it once it is enabled again. The day names its row.
//
// This is a read: it is not part of the screen's lane of changes. A table that is open is not loaded again when the
// duels are (HLD §6.2, a known limit).

interface DuelDaysProps {
  duel: Duel;
  /** The name of the opponent, as the column says it. */
  name: string;
  /** Loads the detail; `null` when that failed (the screen says why). */
  onShow: (duel: Duel) => Promise<DuelDetail | null>;
}

export function DuelDays({ duel, name, onShow }: DuelDaysProps) {
  const { t } = useTranslation();
  const table = useId();
  const [detail, setDetail] = useState<DuelDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const button = useRef<HTMLButtonElement>(null);
  const focusWhenFree = useFocusWhenFree(loading);
  const open = detail !== null;

  async function toggle() {
    if (open) {
      setDetail(null);

      return;
    }
    setLoading(true);
    try {
      const loaded = await onShow(duel);
      setDetail(loaded);
      // When it failed, the screen's alert has the focus.
      if (loaded !== null) {
        focusWhenFree(button.current);
      }
    } finally {
      setLoading(false);
    }
  }

  const level = (value: DuelDayLevel) => t(`duels.dayLevel.${value}`);

  return (
    <div className="duel-days">
      <Button
        ref={button}
        variant="secondary"
        aria-label={t('duels.showDaysName', { name })}
        aria-expanded={open}
        aria-controls={open ? table : undefined}
        busy={loading}
        onClick={() => void toggle()}
      >
        {t('duels.showDays')}
      </Button>
      {detail === null ? null : (
        <table id={table} className="duel-days__table">
          <caption className="duel-days__caption">{t('duels.daysTable', { name })}</caption>
          <thead>
            <tr>
              <th scope="col">{t('duels.day')}</th>
              <th scope="col">{t('duels.you')}</th>
              <th scope="col">{name}</th>
            </tr>
          </thead>
          <tbody>
            {detail.days.map((day) => (
              <tr key={day.day}>
                <th scope="row">{day.day}</th>
                <td>{day.mine === null ? t('duels.stillOpen') : level(day.mine)}</td>
                <td>{day.theirs === null ? t('duels.notFinal') : level(day.theirs)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
