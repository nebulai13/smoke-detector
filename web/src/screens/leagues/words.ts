import type { TFunction } from 'i18next';

import type { LeagueAward } from '@/app/useLeague';
import type { Language } from '@/i18n';

// Words the parts of the leagues screen share. A percentage is said as "N % less" or "N % more", never with a minus
// sign (docs/BRAND.md: smoking more than the baseline is said neutrally, never as a failure).

type T = TFunction<'translation'>;

/** "50 % less", "8 % more". */
export const reduction = (t: T, percent: number): string =>
  percent < 0 ? t('leagues.more', { percent: -percent }) : t('leagues.less', { percent });

/** "2nd" or "2.": a rank as an ordinal, by the ordinal plural rules of the language. */
export function ordinal(t: T, rank: number, language: Language): string {
  switch (new Intl.PluralRules(language, { type: 'ordinal' }).select(rank)) {
    case 'one':
      return t('leagues.ordinalOne', { rank });
    case 'two':
      return t('leagues.ordinalTwo', { rank });
    case 'few':
      return t('leagues.ordinalFew', { rank });
    default:
      return t('leagues.ordinalOther', { rank });
  }
}

/** "You finished 2nd of 3 and earned 100 XP." A reward of 0 is not celebrated (FR-COMP-08): no XP are named then. */
export function awardWords(t: T, award: LeagueAward, language: Language): string {
  const rank = ordinal(t, award.rank, language);

  return award.xp > 0
    ? t('leagues.award', { rank, participants: award.participants, xp: award.xp })
    : t('leagues.awardNoXp', { rank, participants: award.participants });
}
