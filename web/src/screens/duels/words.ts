import type { TFunction } from 'i18next';

import type { Duel, DuelPeriod } from '@/app/useDuels';

// Words the parts of the duels screen share. A percentage is said as "N % less" or "N % more", never with a minus
// sign (docs/BRAND.md: smoking more than the baseline is said neutrally, never as a failure).

type T = TFunction<'translation'>;

export const PERIODS: readonly DuelPeriod[] = [7, 30, 90, 180];

export function periodWords(t: T, days: DuelPeriod): string {
  switch (days) {
    case 7:
      return t('duels.period7');
    case 30:
      return t('duels.period30');
    case 90:
      return t('duels.period90');
    case 180:
      return t('duels.period180');
  }
}

/** The opponent's name; `null` when the two are not friends any more or the account is gone. */
export const nameOf = (duel: Duel): string | null => duel.opponent?.displayName ?? null;

/** The user's own reduction: "You: 40 % less", "You: 12 % more". */
export const ownReduction = (t: T, percent: number): string =>
  percent < 0 ? t('duels.youMore', { percent: -percent }) : t('duels.youLess', { percent });

/** The opponent's reduction, of a decided duel only: "Bob: 30 % less". */
export const theirReduction = (t: T, name: string, percent: number): string =>
  percent < 0 ? t('duels.theyMore', { name, percent: -percent }) : t('duels.theyLess', { name, percent });
